package com.shangin.fractal.export;

import com.shangin.fractal.scene.JourneyVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.event.IIOWriteProgressListener;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.FileImageOutputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * Encodes rendered frames in order into one looping GIF with the JDK GIF writer. Each frame gets
 * its own palette of at most 256 colors; the first frame carries the job manifest as a comment.
 *
 * <p>Cancellation aborts the JDK writer from its progress callbacks. The writer builds a frame's
 * palette and indexed copy before its first callback, so a cancellation requested during that
 * step takes effect when it completes (under a second for a 4K frame on Apple Silicon).
 */
final class GifSequenceWriter implements JuliaVideoFramePipeline.FrameWriter, AutoCloseable {
    private static final String METADATA_FORMAT = "javax_imageio_gif_image_1.0";
    private static final int[] RGB_MASKS = {0xff0000, 0x00ff00, 0x0000ff};

    private final ImageWriter writer;
    private final ImageOutputStream output;
    private record Settings(int width, int height, int framesPerSecond, String comment) {}

    private final Settings manifest;
    private final BooleanSupplier cancelled;
    private int nextFrame;
    private boolean closed;

    private GifSequenceWriter(ImageWriter writer, ImageOutputStream output, Settings manifest,
                              BooleanSupplier cancelled) {
        this.writer = writer;
        this.output = output;
        this.manifest = manifest;
        this.cancelled = cancelled;
    }

    static GifSequenceWriter open(Path file, JuliaVideoJobManifest manifest, BooleanSupplier cancelled)
            throws IOException {
        return open(new FileImageOutputStream(file.toFile()), manifest, cancelled);
    }

    /** Takes ownership of {@code output}: it is closed with the writer, or here if opening fails. */
    static GifSequenceWriter open(ImageOutputStream output, JuliaVideoJobManifest manifest,
                                  BooleanSupplier cancelled) throws IOException {
        var video = manifest.video();
        return open(output, new Settings(video.width(), video.height(), video.framesPerSecond(), manifest.write()),
                cancelled);
    }

    static GifSequenceWriter openJourney(Path path, JourneyVideo video, String comment, BooleanSupplier cancelled)
            throws IOException {
        return open(new FileImageOutputStream(path.toFile()),
                new Settings(video.width(), video.height(), video.fps(), comment), cancelled);
    }

    private static GifSequenceWriter open(ImageOutputStream output, Settings manifest,
                                          BooleanSupplier cancelled) throws IOException {
        ImageWriter writer = null;
        try {
            var writers = ImageIO.getImageWritersByFormatName("gif");
            if (!writers.hasNext()) throw new IOException("No GIF image writer is available");
            writer = writers.next();
            writer.setOutput(output);
            writer.addIIOWriteProgressListener(new CancellationProgress(cancelled));
            writer.prepareWriteSequence(null);
            return new GifSequenceWriter(writer, output, manifest, cancelled);
        } catch (IOException | RuntimeException | Error failure) {
            if (writer != null) writer.dispose();
            try {
                output.close();
            } catch (IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    /**
     * The display time of {@code frame} in hundredths of a second. Frame {@code i} starts at
     * {@code round(i × 100 / fps)}, so the rounding error never accumulates over the video.
     */
    static int delayCentiseconds(int frame, int framesPerSecond) {
        return startCentiseconds(frame + 1, framesPerSecond) - startCentiseconds(frame, framesPerSecond);
    }

    static int startCentiseconds(int frame, int framesPerSecond) {
        return (int) ((frame * 200L + framesPerSecond) / (2L * framesPerSecond));
    }

    @Override public void writeFrame(int frame, int[] pixels) throws IOException {
        if (frame != nextFrame) throw new IllegalStateException("GIF frames must be written in order");
        checkCancelled();
        Settings video = manifest;
        // Premultiplied ARGB over black is plain RGB; the GIF writer ignores the alpha byte this way.
        var raster = Raster.createPackedRaster(new DataBufferInt(pixels, pixels.length),
                video.width(), video.height(), video.width(), RGB_MASKS, null);
        var image = new BufferedImage(new DirectColorModel(24, RGB_MASKS[0], RGB_MASKS[1], RGB_MASKS[2]),
                raster, false, null);
        IIOMetadata metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), null);
        metadata.mergeTree(METADATA_FORMAT, frameMetadata(frame, video.framesPerSecond()));
        try {
            writer.writeToSequence(new IIOImage(image, null, metadata), null);
        } catch (IOException failure) {
            if (isCancelled()) {
                var cancellation = new CancellationException("GIF encoding cancelled");
                cancellation.initCause(failure);
                throw cancellation;
            }
            throw failure;
        }
        checkCancelled();
        nextFrame++;
    }

    private IIOMetadataNode frameMetadata(int frame, int framesPerSecond) {
        var root = new IIOMetadataNode(METADATA_FORMAT);
        var control = new IIOMetadataNode("GraphicControlExtension");
        control.setAttribute("disposalMethod", "none");
        control.setAttribute("userInputFlag", "FALSE");
        control.setAttribute("transparentColorFlag", "FALSE");
        control.setAttribute("delayTime", Integer.toString(delayCentiseconds(frame, framesPerSecond)));
        control.setAttribute("transparentColorIndex", "0");
        root.appendChild(control);
        if (frame == 0) {
            var comments = new IIOMetadataNode("CommentExtensions");
            var comment = new IIOMetadataNode("CommentExtension");
            // The GIF metadata stores comment text as ISO-8859-1 bytes; this keeps the manifest's UTF-8 bytes.
            comment.setAttribute("value", new String(manifest.comment().getBytes(StandardCharsets.UTF_8),
                    StandardCharsets.ISO_8859_1));
            comments.appendChild(comment);
            root.appendChild(comments);

            var applications = new IIOMetadataNode("ApplicationExtensions");
            var loop = new IIOMetadataNode("ApplicationExtension");
            loop.setAttribute("applicationID", "NETSCAPE");
            loop.setAttribute("authenticationCode", "2.0");
            loop.setUserObject(new byte[] {1, 0, 0}); // Sub-block 1: loop count 0, forever.
            applications.appendChild(loop);
            root.appendChild(applications);
        }
        return root;
    }

    /** Writes the trailer after the last frame. The file is complete only after this returns. */
    void finish(int frames) throws IOException {
        if (nextFrame != frames) throw new IllegalStateException("GIF has " + nextFrame + " of " + frames + " frames");
        checkCancelled();
        writer.endWriteSequence();
        output.flush();
        checkCancelled();
    }

    private void checkCancelled() {
        if (isCancelled()) throw new CancellationException("GIF encoding cancelled");
    }

    private boolean isCancelled() {
        return cancelled.getAsBoolean() || Thread.currentThread().isInterrupted();
    }

    @Override public void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            writer.dispose();
        } finally {
            output.close();
        }
    }

    private record CancellationProgress(BooleanSupplier cancelled) implements IIOWriteProgressListener {
        @Override public void imageStarted(ImageWriter source, int index) { abortIfCancelled(source); }
        @Override public void imageProgress(ImageWriter source, float percentageDone) { abortIfCancelled(source); }

        private void abortIfCancelled(ImageWriter writer) {
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) writer.abort();
        }

        @Override public void imageComplete(ImageWriter source) {}
        @Override public void writeAborted(ImageWriter source) {}
        @Override public void thumbnailStarted(ImageWriter source, int imageIndex, int thumbnailIndex) {}
        @Override public void thumbnailProgress(ImageWriter source, float percentageDone) {}
        @Override public void thumbnailComplete(ImageWriter source) {}
    }
}

package com.shangin.fractal.export;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.event.IIOWriteProgressListener;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Writes a premultiplied ARGB render buffer as a PNG image. */
public final class PngExporter {

    private PngExporter() {}

    public static void write(
            Path path,
            int width,
            int height,
            int[] premultipliedArgb
    ) throws IOException {
        write(path, width, height, premultipliedArgb, () -> false);
    }

    static void write(Path path, int width, int height, int[] premultipliedArgb,
                      BooleanSupplier cancelled) throws IOException {
        Objects.requireNonNull(path);
        Objects.requireNonNull(premultipliedArgb);

        if (width < 1 || height < 1) {
            throw new IllegalArgumentException("Image dimensions must be positive");
        }

        if (premultipliedArgb.length != (long) width * height) {
            throw new IllegalArgumentException("Pixel count must match image dimensions");
        }

        checkCancelled(cancelled);
        BufferedImage image = new BufferedImage(
                width,
                height,
                BufferedImage.TYPE_INT_ARGB_PRE
        );

        int[] targetPixels = ((DataBufferInt) image
                .getRaster()
                .getDataBuffer())
                .getData();

        for (int y = 0; y < height; y++) {
            checkCancelled(cancelled);
            System.arraycopy(premultipliedArgb, y * width, targetPixels, y * width, width);
        }

        checkCancelled(cancelled);
        var writers = ImageIO.getImageWritersByFormatName("png");
        if (!writers.hasNext()) throw new IOException("No PNG image writer is available");
        ImageWriter writer = writers.next();
        try (var output = Files.newOutputStream(path);
             var stream = new MemoryCacheImageOutputStream(output)) {
            // The PNG writer flushes completed chunks. The seek buffer needs no temporary file.
            writer.setOutput(stream);
            writer.addIIOWriteProgressListener(new CancellationProgress(cancelled));
            writer.write(null, new IIOImage(image, null, null), null);
        } catch (IOException failure) {
            if (isCancelled(cancelled)) {
                var cancellation = new CancellationException("PNG encoding cancelled");
                cancellation.initCause(failure);
                throw cancellation;
            }
            throw failure;
        } finally {
            writer.dispose();
        }
        checkCancelled(cancelled);
    }

    private static void checkCancelled(BooleanSupplier cancelled) {
        if (isCancelled(cancelled)) throw new CancellationException("PNG encoding cancelled");
    }

    private static boolean isCancelled(BooleanSupplier cancelled) {
        return cancelled.getAsBoolean() || Thread.currentThread().isInterrupted();
    }

    private record CancellationProgress(BooleanSupplier cancelled) implements IIOWriteProgressListener {
        @Override
        public void imageStarted(ImageWriter source, int index) {
            abortIfCancelled(source);
        }

        @Override
        public void imageProgress(ImageWriter source, float percentageDone) {
            abortIfCancelled(source);
        }

        private void abortIfCancelled(ImageWriter writer) {
            if (isCancelled(cancelled)) writer.abort();
        }

        @Override public void imageComplete(ImageWriter source) {}
        @Override public void writeAborted(ImageWriter source) {}
        @Override public void thumbnailStarted(ImageWriter source, int imageIndex, int thumbnailIndex) {}
        @Override public void thumbnailProgress(ImageWriter source, float percentageDone) {}
        @Override public void thumbnailComplete(ImageWriter source) {}
    }
}

package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoGpuDraft;
import com.shangin.fractal.export.JuliaVideoMp4Export;
import com.shangin.fractal.export.JuliaVideoGifExport;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoJobManifest;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Shared drafts and validation for the native sheet and JavaFX form. */
final class JuliaVideoExportSettings {
    static final String TITLE = "Export Julia Video";
    static final String CONFIRM = "Choose Destination…";
    static final String HISTOGRAM_ERROR =
            "Histogram coloring is not available for video: each frame would normalize its colors separately.";
    static final String HINT = "The Julia view keeps its center and vertical span. "
            + "GIF loops forever with up to 256 colors per frame and at most 50 frames per second. "
            + "MP4 saves a full-color video file.";
    static final String DRAFT_QUALITY = "Fast GPU draft renders approximate single-precision frames on the GPU "
            + "to check the motion. Details near the set boundary can differ from Base and flicker. "
            + "The job manifest labels the output as an approximate GPU draft.";
    static final String DRAFT_UNAVAILABLE = "Fast GPU draft needs an available GPU runtime.";
    static final String BRIGHT_POINTS = "Fast GPU draft only. Dimming isolated bright points reduces sparkle "
            + "near the boundary, as in Explore Julia Parameters.";
    private static final int FAST_GPU_DRAFT = 2;

    private static final List<SizePreset> PRESETS = List.of(new SizePreset("720p", 1280, 720),
            new SizePreset("1080p", 1920, 1080), new SizePreset("1440p", 2560, 1440),
            new SizePreset("4K", 3840, 2160));
    private static final List<String> SIZES = Stream.concat(
            PRESETS.stream().map(SizePreset::label), Stream.of("Custom")).toList();
    private static final int CUSTOM = PRESETS.size();

    private record SizePreset(String name, int width, int height) {
        String label() { return name + " (" + width + " × " + height + ")"; }
    }

    enum Input {
        WIDTH, HEIGHT, DURATION, FRAME_RATE, BITRATE;

        int index() { return ordinal() + 1; }
    }

    static final class InvalidInput extends IllegalArgumentException {
        private final Input input;

        InvalidInput(Input input, String message) {
            super(message);
            this.input = input;
        }

        Input input() { return input; }
    }

    /** @param brightPoints 1 to dim isolated bright points of a Fast GPU draft, 0 to keep them */
    record Draft(int size, int quality, int format, int codec,
                 String width, String height, String duration, String frameRate, String bitrate,
                 int brightPoints) {
        static final Draft DEFAULT = new Draft(1, 0, 0, 0, "1920", "1080", "5", "30",
                Integer.toString(JuliaVideoJobManifest.DEFAULT_MP4_BITRATE / 1_000_000));

        Draft(int size, int quality, int format, int codec,
              String width, String height, String duration, String frameRate, String bitrate) {
            this(size, quality, format, codec, width, height, duration, frameRate, bitrate, 0);
        }

        /** Choices in {@link #fields} order: size, quality, bright points, format and codec. */
        static Draft from(List<Integer> choices, List<String> texts) {
            return new Draft(choices.get(0), choices.get(1), choices.get(3),
                    choices.size() > 4 ? choices.get(4) : DEFAULT.codec,
                    texts.get(0), texts.get(1), texts.get(2), texts.get(3),
                    texts.size() > 4 ? texts.get(4) : DEFAULT.bitrate, choices.get(2));
        }

        /** @param gpuDraftAvailable whether Fast GPU draft quality can be chosen */
        List<SettingsWindow.Field> fields(boolean gpuDraftAvailable) {
            String unavailable = JuliaVideoMp4Export.unavailableReason();
            boolean mp4Available = unavailable.isEmpty();
            List<String> qualities = gpuDraftAvailable ? List.of("Base", "Antialiased", "Fast GPU draft")
                    : List.of("Base", "Antialiased");
            int selectedQuality = quality < qualities.size() ? quality : 0;
            var fields = new ArrayList<SettingsWindow.Field>(List.of(
                    new SettingsWindow.ChoiceField("Frame", "video-size", "Size", "", SIZES, size),
                    text("Frame", "video-width", "Custom width (px)", width, DEFAULT.width),
                    text("Frame", "video-height", "Custom height (px)", height, DEFAULT.height),
                    text("Timing", "video-duration", "Duration (seconds)", duration, DEFAULT.duration),
                    text("Timing", "video-fps", "Frames per second", frameRate, DEFAULT.frameRate),
                    new SettingsWindow.ChoiceField("Output", "video-quality", "Render quality",
                            gpuDraftAvailable ? DRAFT_QUALITY : DRAFT_UNAVAILABLE, qualities, selectedQuality,
                            gpuDraftAvailable ? List.of() : List.of("Fast GPU draft")),
                    new SettingsWindow.ChoiceField("Output", "video-bright-points", "Bright points", BRIGHT_POINTS,
                            List.of("Keep", "Dim isolated bright points"), brightPoints),
                    new SettingsWindow.ChoiceField("Output", "video-format", "Format", unavailable,
                            mp4Available ? List.of("GIF", "MP4") : List.of("GIF"),
                            mp4Available ? format : 0, mp4Available ? List.of() : List.of("MP4"))));
            if (mp4Available) {
                fields.add(new SettingsWindow.ChoiceField("MP4 Compression", "video-codec", "Codec", "",
                        List.of("H.264", "HEVC"), codec));
                fields.add(text("MP4 Compression", "video-bitrate", "Average bitrate (Mbps)", bitrate,
                        DEFAULT.bitrate));
            }
            return fields;
        }

        private static SettingsWindow.TextField text(String section, String id, String label,
                                                     String value, String defaultValue) {
            return new SettingsWindow.TextField(section, id, label, "", value, defaultValue);
        }

        /** This draft with the duration and frame rate shared with Path. */
        Draft withTiming(String duration, String frameRate) {
            return new Draft(size, quality, format, codec, width, height, duration, frameRate, bitrate,
                    brightPoints);
        }

        boolean customSize() { return size == CUSTOM; }
        boolean fastGpuDraft() { return quality == FAST_GPU_DRAFT; }
        boolean mp4() { return format == 1; }

        int averageBitrate() {
            return integer(bitrate, 1, JuliaVideoJobManifest.MAX_MP4_BITRATE / 1_000_000, Input.BITRATE,
                    "Enter an average bitrate from 1 to 240 Mbps.") * 1_000_000;
        }

        private JuliaVideo video(FractalScene scene, JuliaVideoPath path, JuliaVideoTiming timing) {
            int w = customSize() ? side(width, Input.WIDTH) : PRESETS.get(size).width();
            int h = customSize() ? side(height, Input.HEIGHT) : PRESETS.get(size).height();
            if (mp4()) {
                if (customSize() && w % 2 != 0) throw new InvalidInput(Input.WIDTH, "Enter an even width for MP4.");
                if (customSize() && h % 2 != 0) throw new InvalidInput(Input.HEIGHT, "Enter an even height for MP4.");
            }
            BigDecimal seconds = seconds(duration);
            VideoFormat format = !mp4() ? VideoFormat.GIF : codec == 0 ? VideoFormat.MP4_H264 : VideoFormat.MP4_HEVC;
            int maxFps = format.maxFramesPerSecond();
            int fps = integer(frameRate, JuliaVideo.MIN_FRAMES_PER_SECOND, maxFps, Input.FRAME_RATE,
                    "Enter a frame rate from 1 to " + maxFps + (mp4() ? "." : " for GIF."));
            return new JuliaVideo(scene, path, timing, seconds, fps, w, h,
                    quality == 0 ? VideoRenderQuality.BASE : fastGpuDraft() ? VideoRenderQuality.FAST_GPU_DRAFT
                            : VideoRenderQuality.ANTIALIASED, format);
        }

        /** The draft renderer for Fast GPU draft quality, otherwise {@code null}. */
        JuliaVideoGpuDraft gpuDraft(JuliaVideoGpuDraft.Gpu gpu) {
            return fastGpuDraft() ? new JuliaVideoGpuDraft(gpu, brightPoints == 1) : null;
        }

        JuliaVideo validatedVideo(FractalScene scene, JuliaVideoPath path, JuliaVideoTiming timing,
                                  JuliaVideoGpuDraft.Gpu gpu) {
            JuliaVideo video = video(scene, path, timing);
            JuliaVideoGpuDraft draft = gpuDraft(gpu);
            if (draft != null) {
                String unsupported = draft.unsupportedReason(video);
                if (!unsupported.isEmpty()) throw new InvalidInput(null, unsupported);
            }
            if (mp4()) {
                String unavailable = JuliaVideoMp4Export.unavailableReason();
                if (!unavailable.isEmpty()) throw new InvalidInput(null, unavailable);
                averageBitrate();
            }
            try {
                if (mp4()) JuliaVideoMp4Export.validateSize(video);
                else JuliaVideoGifExport.validateSize(video);
            } catch (IllegalArgumentException invalid) {
                throw new InvalidInput(customSize() ? Input.HEIGHT : null, invalid.getMessage());
            }
            return video;
        }
    }

    static String summary(JuliaVideo video, Draft draft) {
        double bytes = draft.mp4() ? JuliaVideoMp4Export.estimatedBytes(video, draft.averageBitrate())
                : JuliaVideoGifExport.estimatedBytes(video);
        String storage = bytes >= 1024L * 1024 * 1024
                ? String.format(Locale.ROOT, "%.2f GiB", bytes / (1024L * 1024 * 1024))
                : String.format(Locale.ROOT, "%.2f MiB", bytes / (1024L * 1024));
        String estimate = draft.mp4() ? "About " + storage + " for MP4" : "Up to " + storage + " for GIF";
        // GIF delays are whole hundredths of a second, so its playing time has no finer precision.
        String duration = draft.mp4() ? String.format(Locale.ROOT, "%.3f", video.actualDurationSeconds())
                : String.format(Locale.ROOT, "%.2f", JuliaVideoGifExport.playbackSeconds(video));
        return String.format(Locale.ROOT, "%,d frames · %s seconds · %s%s", video.frameCount(), duration, estimate,
                draft.fastGpuDraft() ? " · Approximate GPU draft" : "");
    }

    private static int side(String value, Input input) {
        return integer(value, JuliaVideo.MIN_SIDE, JuliaVideo.MAX_SIDE, input,
                "Enter a size from " + JuliaVideo.MIN_SIDE + " to " + JuliaVideo.MAX_SIDE + " pixels.");
    }

    private static int integer(String value, int min, int max, Input input, String message) {
        try {
            int result = Integer.parseInt(value.strip());
            if (result >= min && result <= max) return result;
        } catch (NumberFormatException ignored) {
            // The same range message covers both malformed and out-of-range numbers.
        }
        throw new InvalidInput(input, message);
    }

    /**
     * Parses the shared frame rate for Path's preview. The export settings accepted it for their
     * format, whose limit is at most {@link JuliaVideo#MAX_FRAMES_PER_SECOND}.
     */
    static int previewFramesPerSecond(String value) {
        return integer(value, JuliaVideo.MIN_FRAMES_PER_SECOND, JuliaVideo.MAX_FRAMES_PER_SECOND,
                Input.FRAME_RATE, "Choose a frame rate from 1 to " + JuliaVideo.MAX_FRAMES_PER_SECOND
                        + " in the export settings.");
    }

    /** Parses a video duration in seconds as the export dialog accepts it. */
    static BigDecimal seconds(String value) {
        String text = value.strip();
        if (text.length() <= 32 && text.matches("[0-9]*([.][0-9]*)?")) {
            try {
                BigDecimal seconds = new BigDecimal(text).stripTrailingZeros();
                if (seconds.signum() > 0 && seconds.compareTo(JuliaVideo.MAX_DURATION_SECONDS) <= 0
                        && seconds.scale() <= JuliaVideo.MAX_DURATION_SCALE) return seconds;
            } catch (NumberFormatException ignored) {
                // Empty text and a bare decimal point are incomplete drafts.
            }
        }
        throw new InvalidInput(Input.DURATION, "Enter a duration greater than 0 and up to 3600 seconds "
                + "with up to 9 decimal places.");
    }
}

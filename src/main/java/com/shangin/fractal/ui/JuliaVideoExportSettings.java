package com.shangin.fractal.ui;

import com.shangin.fractal.export.JuliaVideoPngExport;
import com.shangin.fractal.scene.FractalScene;
import com.shangin.fractal.scene.JuliaVideo;
import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;
import com.shangin.fractal.scene.VideoFormat;
import com.shangin.fractal.scene.VideoRenderQuality;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** Shared drafts and validation for the native sheet and JavaFX form. */
final class JuliaVideoExportSettings {
    static final String TITLE = "Export Julia Video";
    static final String CONFIRM = "Choose Folder…";
    static final String HISTOGRAM_ERROR =
            "Histogram coloring is not available for video: each frame would normalize its colors separately.";
    static final String HINT = "The Julia view keeps its center and vertical span. "
            + "Choose a folder for a new PNG sequence or resume a matching job.";
    static final String FORMATS = "MP4 (H.264 or HEVC) and its compression settings require the macOS encoder.";
    static final String QUALITIES = "Fast GPU draft is unavailable until GPU video rendering is supported.";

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
        WIDTH, HEIGHT, DURATION, FRAME_RATE;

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

    record Draft(int size, int quality, int mode, String width, String height, String duration, String frameRate) {
        static final Draft DEFAULT = new Draft(1, 0, 0, "1920", "1080", "5", "30");

        static Draft from(List<Integer> choices, List<String> texts) {
            return new Draft(choices.get(0), choices.get(1), choices.get(3),
                    texts.get(0), texts.get(1), texts.get(2), texts.get(3));
        }

        List<SettingsWindow.Field> fields() {
            return List.of(
                    new SettingsWindow.ChoiceField("Frame", "video-size", "Size", "", SIZES, size),
                    text("Frame", "video-width", "Custom width (px)", width, DEFAULT.width),
                    text("Frame", "video-height", "Custom height (px)", height, DEFAULT.height),
                    text("Timing", "video-duration", "Duration (seconds)", duration, DEFAULT.duration),
                    text("Timing", "video-fps", "Frames per second", frameRate, DEFAULT.frameRate),
                    new SettingsWindow.ChoiceField("Output", "video-quality", "Render quality", QUALITIES,
                            List.of("Base", "Antialiased"), quality, List.of("Fast GPU draft")),
                    new SettingsWindow.ChoiceField("Output", "video-format", "Format", FORMATS,
                            List.of("PNG image sequence"), 0, List.of("MP4 (H.264)", "MP4 (HEVC)")),
                    new SettingsWindow.ChoiceField("Output", "video-mode", "Folder use", "",
                            List.of("New sequence", "Resume matching sequence"), mode));
        }

        private static SettingsWindow.TextField text(String section, String id, String label,
                                                     String value, String defaultValue) {
            return new SettingsWindow.TextField(section, id, label, "", value, defaultValue);
        }

        boolean customSize() { return size == CUSTOM; }
        boolean resume() { return mode == 1; }

        private JuliaVideo video(FractalScene scene, JuliaVideoPath path, JuliaVideoTiming timing) {
            int w = customSize() ? side(width, Input.WIDTH) : PRESETS.get(size).width();
            int h = customSize() ? side(height, Input.HEIGHT) : PRESETS.get(size).height();
            BigDecimal seconds = seconds(duration);
            int fps = integer(frameRate, JuliaVideo.MIN_FRAMES_PER_SECOND, JuliaVideo.MAX_FRAMES_PER_SECOND,
                    Input.FRAME_RATE, "Enter a frame rate from 1 to 120.");
            return new JuliaVideo(scene, path, timing, seconds, fps, w, h,
                    quality == 0 ? VideoRenderQuality.BASE : VideoRenderQuality.ANTIALIASED,
                    VideoFormat.PNG_SEQUENCE);
        }

        JuliaVideo validatedVideo(FractalScene scene, JuliaVideoPath path, JuliaVideoTiming timing) {
            JuliaVideo video = video(scene, path, timing);
            try {
                JuliaVideoPngExport.validateSize(video);
            } catch (IllegalArgumentException invalid) {
                throw new InvalidInput(customSize() ? Input.HEIGHT : null, invalid.getMessage());
            }
            return video;
        }
    }

    static String summary(JuliaVideo video) {
        double bytes = video.estimatedPngSequenceBytes();
        String storage = bytes >= 1024L * 1024 * 1024
                ? String.format(Locale.ROOT, "%.2f GiB", bytes / (1024L * 1024 * 1024))
                : String.format(Locale.ROOT, "%.2f MiB", bytes / (1024L * 1024));
        return String.format(Locale.ROOT, "%,d frames · %.3f seconds · Up to %s for all PNG frames",
                video.frameCount(), video.actualDurationSeconds(), storage);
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

    private static BigDecimal seconds(String value) {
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

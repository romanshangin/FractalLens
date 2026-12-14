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
    static final String TITLE = "Export Julia Animation";
    static final String CONFIRM = "Continue…";
    static final String HISTOGRAM_ERROR =
            "Histogram coloring is not available for video: each frame would normalize its colors separately.";
    static final String HINT = "The Julia view keeps its center and vertical span.";
    private static final String GIF_HINT = "Loops continuously · Up to 256 colors per frame · Maximum 50 fps";
    private static final String DRAFT_QUALITY = "Approximate GPU rendering can flicker near the boundary.";
    private static final String DRAFT_UNAVAILABLE = "Draft (GPU) requires an available GPU runtime.";
    private static final int FAST_GPU_DRAFT = 2;
    private static final List<String> GIF_RATES = List.of("10", "15", "20", "24", "25", "30", "50", "Custom");
    private static final List<String> MP4_RATES = List.of("24", "25", "30", "50", "60", "120", "Custom");
    private static final List<SizePreset> GIF_SIZES = List.of(new SizePreset("", 480, 270),
            new SizePreset("", 640, 360), new SizePreset("", 800, 450),
            new SizePreset("", 960, 540), new SizePreset("", 1280, 720));
    private static final List<SizePreset> MP4_SIZES = List.of(new SizePreset("720p", 1280, 720),
            new SizePreset("1080p", 1920, 1080), new SizePreset("1440p", 2560, 1440),
            new SizePreset("4K", 3840, 2160));

    private record SizePreset(String name, int width, int height) {
        String label() {
            String dimensions = width + " × " + height;
            return name.isEmpty() ? dimensions : name + " (" + dimensions + ")";
        }
    }

    enum Input {
        WIDTH, HEIGHT, DURATION, FRAME_RATE, BITRATE;

        // Native and JavaFX forms serialize text fields in display order.
        int index(boolean mp4) {
            return switch (this) {
                case WIDTH -> mp4 ? 5 : 2;
                case HEIGHT -> mp4 ? 6 : 3;
                case DURATION -> 1;
                case FRAME_RATE -> mp4 ? 7 : 4;
                case BITRATE -> 8;
            };
        }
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
        static final Draft GIF = new Draft(1, 0, 0, 0, "640", "360", "5", "20",
                Integer.toString(JuliaVideoJobManifest.DEFAULT_MP4_BITRATE / 1_000_000));
        static final Draft MP4 = new Draft(1, 0, 1, 0, "1920", "1080", "5", "30", GIF.bitrate);
        static final Draft DEFAULT = JuliaVideoMp4Export.unavailableReason().isEmpty() ? MP4 : GIF;

        Draft(int size, int quality, int format, int codec,
              String width, String height, String duration, String frameRate, String bitrate) {
            this(size, quality, format, codec, width, height, duration, frameRate, bitrate, 0);
        }

        Draft withTiming(String duration, String frameRate) {
            return new Draft(size, quality, format, codec, width, height, duration, frameRate, bitrate,
                    brightPoints);
        }

        boolean fastGpuDraft() { return quality == FAST_GPU_DRAFT; }
        boolean mp4() { return format == 1; }
        List<SizePreset> sizes() { return mp4() ? MP4_SIZES : GIF_SIZES; }
        boolean customSize() { return size == sizes().size(); }

        void validateProjectSettings(int expectedFormat) {
            if (format != expectedFormat || size < 0 || size > sizes().size()
                    || quality < 0 || quality > FAST_GPU_DRAFT || codec < 0 || codec > expectedFormat
                    || brightPoints < 0 || brightPoints > 1) {
                throw new IllegalArgumentException("Invalid project export choices.");
            }
            outputSize();
            if (mp4()) averageBitrate();
            int limit = mp4() ? JuliaVideo.MAX_FRAMES_PER_SECOND : VideoFormat.GIF.maxFramesPerSecond();
            integer(frameRate, 1, limit, Input.FRAME_RATE, "Invalid project frame rate.");
        }

        int averageBitrate() {
            return integer(bitrate, 1, JuliaVideoJobManifest.MAX_MP4_BITRATE / 1_000_000, Input.BITRATE,
                    "Enter an average bitrate from 1 to 240 Mbps.") * 1_000_000;
        }

        private SizePreset outputSize() {
            int w = customSize() ? side(width, Input.WIDTH) : sizes().get(size).width();
            int h = customSize() ? side(height, Input.HEIGHT) : sizes().get(size).height();
            if (mp4()) {
                if (customSize() && w % 2 != 0) throw new InvalidInput(Input.WIDTH, "Enter an even width for MP4.");
                if (customSize() && h % 2 != 0) throw new InvalidInput(Input.HEIGHT, "Enter an even height for MP4.");
            }
            return new SizePreset("", w, h);
        }

        double outputAspect() {
            var size = outputSize();
            return JuliaVideoFraming.spanRatio(size.width(), size.height());
        }

        private JuliaVideo video(FractalScene scene, JuliaVideoPath path, JuliaVideoTiming timing) {
            var output = outputSize();
            BigDecimal seconds = seconds(duration);
            VideoFormat format = !mp4() ? VideoFormat.GIF : codec == 0 ? VideoFormat.MP4_H264 : VideoFormat.MP4_HEVC;
            int maxFps = format.maxFramesPerSecond();
            int fps = integer(frameRate, JuliaVideo.MIN_FRAMES_PER_SECOND, maxFps, Input.FRAME_RATE,
                    "Enter a frame rate from 1 to " + maxFps + (mp4() ? "." : " for GIF."));
            return new JuliaVideo(scene, path, timing, seconds, fps, output.width(), output.height(),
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

    /** Each window remembers only submitted settings. Both sets of controls keep their
     * own unfinished edits while the dialog is open. Duration is shared across formats. */
    record Form(Draft gif, Draft mp4, Draft selected) {
        Form(Draft initial) {
            this(initial.mp4() ? Draft.GIF : initial, initial.mp4() ? initial : Draft.MP4, initial);
        }

        Form accepted(Draft draft) {
            return new Form(draft.mp4() ? gif : draft, draft.mp4() ? draft : mp4, draft);
        }

        Form withTiming(String duration, String rate) {
            return accepted(selected.withTiming(duration, rate));
        }

        List<SettingsWindow.Field> fields(boolean gpuAvailable) {
            String unavailable = JuliaVideoMp4Export.unavailableReason();
            boolean available = unavailable.isEmpty();
            var fields = new ArrayList<SettingsWindow.Field>();
            fields.add(new SettingsWindow.ChoiceField("", "video-format", "Format", unavailable,
                    available ? List.of("GIF", "MP4") : List.of("GIF"), available ? selected.format : 0,
                    available ? List.of() : List.of("MP4")));
            fields.add(text("video-duration", "Duration (seconds)", selected.duration));
            addFormat(fields, gif, gpuAvailable);
            if (available) {
                addFormat(fields, mp4, gpuAvailable);
                fields.add(new SettingsWindow.ChoiceField("", "video-codec", "Codec", "",
                        List.of("H.264", "HEVC"), mp4.codec));
                fields.add(text("video-bitrate", "Average bitrate (Mbps)", mp4.bitrate));
            }
            return fields;
        }

        private static void addFormat(List<SettingsWindow.Field> fields, Draft draft, boolean gpuAvailable) {
            String prefix = draft.mp4() ? "video-mp4-" : "video-";
            List<String> sizes = Stream.concat(draft.sizes().stream().map(SizePreset::label),
                    Stream.of("Custom")).toList();
            fields.add(new SettingsWindow.ChoiceField("", prefix + "size", "Resolution",
                    draft.mp4() ? "" : GIF_HINT, sizes, draft.size));
            fields.add(text(prefix + "width", "Width (px)", draft.width));
            fields.add(text(prefix + "height", "Height (px)", draft.height));
            var rates = draft.mp4() ? MP4_RATES : GIF_RATES;
            int rate = rates.indexOf(draft.frameRate);
            fields.add(new SettingsWindow.ChoiceField("", prefix + "rate", "Frame rate (fps)", "",
                    rates, rate < 0 ? rates.size() - 1 : rate));
            fields.add(text(prefix + "fps", "Custom fps", draft.frameRate));
            fields.add(new SettingsWindow.ChoiceField("", prefix + "quality", "Quality",
                    gpuAvailable ? "" : DRAFT_UNAVAILABLE,
                    gpuAvailable ? List.of("Standard", "High", "Draft (GPU)") : List.of("Standard", "High"),
                    !gpuAvailable && draft.fastGpuDraft() ? 0 : draft.quality,
                    gpuAvailable ? List.of() : List.of("Draft (GPU)")));
            fields.add(new SettingsWindow.ChoiceField("", prefix + "bright-points", "Reduce isolated bright points",
                    DRAFT_QUALITY, List.of("Off", "On"), draft.brightPoints));
        }

        private static SettingsWindow.TextField text(String id, String label, String value) {
            return new SettingsWindow.TextField("", id, label, "", value, value);
        }
    }

    // Choice order: format, then size/rate/quality/filter for GIF and MP4, then codec.
    record Selection(List<Integer> choices) {
        boolean mp4() { return choices.getFirst() == 1; }
        private int offset() { return mp4() ? 5 : 1; }
        private int size() { return choices.get(offset()); }
        private int quality() { return choices.get(offset() + 2); }
        private String rate() { return (mp4() ? MP4_RATES : GIF_RATES).get(choices.get(offset() + 1)); }

        boolean visible(String id) {
            if (id.equals("video-format") || id.equals("video-duration")) return true;
            if (id.equals("video-codec") || id.equals("video-bitrate")) return mp4();
            if (id.startsWith("video-mp4-") != mp4()) return false;
            if (id.endsWith("-width") || id.endsWith("-height"))
                return size() == (mp4() ? MP4_SIZES : GIF_SIZES).size();
            if (id.endsWith("-fps")) return rate().equals("Custom");
            if (id.endsWith("-bright-points")) return quality() == FAST_GPU_DRAFT;
            return true;
        }

        Draft draft(List<String> texts) {
            return new Draft(size(), quality(), choices.getFirst(), mp4() ? choices.get(9) : 0,
                    text(texts, Input.WIDTH), text(texts, Input.HEIGHT), text(texts, Input.DURATION),
                    rate().equals("Custom") ? text(texts, Input.FRAME_RATE) : rate(),
                    mp4() ? text(texts, Input.BITRATE) : Draft.GIF.bitrate, choices.get(offset() + 3));
        }

        private String text(List<String> texts, Input input) {
            return texts.get(input.index(mp4()) - 1);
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

package com.shangin.fractal.scene;

import com.shangin.fractal.coloring.InteriorColor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Versioned JSON manifest written with every Julia parameter video job: the video description
 * (scene snapshot, path, timing, timeline, output size, render quality and format) and the
 * identifiers of the algorithms that turn it into frames. A job may resume an earlier one only
 * when their manifests are {@linkplain #canResume(JuliaVideoJobManifest) compatible}.
 *
 * @param timelineAlgorithm  the {@link JuliaVideoTimeline#ALGORITHM} that maps frames to constants
 * @param antialiasAlgorithm the PNG export adaptive antialiasing version for
 *                           {@link VideoRenderQuality#ANTIALIASED}, otherwise {@code null}
 * @param averageBitrate the MP4 encoder target in bits per second, or zero for PNG
 * @param gpuDraft the GPU kernel, bright-point filter and device of a
 *                 {@link VideoRenderQuality#FAST_GPU_DRAFT} job, otherwise {@code null}
 */
public record JuliaVideoJobManifest(JuliaVideo video, String timelineAlgorithm, String antialiasAlgorithm,
                                    int averageBitrate, GpuDraft gpuDraft) {
    public static final int DEFAULT_MP4_BITRATE = 20_000_000;
    public static final int MAX_MP4_BITRATE = 240_000_000;
    /** PNG sequences with the black interior, the colors earlier readers render. */
    static final int PNG_SCHEMA_VERSION = 1;
    /** MP4 with the black interior. */
    static final int MP4_SCHEMA_VERSION = 2;
    /**
     * Any format with another interior color. Readers of versions 1 and 2 would render the
     * interior black, so they must reject the job instead of resuming it.
     */
    static final int INTERIOR_COLOR_SCHEMA_VERSION = 3;
    /**
     * Fast GPU draft in any format: approximate frames that need the draft's GPU identifiers.
     * Readers of earlier versions do not know the quality's GPU kernel, so they must reject it.
     */
    public static final int CURRENT_SCHEMA_VERSION = 4;
    public static final String KIND = "juliaParameterVideoJob";
    /** Largest manifest in UTF-8 bytes, the encoding it is stored in. */
    public static final int MAX_JSON_BYTES = 1_048_576;

    /**
     * How the frames of a Fast GPU draft are made. The draft is approximate: its frames need not
     * match PNG export and depend on the GPU, so the device is part of the job and resume never
     * mixes frames of two devices.
     *
     * @param algorithm         the GPU kernel's algorithm identifier
     * @param brightPointFilter the bright-point filter's algorithm identifier, or {@code null}
     *                          when isolated bright points are kept
     * @param device            the GPU that renders the frames, for people: its name and API version
     * @param deviceIdentity    what tells this GPU and driver apart from another with the same name and
     *                          API version, such as vendor and device IDs and the driver version; resume
     *                          compares it, so a device or driver that could change FP32 results starts a new job
     */
    public record GpuDraft(String algorithm, String brightPointFilter, String device, String deviceIdentity) {
        public GpuDraft {
            requireIdentifier(algorithm, "GPU draft algorithm");
            if (brightPointFilter != null) requireIdentifier(brightPointFilter, "Bright-point filter algorithm");
            requireIdentifier(device, "GPU draft device");
            requireIdentifier(deviceIdentity, "GPU draft device identity");
        }
    }

    public JuliaVideoJobManifest(JuliaVideo video, String timelineAlgorithm, String antialiasAlgorithm) {
        this(video, timelineAlgorithm, antialiasAlgorithm,
                video.format().requiresEvenDimensions() ? DEFAULT_MP4_BITRATE : 0);
    }

    public JuliaVideoJobManifest(JuliaVideo video, String timelineAlgorithm, String antialiasAlgorithm,
                                 int averageBitrate) {
        this(video, timelineAlgorithm, antialiasAlgorithm, averageBitrate, null);
    }

    public JuliaVideoJobManifest {
        Objects.requireNonNull(video, "Video must not be null");
        if (video.format().requiresEvenDimensions()) {
            if (averageBitrate < 1_000_000 || averageBitrate > MAX_MP4_BITRATE) {
                throw new IllegalArgumentException("MP4 average bitrate must be 1 to 240 Mbps");
            }
        } else if (averageBitrate != 0) {
            throw new IllegalArgumentException("PNG sequences do not take an encoder bitrate");
        }
        requireIdentifier(timelineAlgorithm, "Timeline algorithm");
        if (video.quality() == VideoRenderQuality.ANTIALIASED) {
            requireIdentifier(antialiasAlgorithm, "Antialiasing algorithm");
        } else if (antialiasAlgorithm != null) {
            throw new IllegalArgumentException("Only antialiased video records an antialiasing algorithm");
        }
        if ((video.quality() == VideoRenderQuality.FAST_GPU_DRAFT) == (gpuDraft == null)) {
            throw new IllegalArgumentException("Exactly the Fast GPU draft quality records its GPU draft settings");
        }
        // The job must be able to resume from its own manifest: the scene reads back, unchanged.
        String scene = FractalSceneJson.write(video.baseScene());
        String sceneReadBack;
        try {
            sceneReadBack = FractalSceneJson.write(FractalSceneJson.read(scene));
        } catch (IllegalArgumentException unreadable) {
            throw new IllegalArgumentException("The scene cannot be stored in a job manifest: "
                    + unreadable.getMessage(), unreadable);
        }
        if (!scene.equals(sceneReadBack)) {
            throw new IllegalArgumentException("The scene does not read back unchanged from a job manifest");
        }
        if (exceedsLimit(write(video, timelineAlgorithm, antialiasAlgorithm, averageBitrate, gpuDraft))) {
            throw new IllegalArgumentException("The job manifest would exceed the 1 MiB limit of its readers");
        }
    }

    /** The manifest of a new job using the current timeline algorithm. */
    public static JuliaVideoJobManifest create(JuliaVideo video, String antialiasAlgorithm) {
        return new JuliaVideoJobManifest(video, JuliaVideoTimeline.ALGORITHM, antialiasAlgorithm);
    }

    /**
     * Whether this job may keep the complete frames of the job that wrote {@code existing}: only
     * a PNG sequence whose manifest describes exactly the same frames. The canonical
     * {@link #write()} forms of both manifests are compared, so the formatting of the file read
     * and fields this schema version does not define are ignored; every field that can change a
     * frame is defined by the schema version, and a new such field needs a new version. Any
     * difference, including an algorithm identifier, the frame rate or the output size, requires
     * a new job; MP4 always restarts from the beginning.
     */
    public boolean canResume(JuliaVideoJobManifest existing) {
        Objects.requireNonNull(existing, "Existing manifest must not be null");
        return video.format() == VideoFormat.PNG_SEQUENCE && write().equals(existing.write());
    }

    /** The canonical JSON text of this manifest. */
    public String write() {
        return write(video, timelineAlgorithm, antialiasAlgorithm, averageBitrate, gpuDraft);
    }

    private static int schemaVersion(JuliaVideo video) {
        if (video.quality() == VideoRenderQuality.FAST_GPU_DRAFT) return CURRENT_SCHEMA_VERSION;
        if (video.baseScene().coloring().interiorColor() != InteriorColor.DEFAULT) return INTERIOR_COLOR_SCHEMA_VERSION;
        return video.format().requiresEvenDimensions() ? MP4_SCHEMA_VERSION : PNG_SCHEMA_VERSION;
    }

    private static String write(JuliaVideo video, String timelineAlgorithm, String antialiasAlgorithm,
                                int averageBitrate, GpuDraft gpuDraft) {
        StringBuilder json = new StringBuilder(2_048);
        json.append("{\n")
                .append("  \"schemaVersion\": ").append(schemaVersion(video)).append(",\n")
                .append("  \"kind\": ").append(FractalSceneJson.quoted(KIND)).append(",\n")
                .append("  \"timelineAlgorithm\": ").append(FractalSceneJson.quoted(timelineAlgorithm)).append(",\n")
                .append("  \"scene\": ").append(indented(FractalSceneJson.write(video.baseScene()))).append(",\n")
                .append("  \"path\": {\n")
                .append("    \"interpolation\": ")
                .append(FractalSceneJson.quoted(video.path().interpolation().name())).append(",\n")
                .append("    \"points\": [\n");
        List<JuliaParameters> points = video.path().points();
        for (int index = 0; index < points.size(); index++) {
            JuliaParameters point = points.get(index);
            json.append("      {\"real\": ").append(FractalSceneJson.number(point.real()))
                    .append(", \"imaginary\": ").append(FractalSceneJson.number(point.imaginary())).append('}');
            if (index + 1 < points.size()) json.append(',');
            json.append('\n');
        }
        json.append("    ]\n")
                .append("  },\n")
                .append("  \"timing\": {\n")
                .append("    \"mode\": ").append(FractalSceneJson.quoted(video.timing().mode().name()));
        JuliaVideoTiming.BoundaryFieldSettings field = video.timing().boundaryField();
        if (field != null) {
            json.append(",\n")
                    .append("    \"boundaryField\": {\"width\": ").append(field.width())
                    .append(", \"height\": ").append(field.height())
                    .append(", \"iterations\": ").append(field.iterations())
                    .append(", \"range\": ").append(field.range())
                    .append(", \"minimumSpeed\": ").append(FractalSceneJson.number(field.minimumSpeed())).append('}');
        }
        json.append("\n  },\n")
                .append("  \"timeline\": {\n")
                .append("    \"durationSeconds\": ")
                .append(FractalSceneJson.quoted(video.durationSeconds().toPlainString())).append(",\n")
                .append("    \"framesPerSecond\": ").append(video.framesPerSecond()).append(",\n")
                .append("    \"frameCount\": ").append(video.frameCount()).append("\n")
                .append("  },\n")
                .append("  \"output\": {\n")
                .append("    \"width\": ").append(video.width()).append(",\n")
                .append("    \"height\": ").append(video.height()).append(",\n")
                .append("    \"renderQuality\": ").append(FractalSceneJson.quoted(video.quality().name())).append(",\n")
                .append("    \"antialiasAlgorithm\": ")
                .append(antialiasAlgorithm == null ? "null" : FractalSceneJson.quoted(antialiasAlgorithm)).append(",\n");
        if (gpuDraft != null) {
            json.append("    \"gpuDraft\": {\"algorithm\": ").append(FractalSceneJson.quoted(gpuDraft.algorithm()))
                    .append(", \"brightPointFilter\": ").append(gpuDraft.brightPointFilter() == null ? "null"
                            : FractalSceneJson.quoted(gpuDraft.brightPointFilter()))
                    .append(", \"device\": ").append(FractalSceneJson.quoted(gpuDraft.device()))
                    .append(", \"deviceIdentity\": ").append(FractalSceneJson.quoted(gpuDraft.deviceIdentity()))
                    .append("},\n");
        }
        json.append("    \"format\": ").append(FractalSceneJson.quoted(video.format().name()));
        if (averageBitrate != 0) {
            json.append(",\n    \"averageBitrate\": ").append(averageBitrate);
        }
        json.append('\n')
                .append("  }\n")
                .append("}\n");
        return json.toString();
    }

    /**
     * Reads a manifest written by {@link #write()}.
     *
     * @throws IllegalArgumentException if the text is not a valid manifest of a supported version,
     *                                  or its recorded frame count disagrees with its timeline
     */
    public static JuliaVideoJobManifest read(String json) {
        Objects.requireNonNull(json, "JSON must not be null");
        if (exceedsLimit(json)) {
            throw new IllegalArgumentException("Job manifest exceeds the 1 MiB limit");
        }
        try {
            Map<String, Object> root = FractalSceneJson.object(FractalSceneJson.parse(json), "root");
            int version = FractalSceneJson.integer(FractalSceneJson.required(root, "schemaVersion"), "schemaVersion");
            if (version < PNG_SCHEMA_VERSION || version > CURRENT_SCHEMA_VERSION) {
                throw new IllegalArgumentException("Unsupported job manifest schema version: " + version);
            }
            String kind = FractalSceneJson.string(FractalSceneJson.required(root, "kind"), "kind");
            if (!KIND.equals(kind)) throw new IllegalArgumentException("Not a Julia parameter video job: " + kind);
            return readJob(root, version);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid job manifest JSON", exception);
        }
    }

    private static JuliaVideoJobManifest readJob(Map<String, Object> root, int version) {
        String timelineAlgorithm = FractalSceneJson.string(
                FractalSceneJson.required(root, "timelineAlgorithm"), "timelineAlgorithm");
        FractalScene scene = FractalSceneJson.readObject(
                FractalSceneJson.object(FractalSceneJson.required(root, "scene"), "scene"));

        Map<String, Object> pathObject = FractalSceneJson.object(FractalSceneJson.required(root, "path"), "path");
        List<Object> serializedPoints = FractalSceneJson.array(
                FractalSceneJson.required(pathObject, "points"), "points");
        if (serializedPoints.size() > JuliaVideoPath.MAX_POINTS) {
            throw new IllegalArgumentException("A path holds at most " + JuliaVideoPath.MAX_POINTS + " points");
        }
        List<JuliaParameters> points = new ArrayList<>(serializedPoints.size());
        for (Object value : serializedPoints) {
            Map<String, Object> point = FractalSceneJson.object(value, "path point");
            points.add(new JuliaParameters(
                    FractalSceneJson.decimalNumber(FractalSceneJson.required(point, "real"), "point real"),
                    FractalSceneJson.decimalNumber(FractalSceneJson.required(point, "imaginary"), "point imaginary")));
        }
        JuliaVideoPath path = new JuliaVideoPath(points, FractalSceneJson.enumValue(JuliaPathInterpolation.class,
                FractalSceneJson.string(FractalSceneJson.required(pathObject, "interpolation"), "interpolation"),
                "interpolation"));

        Map<String, Object> timingObject = FractalSceneJson.object(FractalSceneJson.required(root, "timing"), "timing");
        JuliaVideoTiming.Mode mode = FractalSceneJson.enumValue(JuliaVideoTiming.Mode.class,
                FractalSceneJson.string(FractalSceneJson.required(timingObject, "mode"), "mode"), "timing mode");
        JuliaVideoTiming timing = mode == JuliaVideoTiming.Mode.BOUNDARY_SLOWDOWN
                ? JuliaVideoTiming.boundarySlowdown(boundaryField(
                        FractalSceneJson.object(FractalSceneJson.required(timingObject, "boundaryField"), "boundaryField")))
                : JuliaVideoTiming.uniform();
        if (mode == JuliaVideoTiming.Mode.UNIFORM && timingObject.containsKey("boundaryField")) {
            throw new IllegalArgumentException("Uniform timing takes no boundary field");
        }

        Map<String, Object> timeline = FractalSceneJson.object(
                FractalSceneJson.required(root, "timeline"), "timeline");
        BigDecimal duration = decimal(FractalSceneJson.string(
                FractalSceneJson.required(timeline, "durationSeconds"), "durationSeconds"));
        int fps = FractalSceneJson.integer(FractalSceneJson.required(timeline, "framesPerSecond"), "framesPerSecond");
        int frameCount = FractalSceneJson.integer(FractalSceneJson.required(timeline, "frameCount"), "frameCount");

        Map<String, Object> output = FractalSceneJson.object(FractalSceneJson.required(root, "output"), "output");
        Object antialias = FractalSceneJson.required(output, "antialiasAlgorithm");
        JuliaVideo video = new JuliaVideo(scene, path, timing, duration, fps,
                FractalSceneJson.integer(FractalSceneJson.required(output, "width"), "width"),
                FractalSceneJson.integer(FractalSceneJson.required(output, "height"), "height"),
                FractalSceneJson.enumValue(VideoRenderQuality.class,
                        FractalSceneJson.string(FractalSceneJson.required(output, "renderQuality"), "renderQuality"),
                        "renderQuality"),
                FractalSceneJson.enumValue(VideoFormat.class,
                        FractalSceneJson.string(FractalSceneJson.required(output, "format"), "format"), "format"));
        if (video.frameCount() != frameCount) {
            throw new IllegalArgumentException("Recorded frame count " + frameCount
                    + " disagrees with the timeline's " + video.frameCount());
        }
        boolean mp4 = video.format().requiresEvenDimensions();
        if (version != schemaVersion(video)) {
            throw new IllegalArgumentException(
                    "Manifest schema version does not match the output format and interior color");
        }
        int bitrate = mp4 ? FractalSceneJson.integer(
                FractalSceneJson.required(output, "averageBitrate"), "averageBitrate") : 0;
        GpuDraft gpuDraft = null;
        if (video.quality() == VideoRenderQuality.FAST_GPU_DRAFT) {
            Map<String, Object> draft = FractalSceneJson.object(
                    FractalSceneJson.required(output, "gpuDraft"), "gpuDraft");
            Object filter = FractalSceneJson.required(draft, "brightPointFilter");
            gpuDraft = new GpuDraft(
                    FractalSceneJson.string(FractalSceneJson.required(draft, "algorithm"), "gpuDraft algorithm"),
                    filter == null ? null : FractalSceneJson.string(filter, "brightPointFilter"),
                    FractalSceneJson.string(FractalSceneJson.required(draft, "device"), "gpuDraft device"),
                    FractalSceneJson.string(FractalSceneJson.required(draft, "deviceIdentity"),
                            "gpuDraft deviceIdentity"));
        }
        return new JuliaVideoJobManifest(video, timelineAlgorithm,
                antialias == null ? null : FractalSceneJson.string(antialias, "antialiasAlgorithm"), bitrate, gpuDraft);
    }

    private static JuliaVideoTiming.BoundaryFieldSettings boundaryField(Map<String, Object> field) {
        return new JuliaVideoTiming.BoundaryFieldSettings(
                FractalSceneJson.integer(FractalSceneJson.required(field, "width"), "boundaryField width"),
                FractalSceneJson.integer(FractalSceneJson.required(field, "height"), "boundaryField height"),
                FractalSceneJson.integer(FractalSceneJson.required(field, "iterations"), "boundaryField iterations"),
                FractalSceneJson.integer(FractalSceneJson.required(field, "range"), "boundaryField range"),
                FractalSceneJson.decimalNumber(FractalSceneJson.required(field, "minimumSpeed"), "minimumSpeed"));
    }

    private static BigDecimal decimal(String text) {
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("durationSeconds must contain a decimal value", exception);
        }
    }

    /** Whether the manifest's UTF-8 file would exceed 1 MiB; a UTF-16 unit is at least one byte. */
    private static boolean exceedsLimit(String json) {
        return json.length() > MAX_JSON_BYTES
                || json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_JSON_BYTES;
    }

    private static void requireIdentifier(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must be identified");
        }
        // A lone UTF-16 surrogate would be replaced when the manifest is saved as UTF-8.
        if (!java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(value)) {
            throw new IllegalArgumentException(name + " must be valid Unicode text");
        }
    }

    private static String indented(String json) {
        return json.strip().replace("\n", "\n  ");
    }
}

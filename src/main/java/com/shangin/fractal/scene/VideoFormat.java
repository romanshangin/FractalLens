package com.shangin.fractal.scene;

/** Output format of a video job. */
public enum VideoFormat {
    /** Numbered PNG files, one per frame, on every platform. */
    PNG_SEQUENCE(false),
    /** H.264 in an MP4 container (macOS AVFoundation). */
    MP4_H264(true),
    /** HEVC in an MP4 container (macOS AVFoundation). */
    MP4_HEVC(true);

    private final boolean requiresEvenDimensions;

    VideoFormat(boolean requiresEvenDimensions) {
        this.requiresEvenDimensions = requiresEvenDimensions;
    }

    /** Whether the encoder's 4:2:0 chroma subsampling needs an even width and height. */
    public boolean requiresEvenDimensions() {
        return requiresEvenDimensions;
    }
}

package com.shangin.fractal.scene;

/** Output format of a video job. */
public enum VideoFormat {
    /**
     * An animated GIF file that loops forever, on every platform. Frame delays are stored in
     * hundredths of a second; players slow down shorter delays, so the frame rate is limited to 50.
     */
    GIF(false, 50),
    /** H.264 in an MP4 container (macOS AVFoundation). */
    MP4_H264(true, JuliaVideo.MAX_FRAMES_PER_SECOND),
    /** HEVC in an MP4 container (macOS AVFoundation). */
    MP4_HEVC(true, JuliaVideo.MAX_FRAMES_PER_SECOND);

    private final boolean requiresEvenDimensions;
    private final int maxFramesPerSecond;

    VideoFormat(boolean requiresEvenDimensions, int maxFramesPerSecond) {
        this.requiresEvenDimensions = requiresEvenDimensions;
        this.maxFramesPerSecond = maxFramesPerSecond;
    }

    /** Whether the encoder's 4:2:0 chroma subsampling needs an even width and height. */
    public boolean requiresEvenDimensions() {
        return requiresEvenDimensions;
    }

    /** The highest frame rate the format can play back as requested. */
    public int maxFramesPerSecond() {
        return maxFramesPerSecond;
    }
}

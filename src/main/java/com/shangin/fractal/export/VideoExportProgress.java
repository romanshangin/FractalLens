package com.shangin.fractal.export;

import java.time.Duration;
import java.util.Optional;

/**
 * Progress of an offline video export: frames accepted by the encoder. The estimate starts after
 * the first frame completes.
 */
public record VideoExportProgress(int completedFrames, int totalFrames, Optional<Duration> remaining) {}

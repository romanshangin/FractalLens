package com.shangin.fractal.scene;

/** Render quality of exported video frames. */
public enum VideoRenderQuality {
    /** Approximate GPU draft; frames need not match PNG export. */
    FAST_GPU_DRAFT,
    /** The PNG export base pass without antialiasing. */
    BASE,
    /** The fixed adaptive antialiasing of PNG export. */
    ANTIALIASED
}

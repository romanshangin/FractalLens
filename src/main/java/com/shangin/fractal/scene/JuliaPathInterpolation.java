package com.shangin.fractal.scene;

/** How a Julia parameter video path joins its keyframe points. */
public enum JuliaPathInterpolation {
    /**
     * Centripetal Catmull-Rom spline (knot spacing by the square root of chord length) through
     * every point; two points give a straight segment. The ends use mirrored phantom points.
     */
    CENTRIPETAL_CATMULL_ROM
}

package com.shangin.fractal.ui;

import com.shangin.fractal.scene.JuliaVideoPath;
import com.shangin.fractal.scene.JuliaVideoTiming;

/** The same reordered path for the editor, project and encoder input checks. */
final class JuliaSegmentFixture {
    static final JuliaVideoTiming TIMING =
            JuliaVideoTiming.boundarySlowdown(JuliaVideoTiming.BoundaryFieldSettings.DEFAULT);

    private JuliaSegmentFixture() {}

    static JuliaVideoPathDraft draft(JuliaVideoPath.Playback mode) {
        var path = new JuliaVideoPathDraft();
        path.add(JuliaExplorer.point(250, 170));
        path.setMotion(new JuliaVideoPath.Segment(false, JuliaVideoPath.Pace.EASE, 25));
        path.add(JuliaExplorer.point(200, 60));
        path.setMotion(new JuliaVideoPath.Segment(false, JuliaVideoPath.Pace.EASE, 0));
        path.add(JuliaExplorer.point(200, 60));
        path.add(JuliaExplorer.point(60, 60));
        path.setMotion(new JuliaVideoPath.Segment(true, JuliaVideoPath.Pace.CONSTANT, 50));
        path.reverse();
        path.setPlayback(mode);
        path.setTiming("2", "16");
        path.setBoundarySlowdown(true);
        return path;
    }
}

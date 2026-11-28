package com.shangin.fractal.scene;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.shangin.fractal.scene.JuliaVideoFixtures.c;
import static com.shangin.fractal.scene.JuliaVideoFixtures.path;
import static org.junit.jupiter.api.Assertions.*;

class JuliaVideoPathTest {

    @Test
    void consecutiveCoincidentPointsAreMerged() {
        JuliaVideoPath path = path(c(0, 0), c(0, 0), c(1, 0), c(1, 0), c(1, 0), c(0, 0));

        assertEquals(List.of(c(0, 0), c(1, 0), c(0, 0)), path.points(),
                "Only neighbors merge; returning to an earlier point is a separate keyframe");
    }

    @Test
    void signedZeroIsOneConstantAndStoredAsPositiveZero() {
        JuliaVideoPath path = path(c(-0.0, 0.5), c(0.0, 0.5), c(1, -0.0));

        assertEquals(2, path.points().size());
        assertEquals(Double.doubleToRawLongBits(0.0), Double.doubleToRawLongBits(path.first().real()));
        assertEquals(Double.doubleToRawLongBits(0.0), Double.doubleToRawLongBits(path.last().imaginary()));
    }

    @Test
    void aPathNeedsTwoDistinctPoints() {
        assertThrows(IllegalArgumentException.class, () -> path());
        assertThrows(IllegalArgumentException.class, () -> path(c(0.25, 0)));
        assertThrows(IllegalArgumentException.class, () -> path(c(0.25, 0), c(0.25, 0), c(0.25, 0)),
                "A path that collapses to one point is rejected");
    }

    @Test
    void pointsFarOutsideTheMapAreAllowed() {
        JuliaVideoPath path = path(c(-1e6, 3e5), c(40, -12));

        assertEquals(c(-1e6, 3e5), path.first());
        assertEquals(c(40, -12), path.last());
    }

    @Test
    void thePointCountIsLimitedAndNullIsRejected() {
        List<JuliaParameters> tooMany = new ArrayList<>();
        for (int index = 0; index <= JuliaVideoPath.MAX_POINTS; index++) tooMany.add(c(index, 0));
        assertThrows(IllegalArgumentException.class, () -> new JuliaVideoPath(tooMany));
        assertDoesNotThrow(() -> new JuliaVideoPath(tooMany.subList(0, JuliaVideoPath.MAX_POINTS)));

        assertThrows(NullPointerException.class, () -> new JuliaVideoPath(Collections.singletonList(null)));
        assertThrows(NullPointerException.class, () -> new JuliaVideoPath(List.of(c(0, 0), c(1, 0)), null));
    }

    @Test
    void pointsAreCopiedAndUnmodifiable() {
        List<JuliaParameters> source = new ArrayList<>(List.of(c(0, 0), c(1, 0)));
        JuliaVideoPath path = new JuliaVideoPath(source);
        source.add(c(2, 0));

        assertEquals(2, path.points().size());
        assertThrows(UnsupportedOperationException.class, () -> path.points().add(c(3, 0)));
        assertEquals(JuliaPathInterpolation.CENTRIPETAL_CATMULL_ROM, path.interpolation());
    }
}

package com.shangin.fractal.gpu;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class JuliaBrightPointFilterTest {

    @Test
    void dimsAnIsolatedSpotWithoutChangingNeighboringPixelsOrTheSource() {
        int[] source = new int[25];
        Arrays.fill(source, 0xff202020);
        source[12] = 0xffffffff;
        int[] filtered = new int[source.length];

        JuliaBrightPointFilter.apply(source, filtered, 5, 5, index -> true);

        assertEquals(0xffffffff, source[12]);
        int[] expected = source.clone();
        expected[12] = 0xff303030;
        assertArrayEquals(expected, filtered);
    }

    @Test
    void preservesConnectedBrightDetailsAndImageBorders() {
        int[] source = new int[25];
        Arrays.fill(source, 0xff202020);
        source[4] = source[6] = source[12] = 0xffffffff;
        source[17] = 0xfff0f0f0;
        int[] filtered = new int[source.length];

        JuliaBrightPointFilter.apply(source, filtered, 5, 5, index -> true);

        assertArrayEquals(source, filtered);
    }

    @Test
    void keepsALightInteriorPixelAndStillDimsAnEscapedArtifact() {
        int[] source = new int[49];
        Arrays.fill(source, 0xff202020);
        source[8] = 0xffffffff;  // interior pixel in a white interior color
        source[40] = 0xffffffff; // escaped artifact
        int[] filtered = new int[source.length];

        JuliaBrightPointFilter.apply(source, filtered, 7, 7, index -> index != 8);

        int[] expected = source.clone();
        expected[40] = 0xff303030;
        assertArrayEquals(expected, filtered);
    }
}

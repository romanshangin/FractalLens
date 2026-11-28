package com.shangin.fractal.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MacFormValidationTest {
    @Test void exportRejectsOverflowFractionalAndOversizedTargets() {
        assertEquals(2048, ExportTargetInput.parse(" 2048 ", "1024").width());
        for (String invalid : List.of("", "NaN", "2.5", "1", "2147483648", "1000000000"))
            assertThrows(IllegalArgumentException.class, () -> ExportTargetInput.parse(invalid, "1024"));
    }

    @Test void exportInvalidFieldSelectsWidthHeightOrCombinedSize() {
        assertEquals(0, ExportTargetInput.invalidField(" 3840 ", "2160"));
        for (String invalid : List.of("", "abc", "2.5", "1", "-4", "2147483648"))
            assertEquals(1, ExportTargetInput.invalidField(invalid, "2160"), invalid);
        for (String invalid : List.of("", "abc", "2.5", "1", "2147483648"))
            assertEquals(2, ExportTargetInput.invalidField("3840", invalid), invalid);
        assertEquals(1, ExportTargetInput.invalidField("1", "1"));
        assertEquals(2, ExportTargetInput.invalidField("2147483647", "2147483647"));
    }

    @Test void exportEstimateRequiresATargetWithinTheBudget() {
        assertTrue(ExportTargetInput.estimate("3840", "2160").contains("31.6 MiB"));
        assertEquals(ExportTargetInput.ESTIMATE_UNAVAILABLE, ExportTargetInput.estimate("invalid", "2160"));
        assertEquals(ExportTargetInput.ESTIMATE_UNAVAILABLE,
                ExportTargetInput.estimate("2147483647", "2147483647"));
    }
}

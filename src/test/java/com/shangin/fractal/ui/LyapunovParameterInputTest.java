package com.shangin.fractal.ui;

import com.shangin.fractal.scene.LyapunovParameters;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LyapunovParameterInputTest {
    @Test
    void draftsRoundTripAndNormalizeCaseAndSpaces() {
        var parameters = new LyapunovParameters("BBA", 50, 700);
        assertEquals(parameters, LyapunovParameterInput.parse(LyapunovParameterInput.drafts(parameters)));
        var typed = List.of(" bBa ", " 50", "700 ");
        assertEquals(0, LyapunovParameterInput.invalidField(typed));
        assertEquals(parameters, LyapunovParameterInput.parse(typed));
    }

    @Test
    void reportsTheFirstInvalidField() {
        for (String sequence : List.of("", "A", "BBB", "ABC", "A,B", "AB".repeat(17))) {
            assertEquals(1, LyapunovParameterInput.invalidField(List.of(sequence, "x", "x")), sequence);
        }
        for (String count : List.of("", "0", "-5", "10001", "1.5", "1e3", "99999999999")) {
            assertEquals(2, LyapunovParameterInput.invalidField(List.of("AB", count, "x")), count);
            assertEquals(3, LyapunovParameterInput.invalidField(List.of("AB", "1", count)), count);
        }
    }

    @Test
    void aPastedSeparatorInANativeFieldIsRejectedInsteadOfShiftingTheOthers() {
        assertEquals(0, LyapunovParameterInput.invalidField(MacTextParameterSheet.drafts("AB\u001f200\u001f400")));
        for (String packed : List.of("AB\u001f50\u001f200\u001f400", "AB\u001f200\u001f400\u001f", "AB\u001f200")) {
            assertEquals(1, LyapunovParameterInput.invalidField(MacTextParameterSheet.drafts(packed)));
        }
    }
}

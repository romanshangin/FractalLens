package com.shangin.fractal.ui;

import com.shangin.fractal.scene.FernParameters;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FernParameterInputTest {
    @Test
    void draftsRoundTripAndLargeCountsAreReadable() {
        assertEquals(List.of("1e12", "1"), FernParameterInput.FORM.defaultDrafts());
        String[][] texts = {{"1", "1"}, {"100000", "100000"}, {"1000000", "1e6"}, {"2500000000000", "25e11"},
                {"1000000000001", "1000000000001"}};
        for (String[] text : texts) {
            var parameters = new FernParameters(Long.parseLong(text[0]), 7);
            assertEquals(List.of(text[1], "7"), FernParameterInput.drafts(parameters));
            assertEquals(parameters, FernParameterInput.parse(FernParameterInput.drafts(parameters)));
        }
        var typed = List.of(" 2.5E+3 ", " 0");
        assertEquals(0, FernParameterInput.invalidField(typed));
        assertEquals(new FernParameters(2500, 0), FernParameterInput.parse(typed));
    }

    @Test
    void reportsTheFirstInvalidField() {
        for (String points : List.of("", "0", "-5", "1.5", "1e16", "1e-3", "1e999999999", "1 000", "text")) {
            assertEquals(1, FernParameterInput.invalidField(List.of(points, "x")), points);
        }
        for (String seed : List.of("", "-1", "1.5", "1e3", "2147483648", "text")) {
            assertEquals(2, FernParameterInput.invalidField(List.of("1e15", seed)), seed);
        }
        // A separator pasted into a native field must not shift the other one.
        assertEquals(0, FernParameterInput.invalidField(MacTextParameterSheet.drafts("10\u001f1")));
        assertEquals(1, FernParameterInput.invalidField(MacTextParameterSheet.drafts("1\u001f10\u001f1")));
    }
}

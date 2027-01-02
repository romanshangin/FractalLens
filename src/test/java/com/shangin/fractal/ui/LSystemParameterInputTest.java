package com.shangin.fractal.ui;

import com.shangin.fractal.scene.LSystemParameters;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LSystemParameterInputTest {
    private static final List<String> DEFAULTS = List.of("F", "F=F+G, G=F-G", "20", "90", "0");

    @Test
    void draftsRoundTripAndSpacesAreIgnored() {
        assertEquals(DEFAULTS, LSystemParameterInput.FORM.defaultDrafts());
        assertEquals(LSystemParameters.DEFAULT, LSystemParameterInput.parse(DEFAULTS));
        var plant = new LSystemParameters("X", "X=F+[[X]-X]-F[-FX]+X,F=FF", 6, 25.7, 64.25);
        assertEquals(List.of("X", "X=F+[[X]-X]-F[-FX]+X, F=FF", "6", "25.7", "64.25"),
                LSystemParameterInput.drafts(plant));
        assertEquals(plant, LSystemParameterInput.parse(LSystemParameterInput.drafts(plant)));
        var typed = List.of(" X ", "X = F+[[X]-X]-F[-FX]+X ,F=F F ", " 6", "25.70 ", "+64.25");
        assertEquals(0, LSystemParameterInput.invalidField(typed));
        assertEquals(plant, LSystemParameterInput.parse(typed));
        assertEquals(0, LSystemParameterInput.invalidField(List.of("FF", " ", "0", "180", "359.9")));
    }

    /** The editor checks every edit on the JavaFX thread. Building this figure allocates hundreds of times more. */
    @Test
    void checkingAnEditDoesNotBuildTheFigure() throws Exception {
        var drafts = List.of("X", "X=X" + "A".repeat(245) + ",A=" + "F+".repeat(120), "50", "0.0001", "0");
        assertEquals(0, LSystemParameterInput.invalidField(drafts));
        long before = allocatedBytes();
        assertEquals(0, LSystemParameterInput.invalidField(drafts));
        long checked = allocatedBytes() - before;
        assertTrue(checked < 1_000_000, "Bytes: " + checked);
        assertEquals(1_440_600, LSystemParameterInput.parse(drafts).lines());
        long built = allocatedBytes() - before - checked;
        assertTrue(built > 10 * checked, "The check took " + checked + " bytes and the figure " + built);
    }

    private static long allocatedBytes() throws Exception {
        return (long) java.lang.management.ManagementFactory.getPlatformMBeanServer().invoke(
                new javax.management.ObjectName("java.lang:type=Threading"), "getThreadAllocatedBytes",
                new Object[] {Thread.currentThread().threadId()}, new String[] {"long"});
    }

    @Test
    void reportsTheFirstInvalidField() {
        String[][] invalid = {{"", "F1", "[F"}, {"F", "F=", "F=F,F=G", "F->F"}, {"", "-1", "51", "1.5", "text", "31"},
                {"", "0", "-5", "181", "text", "NaN", "90d"}, {"", "-1", "360", "text", "1e999999999"}};
        for (int i = 0; i < invalid.length; i++) {
            for (String text : invalid[i]) {
                var drafts = new ArrayList<>(DEFAULTS);
                drafts.set(i, text);
                // "F=" erases every line, which the generations cause.
                int expected = text.equals("F=") ? 3 : i + 1;
                assertEquals(expected, LSystemParameterInput.invalidField(drafts), i + ": " + text);
            }
        }
        // Only the figure shows that a path is retraced.
        var retraced = List.of("F", "F=F++F", "16", "90", "0");
        assertEquals(0, LSystemParameterInput.invalidField(retraced));
        assertThrows(IllegalArgumentException.class, () -> LSystemParameterInput.parse(retraced));
        // A separator pasted into a native field must not shift the other ones.
        String packed = String.join("\u001f", DEFAULTS);
        assertEquals(0, LSystemParameterInput.invalidField(MacTextParameterSheet.drafts(packed)));
        assertEquals(1, LSystemParameterInput.invalidField(MacTextParameterSheet.drafts("F\u001f" + packed)));
    }
}

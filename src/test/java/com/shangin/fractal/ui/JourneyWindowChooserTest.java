package com.shangin.fractal.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JourneyWindowChooserTest {
    @Test
    void onlyMacOsDetachesTheChooserFromTheNarrowEditor() {
        assertFalse(JourneyWindow.sheetOwnerAllowed("Mac OS X"));
        assertTrue(JourneyWindow.sheetOwnerAllowed("Windows 11"));
        assertTrue(JourneyWindow.sheetOwnerAllowed("Linux"));
    }
}

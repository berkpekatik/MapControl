package com.mapcontrol.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SplitMultiWindowTest {

    @Test
    public void portraitScreenUsesMultiWindowPair() {
        assertTrue(SplitScreenLauncher.usesMultiWindowPair(1440, 1920));
    }

    @Test
    public void landscapeAndUnreadableScreensKeepFreeformPair() {
        assertFalse(SplitScreenLauncher.usesMultiWindowPair(1920, 720));
        assertFalse(SplitScreenLauncher.usesMultiWindowPair(2560, 1440));
        assertFalse(SplitScreenLauncher.usesMultiWindowPair(0, 0));
    }
}

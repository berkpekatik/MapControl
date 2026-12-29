package com.mapcontrol.vehicle;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.accessibility.AccessibilityEvent;

import org.junit.Test;

public class DriveModeWindowDismisserTest {

    @Test
    public void tiggoWindowStateIsCandidate() {
        assertTrue(DriveModeWindowDismisser.isCandidate(
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, "com.desaysv.vehiclesetting"));
    }

    @Test
    public void jaecooWindowStateIsCandidate() {
        assertTrue(DriveModeWindowDismisser.isCandidate(
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, "com.desaysv.setting"));
    }

    @Test
    public void windowListChangeIsCandidate() {
        assertTrue(DriveModeWindowDismisser.isCandidate(AccessibilityEvent.TYPE_WINDOWS_CHANGED, null));
    }

    @Test
    public void otherPackagesAndEventsAreIgnored() {
        assertFalse(DriveModeWindowDismisser.isCandidate(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, "com.mapcontrol"));
        assertFalse(DriveModeWindowDismisser.isCandidate(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, null));
        assertFalse(DriveModeWindowDismisser.isCandidate(
                AccessibilityEvent.TYPE_VIEW_CLICKED, "com.desaysv.vehiclesetting"));
    }

    @Test
    public void targetsUseFullViewIds() {
        DriveModeWindowDismisser.Target tiggo = DriveModeWindowDismisser.targetFor("com.desaysv.vehiclesetting");
        assertEquals("com.desaysv.vehiclesetting:id/view_video", tiggo.markerId);
        assertEquals("com.desaysv.vehiclesetting:id/btn_back", tiggo.closeId);
        assertTrue(tiggo.broadcastFallback);

        DriveModeWindowDismisser.Target jaecoo = DriveModeWindowDismisser.targetFor("com.desaysv.setting");
        assertEquals("com.desaysv.setting:id/rv_drive_mode", jaecoo.markerId);
        assertEquals("com.desaysv.setting:id/btn_close", jaecoo.closeId);
        assertFalse(jaecoo.broadcastFallback);

        assertNull(DriveModeWindowDismisser.targetFor("com.desaysv.settings"));
    }
}

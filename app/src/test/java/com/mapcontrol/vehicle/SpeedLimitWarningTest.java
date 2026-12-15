package com.mapcontrol.vehicle;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SpeedLimitWarningTest {

    @Test
    public void offOnlyWhenCarReportsTwoTwo() {
        assertTrue(SpeedLimitWarning.isOff(new int[]{2, 2}));
        assertFalse(SpeedLimitWarning.isOff(new int[]{1, 1}));
        assertFalse(SpeedLimitWarning.isOff(new int[]{1, 2}));
        assertFalse(SpeedLimitWarning.isOff(new int[]{2}));
        assertFalse(SpeedLimitWarning.isOff(new int[0]));
        assertFalse(SpeedLimitWarning.isOff(null));
    }

    @Test
    public void rewritesWhenCarResetToDefaultOrNoAnswer() {
        assertTrue(SpeedLimitWarning.needsRewrite(2, 2, new int[]{1, 1}, true));
        assertTrue(SpeedLimitWarning.needsRewrite(2, 2, new int[]{1, 1}, false));
        assertFalse(SpeedLimitWarning.needsRewrite(2, 2, new int[]{2, 2}, true));
    }

    @Test
    public void emptyReadRewritesOnlyOnFirstStep() {
        // Araç 201'i okutmuyorsa kontak başına yalnız bir ek yazma.
        assertTrue(SpeedLimitWarning.needsRewrite(2, 2, null, true));
        assertFalse(SpeedLimitWarning.needsRewrite(2, 2, null, false));
    }

    @Test
    public void neverRewritesWhenSettingInactiveOrIgnitionNotOn() {
        assertFalse(SpeedLimitWarning.needsRewrite(-1, 2, new int[]{1, 1}, true));
        assertFalse(SpeedLimitWarning.needsRewrite(2, 1, new int[]{1, 1}, true));
        assertFalse(SpeedLimitWarning.needsRewrite(2, 0, null, true));
    }

    @Test
    public void offValueIsWhatOemWritesForOptionZero() {
        // OEM: seçenek 0 → P(1,1) → [1+1, 1+1]
        assertTrue(SpeedLimitWarning.isOff(SpeedLimitWarning.OFF.clone()));
    }
}

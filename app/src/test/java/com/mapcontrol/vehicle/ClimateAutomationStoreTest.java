package com.mapcontrol.vehicle;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ClimateAutomationStoreTest {

    @Test public void rearSeatCardOnlyOnTiggo8Screen() {
        assertTrue(ClimateAutomationStore.showRearSeatHeat(true, false, false));
        assertFalse(ClimateAutomationStore.showRearSeatHeat(false, false, false));
    }

    @Test public void rearSeatCardStaysVisibleWhileARuleIsOnSoItCanBeTurnedOff() {
        assertTrue(ClimateAutomationStore.showRearSeatHeat(false, true, false));
        assertTrue(ClimateAutomationStore.showRearSeatHeat(false, false, true));
    }
}

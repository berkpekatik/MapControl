package com.mapcontrol.vehicle;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class DriveModeMemoryTest {
    @Test public void ecoRequiresAnExplicitSelection() {
        assertEquals(-1, DriveModeMemory.forRestart(DriveModeStyle.ECO, false));
        assertEquals(DriveModeStyle.ECO, DriveModeMemory.forRestart(DriveModeStyle.ECO, true));
    }

    @Test public void vehicleDefaultAndUnknownValuesDoNotSendCommands() {
        assertEquals(-1, DriveModeMemory.forRestart(-1, false));
        assertEquals(-1, DriveModeMemory.forRestart(6, false));
        for (int mode : new int[] {1, 2, 3, 4, 5, 7}) {
            assertEquals(mode, DriveModeMemory.forRestart(mode, false));
        }
    }
}

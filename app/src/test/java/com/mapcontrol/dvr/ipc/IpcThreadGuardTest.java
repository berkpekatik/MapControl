package com.mapcontrol.dvr.ipc;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class IpcThreadGuardTest {

    @Test
    public void mainThreadInDebug_throws() {
        try {
            IpcThreadGuard.checkNotMain(true, true);
            org.junit.Assert.fail("IllegalStateException bekleniyordu");
        } catch (IllegalStateException e) {
            assertEquals("senkron :cam çağrısı ana iş parçacığında", e.getMessage());
        }
    }

    @Test
    public void otherCombinations_noError() {
        IpcThreadGuard.checkNotMain(true, false);
        IpcThreadGuard.checkNotMain(false, true);
        IpcThreadGuard.checkNotMain(false, false);
    }
}

package com.mapcontrol;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ProcessRoleTest {
    @Test
    public void mainProcess() {
        assertEquals(ProcessRole.MAIN, ProcessRole.of("com.mapcontrol", "com.mapcontrol"));
    }

    @Test
    public void camProcess() {
        assertEquals(ProcessRole.CAM, ProcessRole.of("com.mapcontrol:cam", "com.mapcontrol"));
        assertEquals("cam", ProcessRole.CAM.tag());
    }

    @Test
    public void otherProcess() {
        assertEquals(ProcessRole.OTHER, ProcessRole.of("com.mapcontrol:other", "com.mapcontrol"));
        assertEquals("other", ProcessRole.OTHER.tag());
    }

    @Test
    public void unknownIsMain() {
        assertEquals(ProcessRole.MAIN, ProcessRole.of(null, "com.mapcontrol"));
        assertEquals("main", ProcessRole.MAIN.tag());
    }
}

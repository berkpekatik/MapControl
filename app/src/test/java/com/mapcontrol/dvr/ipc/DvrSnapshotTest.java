package com.mapcontrol.dvr.ipc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.mapcontrol.dvr.CameraHub;
import com.mapcontrol.dvr.CameraIds;

import org.junit.Test;

public class DvrSnapshotTest {

    @Test
    public void disconnectedSnapshot() {
        DvrSnapshot s = DvrSnapshot.disconnected();
        assertFalse(s.connected);
        assertEquals(4, s.camStates.length);
        for (int st : s.camStates) assertEquals(CameraHub.STATE_CONNECTING, st);
    }

    @Test
    public void cameraIdsMatch() {
        assertArrayEquals(new int[]{5, 4, 8, 9}, CameraIds.CAMERA_IDS);
        assertEquals(4, CameraIds.CAM_COUNT);
    }

    @Test
    public void keys() {
        assertTrue(DvrKeys.AUTO_INTERNAL.equals("autoInternal"));
    }
}

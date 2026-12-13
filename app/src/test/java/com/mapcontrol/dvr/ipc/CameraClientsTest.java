package com.mapcontrol.dvr.ipc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

public class CameraClientsTest {
    @Test
    public void clientDeathReleasesOnlyOutstandingState() {
        CameraClients c = new CameraClients();
        c.onAcquire("rec-view");
        c.onAcquire("probe");
        c.onRelease("probe");
        c.onPreviewSet();
        c.onAuxSet();
        c.onAuxCleared();

        CameraClients.Cleanup first = c.onClientDied();
        assertEquals(Collections.singletonList("rec-view"), first.releaseTags);
        assertTrue(first.clearPreview);
        assertFalse(first.clearAux);

        CameraClients.Cleanup second = c.onClientDied();
        assertTrue(second.releaseTags.isEmpty());
        assertFalse(second.clearPreview);
        assertFalse(second.clearAux);
    }
}

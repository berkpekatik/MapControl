package com.mapcontrol.dvr.ipc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DvrClientStateTest {

    private static DvrSnapshot snap(boolean usbSeparate) {
        DvrSnapshot s = new DvrSnapshot();
        s.usbSeparate = usbSeparate;
        return s;
    }

    @Test
    public void setBool_confirmedThenServerWins() {
        DvrClientState st = new DvrClientState();
        st.apply(snap(false));
        st.setBool(DvrKeys.USB_SEPARATE, true);
        assertTrue(st.get().usbSeparate);
        st.apply(snap(true));
        assertTrue(st.get().usbSeparate);
        st.apply(snap(false));
        assertFalse(st.get().usbSeparate);
    }

    @Test
    public void setBool_staleSnapshotKeepsOverride_thenConfirmed() {
        DvrClientState st = new DvrClientState();
        st.setBool(DvrKeys.USB_SEPARATE, true);
        st.apply(snap(false)); // havada olan eski goruntu
        assertTrue(st.get().usbSeparate);
        st.apply(snap(true));
        assertTrue(st.get().usbSeparate);
        st.apply(snap(false));
        assertFalse(st.get().usbSeparate);
    }

    @Test
    public void setBool_rejectedOverrideDroppedAfterTwoSnapshots() {
        DvrClientState st = new DvrClientState();
        st.setBool(DvrKeys.USB_SEPARATE, true);
        st.apply(snap(false));
        assertTrue(st.get().usbSeparate);
        st.apply(snap(false));
        assertFalse(st.get().usbSeparate);
        st.apply(snap(false));
        assertFalse(st.get().usbSeparate);
    }

    @Test
    public void setInt_mapsKeysAndOverrides() {
        DvrClientState st = new DvrClientState();
        st.setInt(DvrKeys.RES_INDEX, 3);
        assertEquals(3, st.get().usbResIndex);
        st.setInt(DvrKeys.USB_CAM_MASK, 5);
        assertEquals(5, st.get().usbCamMask);
        st.setInt(DvrKeys.USB_CLEAN_MINUTES, 30);
        assertEquals(30, st.get().usbCleanMinutes);
        assertEquals(15, st.get().recordFps); // varsayilan
        st.setInt(DvrKeys.INTERNAL_CLEAN_MINUTES, 20);
        assertEquals(20, st.get().internalCleanMinutes);
        st.setInt(DvrKeys.RECORD_FPS, 25);
        assertEquals(25, st.get().recordFps);
        DvrSnapshot s = new DvrSnapshot();
        s.usbResIndex = 3;
        st.apply(s);
        assertEquals(3, st.get().usbResIndex);
        assertEquals(5, st.get().usbCamMask); // henuz teyit yok
    }

    @Test
    public void setBool_allBoolKeys() {
        DvrClientState st = new DvrClientState();
        st.setBool(DvrKeys.AUTO_INTERNAL, true);
        st.setBool(DvrKeys.AUTO_USB, true);
        st.setBool(DvrKeys.CPU_RENDER, true);
        st.setBool(DvrKeys.RECORD_FLAT, true);
        st.setBool(DvrKeys.ION_CACHED, true);
        DvrSnapshot s = st.get();
        assertTrue(s.autoInternal && s.autoUsb && s.cpuRender && s.recordFlat && s.fastRead);
    }

    @Test(expected = IllegalArgumentException.class)
    public void unknownKey_throws() {
        new DvrClientState().setBool("nope", true);
    }

    @Test
    public void initialIsDisconnected() {
        assertFalse(new DvrClientState().get().connected);
    }
}

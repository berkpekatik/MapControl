package com.mapcontrol.api;

import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;
import com.mapcontrol.util.ClusterMapWindow;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class KadranGaugeTest {
    @Test
    public void miniMapHasItsOwnQueryAndCannotReadLegacyFullColumns() {
        String path = "content://com.mapcontrol.kzbyukleyici.harita/pencere";
        assertEquals(path, KadranGauge.windowUri(DisplayArea.DEFAULT));
        assertEquals(path + "/9", KadranGauge.windowUri(DisplayArea.MINI_MAP));
        assertArrayEquals(new String[]{"sol", "ust", "sag", "alt"}, KadranGauge.columns(DisplayArea.DEFAULT));
        assertArrayEquals(new String[]{"mini_sol", "mini_ust", "mini_sag", "mini_alt"},
                KadranGauge.columns(DisplayArea.MINI_MAP));
    }

    @Test
    public void bmwWindowsFollowDifferentOpenings() {
        int[] mini = {622, 179, 1298, 574};
        int[] full = {724, 101, 1196, 579};
        assertArrayEquals(new int[]{0, 0, 1920, 574}, ClusterMapWindow.boxFor(mini, 1920, 720, 42, false));
        assertArrayEquals(new int[]{0, 133, 1920, 574}, ClusterMapWindow.boxFor(mini, 1920, 720, 42, true));
        assertArrayEquals(new int[]{0, 0, 1920, 579}, ClusterMapWindow.boxFor(full, 1920, 720, 42, false));
        assertArrayEquals(new int[]{0, 55, 1920, 579}, ClusterMapWindow.boxFor(full, 1920, 720, 42, true));
        assertNull(ClusterMapWindow.boxFor(null, 1920, 720, 42, false));
    }
}

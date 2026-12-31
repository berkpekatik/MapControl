package com.mapcontrol.util;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;
import org.junit.Test;

public class ClusterMapPlacerTest {

    /** Yandex açıkken taşınınca orta ekrandaki navigasyonla birlikte çöküyor. */
    @Test
    public void openYandexIsNeverMoved() {
        assertTrue(ClusterMapPlacer.canMoveWhileOpen(AppLaunchHelper.GOOGLE_MAPS_PACKAGE));
        assertFalse(ClusterMapPlacer.canMoveWhileOpen(AppLaunchHelper.YANDEX_MAPS_PACKAGE));
    }

    @Test
    public void onlyYandexGetsTheShorterWindow() {
        assertTrue(ClusterMapPlacer.zoomsOutWhenShorter(AppLaunchHelper.YANDEX_MAPS_PACKAGE));
        assertFalse(ClusterMapPlacer.zoomsOutWhenShorter(AppLaunchHelper.GOOGLE_MAPS_PACKAGE));
    }

    @Test
    public void automaticBoundsUsePlainNumbers() {
        assertEquals("0,0,1274,602", ClusterMapPlacer.format(new int[]{0, 0, 1274, 602}));
        assertEquals("", ClusterMapPlacer.format(null));
    }

    @Test
    public void temporaryWindowOnlyMatchesItsAppAreaApertureAndDisplay() {
        int[] opening = {622, 179, 1298, 574};
        ClusterLayoutProfile mini = new ClusterLayoutProfile(DisplayArea.MINI_MAP, opening);
        int[] bounds = {80, 46, 1500, 640};
        ClusterMapPlacer.TemporaryWindow window = new ClusterMapPlacer.TemporaryWindow("google", mini, 1920, 720, bounds);
        bounds[0] = 0;
        int[] expected = {80, 46, 1500, 640};
        assertArrayEquals(expected, window.forDisplay("google", mini, 1920, 720));
        assertNull(window.forDisplay("yandex", mini, 1920, 720));
        assertNull(window.forDisplay("google", mini, 960, 360));
        assertNull(window.forDisplay("google", new ClusterLayoutProfile(DisplayArea.DEFAULT, opening), 1920, 720));
        assertNull(window.forDisplay("google", new ClusterLayoutProfile(DisplayArea.MINI_MAP, null), 1920, 720));
        int[] hayalet = {664, 179, 1256, 574};
        assertNull(window.forDisplay("google", new ClusterLayoutProfile(DisplayArea.MINI_MAP, hayalet), 1920, 720));
    }
}

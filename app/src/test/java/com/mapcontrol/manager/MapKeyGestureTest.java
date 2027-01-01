package com.mapcontrol.manager;

import org.junit.Test;
import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;
import static com.mapcontrol.manager.ClusterDisplayManager.DisplayArea.*;
import static com.mapcontrol.manager.MapKeyGesture.Release.*;
import static com.mapcontrol.manager.MapKeyGesture.resolve;
import static org.junit.Assert.*;

public class MapKeyGestureTest {
    @Test public void noLoaderNeverSelectsMiniEvenAfterRemovalDuringHold() {
        for (int preference : new int[]{0, 9, 10}) {
            for (boolean alternate : new boolean[]{false, true}) {
                for (DisplayArea current : DisplayArea.values()) {
                    assertEquals(DEFAULT, resolve(false, alternate, false, current, preference, 9));
                    assertNull(resolve(false, alternate, true, current, preference, 9));
                }
            }
        }
    }

    @Test public void defaultsAndLastAreaSelectFirstTone() {
        assertEquals(DEFAULT, resolve(true, false, false, DEFAULT, 10, 9));
        assertEquals(MINI_MAP, resolve(true, true, false, DEFAULT, 10, 9));
        assertEquals(MINI_MAP, resolve(true, false, false, DEFAULT, 9, 10));
        assertEquals(DEFAULT, resolve(true, true, false, DEFAULT, 9, 10));
        assertEquals(MINI_MAP, resolve(true, false, false, DEFAULT, 0, 9));
        assertEquals(DEFAULT, resolve(true, true, false, DEFAULT, 0, 9));
        assertEquals(DEFAULT, resolve(true, false, false, MINI_MAP, 0, 10));
        assertEquals(DEFAULT, resolve(true, false, false, DEFAULT, 123, 9));
    }

    @Test public void whenOpenOneToneClosesAndTwoSwitch() {
        assertNull(resolve(true, false, true, MINI_MAP, 10, 9));
        assertNull(resolve(true, false, true, DEFAULT, 9, 10));
        assertEquals(DEFAULT, resolve(true, true, true, MINI_MAP, 10, 10));
        assertEquals(MINI_MAP, resolve(true, true, true, DEFAULT, 9, 9));
    }

    @Test public void oneTonePerStageAndNoDelayedSecondToneAfterRelease() {
        MapKeyGesture g = new MapKeyGesture();
        assertFalse(g.secondTone(true));
        assertTrue(g.start());
        assertFalse(g.start());
        assertEquals(ONE_TONE, g.release());
        assertFalse(g.secondTone(true));
        assertTrue(g.start());
        assertFalse(g.secondTone(false));
        assertEquals(ONE_TONE, g.release());
        assertTrue(g.start());
        assertTrue(g.secondTone(true));
        assertFalse(g.secondTone(true));
        assertEquals(TWO_TONES, g.release());
    }

    @Test public void repeatedReleaseAfterTwoTonesCannotCloseTheMap() {
        MapKeyGesture g = new MapKeyGesture();
        assertTrue(g.start());
        assertTrue(g.secondTone(true));
        assertEquals(TWO_TONES, g.release());
        assertEquals(NONE, g.release());
        assertEquals(NONE, g.release());

        // Yeni bir basış hemen kabul edilir.
        assertTrue(g.start());
        assertEquals(ONE_TONE, g.release());
    }
}

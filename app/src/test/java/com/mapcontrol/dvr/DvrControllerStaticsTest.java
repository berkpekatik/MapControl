package com.mapcontrol.dvr;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DvrControllerStaticsTest {
    @Test
    public void streamCount_tekTuvalBir() {
        assertEquals(1, DvrController.streamCount(false, 0xF));
        assertEquals(1, DvrController.streamCount(false, 0x3));
    }

    @Test
    public void streamCount_ayriKayitSecilenKameraSayisi() {
        assertEquals(4, DvrController.streamCount(true, 0xF));
        assertEquals(2, DvrController.streamCount(true, 0x5));
    }

    @Test
    public void camsOf_maskeyiSiralar() {
        assertArrayEquals(new int[] {0, 2}, DvrController.camsOf(0x5));
        assertArrayEquals(new int[] {1, 3}, DvrController.camsOf(0xFA));
    }
}

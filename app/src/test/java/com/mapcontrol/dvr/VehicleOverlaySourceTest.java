package com.mapcontrol.dvr;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VehicleOverlaySourceTest {
    private static final int INVALID = Integer.MIN_VALUE;

    @Test
    public void speedFrom_gostergeHiziOnceliklidir() {
        assertEquals(54, VehicleOverlaySource.speedFrom(54, 52));
    }

    @Test
    public void speedFrom_gostergeSifirsaEskiSinyal() {
        assertEquals(52, VehicleOverlaySource.speedFrom(0, 52));
        assertEquals(52, VehicleOverlaySource.speedFrom(INVALID, 52));
    }

    @Test
    public void speedFrom_ikisiDeYoksaSifir() {
        assertEquals(0, VehicleOverlaySource.speedFrom(INVALID, INVALID));
        assertEquals(0, VehicleOverlaySource.speedFrom(0, 0));
    }

    @Test
    public void speedFrom_aralikDisiGecersiz() {
        assertEquals(0, VehicleOverlaySource.speedFrom(-5, 401));
        assertEquals(60, VehicleOverlaySource.speedFrom(0xFFFF, 60));
    }

    @Test
    public void speedFrom_256UstuBirlesikDegerKorunur() {
        // Cok baytli {1, 4} -> 260: eski kod v[0] ile 1 (ya da 0) okuyordu.
        assertEquals(260, VehicleOverlaySource.speedFrom(260, 0));
    }
}

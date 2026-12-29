package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Yolculuk A/B sayfaları: hangi sinyal hangi sayfaya, kayıt biçimi ve TripA çevrimleri. */
class TripPagesTest {

    private val d = TripData(
        connected = true,
        tripKm = 53.8, avgL100 = 7.9, avgSpeedKmh = 45,
        runKm = 12.4, driveAvgL100 = 6.6, runAvgSpeedKmh = 38,
    )

    @Test fun pageBUsesSinceResetSignals() {
        assertEquals(TripFigures(53.8, 7.9, 45), TripPages.figures(d, TripPage.B))
    }

    @Test fun pageAUsesSinceStartSignals() {
        assertEquals(TripFigures(12.4, 6.6, 38), TripPages.figures(d, TripPage.A))
    }

    @Test fun missingTripAStaysNull() {
        assertEquals(TripFigures(null, null, null), TripPages.figures(TripData(connected = true, tripKm = 1.0), TripPage.A))
    }

    @Test fun otherToggles() {
        assertEquals(TripPage.B, TripPages.other(TripPage.A))
        assertEquals(TripPage.A, TripPages.other(TripPage.B))
    }

    @Test fun storedPageRoundTripsAndDefaultsToB() {
        TripPage.values().forEach { assertEquals(it, TripPages.decode(TripPages.encode(it))) }
        assertEquals(TripPage.B, TripPages.decode(null))
        assertEquals(TripPage.B, TripPages.decode("?"))
    }

    @Test fun tripADecodesLikeTripB() {
        assertEquals(12.4, TripDecode.runKm(124)!!, 1e-9)
        assertEquals(6.6, TripDecode.runAvgL100(66)!!, 1e-9)
        assertEquals(38, TripDecode.runAvgSpeedKmh(385))
        // Araçta 53 [0,0] = 0 okunmuştu: geçersiz.
        assertNull(TripDecode.runAvgL100(0))
        assertNull(TripDecode.runKm(null))
    }
}

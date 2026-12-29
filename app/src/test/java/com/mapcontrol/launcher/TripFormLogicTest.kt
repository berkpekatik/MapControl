package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripFormLogicTest {
    @Test
    fun compactYalnizOncuGosterir() {
        val l = TripFormLogic.layers(CardForm.COMPACT)
        assertFalse(l.showStats); assertFalse(l.showTotals); assertFalse(l.showPages)
    }

    @Test
    fun standardBugunkuTasarim() {
        val l = TripFormLogic.layers(CardForm.STANDARD)
        assertTrue(l.showStats); assertTrue(l.showTotals); assertFalse(l.showPages)
        assertEquals(24, l.topPadDp); assertEquals(20, l.bottomPadDp)
    }

    @Test
    fun expandedSayfaOzetiEkler() {
        val l = TripFormLogic.layers(CardForm.EXPANDED)
        assertTrue(l.showStats); assertTrue(l.showTotals); assertTrue(l.showPages)
    }

    @Test
    fun compactAltSatirOnceligi() {
        assertEquals(TripFormLogic.CompactSub.AVG_CONSUMPTION, TripFormLogic.compactSub(7.9, 40))
        assertEquals(TripFormLogic.CompactSub.DRIVING_TIME, TripFormLogic.compactSub(null, 40))
        assertEquals(TripFormLogic.CompactSub.SINCE, TripFormLogic.compactSub(null, null))
    }

    @Test
    fun sayfaSatirlariMesafesizDuser() {
        val a = TripFigures(null, 7.0, 40)
        val b = TripFigures(12.3, null, null)
        assertEquals(listOf(TripPage.B), TripFormLogic.pageRows(a, b).map { it.first })
        assertEquals(listOf(TripPage.A, TripPage.B), TripFormLogic.pageRows(b, b).map { it.first })
    }
}

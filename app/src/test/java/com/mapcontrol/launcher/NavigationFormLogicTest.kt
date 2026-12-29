package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationFormLogicTest {
    private fun l(f: CardForm) = NavigationFormLogic.layout(f)

    @Test fun compactIsLean() {
        val c = l(CardForm.COMPACT)
        assertFalse(c.showHead); assertFalse(c.showArrivalRow); assertFalse(c.showStats)
        assertFalse(c.showRoutePlaces); assertFalse(c.showMapButton)
    }

    @Test fun standardIsToday() {
        val s = l(CardForm.STANDARD)
        assertTrue(s.showHead && s.showArrivalRow && s.showMapButton)
        assertFalse(s.showStats); assertFalse(s.showRoutePlaces); assertFalse(s.showCoords)
        assertEquals(128, s.arrowDp); assertEquals(136, NavigationFormLogic.idleTileDp(CardForm.STANDARD))
        assertEquals(64, s.buttonDp)
    }

    @Test fun expandedAddsLayers() {
        val e = l(CardForm.EXPANDED)
        assertTrue(e.showHead && e.showArrivalRow && e.showStats && e.showRoutePlaces && e.showCoords)
        assertTrue(NavigationFormLogic.idleTileDp(CardForm.EXPANDED) > NavigationFormLogic.idleTileDp(CardForm.STANDARD))
    }

    @Test fun statsKeepOrderAndDropMissing() {
        assertEquals(
            listOf(NavigationFormLogic.Stat.ARRIVAL, NavigationFormLogic.Stat.DISTANCE, NavigationFormLogic.Stat.DURATION),
            NavigationFormLogic.stats("14:52", "18 km", 25),
        )
        assertEquals(listOf(NavigationFormLogic.Stat.DURATION), NavigationFormLogic.stats(null, "", 0))
        assertTrue(NavigationFormLogic.stats(null, null, null).isEmpty())
    }
}

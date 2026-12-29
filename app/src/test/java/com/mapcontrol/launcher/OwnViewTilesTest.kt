package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnViewTilesTest {
    @Test
    fun `her kayitli tur 2x2 ile baslar ve yalniz 4 sutunlu boylari kendi gorunumudur`() {
        OwnViewTiles.types.forEach { t ->
            val spans = OwnViewTiles.spans(t)
            assertEquals(Span(2, 2), spans.first())
            assertFalse(OwnViewTiles.usesOwnView(t, Span(2, 2)))
            assertTrue(OwnViewTiles.usesOwnView(t, Span(4, 4)))
            assertTrue(SahneForm.fitsStrip(t))
        }
    }

    @Test
    fun `kayit disi tur kendi gorunumu degil`() {
        assertFalse(OwnViewTiles.has(WidgetType.TRUNK))
        assertFalse(OwnViewTiles.usesOwnView(WidgetType.TRUNK, Span(4, 2)))
        assertEquals(emptyList<Span>(), OwnViewTiles.spans(WidgetType.TRUNK))
    }

    @Test
    fun `genis tasarimi olmayan turde 4x2 serit ogesi`() {
        assertFalse(OwnViewTiles.usesOwnView(WidgetType.SEAT_DRIVER, Span(4, 2)))
        assertTrue(OwnViewTiles.usesOwnView(WidgetType.DRIVE_MODE, Span(4, 2)))
    }
}

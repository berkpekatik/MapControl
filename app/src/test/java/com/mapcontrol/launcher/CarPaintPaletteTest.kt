package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarPaintPaletteTest {
    @Test fun tiggo7ShowsItsSevenSuppliedPaintsAndTwoToneOptions() {
        val paints = CarPaintPalette.colors(CarModel.TIGGO, true)
        assertEquals(7, paints.size)
        assertFalse(CarColor.BAMBU in paints)
        assertFalse(CarColor.MAVI in paints)
        assertTrue(CarColor.TEKNOLOJI_GRI in paints)
        assertTrue(CarColor.GOLGE_GRI in paints)
        assertTrue(CarColor.KIRMIZI_SIYAH in paints)
        assertTrue(CarColor.BEYAZ_SIYAH in paints)
    }

    @Test fun otherModelsKeepTheirOwnPalettesAndRasterHasAllArtwork() {
        val tiggo8 = CarPaintPalette.colors(CarModel.TIGGO8, true)
        assertEquals(5, tiggo8.size)
        assertTrue(CarColor.BAMBU in tiggo8)
        assertTrue(CarColor.KUZEY_YESILI in tiggo8)
        assertFalse(CarColor.TEKNOLOJI_GRI in tiggo8)
        assertFalse(CarColor.KIRMIZI_SIYAH in tiggo8)
        assertFalse(CarColor.MAVI in tiggo8)
        for (model in CarModel.values()) {
            assertTrue(CarPaintPalette.colors(model, false).all { it.rasterColor.rasterColor == it.rasterColor })
        }
        for (model in listOf(CarModel.TIGGO, CarModel.TIGGO8)) {
            assertFalse("Neither Tiggo 3D menu may offer blue", CarColor.MAVI in CarPaintPalette.colors(model, true))
        }
    }

    @Test fun twoDKeepsEveryRasterColourAndExistingChoices() {
        val raster = listOf(CarColor.GRAFIT, CarColor.SIYAH, CarColor.BEYAZ, CarColor.GUMUS, CarColor.KIRMIZI, CarColor.MAVI)
        for (model in CarModel.values().filter { it != CarModel.TIGGO7_PM && it != CarModel.OMODA5 }) {
            assertEquals(raster, CarPaintPalette.colors(model, false))
            for (color in raster) assertEquals(color, CarPaintPalette.normalize(model, color, threeD = false))
            for (color in CarColor.values()) {
                assertTrue(CarPaintPalette.normalize(model, color, threeD = false) in raster)
            }
        }
    }

    @Test fun tiggo8ProMaxOffersItsSevenOemPaints() {
        val pm = CarPaintPalette.colors(CarModel.TIGGO8_PM, true)
        assertEquals(7, pm.size)
        assertTrue(CarColor.SIYAH in pm)
        assertTrue(CarColor.BEYAZ in pm)
        assertTrue(CarColor.GUMUS in pm)
        assertTrue(CarColor.TEKNOLOJI_GRI in pm)
        assertTrue(CarColor.YILDIZ_MORU in pm)
        assertTrue(CarColor.MAVI in pm)
        assertTrue(CarColor.ZUMRUT_YESILI in pm)
    }

    @Test fun legacyPaintsMigrateToAValidColourForEachVehicle() {
        for (model in CarModel.values()) for (color in CarColor.values()) {
            assertTrue(CarPaintPalette.normalize(model, color) in CarPaintPalette.colors(model, true))
        }
        assertEquals(CarColor.KIRMIZI_SIYAH, CarPaintPalette.normalize(CarModel.TIGGO, CarColor.KIRMIZI))
        assertEquals(CarColor.BAMBU, CarPaintPalette.normalize(CarModel.TIGGO8, CarColor.BAMBU))
        assertEquals(CarColor.KUM_GRI, CarPaintPalette.normalize(CarModel.TIGGO8, CarColor.MAVI))
    }
    @Test fun omodaUsesEightDedicatedVariantsIncludingBothBlackRoofs() {
        val model = CarModel.OMODA5
        val paints = CarPaintPalette.colors(model, true)
        assertEquals(listOf("red", "black", "white", "gray", "silver", "green", "silver_black", "white_black"),
            paints.map { OmodaPaint.option(it).variant })
        assertEquals(paints, CarPaintPalette.colors(model, false))
        assertEquals(CarColor.GUMUS_SIYAH, CarPaintPalette.normalize(model, CarColor.MAVI))
        assertEquals(setOf(CarColor.GUMUS_SIYAH, CarColor.BEYAZ_SIYAH),
            paints.filter(CarPaintPalette::isTwoTone).toSet())
        assertEquals(CarPaintPalette.bodyColor(model, CarColor.GUMUS),
            CarPaintPalette.bodyColor(model, CarColor.GUMUS_SIYAH))
        assertEquals(model, CarModel.choose(6, VehicleProfile.TIGGO7))
        assertEquals(model, CarModel.parse("omoda5"))
    }

    @Test fun tiggo7ProMaxHasBlackEditionAndSeparateTwoToneChoices() {
        val expected = listOf(CarColor.BEYAZ, CarColor.SIYAH, CarColor.TEKNOLOJI_GRI,
            CarColor.KIRMIZI, CarColor.BEYAZ_SIYAH, CarColor.KIRMIZI_SIYAH, CarColor.ARTEMIS_SIYAH)
        for (threeD in listOf(true, false)) {
            assertEquals(expected, CarPaintPalette.colors(CarModel.TIGGO7_PM, threeD))
            for (color in expected) {
                assertEquals(color, CarPaintPalette.normalize(CarModel.TIGGO7_PM, color, threeD))
            }
            assertEquals(CarColor.TEKNOLOJI_GRI,
                CarPaintPalette.normalize(CarModel.TIGGO7_PM, CarColor.GUMUS, threeD))
        }
        assertEquals(CarPaintPalette.bodyColor(CarModel.TIGGO7_PM, CarColor.KIRMIZI),
            CarPaintPalette.bodyColor(CarModel.TIGGO7_PM, CarColor.KIRMIZI_SIYAH))
        assertTrue(CarModel.TIGGO7_PM.usesTiggo7Rig)
        assertEquals(CarModel.TIGGO7_PM, CarModel.choose(5, VehicleProfile.TIGGO7))
        assertEquals(CarModel.TIGGO7_PM, CarModel.parse("tiggo7_pm"))
    }
}

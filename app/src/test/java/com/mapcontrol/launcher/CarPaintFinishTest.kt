package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarPaintFinishTest {
    @Test fun changingBackFromPearlResetsEveryFinishUniform() {
        val pearl = checkNotNull(CarPaintFinish.forColor(CarModel.TIGGO8_PM, CarColor.YILDIZ_MORU))
        val grey = checkNotNull(CarPaintFinish.forColor(CarModel.TIGGO8_PM, CarColor.TEKNOLOJI_GRI))
        assertNotEquals(pearl, grey)
        assertEquals(0.18f, grey.metallic, 0f)
        assertEquals(0.10f, grey.roughness, 0f)
        assertEquals(0.85f, grey.clearCoat, 0f)
        assertEquals(0.07f, grey.clearCoatRoughness, 0f)
        assertEquals(grey, CarPaintFinish.forColor(CarModel.TIGGO8_PM, CarColor.MAVI))
        assertEquals(grey, CarPaintFinish.forColor(CarModel.TIGGO8_PM, CarColor.GUMUS))
    }

    @Test fun tiggo7UsesPearlOnWhiteAndRedAndResetsOtherColoursToNativeFinish() {
        val pearlWhite = checkNotNull(CarPaintFinish.forColor(CarModel.TIGGO, CarColor.BEYAZ))
        val twoToneWhite = checkNotNull(CarPaintFinish.forColor(CarModel.TIGGO, CarColor.BEYAZ_SIYAH))
        val pearlRed = checkNotNull(CarPaintFinish.forColor(CarModel.TIGGO, CarColor.KIRMIZI_SIYAH))
        val standardGrey = checkNotNull(CarPaintFinish.forColor(CarModel.TIGGO, CarColor.TEKNOLOJI_GRI))
        assertEquals(pearlWhite, twoToneWhite)
        assertNotEquals(pearlWhite, standardGrey)
        assertNotEquals(pearlRed, standardGrey)
        assertEquals(0.09f, standardGrey.metallic, 0f)
        assertEquals(0.10f, standardGrey.roughness, 0f)
        assertEquals(0.85f, standardGrey.clearCoat, 0f)
        assertEquals(0.07f, standardGrey.clearCoatRoughness, 0f)
        assertEquals(standardGrey, CarPaintFinish.forColor(CarModel.TIGGO, CarColor.SIYAH))
        assertEquals(standardGrey, CarPaintFinish.forColor(CarModel.TIGGO, CarColor.GUMUS))
    }

    @Test fun jaecooTwinToneChangesRoofWithoutChangingTheSilverBody() {
        val model = CarModel.JAECOO7
        assertEquals(CarPaintPalette.bodyColor(model, CarColor.GUMUS),
            CarPaintPalette.bodyColor(model, CarColor.GUMUS_SIYAH))
        assertEquals(CarPaintFinish.forColor(model, CarColor.GUMUS),
            CarPaintFinish.forColor(model, CarColor.GUMUS_SIYAH))
        assertTrue(CarPaintPalette.isTwoTone(model, CarColor.GUMUS_SIYAH))
        assertFalse(CarPaintPalette.isTwoTone(model, CarColor.GUMUS))
        assertEquals(CarColor.GUMUS, CarPaintPalette.normalize(model, CarColor.GUMUS_SIYAH, threeD = false))
    }

    @Test fun otherModelsWithoutCustomFinishKeepOriginalMaterialFinish() {
        for (model in CarModel.values()) {
            if (model == CarModel.TIGGO8_PM || model == CarModel.JAECOO7 || model.usesTiggo7Rig) continue
            for (color in CarColor.values()) assertNull(CarPaintFinish.forColor(model, color))
        }
    }
}

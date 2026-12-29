package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JaecooLightingTest {
    @Test fun indicatorRequestSuppressesWhiteUntilTheWholeRequestEnds() {
        val daytime = CarLampPolicy.resolve(CarLampMode.VEHICLE, CarLights.OFF)
        assertEquals(2f, JaecooLighting.frontWhite(daytime, indicatorRequested = false), 0f)
        assertEquals(0f, JaecooLighting.frontWhite(daytime, indicatorRequested = true), 0f)
        val dipped = daytime.copy(headlights = true, tail = true)
        assertEquals(.8f, JaecooLighting.frontWhite(dipped, indicatorRequested = false), 0f)
        assertEquals(0f, JaecooLighting.frontWhite(dipped, indicatorRequested = true), 0f)
        assertEquals(0f, JaecooLighting.frontWhite(daytime.copy(highBeam = true), false), 0f)
        val off = CarLampPolicy.resolve(CarLampMode.ALWAYS_OFF, CarLights.OFF)
        assertEquals(0f, JaecooLighting.frontWhite(off, false), 0f)
    }

    @Test fun rearFogRequiresTheSwitchAndAQualifyingFrontLamp() {
        val base = CarLampPolicy.resolve(CarLampMode.VEHICLE, CarLights.OFF)
        assertFalse(JaecooLighting.rearFog(base.copy(rearFog = true)))
        assertFalse(JaecooLighting.rearFog(base.copy(rearFog = true, highBeam = true)))
        assertFalse(JaecooLighting.rearFog(base.copy(headlights = true)))
        assertTrue(JaecooLighting.rearFog(base.copy(rearFog = true, headlights = true)))
        assertTrue(JaecooLighting.rearFog(base.copy(rearFog = true, frontFog = true)))
    }
}

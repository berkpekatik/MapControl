package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class OmodaLightingTest {
    private val off = CarLampPolicy.resolve(CarLampMode.ALWAYS_OFF, CarLights.OFF)
    private val day = CarLampPolicy.resolve(CarLampMode.VEHICLE, CarLights.OFF)

    @Test fun whiteGuideYieldsOnlyToTheRequestedSideAndReturnsOnCancel() {
        assertEquals(2.3f, OmodaLighting.guideWhite(day, false))
        for (side in 0..1) {
            val white = (0..1).map { OmodaLighting.guideWhite(day, it == side) }
            assertEquals(0f, white[side])
            assertEquals(2.3f, white[1-side])
        }
        assertEquals(0f, OmodaLighting.guideWhite(day, true))
        assertEquals(0f, OmodaLighting.guideWhite(off, false))
        assertEquals(0.78f, OmodaLighting.guideWhite(day.copy(tail = true), false))
    }

    @Test fun synchronizedSweepAccumulatesThenCompletelyResetsAt375ms() {
        val starts = listOf(0L, 50L, 100L, 150L, 200L, 250L)
        for (time in listOf(0L,49L,50L,112L,199L,249L,250L,374L,375L,749L,750L,950L)) {
            val phase = OmodaLighting.phase(time)
            fun state() = (0 until OmodaLighting.REAR_ZONES).map {
                OmodaLighting.amberOn(true, null, phase) && OmodaLighting.rearSegmentOn(it, phase)
            }
            assertEquals(starts.map { it <= phase && phase < 375 }, state())
        }
        assertFalse(OmodaLighting.amberOn(false, true, 80))
        assertFalse(OmodaLighting.amberOn(true, false, 80))
        assertTrue(OmodaLighting.amberOn(true, true, 400))
    }

    @Test fun brakeAndPositionOpticsAreIndependentOfOtherInputs() {
        assertEquals(0f, OmodaLighting.redIntensity(day))
        assertEquals(1f, OmodaLighting.redIntensity(day.copy(tail = true)))
        assertEquals(2.65f, OmodaLighting.redIntensity(day.copy(brake = true)))
        assertEquals(2.65f, OmodaLighting.redIntensity(day.copy(tail = true, brake = true, reverse = true, rearFog = true)))
        assertEquals(1f, OmodaLighting.redIntensity(day.copy(tail = true, reverse = true, rearFog = true)))
        assertTrue(OmodaLighting.stop.r > 40f * OmodaLighting.stop.g)
    }
}

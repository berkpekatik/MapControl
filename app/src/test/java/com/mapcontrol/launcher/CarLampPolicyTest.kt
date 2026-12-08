package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarLampPolicyTest {
    @Test fun vehicleModeFollowsLiveVehicleSignalsIndependentlyOfTheme() {
        val off = CarLampPolicy.resolve(CarLampMode.VEHICLE, CarLights.OFF)
        assertTrue(off.drl)
        assertFalse(off.headlights)
        assertFalse(off.tail)
        assertFalse(off.brake)
        assertFalse(off.highBeam)
        assertFalse(off.rearFog)
        assertFalse(off.reverse)
        assertTrue(off.allowBlink)

        val headOn = CarLampPolicy.resolve(CarLampMode.VEHICLE, CarLights(head = true))
        assertTrue(headOn.headlights)
        assertTrue(headOn.tail)
        assertFalse(headOn.brake)

        val full = CarLampPolicy.resolve(CarLampMode.VEHICLE, CarLights(head = true, brake = true, highBeam = true, rearFog = true, reverse = true))
        assertTrue(full.headlights && full.tail && full.brake && full.highBeam && full.rearFog && full.reverse)
    }

    @Test fun alwaysOnModeKeepsHeadlightsAndTailLitWithoutForcingBrake() {
        val state = CarLampPolicy.resolve(CarLampMode.ALWAYS_ON, CarLights.OFF)
        assertTrue(state.drl)
        assertTrue(state.headlights)
        assertTrue(state.tail)
        assertFalse("Always-on position lights must not activate the brake lamps", state.brake)
        assertTrue(state.allowBlink)

        val braking = CarLampPolicy.resolve(CarLampMode.ALWAYS_ON, CarLights(brake = true))
        assertTrue(braking.brake)
    }

    @Test fun alwaysOffModeDisablesAllExteriorLampsAndBlinking() {
        val allActive = CarLights(head = true, brake = true, reverse = true, left = true, right = true, hazard = true, rearFog = true, highBeam = true)
        val state = CarLampPolicy.resolve(CarLampMode.ALWAYS_OFF, allActive)
        assertFalse(state.drl)
        assertFalse(state.headlights)
        assertFalse(state.tail)
        assertFalse(state.brake)
        assertFalse(state.highBeam)
        assertFalse(state.rearFog)
        assertFalse(state.reverse)
        assertFalse(state.allowBlink)
    }
}

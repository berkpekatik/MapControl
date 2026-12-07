package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarLampPolicyTest {
    @Test fun dayModeStaysOnDrlUnlessVehicleHeadlightsAreOn() {
        val off = CarLampPolicy.resolve(ThemeMode.DAY, night = true, CarLights.OFF)
        assertTrue(off.drl)
        assertFalse(off.headlights)
        assertFalse(off.tail)
        val headOn = CarLampPolicy.resolve(ThemeMode.DAY, night = false, CarLights(head = true))
        assertTrue(headOn.headlights)
        assertTrue(headOn.tail)
    }

    @Test fun nightModeLightsHeadlightsAndTailWithoutThirdBrakeLamp() {
        val state = CarLampPolicy.resolve(ThemeMode.NIGHT, night = false, CarLights.OFF)
        assertTrue(state.drl)
        assertTrue(state.headlights)
        assertTrue(state.tail)
        assertFalse("Position lights must not activate the third brake lamp", state.brake)
    }

    @Test fun autoModeFollowsNightThemeOrVehicleHeadlights() {
        assertFalse(CarLampPolicy.resolve(ThemeMode.AUTO, night = false, CarLights.OFF).headlights)
        assertTrue(CarLampPolicy.resolve(ThemeMode.AUTO, night = true, CarLights.OFF).headlights)
        assertTrue(CarLampPolicy.resolve(ThemeMode.AUTO, night = false, CarLights(head = true)).headlights)
    }

    @Test fun brakeAlwaysFollowsThePedal() {
        for (mode in ThemeMode.values()) {
            assertTrue(CarLampPolicy.resolve(mode, night = false, CarLights(brake = true)).brake)
            assertFalse(CarLampPolicy.resolve(mode, night = true, CarLights.OFF).brake)
        }
    }
}

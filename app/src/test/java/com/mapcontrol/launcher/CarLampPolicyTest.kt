package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarLampPolicyTest {
    @Test fun explicitDayShowsDrlWithoutHeadlightsOrTailLights() {
        val state = CarLampPolicy.resolve(ThemeMode.DAY, night = true, CarLights(head = true))
        assertTrue(state.drl)
        assertFalse(state.headlights)
        assertFalse(state.tail)
    }

    @Test fun explicitNightLightsHeadlightsAndTailEvenWithoutVehicleData() {
        val state = CarLampPolicy.resolve(ThemeMode.NIGHT, night = false, CarLights.OFF)
        assertTrue(state.headlights)
        assertTrue(state.tail)
        assertTrue(state.drl)
        assertFalse("Position lights must not activate the third brake lamp", state.brake)
    }

    @Test fun automaticModeFollowsNightAndVehicleHeadlights() {
        assertFalse(CarLampPolicy.resolve(ThemeMode.AUTO, false, CarLights.OFF).headlights)
        assertTrue(CarLampPolicy.resolve(ThemeMode.AUTO, true, CarLights.OFF).headlights)
        assertTrue(CarLampPolicy.resolve(ThemeMode.AUTO, false, CarLights(head = true)).headlights)
    }

    @Test fun brakingStillWorksByDayAndNight() {
        for (mode in ThemeMode.values()) {
            assertTrue(CarLampPolicy.resolve(mode, false, CarLights(brake = true)).brake)
            assertFalse(CarLampPolicy.resolve(mode, true, CarLights.OFF).brake)
        }
    }
}

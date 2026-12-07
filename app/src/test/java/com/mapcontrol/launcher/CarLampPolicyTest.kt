package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarLampPolicyTest {
    @Test fun headAndTailLampsFollowTheVehicleFeed() {
        val on = CarLampPolicy.resolve(CarLights(head = true))
        assertTrue(on.headlights)
        assertTrue(on.tail)
        val off = CarLampPolicy.resolve(CarLights.OFF)
        assertFalse(off.headlights)
        assertFalse(off.tail)
    }

    @Test fun drlStaysOnAndBrakeFollowsThePedal() {
        assertTrue(CarLampPolicy.resolve(CarLights.OFF).drl)
        assertTrue(CarLampPolicy.resolve(CarLights(brake = true)).brake)
        assertFalse("Position lights must not activate the third brake lamp", CarLampPolicy.resolve(CarLights(head = true)).brake)
    }
}

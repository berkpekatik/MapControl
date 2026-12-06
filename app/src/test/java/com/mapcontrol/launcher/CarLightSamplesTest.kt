package com.mapcontrol.launcher

import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID
import org.junit.Assert.*
import org.junit.Test

class CarLightSamplesTest {
    @Test fun staleMeasuredPhaseFallsBackWhileOtherTelemetryContinues() {
        val samples = CarLightSamples()
        samples.update(ReadOnlyID.ID_DIRECTION_IND_LEFT, 1, 100)
        samples.update(ReadOnlyID.ID_LH_TURN_LIGHT_STS, 1, 110)
        assertEquals(false, samples.update(ReadOnlyID.ID_LH_TURN_LIGHT_STS, 0, 450).leftLampOn)
        val stale = samples.update(ReadOnlyID.ID_BRAKE_PEDAL, 1, 3_000)
        assertTrue(stale.blinkLeft)
        assertTrue(stale.brake)
        assertNull(stale.leftLampOn)
    }

    @Test fun bothLampPhasesExpireWithoutAnyMorePackets() {
        val samples = CarLightSamples()
        samples.update(ReadOnlyID.ID_HAZARD_LIGHT, 1, 100)
        for ((now, raw) in listOf(110L to 1, 450L to 0, 870L to 1))
            for (id in listOf(ReadOnlyID.ID_LH_TURN_LIGHT_STS, ReadOnlyID.ID_RH_TURN_LIGHT_STS))
                samples.update(id, raw, now)
        assertEquals(true, samples.last.leftLampOn)
        assertEquals(true, samples.last.rightLampOn)
        val stale = samples.expire(3_000)
        assertTrue(stale.hazard)
        assertNull(stale.leftLampOn)
        assertNull(stale.rightLampOn)
        // Real edges restore synchronization after an outage.
        assertNull(samples.update(ReadOnlyID.ID_LH_TURN_LIGHT_STS, 1, 3_010).leftLampOn)
        assertEquals(false, samples.update(ReadOnlyID.ID_LH_TURN_LIGHT_STS, 0, 3_400).leftLampOn)
    }

    @Test fun pollingAConstantCachedValueCannotKeepPhaseTrustedForever() {
        val samples = CarLightSamples()
        samples.update(ReadOnlyID.ID_DIRECTION_IND_RIGHT, 1, 100)
        samples.update(ReadOnlyID.ID_RH_TURN_LIGHT_STS, 1, 110)
        samples.update(ReadOnlyID.ID_RH_TURN_LIGHT_STS, 0, 450)
        assertEquals(true, samples.update(ReadOnlyID.ID_RH_TURN_LIGHT_STS, 1, 870).rightLampOn)
        for (now in 1_000L..3_000L step 250L) samples.update(ReadOnlyID.ID_RH_TURN_LIGHT_STS, 1, now)
        assertNull(samples.last.rightLampOn)
        assertTrue(samples.last.blinkRight)
    }

    @Test fun brakeUpdatesImmediatelyWithoutLosingOtherFields() {
        val samples = CarLightSamples()
        samples.update(ReadOnlyID.ID_PARKING_LAMP_STATE, 1, 10)
        samples.update(ReadOnlyID.ID_DIRECTION_IND_LEFT, 1, 20)
        val pressed = samples.update(ReadOnlyID.ID_BRAKE_PEDAL, 1, 21)
        assertTrue(pressed.brake); assertTrue(pressed.head); assertTrue(pressed.left)
        assertFalse(samples.update(ReadOnlyID.ID_BRAKE_PEDAL, 0, 22).brake)
    }
    @Test fun brakeAndDuplicatePacketsNeverRestartTurnCycle() {
        val samples = CarLightSamples()
        val first = samples.update(ReadOnlyID.ID_DIRECTION_IND_LEFT, 1, 100)
        assertEquals(100L, first.turnEpochMs)
        assertEquals(100L, samples.update(ReadOnlyID.ID_BRAKE_PEDAL, 1, 650).turnEpochMs)
        assertEquals(100L, samples.update(ReadOnlyID.ID_DIRECTION_IND_LEFT, 1, 700).turnEpochMs)
        assertEquals(850L, samples.update(ReadOnlyID.ID_DIRECTION_IND_RIGHT, 1, 850).turnEpochMs)
    }
    @Test fun unsupportedConstantLampValuesDoNotSuppressBlinking() {
        val evidence = LampPhaseEvidence()
        repeat(20) { assertNull(evidence.sample(0, true)) }
        repeat(20) { assertNull(evidence.sample(1, true)) }
        assertNull(evidence.sample(255, true))
    }
    @Test fun measuredOnOffEdgesEnableActualLampPhase() {
        val samples = CarLightSamples()
        samples.update(ReadOnlyID.ID_DIRECTION_IND_LEFT, 1, 100)
        assertNull(samples.update(ReadOnlyID.ID_LH_TURN_LIGHT_STS, 1, 110).leftLampOn)
        assertEquals(false, samples.update(ReadOnlyID.ID_LH_TURN_LIGHT_STS, 0, 450).leftLampOn)
        val rise = samples.update(ReadOnlyID.ID_LH_TURN_LIGHT_STS, 1, 870)
        assertEquals(true, rise.leftLampOn)
        assertEquals(870L, rise.turnEpochMs)
        assertEquals(870L, samples.update(ReadOnlyID.ID_BRAKE_PEDAL, 1, 920).turnEpochMs)
    }
    @Test fun switchStatusMustNotMasqueradeAsFlasherPhaseAcrossUses() {
        val evidence = LampPhaseEvidence()
        assertNull(evidence.sample(1, true))
        assertNull(evidence.sample(0, false))
        assertNull(evidence.sample(0, true))
        assertNull(evidence.sample(1, true))
    }
    @Test fun resetClearsPreviousVehicleState() {
        val samples = CarLightSamples()
        samples.update(ReadOnlyID.ID_BRAKE_PEDAL, 1, 100)
        samples.reset()
        assertEquals(CarLights.OFF, samples.last)
    }
    @Test fun everyLightCombinationKeepsIndependentState() {
        val ids = intArrayOf(ReadOnlyID.ID_PARKING_LAMP_STATE, ReadOnlyID.ID_BRAKE_PEDAL,
            ReadOnlyID.ID_GEARBOX_STATE, ReadOnlyID.ID_DIRECTION_IND_LEFT,
            ReadOnlyID.ID_DIRECTION_IND_RIGHT, ReadOnlyID.ID_HAZARD_LIGHT)
        for (mask in 0..63) {
            val samples = CarLightSamples()
            ids.forEachIndexed { i, id -> samples.update(id,
                if (i == 2) { if (mask and (1 shl i) != 0) 2 else 1 }
                else if (mask and (1 shl i) != 0) 1 else 0, i * 100L) }
            val l = samples.last
            assertEquals(mask and 1 != 0, l.head)
            assertEquals(mask and 2 != 0, l.brake)
            assertEquals(mask and 4 != 0, l.reverse)
            assertEquals(mask and 8 != 0, l.left)
            assertEquals(mask and 16 != 0, l.right)
            assertEquals(mask and 32 != 0, l.hazard)
        }
    }
}

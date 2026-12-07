package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarCameraPolicyTest {
    private fun yaw(s: CarCameraPolicy.State) = CarCameraPolicy.resolve(s).yaw

    @Test fun closedCarUsesHomeView() {
        assertEquals(CarCameraPolicy.Pose(38f, 11f, 6.05f), CarCameraPolicy.resolve(CarCameraPolicy.State()))
    }
    @Test fun eachDoorAndWindowFocusesItsSide() {
        for (bit in listOf(1, 4)) {
            assertEquals(-70f, yaw(CarCameraPolicy.State(doorMask = bit)), 0f)
            assertEquals(-76f, yaw(CarCameraPolicy.State(windowMask = bit)), 0f)
        }
        for (bit in listOf(2, 8)) {
            assertEquals(70f, yaw(CarCameraPolicy.State(doorMask = bit)), 0f)
            assertEquals(76f, yaw(CarCameraPolicy.State(windowMask = bit)), 0f)
        }
    }
    @Test fun hoodTrunkRoofAndServiceWarningsKeepUsefulFocus() {
        assertEquals(24f, yaw(CarCameraPolicy.State(hood = true)), 0f)
        assertEquals(142f, yaw(CarCameraPolicy.State(trunk = true)), 0f)
        assertEquals(24f, yaw(CarCameraPolicy.State(engine = true)), 0f)
        assertEquals(-122f, yaw(CarCameraPolicy.State(fuelCap = true)), 0f)
        assertEquals(23f, CarCameraPolicy.resolve(CarCameraPolicy.State(roof = true)).pitch, 0f)
    }
    @Test fun eachTireFocusesCorrectCorner() {
        listOf(-46f, 46f, -132f, 132f).forEachIndexed { wheel, expected ->
            assertEquals(expected, yaw(CarCameraPolicy.State(tires = setOf(wheel))), 0f)
        }
    }
    @Test fun multipleProblemsUseOverviewAndRoofStaysVisible() {
        assertEquals(32f, yaw(CarCameraPolicy.State(doorMask = 3)), 0f)
        assertEquals(-90f, yaw(CarCameraPolicy.State(tires = setOf(0, 2))), 0f)
        assertEquals(90f, yaw(CarCameraPolicy.State(tires = setOf(1, 3))), 0f)
        assertEquals(-142f, yaw(CarCameraPolicy.State(tires = setOf(2, 3))), 0f)
        assertTrue(CarCameraPolicy.resolve(CarCameraPolicy.State(doorMask = 1, roof = true)).pitch >= 20.5f)
    }
    @Test fun repeatedTelemetryDoesNotRecenterManualCamera() {
        val focus = CarCameraFocus()
        val state = CarCameraPolicy.State(doorMask = 1)
        focus.update(state)
        focus.orbit()
        repeat(1000) { assertNull(focus.update(state.copy())) }
        assertTrue(focus.manual)
    }
    @Test fun equivalentFocusDoesNotInterruptManualCamera() {
        val focus = CarCameraFocus()
        focus.update(CarCameraPolicy.State(doorMask = 1))
        focus.orbit()
        assertNull(focus.update(CarCameraPolicy.State(doorMask = 5)))
        assertTrue(focus.manual)
    }
    @Test fun manualCameraStaysPreservedAcrossOpeningAndClosingChanges() {
        val focus = CarCameraFocus()
        focus.update(CarCameraPolicy.State())
        focus.orbit()
        assertNull(focus.update(CarCameraPolicy.State(trunk = true)))
        assertTrue(focus.manual)
        assertNull(focus.update(CarCameraPolicy.State(hood = true, roof = true)))
        assertTrue(focus.manual)
        assertNull(focus.update(CarCameraPolicy.State()))
        assertTrue(focus.manual)
    }
    @Test fun tireSetMutationCannotCorruptLastFocus() {
        val focus = CarCameraFocus()
        val tires = mutableSetOf(0)
        focus.update(CarCameraPolicy.State(tires = tires))
        tires.clear(); tires.add(2)
        assertEquals(-132f, focus.update(CarCameraPolicy.State(tires = tires))!!.yaw, 0f)
    }
    @Test fun allOpeningAndWarningCombinationsStayStableAndInBounds() {
        for (doors in 0..15) for (windows in 0..15) for (tireMask in 0..15) for (flags in 0..31) {
            val state = CarCameraPolicy.State(doors, windows,
                hood = flags and 1 != 0, trunk = flags and 2 != 0, roof = flags and 4 != 0,
                fuelCap = flags and 8 != 0, engine = flags and 16 != 0,
                tires = (0..3).filter { tireMask and (1 shl it) != 0 }.toSet())
            val focus = CarCameraFocus()
            val pose = focus.update(state)!!
            assertTrue(pose.yaw in -180f..180f)
            assertTrue(pose.pitch in 6f..55f)
            assertTrue(pose.distance in 5f..7f)
            focus.orbit()
            assertNull(focus.update(state.copy()))
            assertTrue(focus.manual)
        }
    }
}

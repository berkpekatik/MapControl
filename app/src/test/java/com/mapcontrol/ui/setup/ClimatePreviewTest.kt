package com.mapcontrol.ui.setup

import com.mapcontrol.launcher.ClimateMath
import com.mapcontrol.launcher.ClimateTempScale
import org.junit.Assert.*
import org.junit.Test

class ClimatePreviewTest {
    @Test fun sameDriverReadingCanBeTwentyThreeAndAHalfOrHi() {
        val active = ClimateMath.scale
        val preview = ClimatePreview(whole = false)
        assertTrue(preview.update(16))
        assertEquals(23.5, preview.temperature!!, 0.0)
        assertTrue(preview.canConfirm)
        preview.swap()
        assertTrue(ClimateMath.isHi(preview.temperature!!))
        assertTrue(preview.canConfirm)
        assertEquals(active, ClimateMath.scale)
        preview.swap()
        assertEquals(23.5, preview.temperature!!, 0.0)
    }

    @Test fun startsWithSavedWholeDegreeScaleAndTracksDriverChanges() {
        val preview = ClimatePreview(whole = true)
        assertEquals(ClimateTempScale.WHOLE, preview.scale)
        preview.update(5)
        assertEquals(20.0, preview.temperature!!, 0.0)
        assertFalse(preview.update(5))
        assertTrue(preview.update(6))
        assertEquals(21.0, preview.temperature!!, 0.0)
        preview.swap()
        assertEquals(18.5, preview.temperature!!, 0.0)
    }

    @Test fun canRecoverFromAnIncompatibleSavedScaleWithoutWritingIt() {
        val preview = ClimatePreview(whole = true)
        preview.update(21)
        assertFalse(preview.canConfirm)
        assertNull(preview.temperature)
        preview.swap()
        assertEquals(26.0, preview.temperature!!, 0.0)
        assertTrue(preview.canConfirm)
    }

    @Test fun neverConfirmsDisconnectedInvalidOrIndistinguishableReadings() {
        for (whole in listOf(true, false)) {
            val preview = ClimatePreview(whole)
            for (raw in listOf(0, 1)) {
                preview.update(raw)
                assertTrue(preview.ambiguous)
                assertFalse(preview.canConfirm)
            }
            for (raw in listOf(null, -1, 31, 255)) {
                preview.update(6)
                assertTrue(preview.update(raw))
                assertNull(preview.raw)
                assertNull(preview.temperature)
                assertFalse(preview.canConfirm)
            }
        }
    }
}

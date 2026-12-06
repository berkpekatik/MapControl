package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarFramePacerTest {
    @Test fun continuousAnimationsRenderThirtyFramesPerSecondAcrossRefreshRates() {
        for (refreshHz in listOf(60, 90, 120, 144)) {
            val pacer = CarFramePacer()
            val rendered = (0 until refreshHz * 10).count {
                pacer.shouldRender(it * 1_000_000_000L / refreshHz)
            }
            assertEquals("Refresh rate: $refreshHz Hz", 300, rendered)
        }
    }

    @Test fun lowerRefreshRatesDoNotWaitForImpossibleDeadlines() {
        val pacer = CarFramePacer()
        for (frame in 0 until 100) assertTrue(pacer.shouldRender(frame * 50_000_000L))
    }

    @Test fun repeatedRequestsInTheSameRefreshDoNotSubmitExtraFrames() {
        val pacer = CarFramePacer()
        assertTrue(pacer.shouldRender(1_000_000_000L))
        repeat(20) { assertFalse(pacer.shouldRender(1_001_000_000L)) }
        assertTrue(pacer.shouldRender(1_033_333_333L))
    }

    @Test fun aLongStallDoesNotProduceACatchUpBurst() {
        val pacer = CarFramePacer()
        assertTrue(pacer.shouldRender(1_000_000_000L))
        assertTrue(pacer.shouldRender(2_000_000_000L))
        assertFalse(pacer.shouldRender(2_001_000_000L))
        assertTrue(pacer.shouldRender(2_033_333_333L))
    }

    @Test fun restartingAnIdleOrHiddenSceneRendersImmediately() {
        val pacer = CarFramePacer()
        assertTrue(pacer.shouldRender(1_000_000_000L))
        pacer.reset()
        assertTrue(pacer.shouldRender(1_001_000_000L))
    }
}

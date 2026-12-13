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

    @Test fun warningOnlyPulsesRenderFifteenFramesPerSecondAcrossRefreshRates() {
        for (refreshHz in listOf(60, 90, 120, 144)) {
            val pacer = CarFramePacer()
            val rendered = (0 until refreshHz * 10).count {
                pacer.shouldRender(it * 1_000_000_000L / refreshHz, warningOnly = true)
            }
            assertEquals("Refresh rate: $refreshHz Hz", 150, rendered)
        }
    }

    @Test fun newInteractionDoesNotWaitForTheNextWarningDeadline() {
        val pacer = CarFramePacer()
        assertTrue(pacer.shouldRender(0L, warningOnly = true))
        assertFalse(pacer.shouldRender(16_666_667L, warningOnly = true))
        assertTrue(pacer.shouldRender(16_666_667L, warningOnly = false))
        assertFalse(pacer.shouldRender(33_333_334L))
        assertTrue(pacer.shouldRender(50_000_000L))
    }

    @Test fun settlingToWarningsUsesTheSlowerDeadlineWithoutAnExtraFastFrame() {
        val pacer = CarFramePacer()
        assertTrue(pacer.shouldRender(0L))
        assertTrue(pacer.shouldRender(33_333_333L))
        assertFalse(pacer.shouldRender(66_666_666L, warningOnly = true))
        assertTrue(pacer.shouldRender(100_000_000L, warningOnly = true))
    }

    @Test fun repeatedRequestsCoalesceAndOnlySubmittedFramesConsumeTheBudget() {
        val pacer = CarFramePacer()
        pacer.requestFrames(6)
        pacer.requestFrames(4)
        assertEquals(6, pacer.pendingFrames)
        repeat(100) { pacer.onFrameResult(rendered = false) }
        assertEquals(6, pacer.pendingFrames)
        repeat(6) { pacer.onFrameResult(rendered = true) }
        assertEquals(0, pacer.pendingFrames)
    }

    @Test fun aSkippedFinalAnimationPoseRemainsPendingEvenAfterTheInitialBudgetWasUsed() {
        val pacer = CarFramePacer()
        repeat(4) { pacer.onFrameResult(rendered = true) }
        assertEquals(0, pacer.pendingFrames)
        pacer.onFrameResult(rendered = false)
        assertEquals(1, pacer.pendingFrames)
        pacer.reset()
        assertEquals(1, pacer.pendingFrames)
        pacer.onFrameResult(rendered = true)
        assertEquals(0, pacer.pendingFrames)
    }
}

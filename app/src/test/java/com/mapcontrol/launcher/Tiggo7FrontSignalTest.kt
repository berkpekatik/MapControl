package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class Tiggo7FrontSignalTest {
    @Test fun signalStartsAtTheGrilleAndFillsTowardTheOutside() {
        val first = (0 until 7).map { Tiggo7FrontSignal.level(0.04f, it) }
        assertTrue(first.first() > 0f)
        assertTrue(first.drop(1).all { it == 0f })
        val middle = (0 until 7).map { Tiggo7FrontSignal.level(0.16f, it) }
        assertTrue(middle.first() == 1f)
        assertTrue(middle.any { it > 0f && it < 1f })
        assertEquals(0f, middle.last(), 0f)
    }

    @Test fun allSevenSegmentsHoldThenGoDarkTogether() {
        for (i in 0 until 7) {
            assertEquals(1f, Tiggo7FrontSignal.level(0.40f, i), 0f)
            assertTrue(Tiggo7FrontSignal.level(0.63f, i) in 0.49f..0.51f)
            assertEquals(0f, Tiggo7FrontSignal.level(0.80f, i), 0f)
        }
    }

    @Test fun noOuterSegmentLightsBeforeAnInnerSegmentAcrossTheWholeCycle() {
        for (frame in 0..1000) {
            val levels = (0 until 7).map { Tiggo7FrontSignal.level(frame / 1000f, it) }
            assertTrue(levels.all { it in 0f..1f })
            assertTrue(levels.zipWithNext().all { (inside, outside) -> inside >= outside })
        }
    }
}

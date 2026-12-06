package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class RoofPartialMotionTest {
    @Test fun partialShadePositionsNeverBecomeFullClose() {
        for (target in listOf(0.25f, 0.5f, 0.75f)) {
            val shade = RoofFollower(); val glass = RoofFollower()
            val open = RoofState(shade = 1f)
            RoofFeed.apply(shade, glass, null, open, false, 0)
            val partial = RoofState(shade = target)
            RoofFeed.apply(shade, glass, open, partial, true, 100)
            for (t in 100L..2100L step 16) {
                assertTrue(shade.at(t) >= target - 0.0001f)
            }
            assertEquals(target, shade.at(3000), 0.0001f)
            assertFalse(shade.active(3000))
        }
    }
    @Test fun closingTracksRealTravelTimeAndFreezesAtHalf() {
        val tracker = RoofTracker()
        val shade = RoofFollower(); val glass = RoofFollower()
        var previous = tracker.update(5, 1, 2, 0, false, 0)
        RoofFeed.apply(shade, glass, null, previous, false, 0)
        var state = tracker.update(4, 1, 2, 0, false, 100)
        RoofFeed.apply(shade, glass, previous, state, true, 100)
        previous = state
        for (t in 100L..6850L step 16) shade.at(t)
        assertTrue(shade.at(6850) in 0.45f..0.60f)
        state = tracker.update(3, 1, 2, 0, false, 6850)
        RoofFeed.apply(shade, glass, previous, state, true, 6850)
        assertEquals(0.5f, shade.at(8000), 0.0001f)
        assertEquals(0.5f, shade.at(20000), 0.0001f)
    }
}

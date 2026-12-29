package com.mapcontrol.nav

import com.mapcontrol.launcher.NavManeuver.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassTurnStabilityTest {
    private val stability = GlassTurnStability()
    private val step = GlassTurnStability.Step("feed", "Atatürk Cd.", 300)

    @Test fun singleEmptyUpdateDoesNotFlashStraightBetweenRightTurns() {
        stability.update(0, step, RIGHT, 5_000)
        assertEquals(RIGHT, stability.update(1_000, step.copy(meters = 280), UNKNOWN, 5_000)?.turn)
        assertEquals(RIGHT, stability.update(2_000, step.copy(meters = 260), RIGHT, 5_000)?.turn)
        assertEquals(LEFT, stability.update(2_020, step.copy(meters = 260), LEFT, 5_000)?.turn)
    }

    @Test fun repeatedMissingUpdatesCannotKeepTheOldDirectionAlive() {
        stability.update(0, step, LEFT, 5_000)
        for (now in 1_000L..2_200L step 100) {
            assertEquals(GlassTurnStability.Display(LEFT, 2_250), stability.update(now, step, UNKNOWN, 5_000))
        }
        assertEquals(UNKNOWN, stability.update(2_250, step, UNKNOWN, 5_000)?.turn)
        assertNull(stability.update(7_250, step, UNKNOWN, 0))
    }

    @Test fun asynchronousIconHasABoundedWait() {
        stability.update(0, step, LEFT, 5_000)
        assertEquals(LEFT, stability.update(100, step, null, 4_900, pending = true)?.turn)
        assertEquals(LEFT, stability.update(340, step, null, 4_660, pending = true)?.turn)
        assertNull(stability.update(350, step, null, 4_650, pending = true))
        assertEquals(RIGHT, stability.update(400, step, RIGHT, 4_900)?.turn)
    }

    @Test fun noCarryAcrossStepsConflictsOrExpiration() {
        for (next in listOf(step.copy(source = "new"), step.copy(road = "A"), step.copy(meters = 310), step.copy(meters = 10))) {
            stability.update(0, step, RIGHT, 5_000)
            assertEquals(UNKNOWN, stability.update(5, next, UNKNOWN, 5_000)?.turn)
        }
        stability.update(0, step, RIGHT, 50)
        assertEquals(50L, stability.update(20, step, UNKNOWN, 5_000)?.until)
        assertEquals(UNKNOWN, stability.update(50, step, UNKNOWN, 5_000)?.turn)
        stability.update(100, step, LEFT, 5_000)
        assertNull(stability.update(110, step, null, 5_000))
        assertEquals(UNKNOWN, stability.update(120, step, UNKNOWN, 5_000)?.turn)
        assertNull(stability.update(130, step.copy(meters = 0), UNKNOWN, 5_000))
        assertNull(stability.update(150, null, UNKNOWN, 5_000))
    }
}

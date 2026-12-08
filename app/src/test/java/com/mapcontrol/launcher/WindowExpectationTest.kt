package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowExpectationTest {
    private val lf = BodyPart.WINDOW_LF
    private val rf = BodyPart.WINDOW_RF

    @Test fun closingShowsClosedAtOnceAndFollowsTheCarAfterArrival() {
        val e = WindowExpectation()
        e.expect(mapOf(lf to false), 0L)
        assertEquals(mapOf(lf to false, rf to true), e.apply(mapOf(lf to true, rf to true), 1_000L))
        assertEquals(mapOf(lf to false), e.apply(mapOf(lf to false), 5_000L))
        // Hedefe varıldı: sonraki okuma (ör. fiziksel düğmeyle yeniden açma) olduğu gibi.
        assertEquals(mapOf(lf to true), e.apply(mapOf(lf to true), 6_000L))
    }

    @Test fun refusedCommandFallsBackToTheRealReading() {
        val e = WindowExpectation()
        e.expect(mapOf(lf to true), 0L)
        assertEquals(mapOf(lf to true), e.apply(mapOf(lf to false), WindowExpectation.HOLD_MS - 1))
        assertEquals(mapOf(lf to false), e.apply(mapOf(lf to false), WindowExpectation.HOLD_MS))
    }

    @Test fun unreadableWindowIsNeverInvented() {
        val e = WindowExpectation()
        e.expect(mapOf(lf to true), 0L)
        assertEquals(emptyMap<BodyPart, Boolean>(), e.apply(emptyMap(), 100L))
    }

    @Test fun commandsMapToTheWindowsTheyMove() {
        assertEquals(mapOf(2 to true), GlassLogic.expectedWindows(GlassAction.WINDOW_OPEN, 2))
        assertEquals((0..3).associateWith { false }, GlassLogic.expectedWindows(GlassAction.ALL_CLOSE, 0))
        assertEquals(emptyMap<Int, Boolean>(), GlassLogic.expectedWindows(GlassAction.SHADE_OPEN, 0))
    }
}

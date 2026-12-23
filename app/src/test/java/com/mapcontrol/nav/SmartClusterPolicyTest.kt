package com.mapcontrol.nav

import com.mapcontrol.nav.SmartClusterPolicy.Action.CLOSE
import com.mapcontrol.nav.SmartClusterPolicy.Action.NONE
import com.mapcontrol.nav.SmartClusterPolicy.Action.OPEN
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartClusterPolicyTest {

    private val policy = SmartClusterPolicy()
    private var now = 0L
    private var applies = true
    private var ready = true
    private var route: Boolean? = false
    private var open = false

    private fun at(ms: Long): SmartClusterPolicy.Action {
        now = ms
        val action = policy.evaluate(now, applies, ready, route, open)
        val wake = policy.wakeAtMs
        assertTrue("wakeAt=$wake now=$now", wake == null || wake > now)
        return action
    }

    /** Rota başlar, istek gider, yansıtma açılır. */
    private fun openByRoute() {
        route = true
        assertEquals(OPEN, at(1_000))
        open = true
        assertEquals(NONE, at(2_000))
    }

    @Test
    fun routeStartOpensOnce() {
        assertEquals(NONE, at(0))
        route = true
        assertEquals(OPEN, at(1_000))
        assertEquals(NONE, at(1_001))
        assertEquals(11_000L, policy.wakeAtMs)
    }

    @Test
    fun routeEndClosesAfterHoldAndOnlyOnce() {
        openByRoute()
        route = false
        assertEquals(NONE, at(10_000))
        assertEquals(15_000L, policy.wakeAtMs)
        assertEquals(NONE, at(14_999))
        assertEquals(CLOSE, at(15_000))
        assertEquals(NONE, at(16_000))
        assertNull(policy.wakeAtMs)
        open = false
        assertEquals(NONE, at(17_000))
        route = true
        assertEquals(OPEN, at(18_000))
    }

    @Test
    fun rerouteBlipDoesNotClose() {
        openByRoute()
        route = false
        assertEquals(NONE, at(10_000))
        route = true
        assertEquals(NONE, at(13_000))
        route = false
        assertEquals(NONE, at(14_000))
        assertEquals(NONE, at(18_999))
        assertEquals(CLOSE, at(19_000))
    }

    @Test
    fun unknownRouteDecidesNothingAndCancelsHold() {
        route = null
        assertEquals(NONE, at(0))
        openByRoute()
        route = false
        assertEquals(NONE, at(10_000))
        route = null
        assertEquals(NONE, at(12_000))
        assertNull(policy.wakeAtMs)
        assertEquals(NONE, at(30_000))
        route = false
        assertEquals(NONE, at(31_000))
        assertEquals(CLOSE, at(36_000))
    }

    @Test
    fun doesNotApplyResetsAndLeavesProjectionAlone() {
        openByRoute()
        applies = false
        route = false
        assertEquals(NONE, at(10_000))
        assertEquals(NONE, at(30_000))
        assertNull(policy.wakeAtMs)
        applies = true
        assertEquals(NONE, at(31_000))
        assertEquals("sahiplik sıfırlandı", NONE, at(40_000))
    }

    @Test
    fun manualProjectionIsNotClosed() {
        open = true
        route = true
        assertEquals(NONE, at(0))
        route = false
        assertEquals(NONE, at(1_000))
        assertEquals(NONE, at(20_000))
    }

    @Test
    fun manualOpenWhileRouteOffIsNotClosed() {
        assertEquals(NONE, at(0))
        open = true
        assertEquals(NONE, at(1_000))
        assertEquals(NONE, at(20_000))
    }

    @Test
    fun adoptedProjectionIsClosedAfterRoute() {
        open = true
        route = true
        policy.adoptOpen()
        assertEquals(NONE, at(0))
        route = false
        assertEquals(NONE, at(1_000))
        assertEquals(CLOSE, at(6_000))
    }

    @Test
    fun driverCloseStaysClosedUntilRouteEnds() {
        openByRoute()
        open = false
        assertEquals(NONE, at(10_000))
        assertEquals(NONE, at(60_000))
        route = false // yeniden rota hesaplama titremesi
        assertEquals(NONE, at(61_000))
        route = true
        assertEquals(NONE, at(63_000))
        route = false
        assertEquals(NONE, at(70_000))
        assertEquals(NONE, at(75_000))
        route = true
        assertEquals(OPEN, at(76_000))
    }

    @Test
    fun driverCloseDuringBlipCountsAsSameRoute() {
        openByRoute()
        route = false
        assertEquals(NONE, at(10_000))
        open = false
        assertEquals(NONE, at(11_000))
        route = true
        assertEquals(NONE, at(12_000))
    }

    @Test
    fun driverCloseOfOwnManualProjectionAlsoBlocks() {
        open = true
        route = true
        assertEquals(NONE, at(0))
        open = false
        assertEquals(NONE, at(1_000))
        assertEquals(NONE, at(20_000))
    }

    @Test
    fun closedWithoutRouteDoesNotBlock() {
        open = true
        assertEquals(NONE, at(0))
        open = false
        assertEquals(NONE, at(1_000))
        route = true
        assertEquals(OPEN, at(2_000))
    }

    @Test
    fun manualReopenAfterDriverCloseStaysDrivers() {
        openByRoute()
        open = false
        assertEquals(NONE, at(10_000))
        open = true
        assertEquals(NONE, at(11_000))
        route = false
        assertEquals(NONE, at(12_000))
        assertEquals(NONE, at(30_000))
    }

    @Test
    fun failedRequestRetriesThreeTimes() {
        route = true
        assertEquals(OPEN, at(0))
        assertEquals(NONE, at(9_999))
        assertEquals(OPEN, at(10_000))
        assertEquals(OPEN, at(20_000))
        assertEquals(NONE, at(30_000))
        assertNull(policy.wakeAtMs)
        assertEquals(NONE, at(90_000))
        route = false
        assertEquals(NONE, at(91_000))
        assertEquals(NONE, at(96_000))
        route = true
        assertEquals(OPEN, at(97_000))
    }

    @Test
    fun routeEndCancelsPendingRequestAndNextRouteOpens() {
        route = true
        assertEquals(OPEN, at(0))
        route = false
        assertEquals(NONE, at(1_000))
        assertEquals(CLOSE, at(6_000))
        assertEquals(NONE, at(7_000))
        route = true
        assertEquals(OPEN, at(8_000))
    }

    @Test
    fun notReadyNeverOpensOrCloses() {
        ready = false
        route = true
        assertEquals(NONE, at(0))
        ready = true
        assertEquals(OPEN, at(1_000))
        open = true
        assertEquals(NONE, at(2_000))
        ready = false
        route = false
        assertEquals(NONE, at(3_000))
        assertEquals(NONE, at(30_000))
        assertNull(policy.wakeAtMs)
    }

    @Test
    fun notReadyKeepsOwnershipAndRestartsHold() {
        openByRoute()
        route = false
        assertEquals(NONE, at(10_000))
        ready = false
        assertEquals(NONE, at(12_000))
        ready = true
        assertEquals(NONE, at(20_000))
        assertEquals(CLOSE, at(25_000))
    }

    @Test
    fun notReadyClearsRequestAndDriverClosed() {
        openByRoute()
        open = false
        assertEquals(NONE, at(10_000))
        ready = false
        assertEquals(NONE, at(11_000))
        ready = true
        assertEquals(OPEN, at(12_000))
    }

    @Test
    fun routeRestartingBeforeOurCloseIsSeenReopens() {
        openByRoute()
        route = false
        assertEquals(NONE, at(10_000))
        assertEquals(CLOSE, at(15_000))
        route = true
        assertEquals(NONE, at(15_100))
        open = false
        assertEquals(OPEN, at(15_200))
    }

    @Test
    fun adoptWithoutRouteDoesNotCloseUntilNextRouteEnds() {
        open = true
        policy.adoptOpen()
        assertEquals(NONE, at(0))
        assertEquals(NONE, at(5_000))
        assertEquals(NONE, at(60_000))
        route = true
        assertEquals(NONE, at(61_000))
        route = false
        assertEquals(NONE, at(62_000))
        assertEquals(CLOSE, at(67_000))
    }

    @Test
    fun driverCloseWhileOpeningStaysClosedUntilNextRoute() {
        route = true
        assertEquals(OPEN, at(0))
        policy.driverClose()
        assertEquals(NONE, at(500))
        assertNull(policy.wakeAtMs)
        assertEquals(NONE, at(10_000))
        assertEquals(NONE, at(30_000))
        route = false
        assertEquals(NONE, at(31_000))
        assertEquals(NONE, at(36_000))
        route = true
        assertEquals(OPEN, at(37_000))
    }

    @Test
    fun driverCloseWithoutRouteDoesNotBlock() {
        assertEquals(NONE, at(0))
        policy.driverClose()
        route = true
        assertEquals(OPEN, at(1_000))
    }

    @Test
    fun longUnknownThenRouteNeitherOpensNorCloses() {
        openByRoute()
        route = null
        assertEquals(NONE, at(10_000))
        assertEquals(NONE, at(610_000))
        route = true
        assertEquals(NONE, at(611_000))
    }

    @Test
    fun longUnknownKeepsDriverClosed() {
        openByRoute()
        open = false
        assertEquals(NONE, at(10_000))
        route = null
        assertEquals(NONE, at(11_000))
        assertEquals(NONE, at(611_000))
        route = true
        assertEquals(NONE, at(612_000))
    }

    private val tracker = GuidanceTracker()

    /** Rehberlik bildirimi gelir ve rota yansıtmayı açar. */
    private fun openByNotification(vararg keys: String) {
        keys.forEach { route = tracker.posted(it, guidance = true, readable = true, navigation = true) }
        assertEquals(OPEN, at(1_000))
        open = true
        assertEquals(NONE, at(2_000))
    }

    @Test
    fun unreadableRepostAfterRemovalDoesNotClose() {
        openByNotification("nav")
        route = tracker.removed("nav")
        assertEquals(NONE, at(10_000))
        route = tracker.posted("nav", guidance = true, readable = false, navigation = true)
        assertEquals(NONE, at(10_500))
        assertEquals(NONE, at(15_001))
        assertEquals(NONE, at(70_500))
        route = tracker.posted("nav", guidance = true, readable = true, navigation = true)
        assertEquals(NONE, at(71_000))
        assertEquals(NONE, at(90_000))
    }

    @Test
    fun removingOneOfTwoNotificationsDoesNotClose() {
        openByNotification("a", "b")
        route = tracker.removed("b")
        assertEquals(NONE, at(10_000))
        assertEquals(NONE, at(60_000))
    }

    @Test
    fun removingBothNotificationsClosesOnce() {
        openByNotification("a", "b")
        route = tracker.removed("a")
        assertEquals(NONE, at(10_000))
        route = tracker.removed("b")
        assertEquals(NONE, at(11_000))
        assertEquals(NONE, at(15_999))
        assertEquals(CLOSE, at(16_000))
        open = false
        assertEquals(NONE, at(17_000))
        assertEquals(NONE, at(60_000))
    }
}

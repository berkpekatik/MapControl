package com.mapcontrol.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GuidanceTrackerTest {

    private val tracker = GuidanceTracker()

    private fun start(key: String = "nav") = assertEquals(true, tracker.posted(key, guidance = true, readable = true))

    @Test
    fun readableGuidanceStartsRoute() {
        start()
    }

    @Test
    fun unrelatedNotificationsDoNotChangeResult() {
        assertNull(tracker.posted("traffic", guidance = false, readable = true))
        assertNull(tracker.posted("download", guidance = true, readable = false))
        assertNull(tracker.removed("traffic"))
        start()
        assertEquals(true, tracker.posted("traffic", guidance = false, readable = true))
        assertEquals(true, tracker.removed("traffic"))
    }

    @Test
    fun unreadableTrackedNotificationIsUnknown() {
        start()
        assertNull(tracker.posted("nav", guidance = true, readable = false))
    }

    @Test
    fun unreadableThenReadableAgain() {
        start()
        assertNull(tracker.posted("nav", guidance = true, readable = false))
        start()
    }

    @Test
    fun removingTrackedNotificationEndsRoute() {
        start()
        assertEquals(false, tracker.removed("nav"))
    }

    @Test
    fun unreadableRepostOfRemovedNavigationIsUnknown() {
        start()
        assertEquals(false, tracker.removed("nav"))
        assertNull(tracker.posted("nav", guidance = true, readable = false, navigation = true))
        start()
    }

    @Test
    fun removingOneOfTwoRoutesKeepsTheOther() {
        start("a")
        start("b")
        assertEquals(true, tracker.removed("b"))
        assertEquals(false, tracker.removed("a"))
    }

    @Test
    fun removingReadableKeepsUnreadableOneUnknown() {
        start("a")
        start("b")
        assertEquals(true, tracker.posted("a", guidance = true, readable = false))
        assertNull(tracker.removed("b"))
    }

    @Test
    fun trackedNotificationThatStopsBeingGuidanceEndsRoute() {
        start()
        assertEquals(false, tracker.posted("nav", guidance = false, readable = true))
    }

    @Test
    fun foreignOngoingNeverReadIsIgnored() {
        assertNull(tracker.posted("share", guidance = true, readable = false))
        start()
        assertEquals(true, tracker.posted("share", guidance = true, readable = false))
        assertEquals(false, tracker.removed("nav"))
    }

    @Test
    fun removingWhileUnreadableEndsRoute() {
        start()
        assertNull(tracker.posted("nav", guidance = true, readable = false))
        assertEquals(false, tracker.removed("nav"))
    }

    private fun note(key: String, readable: Boolean = true, guidance: Boolean = true, navigation: Boolean = false) =
        GuidanceTracker.Note(key, guidance, readable, navigation)

    private fun scan(vararg notes: GuidanceTracker.Note) = tracker.scanned(notes.toList())

    @Test
    fun scanWithReadableGuidanceIsTrueAndTracksIt() {
        assertEquals(true, scan(note("traffic", guidance = false), note("nav")))
        assertEquals(false, tracker.removed("nav"))
    }

    @Test
    fun scanKeepsAllReadableRoutes() {
        start()
        assertEquals(true, scan(note("other"), note("nav")))
        assertEquals(true, tracker.removed("other"))
        assertEquals(false, tracker.removed("nav"))
    }

    @Test
    fun scanWithOnlyUnreadableStandingKeyIsUnknown() {
        start()
        assertNull(scan(note("nav", readable = false)))
        assertEquals(false, tracker.removed("nav"))
    }

    @Test
    fun scanAddsUnreadableNavigationButNotForeignOngoing() {
        assertEquals(false, scan(note("share", readable = false)))
        assertNull(scan(note("share", readable = false), note("nav", readable = false, navigation = true)))
    }

    @Test
    fun scanDropsMissingAndNoLongerGuidance() {
        assertEquals(false, scan(note("traffic", guidance = false)))
        start()
        assertEquals(false, scan())
        start()
        assertEquals(false, scan(note("nav", guidance = false)))
    }

    @Test
    fun disconnectMakesTrueUnknownAndKeepsFalse() {
        assertNull(tracker.disconnected())
        start()
        assertNull(tracker.disconnected())
        assertEquals(false, tracker.removed("nav"))
        assertEquals(false, tracker.disconnected())
    }

    @Test
    fun scanAfterReconnectRemembersStandingRoute() {
        start()
        assertNull(tracker.disconnected())
        assertNull(scan(note("nav", readable = false)))
        assertEquals(true, scan(note("nav")))
    }
}

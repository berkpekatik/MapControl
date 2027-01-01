package com.mapcontrol.nav

import com.mapcontrol.launcher.NavDistance
import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavigationSource
import com.mapcontrol.launcher.NavigationState
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeNavSessionTest {
    private var now = 0L
    private val log = mutableListOf<String>()
    private val pending = PendingTasks()
    private val session = ThemeNavSession(
        ThemeNavSender(RecordingThemeTransport(log), false, {}, { true }, pending::later),
    ) { now }

    private fun notification(
        pkg: String = NavigationSource.GOOGLE_MAPS,
        maneuver: NavManeuver = NavManeuver.RIGHT,
        meters: Int = 300,
        minutes: Int? = 12,
        arrival: String? = "23:16",
    ) = mapOf(
        pkg to NavigationState(
            active = true, maneuver = maneuver, distance = NavDistance(meters.toString(), "m", meters),
            street = "D6", arrivalTime = arrival, remainingMinutes = minutes, sourcePackage = pkg, updatedAtMs = 1L,
        ),
    )

    private fun screen(distance: String = "150") = YandexNavSnapshot(
        true, distance, "m", "D6", null, "23:16", "12 dk", null, null, null,
    )

    private fun texts() = log.filter { it.startsWith("text ") }

    @Test fun offByDefaultNothingReachesTheCar() {
        session.onRoutes(notification())
        session.onYandex(screen(), null)
        session.setSources(google = false, yandex = false)
        assertEquals(emptyList<String>(), log)
    }

    @Test fun byDefaultTheArrowStaysPlain() {
        session.setSources(google = true, yandex = true)
        session.onRoutes(notification())
        assertEquals(listOf("text 3|300 m|12 dk · 23:16|D6"), texts())
    }

    @Test fun switchingApproachOffSendsTheSameRouteWithThePlainArrow() {
        session.setSources(google = true, yandex = true, approach = true)
        session.onRoutes(notification())
        log.clear()
        session.setSources(google = true, yandex = true, approach = false)
        assertEquals(listOf("text 3|300 m|12 dk · 23:16|D6"), texts())
    }

    @Test fun unknownTurnIsZeroWithApproachToo() {
        session.setSources(google = true, yandex = true, approach = true)
        session.onRoutes(notification(maneuver = NavManeuver.UNKNOWN))
        assertEquals("text 0|300 m|12 dk · 23:16|D6", texts().last())
    }

    @Test fun routeIsSentWhenSwitchedOn() {
        session.setSources(google = true, yandex = true, approach = true)
        session.onRoutes(notification())
        // 3 (sağ) + 32 × 3 (300 m içinde)
        assertEquals(listOf("text 99|300 m|12 dk · 23:16|D6"), texts())
    }

    @Test fun routeEndClearsTheGauge() {
        session.setSources(google = true, yandex = true)
        session.onRoutes(notification())
        log.clear()
        session.onRoutes(emptyMap())
        assertEquals(themeBlankSet, log)
        pending.run()
        assertEquals(themeBlankSet + themeEndSet, log)
    }

    @Test fun switchingOffClearsTheGaugeAndIgnoresLaterRoutes() {
        session.setSources(google = true, yandex = true)
        session.onRoutes(notification())
        log.clear()
        session.setSources(google = false, yandex = false)
        session.onRoutes(notification(meters = 100))
        assertEquals(themeBlankSet, log)
        pending.run()
        assertEquals(themeBlankSet + themeEndSet, log)
    }

    @Test fun unknownTurnDoesNotKeepThePreviousArrow() {
        session.setSources(google = true, yandex = true)
        session.onRoutes(notification())
        session.onRoutes(notification(maneuver = NavManeuver.UNKNOWN, meters = 280))
        assertEquals("text 0|280 m|12 dk · 23:16|D6", texts().last())
    }

    @Test fun tripTimeMissingForAMomentIsKeptButNotForLong() {
        session.setSources(google = true, yandex = true, approach = true)
        session.onRoutes(notification())
        now = 1_000
        session.onRoutes(notification(meters = 290, minutes = null, arrival = null))
        assertEquals("text 99|290 m|12 dk · 23:16|D6", texts().last())
        now = 12_000
        session.onRoutes(notification(meters = 280, minutes = null, arrival = null))
        assertEquals("text 99|280 m||D6", texts().last())
    }

    @Test fun yandexFeedSuppliesTheArrowTheNotificationLacks() {
        session.setSources(google = true, yandex = true, approach = true)
        session.onRoutes(
            notification(NavigationSource.YANDEX_MAPS, NavManeuver.UNKNOWN, 150, minutes = null, arrival = null),
        )
        session.onYandex(screen(), YandexClusterFeed.Frame(screen(), NavManeuver.LEFT, 0L))
        // 2 (sol) + 32 × 5 (150 m içinde)
        assertEquals("text 162|150 m|12 dk · 23:16|D6", texts().last())
    }

    @Test fun yandexScreenAloneShowsDistanceButNoArrow() {
        session.setSources(google = true, yandex = true)
        session.onYandex(screen(), null)
        assertEquals("text 0|150 m|12 dk · 23:16|D6", texts().last())
    }

    /** Yayın göbeğin türünü çevirmez; çıkış numarası varsa dönüş göbektir. */
    @Test fun yandexRoundaboutShowsTheRoundaboutArrow() {
        val roundabout = YandexNavSnapshot(
            true, "150", "m", "D6", null, "23:16", "12 dk", null, null, null, 2,
        )
        session.setSources(google = false, yandex = true)
        session.onYandex(roundabout, YandexClusterFeed.Frame(roundabout, null, 0L))
        assertEquals("text 11|150 m|12 dk · 23:16|D6", texts().last())
        log.clear()
        session.onYandex(screen(), null)
        session.onYandex(roundabout, null)
        assertEquals("text 11|150 m|12 dk · 23:16|D6", texts().last())
    }

    /** Ekranda bir önceki adımdan kalan çıkış numarası, yayındaki dönüşü göbek yapmaz. */
    @Test fun staleExitNumberOnScreenIsNotARoundabout() {
        val stale = YandexNavSnapshot(true, "150", "m", "D6", null, "23:16", "12 dk", null, null, null, 2)
        session.setSources(google = false, yandex = true)
        session.onYandex(stale, YandexClusterFeed.Frame(screen(), NavManeuver.RIGHT, 0L))
        assertEquals("text 0|150 m|12 dk · 23:16|D6", texts().last())
    }

    @Test fun feedArrowOfAnotherStepIsNotUsed() {
        session.setSources(google = true, yandex = true)
        session.onYandex(screen("150"), YandexClusterFeed.Frame(screen("900"), NavManeuver.LEFT, 0L))
        assertEquals("text 0|150 m|12 dk · 23:16|D6", texts().last())
    }

    @Test fun projectionOpeningSendsTheCurrentRouteAgain() {
        session.setSources(google = true, yandex = true, approach = true)
        session.onRoutes(notification())
        log.clear()
        session.resend()
        assertEquals(
            listOf("guidance true", "text 99|300 m|12 dk · 23:16|D6", "mode true", "numeric 3|300|D6"), log,
        )
    }

    @Test fun resendWithoutARouteOrWhenOffSendsNothing() {
        session.resend()
        session.setSources(google = true, yandex = true)
        session.resend()
        assertEquals(emptyList<String>(), log)
    }

    @Test fun onlyYandexSelectedNeverSendsTheGoogleRoute() {
        session.setSources(google = false, yandex = true)
        session.onRoutes(notification())
        assertEquals(emptyList<String>(), log)
    }

    @Test fun onlyGoogleSelectedNeverSendsYandex() {
        session.setSources(google = true, yandex = false)
        session.onRoutes(notification(NavigationSource.YANDEX_MAPS))
        session.onRoutes(notification(NavigationSource.YANDEX_NAVI))
        session.onYandex(screen(), YandexClusterFeed.Frame(screen(), NavManeuver.LEFT, 0L))
        assertEquals(emptyList<String>(), log)
    }

    @Test fun deselectingTheShownAppSwitchesToTheOtherRoute() {
        session.setSources(google = true, yandex = true, approach = true)
        session.onRoutes(
            notification(NavigationSource.YANDEX_NAVI, NavManeuver.RIGHT, 500, 30, "23:40") + notification(),
        )
        // Eşit zamanda ilk (Yandex) kayıt gösterilir.
        assertEquals("text 35|500 m|30 dk · 23:40|D6", texts().last())
        session.setSources(google = true, yandex = false, approach = true)
        assertEquals("text 99|300 m|12 dk · 23:16|D6", texts().last())
    }

    @Test fun deselectingTheShownAppWithoutAnotherRouteClears() {
        session.setSources(google = true, yandex = true)
        session.onYandex(screen(), null)
        log.clear()
        session.setSources(google = true, yandex = false)
        assertEquals(themeBlankSet, log)
        pending.run()
        assertEquals(themeBlankSet + themeEndSet, log)
    }

    @Test fun yandexRouteEndingOnScreenClears() {
        session.setSources(google = true, yandex = true)
        session.onYandex(screen(), null)
        log.clear()
        session.onYandex(YandexNavSnapshot.inactive(), null)
        assertEquals(themeBlankSet, log)
        pending.run()
        assertEquals(themeBlankSet + themeEndSet, log)
    }
}

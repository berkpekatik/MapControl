package com.mapcontrol.nav

import com.mapcontrol.launcher.NavDistance
import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavigationSource
import com.mapcontrol.launcher.NavigationState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Göstergenin davranışı: her iletinin son değerini saklar, 100 ms'de bir bakar; yalnız harita göstergedeyse ve
 * durum 3 ise seçili kartı ekrana yazar. Yoksa ekranda son yazdığı kalır.
 */
private class FakeGauge : ThemeNavTransport {
    data class Screen(val arrow: Int = 0, val distance: String = "", val trip: String = "", val road: String = "")

    var mapShown = true
    var screen = Screen()
    var status = 0
    var textSelected = false
    var sent = 0
    private var text = Screen()
    private var numeric = Screen()
    private var now = 0L
    private val tasks = mutableListOf<Pair<Long, () -> Unit>>()

    override fun guidance(active: Boolean) { sent++; status = if (active) 3 else 0 }
    override fun textCard(arrow: Int, distance: String, trip: String, road: String) {
        sent++
        text = Screen(arrow, distance, trip, road)
    }
    override fun cardMode(text: Boolean) { sent++; textSelected = text }
    override fun numericCard(arrow: Int, meters: Int, road: String) {
        sent++
        numeric = Screen(arrow, if (meters > 0) "$meters m" else "", "", road)
    }

    fun later(delay: Long, task: () -> Unit) { tasks += now + delay to task }

    fun advance(ms: Long) {
        repeat(ms.toInt()) {
            now++
            while (true) {
                val due = tasks.filter { it.first <= now }.minByOrNull { it.first } ?: break
                tasks.remove(due)
                due.second()
            }
            if (now % 100 == 0L && mapShown && status == 3) {
                // Kalan süre yazısı yalnız yazılı kartta yazılır.
                screen = if (textSelected) text else numeric.copy(trip = screen.trip)
            }
        }
    }

    /** Bekleyen işler çalışmadan unutulur: süreç öldü. */
    fun killProcess() = tasks.clear()
}

class ThemeNavGaugeTest {
    private val gauge = FakeGauge()
    private val blank = FakeGauge.Screen()
    private val shown = FakeGauge.Screen(3, "300 m", "12 dk · 23:16", "D6")
    /** Uygulamanın "harita göstergede" bildiği; göstergenin gerçeğinden ayrılabilir. */
    private var projected = true
    private var session = session(owned = false)

    private fun session(owned: Boolean) = ThemeNavSession(
        ThemeNavSender(gauge, owned, {}, { projected }, gauge::later),
    ) { 0L }.apply { setSources(google = true, yandex = true) }

    private fun route() = mapOf(
        NavigationSource.GOOGLE_MAPS to NavigationState(
            active = true, maneuver = NavManeuver.RIGHT, distance = NavDistance("300", "m", 300), street = "D6",
            arrivalTime = "23:16", remainingMinutes = 12, sourcePackage = NavigationSource.GOOGLE_MAPS,
            updatedAtMs = 1L,
        ),
    )

    private fun start() {
        session.onRoutes(route())
        gauge.advance(150)
        assertEquals(shown, gauge.screen)
    }

    private fun closeMap() {
        gauge.mapShown = false
        projected = false
    }

    /** Yöneticinin sırası: önce silinmemiş kalıntı, 1,5 sn sonra o anki kare. */
    private fun openMap() {
        gauge.mapShown = true
        projected = true
        session.onProjectionOpened()
        gauge.later(1_500) { session.resend() }
    }

    @Test fun routeEndBlanksTheScreenThenGoesIdle() {
        start()
        session.onRoutes(emptyMap())
        gauge.advance(2_000)
        assertEquals(blank, gauge.screen)
        assertEquals(0, gauge.status)
    }

    @Test fun routeEndedWhileTheMapWasClosedIsBlankWhenItReopens() {
        start()
        closeMap()
        session.onRoutes(emptyMap())
        gauge.advance(5_000)
        openMap()
        gauge.advance(200)
        assertEquals(blank, gauge.screen)
        gauge.advance(2_000)
        assertEquals(blank, gauge.screen)
        assertEquals(0, gauge.status)
    }

    @Test fun mapClosedDuringTheWaitIsBlankWhenItReopens() {
        start()
        session.onRoutes(emptyMap())
        gauge.advance(20)
        closeMap()
        gauge.advance(2_000)
        assertEquals(shown, gauge.screen)
        openMap()
        gauge.advance(2_000)
        assertEquals(blank, gauge.screen)
    }

    @Test fun cardDesignChangedWhileTheMapWasClosedIsBlankWhenItReopens() {
        start()
        closeMap()
        session.setSources(google = false, yandex = false)
        gauge.advance(2_000)
        openMap()
        gauge.advance(2_000)
        assertEquals(blank, gauge.screen)
        assertEquals(0, gauge.status)
    }

    @Test fun leftoverOfADeadProcessIsBlankedEvenIfTheAppThinksTheMapIsClosed() {
        start()
        gauge.killProcess()
        projected = false
        session = session(owned = true)
        session.onRoutes(emptyMap())
        gauge.advance(2_000)
        assertEquals(blank, gauge.screen)
        assertEquals(0, gauge.status)
    }

    @Test fun newRouteDuringTheWaitStaysOnScreen() {
        start()
        session.onRoutes(emptyMap())
        gauge.advance(200)
        session.onRoutes(route())
        gauge.advance(2_000)
        assertEquals(shown, gauge.screen)
        assertEquals(3, gauge.status)
    }

    @Test fun repeatedNoRouteWhileTheMapIsClosedSendsOnce() {
        start()
        closeMap()
        val before = gauge.sent
        session.onRoutes(emptyMap())
        gauge.advance(1_000)
        val once = gauge.sent
        repeat(9) {
            session.onRoutes(emptyMap())
            gauge.advance(1_000)
        }
        // Boş yazılı ve sayılı kart, sonra durum ve kart kapanışı.
        assertEquals(before + 4, once)
        assertEquals(once, gauge.sent)
    }

    @Test fun openingTheMapWithNothingWrittenSendsNothing() {
        openMap()
        gauge.advance(2_000)
        assertEquals(0, gauge.sent)
    }

    @Test fun openingTheMapDuringARouteKeepsTheArrow() {
        start()
        val before = gauge.sent
        session.onProjectionOpened()
        assertEquals(before, gauge.sent)
        gauge.advance(200)
        assertEquals(shown, gauge.screen)
        assertEquals(3, gauge.status)
    }

    @Test fun processDyingBeforeTheWaitEndsStillBlanksAfterRestart() {
        start()
        closeMap()
        session.onRoutes(emptyMap())
        gauge.advance(100)
        gauge.killProcess()
        session = session(owned = true)
        session.onRoutes(emptyMap())
        gauge.advance(1_000)
        openMap()
        gauge.advance(2_000)
        assertEquals(blank, gauge.screen)
        assertEquals(0, gauge.status)
    }
}

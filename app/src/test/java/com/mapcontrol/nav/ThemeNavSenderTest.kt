package com.mapcontrol.nav

import org.junit.Assert.assertEquals
import org.junit.Test

/** Araca giden olayları sırayla yazıya döker. */
internal class RecordingThemeTransport(private val log: MutableList<String>) : ThemeNavTransport {
    override fun guidance(active: Boolean) { log += "guidance $active" }
    override fun textCard(arrow: Int, distance: String, trip: String, road: String) {
        log += "text $arrow|$distance|$trip|$road"
    }
    override fun cardMode(text: Boolean) { log += "mode $text" }
    override fun numericCard(arrow: Int, meters: Int, road: String) { log += "numeric $arrow|$meters|$road" }
}

/** Rota bitince hemen giden boş kart; kart ve durum zaten açık. */
internal val themeBlankSet = listOf("text 0|||", "numeric 0|0|")

/** Bekleme dolunca: rehberlik ve kart kapanır. */
internal val themeEndSet = listOf("guidance false", "mode false")

/** Hiçbir şeyin gönderilmiş sayılmadığı durumda (yeni süreç) silme. */
internal val themeFullBlankSet = listOf("guidance true", "text 0|||", "mode true", "numeric 0|0|")

/** [ThemeNavSender]'ın beklemeye aldığı işler; [run] süreyi doldurur. */
internal class PendingTasks {
    val delays = mutableListOf<Long>()
    private val tasks = mutableListOf<() -> Unit>()

    fun later(delay: Long, task: () -> Unit) {
        delays += delay
        tasks += task
    }

    fun run() {
        val due = tasks.toList()
        tasks.clear()
        due.forEach { it() }
    }
}

class ThemeNavSenderTest {
    private val log = mutableListOf<String>()

    private val pending = PendingTasks()
    private var projected = true

    private fun sender(owned: Boolean = false) = ThemeNavSender(
        RecordingThemeTransport(log), owned,
        persistOwned = { log += "owned $it" }, projected = { projected }, later = pending::later,
    )

    private fun frame(meters: Int = 900, trip: String = "12 dk · 23:16") = ThemeNavContent(
        arrow = 3, themeArrow = ThemeNavFormat.themeArrow(3, meters), meters = meters,
        distanceText = ThemeNavFormat.distanceText(meters), tripText = trip, road = "D6",
    )

    private val fullSet = listOf(
        "owned true", "guidance true", "text 3|900 m|12 dk · 23:16|D6", "mode true", "numeric 3|900|D6",
    )

    @Test fun firstFrameIsMarkedThenSentInCardOrder() {
        sender().show(frame())
        assertEquals(fullSet, log)
    }

    @Test fun sameFrameIsNotRepeated() {
        val sender = sender()
        sender.show(frame())
        log.clear()
        sender.show(frame())
        assertEquals(emptyList<String>(), log)
    }

    @Test fun metresBeyondOneKilometreResendOnlyTheNumericCard() {
        val sender = sender()
        sender.show(frame(meters = 1_234))
        log.clear()
        sender.show(frame(meters = 1_220))
        assertEquals(listOf("numeric 3|1220|D6"), log)
    }

    @Test fun newTripTimeResendsOnlyTheTextCard() {
        val sender = sender()
        sender.show(frame())
        log.clear()
        sender.show(frame(trip = "11 dk · 23:16"))
        assertEquals(listOf("text 3|900 m|11 dk · 23:16|D6"), log)
    }

    @Test fun clearBlanksFirstThenEndsGuidanceAndReleasesTheMark() {
        val sender = sender()
        sender.show(frame())
        log.clear()
        sender.clear()
        assertEquals(themeBlankSet, log)
        assertEquals(listOf(500L), pending.delays)
        log.clear()
        pending.run()
        assertEquals(themeEndSet + "owned false", log)
    }

    @Test fun nothingWrittenMeansNothingToClear() {
        val sender = sender()
        sender.clear()
        sender.retryClear()
        pending.run()
        assertEquals(emptyList<String>(), log)
    }

    @Test fun clearingAgainWhileWaitingSendsNothingAndKeepsTheDeadline() {
        val sender = sender()
        sender.show(frame())
        sender.clear()
        log.clear()
        sender.clear()
        assertEquals(emptyList<String>(), log)
        assertEquals(1, pending.delays.size)
    }

    @Test fun newRouteWhileWaitingCancelsTheEnd() {
        val sender = sender()
        sender.show(frame())
        sender.clear()
        log.clear()
        sender.show(frame())
        pending.run()
        assertEquals(listOf("text 3|900 m|12 dk · 23:16|D6", "numeric 3|900|D6"), log)
    }

    @Test fun nextRouteAfterClearSendsTheFullSetAgain() {
        val sender = sender()
        sender.show(frame())
        sender.clear()
        pending.run()
        log.clear()
        sender.show(frame())
        assertEquals(fullSet, log)
    }

    @Test fun afterForgetTheSameFrameIsSentAgainWithoutRemarking() {
        val sender = sender()
        sender.show(frame())
        log.clear()
        sender.forget()
        sender.show(frame())
        assertEquals(fullSet.drop(1), log)
    }

    @Test fun forgettingDoesNotLoseTheNeedToClear() {
        val sender = sender()
        sender.show(frame())
        sender.forget()
        log.clear()
        sender.clear()
        pending.run()
        assertEquals(themeFullBlankSet + themeEndSet + "owned false", log)
    }

    @Test fun leftoverOfAnEarlierRunIsClearedOnce() {
        val sender = sender(owned = true)
        sender.clear()
        pending.run()
        sender.clear()
        assertEquals(themeFullBlankSet + themeEndSet + "owned false", log)
    }

    @Test fun markIsKeptWhileTheMapIsClosedAndClearingIsRepeatedWhenItOpens() {
        val sender = sender()
        sender.show(frame())
        projected = false
        log.clear()
        sender.clear()
        pending.run()
        sender.clear()
        assertEquals(themeBlankSet + themeEndSet, log)
        projected = true
        log.clear()
        sender.retryClear()
        pending.run()
        assertEquals(themeFullBlankSet + themeEndSet + "owned false", log)
    }

    @Test fun markIsKeptWhenTheMapClosesDuringTheWait() {
        val sender = sender()
        sender.show(frame())
        log.clear()
        sender.clear()
        projected = false
        pending.run()
        assertEquals(themeBlankSet + themeEndSet, log)
    }

    @Test fun retryDuringARouteSendsNothing() {
        val sender = sender()
        sender.show(frame())
        log.clear()
        sender.retryClear()
        assertEquals(emptyList<String>(), log)
    }
}

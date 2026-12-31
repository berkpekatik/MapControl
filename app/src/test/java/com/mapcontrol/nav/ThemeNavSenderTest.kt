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

/** Rota bitince gitmesi gereken sıra: önce yazılar boşalır, sonra rehberlik ve kart kapanır. */
internal val themeClearSet = listOf("text 0|||", "guidance false", "mode false", "numeric 0|0|")

class ThemeNavSenderTest {
    private val log = mutableListOf<String>()

    private fun sender(owned: Boolean = false) =
        ThemeNavSender(RecordingThemeTransport(log), owned) { log += "owned $it" }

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

    @Test fun clearEmptiesEveryFieldAndReleasesTheMark() {
        val sender = sender()
        sender.show(frame())
        log.clear()
        sender.clear()
        assertEquals(themeClearSet + "owned false", log)
    }

    @Test fun nothingWrittenMeansNothingToClear() {
        sender().clear()
        assertEquals(emptyList<String>(), log)
    }

    @Test fun clearingTwiceSendsOnce() {
        val sender = sender()
        sender.show(frame())
        sender.clear()
        log.clear()
        sender.clear()
        assertEquals(emptyList<String>(), log)
    }

    @Test fun nextRouteAfterClearSendsTheFullSetAgain() {
        val sender = sender()
        sender.show(frame())
        sender.clear()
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
        assertEquals(themeClearSet + "owned false", log)
    }

    @Test fun leftoverOfAnEarlierRunIsClearedOnce() {
        val sender = sender(owned = true)
        sender.clear()
        sender.clear()
        assertEquals(themeClearSet + "owned false", log)
    }
}

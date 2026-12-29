package com.mapcontrol.nav

import com.mapcontrol.launcher.ManeuverMask
import com.mapcontrol.launcher.NavManeuver.*
import com.mapcontrol.launcher.NavNotificationInput
import com.mapcontrol.launcher.NavParse
import com.mapcontrol.launcher.NavigationSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassTurnTest {
    private val input = NavNotificationInput(
        NavigationSource.YANDEX_MAPS, title = "300 м", text = "Atatürk Cd.",
        images = listOf("secondaryIcon" to "notification_left_sdl", "primaryIconTinted" to "notification_right_sdl"),
    )
    private fun yandex(data: NavNotificationInput) = GlassTurn.yandex(data, NavParse.parse(data)!!)
    private val right = GlassTurn(NavigationSource.YANDEX_MAPS, 10_000, RIGHT, NavParse.parseDistanceOnly("300 m"), "Atatürk Cd.")
    private val google = right.copy(pkg = NavigationSource.GOOGLE_MAPS)
    private val icon = ManeuverMask.Match("maneuver_turn_normal_right", RIGHT, 0.94f, 0.43f)

    @Test fun yandexNeverUsesTheFollowingStep() {
        assertEquals(RIGHT, yandex(input))
        assertNull(yandex(input.copy(images = input.images.take(1))))
        assertEquals(UNKNOWN, yandex(input.copy(images = emptyList())))
        assertEquals(LEFT, yandex(input.copy(images = emptyList(), smallIconName = "notification_left_sdl")))
    }

    @Test fun conflictingViewsOrMissingStepDistanceSuppressTheArrow() {
        assertNull(yandex(input.copy(images = input.images + ("primaryIcon" to "notification_left_sdl"))))
        assertNull(yandex(input.copy(smallIconName = "notification_left_sdl")))
        assertNull(yandex(input.copy(viewTexts = listOf("titleView" to "200 m"))))
        assertNull(yandex(input.copy(title = null, subText = "300 m")))
        assertNull(yandex(input.copy(images = listOf("primaryIcon" to "notification_enter_roundabout_sdl"))))
    }

    @Test fun yandexRequiresOneMatchingMapsNotificationAndCurrentStep() {
        fun card(street: String? = "Atatürk Cd.", distance: String? = "300", status: String? = null, exit: Int? = null) =
            YandexNavSnapshot(true, distance, "m", street, null, null, null, null, null, status, exit)
        val routes = mapOf("y" to right, "g" to google.copy(maneuver = LEFT))
        assertEquals(right, GlassTurn.forYandex(card(), routes))
        assertNull(GlassTurn.forYandex(card(), emptyMap()))
        assertNull(GlassTurn.forYandex(card(), mapOf("n" to right.copy(pkg = NavigationSource.YANDEX_NAVI))))
        assertNull(GlassTurn.forYandex(card(), routes + ("other" to right.copy(maneuver = LEFT))))
        assertNull(GlassTurn.forYandex(card(street = "Barbaros Blv."), routes))
        assertNull(GlassTurn.forYandex(card(street = null), routes))
        assertNull(GlassTurn.forYandex(card(distance = "290"), routes))
        assertNull(GlassTurn.forYandex(card(distance = null), routes))
        assertNull(GlassTurn.forYandex(card(status = "Rota yeniden hesaplanıyor"), routes))
        assertNull(GlassTurn.forYandex(card(exit = 2), routes))
        assertNull(GlassTurn.forYandex(YandexNavSnapshot.inactive(), routes))
    }

    @Test fun googleAcceptsSingleExplicitInstructions() {
        assertEquals(RIGHT, GlassTurn.google("300 m", "Sağa dönün", false, null))
        assertEquals(LEFT, GlassTurn.google("300 m", "Turn left - Main", false, null))
        assertEquals(SLIGHT_LEFT, GlassTurn.google("300 m - Hafif sola dönün", "Atatürk Cd.", false, null))
        assertEquals(HARD_RIGHT, GlassTurn.google("300 m - Turn sharp right", null, false, null))
        assertEquals(STRAIGHT, GlassTurn.google("300 m", "Düz devam edin", false, null))
    }

    @Test fun googleRejectsAmbiguousOrGenericText() {
        assertEquals(UNKNOWN, GlassTurn.google("300 m", "Atatürk Cd. yönüne doğru", false, null))
        assertEquals(UNKNOWN, GlassTurn.google("300 m", null, false, null))
        for (text in listOf("Sağa dönmeyin", "Left Bank", "Devam edin",
            "Head south-east", "U dönüşü yapın", "Döner kavşakta 2. çıkış", "Sağa dönün sonra sola dönün",
            "Turn left - Turn right", "Destination is on the right")) {
            assertNull(text, GlassTurn.google("300 m", text, false, null))
        }
        assertNull(GlassTurn.google("300 m - Turn left", "Sağa dönün", false, null))
    }

    @Test fun googleOnlyUsesStrongConsistentIcons() {
        assertEquals(RIGHT, GlassTurn.google("300 m", "Atatürk Cd.", true, icon))
        assertEquals(RIGHT, GlassTurn.google("300 m - Sağa dönün", null, true, icon))
        assertNull(GlassTurn.google("300 m - Sola dönün", null, true, icon))
        assertNull(GlassTurn.google("300 m", "Recalculating", true, icon))
        assertNull(GlassTurn.google("300 m", "Turn right", true, null))
        for (bad in listOf(
            ManeuverMask.Match("maneuver_turn_normal_right", RIGHT, 0.72f, 0.30f),
            ManeuverMask.Match("maneuver_turn_normal_right", RIGHT, 0.92f, 0.90f),
            ManeuverMask.Match("maneuver_merge", STRAIGHT, 1f, 0f),
            ManeuverMask.Match("maneuver_roundabout_exit_ccw", ROUNDABOUT_EXIT, 1f, 0f),
        )) assertNull(bad.name, GlassTurn.google("300 m", "Atatürk Cd.", true, bad))
    }

    @Test fun googleSameTextAndNewIconMustUseTheExactPost() {
        fun card(time: Long, distance: String? = "300 m") =
            GoogleMapsNavSnapshot(true, "Atatürk Cd.", distance, "4 dk", true, "g", time)
        val first = card(10_000)
        val next = card(10_500)
        val before = mapOf("g" to google)
        val after = mapOf("g" to google.copy(postedAt = 10_500, maneuver = LEFT))
        assertEquals(RIGHT, GlassTurn.forGoogle(first, before)?.maneuver)
        assertNull(GlassTurn.forGoogle(next, before))
        assertNull(GlassTurn.forGoogle(first, after))
        assertEquals(LEFT, GlassTurn.forGoogle(next, after)?.maneuver)
        assertNull(GlassTurn.forGoogle(first, mapOf("other" to google)))
        assertNull(GlassTurn.forGoogle(first, mapOf("g" to right)))
        assertNull(GlassTurn.forGoogle(card(10_000, "0 m"), before))
        assertNull(GlassTurn.forGoogle(card(10_000, null), before))
        assertNull(GlassTurn.forGoogle(first, emptyMap()))
    }

    @Test fun staleAndFuturePostsExpireWithoutANewUpdate() {
        assertEquals(0L, right.remainingMs(9_999))
        assertEquals(5_000L, right.remainingMs(10_000))
        assertEquals(1L, right.remainingMs(14_999))
        assertEquals(0L, right.remainingMs(15_000))
        assertEquals(0L, right.remainingMs(90_000))
    }

    @Test fun yandexClusterManeuverCodesKeepTheirSide() {
        val types = mapOf(
            3 to SLIGHT_LEFT, 4 to SLIGHT_RIGHT, 5 to SLIGHT_LEFT, 6 to SLIGHT_RIGHT,
            7 to LEFT, 8 to RIGHT, 9 to HARD_LEFT, 10 to HARD_RIGHT, 11 to UTURN_LEFT, 12 to UTURN_RIGHT,
            13 to SLIGHT_LEFT, 14 to SLIGHT_RIGHT, 15 to LEFT, 16 to RIGHT, 17 to HARD_LEFT, 18 to HARD_RIGHT,
            19 to UTURN_LEFT, 20 to UTURN_RIGHT, 21 to EXIT_LEFT, 22 to EXIT_RIGHT, 23 to EXIT_LEFT, 24 to EXIT_RIGHT,
            25 to SLIGHT_LEFT, 26 to SLIGHT_RIGHT, 36 to STRAIGHT,
        )
        for (type in -1..51) assertEquals("type=$type", types[type], YandexClusterFeed.turnForType(type))
    }

    @Test fun sameStepFromClusterNeedsNoNotificationButRejectsConflicts() {
        fun step(meters: String = "300", street: String? = "Atatürk Cd.", exit: Int? = null) =
            YandexNavSnapshot(true, meters, "m", street, null, null, null, null, null, null, exit)
        val card = step()
        val frame = YandexClusterFeed.Frame(card, RIGHT, 100L)
        assertEquals(RIGHT, GlassTurn.fromFeed(card, frame, null))
        assertEquals(RIGHT, GlassTurn.fromFeed(card, frame, right))
        assertNull(GlassTurn.fromFeed(card, frame, right.copy(maneuver = LEFT)))
        assertNull(GlassTurn.fromFeed(step("310"), frame, null))
        assertNull(GlassTurn.fromFeed(step(street = "Yeni yol"), frame, null))
        assertNull(GlassTurn.fromFeed(step(exit = 2), frame, null))
        assertNull(GlassTurn.fromFeed(card, YandexClusterFeed.Frame(card, null, 200L), right))
        assertNull(GlassTurn.fromFeed(card, YandexClusterFeed.Frame(YandexNavSnapshot.inactive(), null, 200L), right))
        assertNull(GlassTurn.fromFeed(step("0"), YandexClusterFeed.Frame(step("0"), RIGHT, 200L), null))
        assertEquals(LEFT, GlassTurn.fromFeed(card, YandexClusterFeed.Frame(card, LEFT, 300L), null))
    }

    @Test fun repeatedReadsDoNotExtendTheClusterFrame() {
        val frame = YandexClusterFeed.Frame(YandexNavSnapshot.inactive(), null, 100L)
        assertEquals(0L, frame.remainingMs(99))
        assertEquals(5_000L, frame.remainingMs(100))
        assertEquals(1L, frame.remainingMs(5_099))
        assertEquals(0L, frame.remainingMs(5_100))
    }
}

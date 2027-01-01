package com.mapcontrol.nav

import com.mapcontrol.launcher.NavDistance
import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavigationState
import org.junit.Assert.*
import org.junit.Test

class ThemeNavFormatTest {
    private fun route(
        maneuver: NavManeuver = NavManeuver.RIGHT,
        meters: Int? = 900,
        minutes: Int? = 12,
        arrival: String? = "23:16",
        street: String? = "D6",
    ) = NavigationState(
        active = true,
        maneuver = maneuver,
        distance = meters?.let { NavDistance(it.toString(), "m", it) },
        street = street,
        arrivalTime = arrival,
        remainingMinutes = minutes,
    )

    @Test fun arrowCodesFollowTheCarTable() {
        val expected = mapOf(
            NavManeuver.LEFT to 2, NavManeuver.RIGHT to 3,
            NavManeuver.SLIGHT_LEFT to 4, NavManeuver.EXIT_LEFT to 4,
            NavManeuver.SLIGHT_RIGHT to 5, NavManeuver.EXIT_RIGHT to 5,
            NavManeuver.HARD_LEFT to 6, NavManeuver.HARD_RIGHT to 7,
            NavManeuver.UTURN_LEFT to 8, NavManeuver.STRAIGHT to 9,
            NavManeuver.ROUNDABOUT_ENTER to 11, NavManeuver.ROUNDABOUT_EXIT to 12,
            NavManeuver.FINISH to 15, NavManeuver.UTURN_RIGHT to 19,
        )
        expected.forEach { (maneuver, code) -> assertEquals(maneuver.name, code, ThemeNavFormat.arrowCode(maneuver)) }
    }

    @Test fun maneuversWithoutASafeArrowStayArrowless() {
        for (maneuver in listOf(NavManeuver.UNKNOWN, NavManeuver.WAYPOINT, NavManeuver.FERRY)) {
            assertEquals(maneuver.name, 0, ThemeNavFormat.arrowCode(maneuver))
        }
    }

    @Test fun everyArrowPlusClosestStepFitsOneByte() {
        for (maneuver in NavManeuver.values()) {
            val arrow = ThemeNavFormat.arrowCode(maneuver)
            assertTrue(maneuver.name, arrow < 32 && ThemeNavFormat.themeArrow(arrow, 1) < 256)
        }
    }

    @Test fun proximityStepChangesAtTheContractDistances() {
        val expected = listOf(
            5_000 to 0, 501 to 0, 500 to 1, 401 to 1, 400 to 2, 301 to 2, 300 to 3, 201 to 3,
            200 to 4, 151 to 4, 150 to 5, 101 to 5, 100 to 6, 51 to 6, 50 to 7, 0 to 7,
        )
        expected.forEach { (meters, step) -> assertEquals("$meters m", step, ThemeNavFormat.proximityStep(meters)) }
        assertEquals(0, ThemeNavFormat.proximityStep(null))
        assertEquals(0, ThemeNavFormat.proximityStep(-1))
    }

    @Test fun themeArrowAddsThirtyTwoPerStep() {
        assertEquals(3, ThemeNavFormat.themeArrow(3, 900))
        assertEquals(3 + 32, ThemeNavFormat.themeArrow(3, 500))
        assertEquals(19 + 32 * 7, ThemeNavFormat.themeArrow(19, 20))
    }

    @Test fun noArrowMeansNoStepEither() {
        assertEquals(0, ThemeNavFormat.themeArrow(0, 20))
    }

    @Test fun distanceUsesMetresBelowOneKilometreAndPointKilometresAbove() {
        assertEquals("350 m", ThemeNavFormat.distanceText(350))
        assertEquals("999 m", ThemeNavFormat.distanceText(999))
        assertEquals("1.0 km", ThemeNavFormat.distanceText(1_000))
        assertEquals("1.2 km", ThemeNavFormat.distanceText(1_200))
        assertEquals("18.0 km", ThemeNavFormat.distanceText(18_000))
        assertEquals("", ThemeNavFormat.distanceText(null))
        assertEquals("", ThemeNavFormat.distanceText(-5))
    }

    @Test fun distanceTextDoesNotFollowTheDeviceLocale() {
        val before = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("tr", "TR"))
            assertEquals("1.2 km", ThemeNavFormat.distanceText(1_200))
        } finally {
            java.util.Locale.setDefault(before)
        }
    }

    @Test fun tripTextJoinsTimeLeftAndArrival() {
        assertEquals("12 dk · 23:16", ThemeNavFormat.tripText(12, "23:16"))
        assertEquals("1 sa 25 dk · 16:07", ThemeNavFormat.tripText(85, "16:07"))
        assertEquals("1 sa 0 dk · 16:07", ThemeNavFormat.tripText(60, "16:07"))
        assertEquals("1 dk · 16:07", ThemeNavFormat.tripText(0, "16:07"))
    }

    @Test fun tripTextShowsOnlyWhatIsKnown() {
        assertEquals("12 dk", ThemeNavFormat.tripText(12, null))
        assertEquals("23:16", ThemeNavFormat.tripText(null, "23:16"))
        assertEquals("", ThemeNavFormat.tripText(null, null))
        assertEquals("", ThemeNavFormat.tripText(-1, "  "))
    }

    @Test fun arrivalIsBroughtToTwentyFourHourClock() {
        assertEquals("13:26", ThemeNavFormat.tripText(null, "1:26 PM"))
        assertEquals("09:05", ThemeNavFormat.tripText(null, "Varış 9.05"))
        assertEquals("", ThemeNavFormat.tripText(null, "yakında"))
        // Okunamayan varış saati ayraç bırakmasın.
        assertEquals("12 dk", ThemeNavFormat.tripText(12, "yakında"))
        assertEquals("12 dk", ThemeNavFormat.tripText(12, " "))
    }

    @Test fun contentArrowCarriesTheStepOnlyWithApproach() {
        val near = route(meters = 300)
        assertEquals(3, ThemeNavFormat.content(near, approach = false)!!.themeArrow)
        assertEquals(99, ThemeNavFormat.content(near, approach = true)!!.themeArrow)
        for (meters in listOf(900, 500, 150, 20)) {
            assertEquals("$meters m", 3, ThemeNavFormat.content(route(meters = meters), approach = false)!!.themeArrow)
        }
    }

    @Test fun contentCarriesEveryField() {
        assertEquals(
            ThemeNavContent(
                arrow = 3, themeArrow = 3, meters = 900, distanceText = "900 m",
                tripText = "12 dk · 23:16", road = "D6",
            ),
            ThemeNavFormat.content(route(), approach = false),
        )
    }

    @Test fun contentOfAnUnknownTurnKeepsDistanceButNoArrow() {
        val content = ThemeNavFormat.content(route(maneuver = NavManeuver.UNKNOWN, meters = 40), approach = false)!!
        assertEquals(0, content.arrow)
        assertEquals(0, content.themeArrow)
        assertEquals("40 m", content.distanceText)
        val stepped = ThemeNavFormat.content(route(maneuver = NavManeuver.UNKNOWN, meters = 40), approach = true)!!
        assertEquals(0, stepped.themeArrow)
    }

    @Test fun contentIsMissingWithoutRouteOrWithoutAnythingToShow() {
        assertNull(ThemeNavFormat.content(NavigationState.NONE, approach = false))
        assertNull(
            ThemeNavFormat.content(
                route(maneuver = NavManeuver.UNKNOWN, meters = null, minutes = null, arrival = null, street = " "),
                approach = false,
            ),
        )
    }

    @Test fun contentRoadIsTrimmedAndNeverNull() {
        assertEquals("D6", ThemeNavFormat.content(route(street = "  D6 "), approach = false)!!.road)
        assertEquals("", ThemeNavFormat.content(route(street = null), approach = false)!!.road)
    }
}

package com.mapcontrol.nav

import com.mapcontrol.launcher.GoogleNavParse
import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavigationState
import java.util.Locale

/** Göstergeye giden tek karenin içeriği. Eşitlik, aynı kareyi yeniden göndermemek için kullanılır. */
internal data class ThemeNavContent(
    /** Aracın dönüş kodu; ok yoksa 0. */
    val arrow: Int,
    /** Yazılı tarif kartına giden ok: [arrow]; yaklaşma açıksa + 32 × yakınlık basamağı. */
    val themeArrow: Int,
    /** Dönüşe kalan metre; bilinmiyorsa 0. */
    val meters: Int,
    /** "350 m" ya da "1.2 km"; bilinmiyorsa boş. */
    val distanceText: String,
    /** Kalan süre ve varış saati, "12 dk · 23:16"; yalnız bilinenler. */
    val tripText: String,
    val road: String,
)

/**
 * Yol tarifinden göstergenin kendi alanlarına giden değerleri çıkarır (Android'e bağlı değil).
 * Dönüş kodları aracın ok tablosudur ([NativeHudProtocol] ile aynı). Çıkış numaralı kavşak (28 + n) ve feribot (49)
 * kodları gönderilmez: ok + 32 × basamak tek bayta sığmalı.
 */
internal object ThemeNavFormat {
    private const val STEP = 32

    fun arrowCode(maneuver: NavManeuver): Int = when (maneuver) {
        NavManeuver.LEFT -> 2
        NavManeuver.RIGHT -> 3
        NavManeuver.SLIGHT_LEFT, NavManeuver.EXIT_LEFT -> 4
        NavManeuver.SLIGHT_RIGHT, NavManeuver.EXIT_RIGHT -> 5
        NavManeuver.HARD_LEFT -> 6
        NavManeuver.HARD_RIGHT -> 7
        NavManeuver.UTURN_LEFT -> 8
        NavManeuver.STRAIGHT -> 9
        NavManeuver.ROUNDABOUT_ENTER -> 11
        NavManeuver.ROUNDABOUT_EXIT -> 12
        NavManeuver.FINISH -> 15
        NavManeuver.UTURN_RIGHT -> 19
        NavManeuver.FERRY, NavManeuver.WAYPOINT, NavManeuver.UNKNOWN -> 0
    }

    /** 500 m'den uzak ya da bilinmiyorsa 0; dönüş yaklaştıkça 7'ye kadar artar. */
    fun proximityStep(meters: Int?): Int = when {
        meters == null || meters < 0 || meters > 500 -> 0
        meters > 400 -> 1
        meters > 300 -> 2
        meters > 200 -> 3
        meters > 150 -> 4
        meters > 100 -> 5
        meters > 50 -> 6
        else -> 7
    }

    fun themeArrow(arrow: Int, meters: Int?): Int = if (arrow == 0) 0 else arrow + STEP * proximityStep(meters)

    fun distanceText(meters: Int?): String = when {
        meters == null || meters < 0 -> ""
        meters < 1_000 -> "$meters m"
        else -> String.format(Locale.US, "%.1f km", meters / 1_000.0)
    }

    fun tripText(minutes: Int?, arrivalTime: String?): String {
        val duration = minutes?.takeIf { it >= 0 }?.coerceAtLeast(1)?.let {
            if (it < 60) "$it dk" else "${it / 60} sa ${it % 60} dk"
        }
        return listOfNotNull(duration, GoogleNavParse.arrivalClock(arrivalTime)).joinToString(" · ")
    }

    /** Rota yoksa ya da gösterilecek hiçbir şey yoksa null: göstergedeki alanlar temizlenmeli. */
    fun content(state: NavigationState, approach: Boolean): ThemeNavContent? {
        if (!state.active) return null
        val arrow = arrowCode(state.maneuver)
        val meters = state.distance?.meters
        val distance = distanceText(meters)
        val trip = tripText(state.remainingMinutes, state.arrivalTime)
        val road = state.street?.trim().orEmpty()
        if (arrow == 0 && distance.isEmpty() && trip.isEmpty() && road.isEmpty()) return null
        val cardArrow = if (approach) themeArrow(arrow, meters) else arrow
        return ThemeNavContent(arrow, cardArrow, meters?.coerceAtLeast(0) ?: 0, distance, trip, road)
    }
}

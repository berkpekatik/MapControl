package com.mapcontrol.nav

import com.mapcontrol.launcher.GoogleNavParse
import com.mapcontrol.launcher.ManeuverMask
import com.mapcontrol.launcher.NavDistance
import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavNotificationInput
import com.mapcontrol.launcher.NavParse
import com.mapcontrol.launcher.NavigationSource
import com.mapcontrol.launcher.NavigationState

/** null çelişkili veya desteklenmeyen veri, UNKNOWN yalnızca yönü eksik bir adım. */
internal data class GlassTurn(
    val pkg: String,
    val postedAt: Long,
    val maneuver: NavManeuver?,
    val distance: NavDistance?,
    val street: String?,
) {
    fun remainingMs(now: Long): Long {
        val age = now - postedAt
        return if (age in 0 until MAX_AGE_MS) MAX_AGE_MS - age else 0L
    }

    companion object {
        private const val MAX_AGE_MS = 5_000L
        private const val MIN_SIMILARITY = 0.80f
        private const val MIN_MARGIN = 0.10f

        // Kavşak numarasından çıkış açısı, birleşme simgesinden düz yön türetilmez.
        private val turns = setOf(
            NavManeuver.LEFT, NavManeuver.RIGHT, NavManeuver.SLIGHT_LEFT, NavManeuver.SLIGHT_RIGHT,
            NavManeuver.HARD_LEFT, NavManeuver.HARD_RIGHT, NavManeuver.UTURN_LEFT, NavManeuver.UTURN_RIGHT,
            NavManeuver.EXIT_LEFT, NavManeuver.EXIT_RIGHT, NavManeuver.STRAIGHT,
        )

        fun yandex(input: NavNotificationInput, state: NavigationState): NavManeuver? {
            // secondaryIcon bir sonraki adım olabilir. Farklı bildirim düzenleri de birbiriyle uyuşmalı.
            val primary = input.images.filter { it.first?.startsWith("primaryIcon", ignoreCase = true) == true }
                .map { NavParse.maneuverFromResourceName(it.second) }
            val small = NavParse.maneuverFromResourceName(input.smallIconName)
            val turn = (primary + listOfNotNull(small)).distinct().singleOrNull()
            val titles = input.viewTexts.filter { it.first.equals("titleView", true) }.map { it.second } +
                listOfNotNull(input.title)
            val distances = titles.mapNotNull(NavParse::parseDistanceOnly).distinct()
            if (state.distance == null || distances.singleOrNull() != state.distance) return null
            if (primary.isEmpty() && small == null && input.images.isEmpty() && state.maneuver == NavManeuver.UNKNOWN &&
                state.street?.let { GoogleNavParse.maneuverFromInstruction(it) == null && !ambiguous.containsMatchIn(it) } == true
            ) return NavManeuver.UNKNOWN
            return turn?.takeIf { it in turns && it == state.maneuver }
        }

        // Metin tek başına ancak tam bir komutsa yeterli. "Yönüne doğru", "Head" ve
        // "devam edin" gibi genel ifadelerle veya iki komutla yön seçmeyiz.
        private val command = Regex(
            """(?iu)(?:(?:hafif|keskin(?: bir)?) )?(?:sağa|sola) (?:dön(?:ün)?|sap(?:ın)?)""" +
                """|(?:turn |(?:turn )?(?:slight |sharp ))(?:left|right)|go straight|düz devam edin""",
        )
        private val ambiguous = Regex("""(?iu)\b(?:then|sonra|ardından|rerouting|recalculating|yeniden|hesaplanıyor|gps|dönme\p{L}*|not)\b""")
        private val left = Regex("""(?iu)\b(?:left|sol(?:a|dan|daki)?)\b""")
        private val right = Regex("""(?iu)\b(?:right|sağ(?:a|dan|daki)?)\b""")

        fun google(title: String?, text: String?, hadIcon: Boolean, icon: ManeuverMask.Match?): NavManeuver? {
            val lines = listOfNotNull(title?.substringAfter(" - ", ""), text).map { it.trim() }
            val full = lines.joinToString(" ")
            val saysLeft = left.containsMatchIn(full)
            val saysRight = right.containsMatchIn(full)
            if (ambiguous.containsMatchIn(full) || (saysLeft && saysRight)) return null
            val instructions = lines.map { it.substringBefore(" - ").trim() }
            val hints = instructions.mapNotNull(GoogleNavParse::maneuverFromInstruction).distinct()
            if (hints.size > 1) return null
            val hint = hints.singleOrNull()
            if (hadIcon) {
                if (icon == null || icon.score < MIN_SIMILARITY || icon.score - icon.runnerUp < MIN_MARGIN) return null
                if (icon.maneuver !in turns || (hint != null && hint != icon.maneuver)) return null
                if (saysLeft && !icon.maneuver.name.endsWith("LEFT")) return null
                if (saysRight && !icon.maneuver.name.endsWith("RIGHT")) return null
                if (icon.maneuver == NavManeuver.STRAIGHT && icon.name != "maneuver_straight") return null
                return icon.maneuver
            }
            if (hint == null && !saysLeft && !saysRight && NavParse.parseExitNumber(full) == null) {
                return NavManeuver.UNKNOWN
            }
            val explicit = instructions.firstOrNull(command::matches) ?: return null
            return hint?.takeIf { it in turns && GoogleNavParse.maneuverFromInstruction(explicit) == it }
        }

        fun forGoogle(card: GoogleMapsNavSnapshot, routes: Map<String, GlassTurn>): GlassTurn? {
            val route = routes[card.notificationKey ?: return null] ?: return null
            if (!card.active || route.pkg != NavigationSource.GOOGLE_MAPS || route.postedAt != card.postedAt) return null
            val meters = NavParse.parseDistanceOnly(card.formatManeuverDistanceLine())?.meters ?: return null
            return route.takeIf { meters > 0 && it.maneuver != null }
        }

        // Gösterge oturumu açıkken Yandex yalnız "Navigator is running" bildirimi yayımlayabilir.
        // Bilinmeyen bir yayın kodu eski bir bildirimle tamamlanmaz.
        fun fromFeed(card: YandexNavSnapshot, frame: YandexClusterFeed.Frame, notification: GlassTurn?): NavManeuver? {
            val step = frame.snapshot
            if (!card.guidanceActive || !step.guidanceActive || card.exitNumber != null || !card.statusPanel.isNullOrBlank()) return null
            if (step.formatManeuverLine() != card.formatManeuverLine() || step.nextStreet != card.nextStreet) return null
            val distance = NavParse.parseDistanceOnly(step.formatManeuverLine()) ?: return null
            if (distance.meters <= 0) return null
            val reported = notification?.maneuver?.takeUnless { it == NavManeuver.UNKNOWN }
            if (frame.turn == NavManeuver.UNKNOWN) return reported ?: NavManeuver.UNKNOWN
            if (reported != null && reported != frame.turn) return null
            return frame.turn
        }

        fun forYandex(card: YandexNavSnapshot, routes: Map<String, GlassTurn>): GlassTurn? {
            if (!card.guidanceActive || card.exitNumber != null || !card.statusPanel.isNullOrBlank()) return null
            val route = routes.values.singleOrNull { it.pkg == NavigationSource.YANDEX_MAPS } ?: return null
            val street = card.nextStreet?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val distance = NavParse.parseDistanceOnly(card.formatManeuverLine()) ?: return null
            return route.takeIf {
                it.maneuver != null && distance.meters > 0 && distance == it.distance &&
                    street.equals(it.street?.trim(), ignoreCase = true)
            }
        }
    }
}

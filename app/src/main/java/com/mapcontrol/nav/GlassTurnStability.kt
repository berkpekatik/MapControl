package com.mapcontrol.nav

import com.mapcontrol.launcher.NavManeuver

/** Aynı adımda kısa veri boşluklarını örter. Süreler elapsedRealtime ile ölçülür. */
internal class GlassTurnStability {
    data class Step(val source: String, val road: String?, val meters: Int) {
        fun continues(previous: Step): Boolean =
            source == previous.source && road == previous.road && meters > 0 &&
                previous.meters - meters in 0..100
    }

    data class Display(val turn: NavManeuver, val until: Long)

    private var previous: Step? = null
    private var displayed: Display? = null
    private var gapSince: Long? = null

    fun clear() {
        previous = null
        displayed = null
        gapSince = null
    }

    fun update(
        now: Long,
        step: Step?,
        turn: NavManeuver?,
        remainingMs: Long,
        pending: Boolean = false,
    ): Display? {
        if (step == null || step.meters <= 0 || remainingMs <= 0 || (turn == null && !pending)) {
            clear()
            return null
        }
        val last = displayed
        val same = previous?.let(step::continues) == true
        previous = step
        if (same && last != null && (pending || turn == NavManeuver.UNKNOWN)) {
            // Yeni bildirimin resmi metinden biraz sonra çözülür. Yandex yayını ise yaklaşık 1 Hz.
            val start = gapSince ?: now.also { gapSince = it }
            val grace = if (pending) 250L else 1_250L
            val until = minOf(start + grace, last.until, now + remainingMs)
            if (now < until && (pending || last.turn != NavManeuver.UNKNOWN)) {
                return Display(last.turn, until)
            }
        }
        gapSince = null
        displayed = turn?.let { Display(it, now + remainingMs) }
        return displayed
    }
}

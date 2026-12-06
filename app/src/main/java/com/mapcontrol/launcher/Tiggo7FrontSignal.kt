package com.mapcontrol.launcher

/**
 * Seven narrow elements, ordered from the grille toward the outside of each headlamp.
 *
 * @author Eray Burak CAKIR
 */
internal object Tiggo7FrontSignal {
    const val SEGMENTS = 7

    fun level(phase: Float, segment: Int): Float {
        require(segment in 0 until SEGMENTS)
        if (phase < 0f || phase >= 0.68f) return 0f
        val start = segment.toFloat() / SEGMENTS * 0.30f
        val fill = ((phase - start) / 0.065f).coerceIn(0f, 1f)
        val fade = ((0.68f - phase) / 0.10f).coerceIn(0f, 1f)
        return minOf(fill, fade)
    }
}

package com.mapcontrol.launcher

/** Light timing for the original Omoda 5 optics. These values are visual calibration. */
internal object OmodaLighting {
    const val SWEEP_MS = 250L
    const val HOLD_MS = 125L
    const val OFF_MS = 375L
    const val ON_MS = SWEEP_MS + HOLD_MS
    const val CYCLE_MS = ON_MS + OFF_MS
    const val REAR_ZONES = 6

    class Color(srgb: Int) {
        val r = linear(srgb shr 16 and 0xff)
        val g = linear(srgb shr 8 and 0xff)
        val b = linear(srgb and 0xff)

        private fun linear(value: Int): Float {
            val s = value / 255.0
            return (if (s <= .04045) s / 12.92 else Math.pow((s + .055) / 1.055, 2.4)).toFloat()
        }
    }

    val daylight = Color(0xF3F7FF)
    val amber = Color(0xFFAA18)
    val guideAmber = Color(0xFF8610)
    val position = Color(0xD91326)
    val stop = Color(0xFF071E)
    val fog = Color(0xFF081B)
    val reverse = Color(0xF4F7FF)
    val plate = Color(0xF2F3F5)
    val frontFog = Color(0xF7F7F2)

    fun phase(elapsedMs: Long): Long = elapsedMs.coerceAtLeast(0) % CYCLE_MS

    fun amberOn(requested: Boolean, lampOn: Boolean?, phase: Long): Boolean =
        requested && lampOn != false && (lampOn == true || phase < ON_MS)

    fun rearSegmentOn(zone: Int, phase: Long): Boolean =
        phase >= SWEEP_MS * zone / (REAR_ZONES - 1)

    fun guideWhite(lamps: CarLampPolicy.State, signalRequested: Boolean): Float = when {
        signalRequested || !lamps.drl -> 0f
        lamps.tail -> 0.78f
        lamps.highBeam || lamps.frontFog -> 0f
        else -> 2.3f
    }

    fun redIntensity(lamps: CarLampPolicy.State): Float = when {
        lamps.brake -> 2.65f
        lamps.tail -> 1f
        else -> 0f
    }
}

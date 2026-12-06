package com.mapcontrol.launcher

/**
 * Caps vehicle scene work at 30 FPS while keeping deadlines aligned across display refresh rates.
 *
 * @author Eray Burak CAKIR
 */
internal class CarFramePacer {
    private var nextFrameNs = Long.MIN_VALUE

    fun reset() {
        nextFrameNs = Long.MIN_VALUE
    }

    fun shouldRender(frameTimeNs: Long): Boolean {
        // Allow sub-millisecond VSync rounding without accidentally missing an entire refresh.
        if (nextFrameNs != Long.MIN_VALUE && frameTimeNs < nextFrameNs - 500_000L) return false
        nextFrameNs = if (nextFrameNs == Long.MIN_VALUE || frameTimeNs - nextFrameNs >= INTERVAL_NS) {
            frameTimeNs + INTERVAL_NS
        } else {
            nextFrameNs + INTERVAL_NS
        }
        return true
    }

    private companion object {
        const val INTERVAL_NS = 1_000_000_000L / 30
    }
}

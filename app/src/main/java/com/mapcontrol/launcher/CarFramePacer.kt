package com.mapcontrol.launcher

/**
 * Caps scene work at 30 FPS (15 for warning-only pulses) and retains pending frames until submitted.
 *
 * @author Eray Burak CAKIR
 */
internal class CarFramePacer {
    private var nextFrameNs = Long.MIN_VALUE
    private var intervalNs = ANIMATION_INTERVAL_NS

    var pendingFrames = 4
        private set

    fun requestFrames(frames: Int) {
        pendingFrames = maxOf(pendingFrames, frames)
    }

    fun onFrameResult(rendered: Boolean) {
        pendingFrames = if (rendered) maxOf(0, pendingFrames - 1) else maxOf(1, pendingFrames)
    }

    fun reset() {
        nextFrameNs = Long.MIN_VALUE
        intervalNs = ANIMATION_INTERVAL_NS
    }

    fun shouldRender(frameTimeNs: Long, warningOnly: Boolean = false): Boolean {
        val desiredInterval = if (warningOnly) WARNING_INTERVAL_NS else ANIMATION_INTERVAL_NS
        if (desiredInterval != intervalNs) {
            nextFrameNs = when {
                desiredInterval < intervalNs -> Long.MIN_VALUE // New interactions render on the next VSync.
                nextFrameNs == Long.MIN_VALUE -> Long.MIN_VALUE
                else -> nextFrameNs + desiredInterval - intervalNs
            }
            intervalNs = desiredInterval
        }
        // Allow sub-millisecond VSync rounding without accidentally missing an entire refresh.
        if (nextFrameNs != Long.MIN_VALUE && frameTimeNs < nextFrameNs - 500_000L) return false
        nextFrameNs = if (nextFrameNs == Long.MIN_VALUE || frameTimeNs - nextFrameNs >= intervalNs) {
            frameTimeNs + intervalNs
        } else {
            nextFrameNs + intervalNs
        }
        return true
    }

    private companion object {
        const val ANIMATION_INTERVAL_NS = 1_000_000_000L / 30
        const val WARNING_INTERVAL_NS = 1_000_000_000L / 15
    }
}

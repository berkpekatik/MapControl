package com.mapcontrol.launcher

/**
 * Explicit day/night appearance wins; automatic mode also follows the vehicle's headlight feed.
 *
 * @author Eray Burak CAKIR
 */
internal object CarLampPolicy {
    data class State(val headlights: Boolean, val drl: Boolean, val tail: Boolean, val brake: Boolean)

    fun resolve(mode: ThemeMode, night: Boolean, lights: CarLights): State {
        val head = when (mode) {
            ThemeMode.DAY -> false
            ThemeMode.NIGHT -> true
            ThemeMode.AUTO -> night || lights.head
        }
        return State(head, drl = true, tail = head, brake = lights.brake)
    }
}

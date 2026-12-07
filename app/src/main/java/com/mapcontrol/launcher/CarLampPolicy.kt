package com.mapcontrol.launcher

/**
 * Day/night theme and vehicle headlight feed policy:
 * - Dark/Night theme illuminates headlights and tail lamps even without live CAN lamp data.
 * - Day theme shows DRL only (smoked tail lamps) unless the vehicle explicitly reports headlights on.
 * - Auto theme follows dark theme or vehicle headlights; brake always follows the pedal feed.
 *
 * @author Eray Burak CAKIR
 */
internal object CarLampPolicy {
    data class State(val headlights: Boolean, val drl: Boolean, val tail: Boolean, val brake: Boolean)

    fun resolve(mode: ThemeMode, night: Boolean, lights: CarLights): State {
        val head = when (mode) {
            ThemeMode.DAY -> lights.head
            ThemeMode.NIGHT -> true
            ThemeMode.AUTO -> night || lights.head
        }
        return State(headlights = head, drl = true, tail = head, brake = lights.brake)
    }
}

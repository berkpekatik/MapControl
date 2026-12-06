package com.mapcontrol.launcher

/**
 * The 3D lamps mirror the vehicle feed; the day/night theme only changes the scene lighting.
 *
 * @author Eray Burak CAKIR
 */
internal object CarLampPolicy {
    data class State(val headlights: Boolean, val drl: Boolean, val tail: Boolean, val brake: Boolean)

    fun resolve(lights: CarLights): State =
        State(headlights = lights.head, drl = true, tail = lights.head, brake = lights.brake)
}

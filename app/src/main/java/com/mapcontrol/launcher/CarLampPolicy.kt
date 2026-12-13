package com.mapcontrol.launcher

/** User-selectable exterior lamp behavior for the 3D vehicle scene, independent of UI light/dark theme. */
enum class CarLampMode(val index: Int) {
    /** Follow live vehicle CAN / demo lamp signals; UI dark/light theme never forces headlights on. */
    VEHICLE(0),
    /** Keep headlights and rear position bar illuminated regardless of theme or vehicle headlight feed. */
    ALWAYS_ON(1),
    /** Keep all exterior lamps turned off on the 3D vehicle model. */
    ALWAYS_OFF(2);

    companion object {
        @JvmStatic fun fromIndex(index: Int): CarLampMode =
            values().firstOrNull { it.index == index } ?: VEHICLE
    }
}

/**
 * Pure exterior lamp policy driven by [CarLampMode] and live [CarLights] signals.
 * UI light/dark theme does not override vehicle lamp state.
 *
 * @author Eray Burak CAKIR
 */
internal object CarLampPolicy {
    data class State(
        val headlights: Boolean,
        val drl: Boolean,
        val tail: Boolean,
        val brake: Boolean,
        val highBeam: Boolean = false,
        val frontFog: Boolean = false,
        val rearFog: Boolean = false,
        val reverse: Boolean = false,
        val allowBlink: Boolean = true,
    )

    fun resolve(lampMode: CarLampMode, lights: CarLights): State = when (lampMode) {
        CarLampMode.VEHICLE -> State(
            headlights = lights.head,
            drl = true,
            tail = lights.head,
            brake = lights.brake,
            highBeam = lights.highBeam,
            frontFog = lights.frontFog,
            rearFog = lights.rearFog,
            reverse = lights.reverse,
            allowBlink = true,
        )
        CarLampMode.ALWAYS_ON -> State(
            headlights = true,
            drl = true,
            tail = true,
            brake = lights.brake,
            highBeam = lights.highBeam,
            frontFog = lights.frontFog,
            rearFog = lights.rearFog,
            reverse = lights.reverse,
            allowBlink = true,
        )
        CarLampMode.ALWAYS_OFF -> State(
            headlights = false,
            drl = false,
            tail = false,
            brake = false,
            highBeam = false,
            frontFog = false,
            rearFog = false,
            reverse = false,
            allowBlink = false,
        )
    }

    /** Backwards-compatible overload for callers still resolving lamps from UI theme mode. */
    fun resolve(mode: ThemeMode, night: Boolean, lights: CarLights): State {
        val head = when (mode) {
            ThemeMode.DAY -> lights.head
            ThemeMode.NIGHT -> true
            ThemeMode.AUTO -> night || lights.head
        }
        return State(
            headlights = head,
            drl = true,
            tail = head,
            brake = lights.brake,
            highBeam = lights.highBeam,
            frontFog = lights.frontFog,
            rearFog = lights.rearFog,
            reverse = lights.reverse,
            allowBlink = true,
        )
    }
}

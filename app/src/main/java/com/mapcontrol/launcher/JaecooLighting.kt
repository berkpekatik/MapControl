package com.mapcontrol.launcher

internal object JaecooLighting {
    fun frontWhite(lamps: CarLampPolicy.State, indicatorRequested: Boolean): Float = when {
        indicatorRequested -> 0f
        lamps.tail -> .8f
        lamps.drl && !lamps.headlights && !lamps.highBeam && !lamps.frontFog -> 2f
        else -> 0f
    }

    fun rearFog(lamps: CarLampPolicy.State): Boolean =
        lamps.rearFog && (lamps.headlights || lamps.frontFog)
}

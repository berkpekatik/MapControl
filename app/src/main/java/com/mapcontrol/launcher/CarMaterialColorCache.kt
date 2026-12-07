package com.mapcontrol.launcher

import java.util.IdentityHashMap

/** Last successfully uploaded RGB values. Entries allocate once per material, not once per frame. */
internal class CarMaterialColorCache {
    private val colors = IdentityHashMap<Any, FloatArray>()

    fun matches(material: Any, r: Float, g: Float, b: Float): Boolean {
        val previous = colors[material] ?: return false
        return previous[0] == r && previous[1] == g && previous[2] == b
    }

    fun remember(material: Any, r: Float, g: Float, b: Float) {
        val previous = colors[material]
        if (previous == null) {
            colors[material] = floatArrayOf(r, g, b)
        } else {
            previous[0] = r
            previous[1] = g
            previous[2] = b
        }
    }

    fun clear() = colors.clear()
}

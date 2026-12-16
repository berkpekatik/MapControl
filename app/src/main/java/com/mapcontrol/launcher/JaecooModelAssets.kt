package com.mapcontrol.launcher

import android.content.Context
import java.io.IOException

/** Packaged J7 model and paint configuration. */
internal object JaecooModelAssets {
    const val ASSET = "models/jaecoo_j7.glb"
    const val ATTRIBUTION = "models/jaecoo_j7_model_attribution.txt"

    val twoTone = setOf(CarColor.KUZEY_YESILI, CarColor.KIRMIZI_SIYAH, CarColor.GRAFIT, CarColor.GUMUS_SIYAH)
    val colors = listOf(CarColor.BEYAZ, CarColor.SIYAH, CarColor.GOLGE_GRI, CarColor.GUMUS, CarColor.MODEL_YESILI) + twoTone

    @Volatile private var available: Boolean? = null

    fun isAvailable(context: Context): Boolean = available ?: try {
        context.assets.openFd(ASSET).close()
        true
    } catch (_: IOException) {
        false
    }.also { available = it }
}

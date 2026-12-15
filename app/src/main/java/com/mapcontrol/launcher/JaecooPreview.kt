package com.mapcontrol.launcher

import android.content.Context
import com.mapcontrol.BuildConfig
import java.io.IOException

/** Locally supplied J7 preview. Release builds keep the existing 2D art. */
internal object JaecooPreview {
    const val ASSET = "models/jaecoo_j7.glb"
    const val ATTRIBUTION = "models/jaecoo_j7_model_attribution.txt"

    val colors = listOf(CarColor.BEYAZ, CarColor.SIYAH, CarColor.GOLGE_GRI, CarColor.GUMUS,
        CarColor.GRAFIT, CarColor.KUZEY_YESILI, CarColor.GUMUS_SIYAH)
    val twoTone = setOf(CarColor.GRAFIT, CarColor.KUZEY_YESILI, CarColor.GUMUS_SIYAH)

    fun isAvailable(context: Context): Boolean {
        if (!BuildConfig.DEBUG) return false
        return try {
            context.assets.openFd(ASSET).close()
            true
        } catch (_: IOException) {
            false
        }
    }
}

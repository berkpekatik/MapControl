package com.mapcontrol.launcher

import com.google.android.filament.MaterialInstance

/**
 * A soft pearl-like finish using the paint's existing metallic / clear-coat uniforms.
 * No flake texture, extra pass, iridescence shader or per-frame colour animation.
 * This is an appearance approximation, not a physical mica simulation.
 */
internal object CarPaintFinish {
    data class Finish(
        val metallic: Float,
        val roughness: Float,
        val clearCoat: Float,
        val clearCoatRoughness: Float,
    )

    private val tiggo8PmStandard = Finish(0.18f, 0.10f, 0.85f, 0.07f)
    private val tiggo7Standard = Finish(0.09f, 0.10f, 0.85f, 0.07f)
    val tiggo7ProMaxRoof = Finish(0.30f, 0.20f, 1.00f, 0.07f)

    fun forColor(model: CarModel, color: CarColor): Finish? = when (model) {
        CarModel.JAECOO7 -> when (color) {
            CarColor.BEYAZ -> Finish(.14f, .23f, .93f, .10f)
            CarColor.SIYAH -> Finish(.23f, .21f, .95f, .09f)
            CarColor.GUMUS, CarColor.GUMUS_SIYAH -> Finish(.38f, .25f, .92f, .11f)
            else -> Finish(.29f, .24f, .93f, .10f)
        }
        CarModel.TIGGO8_PM -> when (color) {
            CarColor.SIYAH -> Finish(0.27f, 0.19f, 0.85f, 0.095f)
            CarColor.BEYAZ, CarColor.BEYAZ_SIYAH -> Finish(0.14f, 0.20f, 0.95f, 0.11f)
            CarColor.YILDIZ_MORU -> Finish(0.28f, 0.18f, 0.90f, 0.10f)
            CarColor.ZUMRUT_YESILI -> Finish(0.25f, 0.18f, 0.90f, 0.10f)
            else -> tiggo8PmStandard
        }
        CarModel.TIGGO7_PM -> when (color) {
            CarColor.BEYAZ, CarColor.BEYAZ_SIYAH -> Finish(0.30f, 0.24f, 1.00f, 0.105f)
            CarColor.KIRMIZI, CarColor.KIRMIZI_SIYAH -> Finish(0.40f, 0.22f, 1.00f, 0.095f)
            CarColor.SIYAH -> Finish(0.45f, 0.20f, 1.00f, 0.07f)
            CarColor.TEKNOLOJI_GRI -> Finish(0.75f, 0.25f, 1.00f, 0.07f)
            CarColor.ARTEMIS_SIYAH -> Finish(0.45f, 0.18f, 1.00f, 0.07f)
            else -> tiggo7Standard
        }
        CarModel.TIGGO -> when (color) {
            CarColor.BEYAZ, CarColor.BEYAZ_SIYAH -> Finish(0.14f, 0.20f, 0.95f, 0.105f)
            CarColor.KIRMIZI, CarColor.KIRMIZI_SIYAH -> Finish(0.23f, 0.17f, 0.92f, 0.095f)
            else -> tiggo7Standard
        }
        else -> null
    }

    fun applyTo(material: MaterialInstance, finish: Finish) {
        material.setParameter("metallicFactor", finish.metallic)
        material.setParameter("roughnessFactor", finish.roughness)
        material.setParameter("clearCoatFactor", finish.clearCoat)
        material.setParameter("clearCoatRoughnessFactor", finish.clearCoatRoughness)
    }
}

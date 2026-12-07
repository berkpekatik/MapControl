package com.mapcontrol.launcher

import com.mapcontrol.R

/**
 * Tiggo 7 colours from the supplied GLB's seven factory paint configurations.
 *
 * @author Eray Burak CAKIR
 */
internal object CarPaintPalette {
    private val tiggo7 = listOf(CarColor.BEYAZ, CarColor.SIYAH, CarColor.GUMUS, CarColor.GOLGE_GRI,
        CarColor.TEKNOLOJI_GRI, CarColor.KIRMIZI_SIYAH, CarColor.BEYAZ_SIYAH)
    private val standard = listOf(CarColor.GRAFIT, CarColor.SIYAH, CarColor.BEYAZ,
        CarColor.GUMUS, CarColor.KIRMIZI, CarColor.MAVI)
    // Chery Türkiye Tiggo 8 catalogue, colour page (2026): no blue or red option.
    private val tiggo8 = listOf(CarColor.BEYAZ, CarColor.KUZEY_YESILI, CarColor.BAMBU,
        CarColor.SIYAH, CarColor.KUM_GRI)

    /** 2D keeps the six colours that have raster artwork for every model; only the 3D scenes use model paints. */
    fun colors(model: CarModel, threeD: Boolean): List<CarColor> = when {
        !threeD -> standard
        model == CarModel.TIGGO -> tiggo7
        model == CarModel.TIGGO8 -> tiggo8
        else -> standard
    }

    fun normalize(model: CarModel, color: CarColor, threeD: Boolean = true): CarColor = if (!threeD) {
        toStandard(color)
    } else if (model == CarModel.TIGGO) {
        when (color) {
            CarColor.GRAFIT, CarColor.BAMBU, CarColor.KUZEY_YESILI -> CarColor.GOLGE_GRI
            CarColor.MAVI -> CarColor.TEKNOLOJI_GRI
            CarColor.KUM_GRI -> CarColor.GUMUS
            CarColor.KIRMIZI -> CarColor.KIRMIZI_SIYAH
            else -> color
        }
    } else if (model == CarModel.TIGGO8) {
        when (color) {
            CarColor.BEYAZ_SIYAH -> CarColor.BEYAZ
            in tiggo8 -> color
            else -> CarColor.KUM_GRI
        }
    } else toStandard(color)

    private fun toStandard(color: CarColor): CarColor =
        when (color) {
            CarColor.TEKNOLOJI_GRI -> CarColor.GUMUS
            CarColor.GOLGE_GRI -> CarColor.GRAFIT
            CarColor.KIRMIZI_SIYAH -> CarColor.KIRMIZI
            CarColor.BEYAZ_SIYAH -> CarColor.BEYAZ
            CarColor.BAMBU -> CarColor.GRAFIT
            CarColor.KUZEY_YESILI -> CarColor.GRAFIT
            CarColor.KUM_GRI -> CarColor.GUMUS
            else -> color
        }

    fun isTwoTone(color: CarColor): Boolean = color == CarColor.BEYAZ_SIYAH || color == CarColor.KIRMIZI_SIYAH

    fun label(model: CarModel, color: CarColor): Int = if (model == CarModel.TIGGO) {
        when (color) {
            CarColor.SIYAH -> R.string.car_color_gece_siyahi
            CarColor.BEYAZ -> R.string.car_color_inci_beyazi
            CarColor.GUMUS -> R.string.car_color_gumus_gri
            else -> color.label
        }
    } else if (model == CarModel.TIGGO8) {
        when (color) {
            CarColor.SIYAH -> R.string.car_color_karbon_siyah
            CarColor.BEYAZ -> R.string.car_color_tas_beyaz
            else -> color.label
        }
    } else color.label

    fun bodyColor(model: CarModel, color: CarColor): Int = if (model == CarModel.TIGGO) {
        when (color) {
            CarColor.SIYAH -> 0xFF0D0D0D.toInt()
            CarColor.BEYAZ, CarColor.BEYAZ_SIYAH -> 0xFFF5F5F5.toInt()
            CarColor.GUMUS -> 0xFFA9ADB1.toInt()
            CarColor.TEKNOLOJI_GRI -> 0xFF83878C.toInt()
            CarColor.GOLGE_GRI -> 0xFF4A4E54.toInt()
            else -> color.swatch
        }
    } else if (color == CarColor.BEYAZ_SIYAH) CarColor.BEYAZ.swatch else color.swatch
}

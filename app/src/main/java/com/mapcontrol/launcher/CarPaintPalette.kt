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
    // Tiggo 8 3D paint options.
    private val tiggo8 = listOf(CarColor.BEYAZ, CarColor.KUZEY_YESILI, CarColor.BAMBU,
        CarColor.SIYAH, CarColor.KUM_GRI)
    private val tiggo7Pm = listOf(CarColor.BEYAZ, CarColor.SIYAH, CarColor.TEKNOLOJI_GRI,
        CarColor.KIRMIZI, CarColor.BEYAZ_SIYAH, CarColor.KIRMIZI_SIYAH, CarColor.ARTEMIS_SIYAH)
    // User-supplied Tiggo 8 Pro Max sRGB approximations.
    // BAB (alternative BAA), WAA (solid-white alternative WAB), SAA, GAA, PAA, LAA.
    private val tiggo8Pm = listOf(CarColor.SIYAH, CarColor.BEYAZ, CarColor.GUMUS,
        CarColor.TEKNOLOJI_GRI, CarColor.YILDIZ_MORU, CarColor.MAVI, CarColor.ZUMRUT_YESILI)

    /** Tiggo 7 Pro Max uses one catalogue; its 2D view resolves artwork via CarColor.rasterColor. */
    fun colors(model: CarModel, threeD: Boolean): List<CarColor> = when {
        model == CarModel.OMODA5 -> OmodaPaint.options.keys.toList()
        model == CarModel.TIGGO7_PM -> tiggo7Pm
        !threeD -> standard
        model == CarModel.JAECOO7 -> JaecooModelAssets.colors
        model == CarModel.TIGGO -> tiggo7
        model == CarModel.TIGGO8 -> tiggo8
        model == CarModel.TIGGO8_PM -> tiggo8Pm
        else -> standard
    }

    fun normalize(model: CarModel, color: CarColor, threeD: Boolean = true): CarColor = if (model == CarModel.OMODA5) {
        color.takeIf { it in OmodaPaint.options } ?: OmodaPaint.defaultColor
    } else if (model == CarModel.TIGGO7_PM) {
        when (color) {
            in tiggo7Pm -> color
            CarColor.GRAFIT, CarColor.GOLGE_GRI, CarColor.GUMUS -> CarColor.TEKNOLOJI_GRI
            else -> CarColor.BEYAZ
        }
    } else if (!threeD) {
        toStandard(color)
    } else if (model == CarModel.JAECOO7) {
        when (color) {
            in JaecooModelAssets.colors -> color
            CarColor.TEKNOLOJI_GRI, CarColor.MAVI -> CarColor.GOLGE_GRI
            else -> CarColor.BEYAZ
        }
    } else if (model == CarModel.TIGGO) {
        when (color) {
            CarColor.ARTEMIS_SIYAH -> CarColor.SIYAH
            CarColor.GRAFIT, CarColor.BAMBU, CarColor.KUZEY_YESILI, CarColor.ZUMRUT_YESILI,
            CarColor.MODEL_YESILI -> CarColor.GOLGE_GRI
            CarColor.MAVI, CarColor.YILDIZ_MORU -> CarColor.TEKNOLOJI_GRI
            CarColor.KUM_GRI, CarColor.GUMUS_SIYAH -> CarColor.GUMUS
            CarColor.KIRMIZI -> CarColor.KIRMIZI_SIYAH
            else -> color
        }
    } else if (model == CarModel.TIGGO8) {
        when (color) {
            CarColor.BEYAZ_SIYAH -> CarColor.BEYAZ
            CarColor.ZUMRUT_YESILI -> CarColor.KUZEY_YESILI
            in tiggo8 -> color
            else -> CarColor.KUM_GRI
        }
    } else if (model == CarModel.TIGGO8_PM) {
        when (color) {
            CarColor.BEYAZ_SIYAH -> CarColor.BEYAZ
            CarColor.KUZEY_YESILI -> CarColor.ZUMRUT_YESILI
            CarColor.GRAFIT, CarColor.GOLGE_GRI, CarColor.BAMBU -> CarColor.TEKNOLOJI_GRI
            CarColor.KUM_GRI -> CarColor.GUMUS
            in tiggo8Pm -> color
            else -> CarColor.BEYAZ
        }
    } else toStandard(color)

    private fun toStandard(color: CarColor): CarColor =
        when (color) {
            CarColor.TEKNOLOJI_GRI -> CarColor.GUMUS
            CarColor.GOLGE_GRI -> CarColor.GRAFIT
            CarColor.KIRMIZI_SIYAH -> CarColor.KIRMIZI
            CarColor.BEYAZ_SIYAH -> CarColor.BEYAZ
            CarColor.GUMUS_SIYAH -> CarColor.GUMUS
            CarColor.BAMBU -> CarColor.GRAFIT
            CarColor.KUZEY_YESILI, CarColor.MODEL_YESILI -> CarColor.GRAFIT
            CarColor.KUM_GRI -> CarColor.GUMUS
            CarColor.ARTEMIS_SIYAH -> CarColor.SIYAH
            CarColor.YILDIZ_MORU -> CarColor.MAVI
            CarColor.ZUMRUT_YESILI -> CarColor.GRAFIT
            else -> color
        }

    fun isTwoTone(color: CarColor): Boolean = color == CarColor.BEYAZ_SIYAH || color == CarColor.KIRMIZI_SIYAH || color == CarColor.GUMUS_SIYAH

    fun isTwoTone(model: CarModel, color: CarColor): Boolean =
        if (model == CarModel.JAECOO7) color in JaecooModelAssets.twoTone else isTwoTone(color)

    val tiggo7ProMaxRoofColor = 0xFF17181B.toInt()

    fun label(model: CarModel, color: CarColor): Int = if (model == CarModel.OMODA5) {
        OmodaPaint.option(color).label
    } else if (model == CarModel.JAECOO7) {
        when (color) {
            CarColor.BEYAZ -> R.string.car_color_jaecoo_white
            CarColor.SIYAH -> R.string.car_color_jaecoo_black
            CarColor.GUMUS -> R.string.car_color_jaecoo_silver
            CarColor.GOLGE_GRI -> R.string.car_color_jaecoo_grey
            CarColor.GRAFIT -> R.string.car_color_jaecoo_grey_black
            CarColor.KUZEY_YESILI -> R.string.car_color_jaecoo_green_black
            CarColor.GUMUS_SIYAH -> R.string.car_color_jaecoo_silver_black
            CarColor.KIRMIZI_SIYAH -> R.string.car_color_jaecoo_red_black
            else -> color.label
        }
    } else if (model == CarModel.TIGGO7_PM) {
        when (color) {
            CarColor.BEYAZ -> R.string.car_color_tiggo7_pm_pearl_white
            CarColor.TEKNOLOJI_GRI -> R.string.car_color_tiggo7_pm_metallic_grey
            CarColor.KIRMIZI -> R.string.car_color_tiggo7_pm_chery_red
            CarColor.BEYAZ_SIYAH -> R.string.car_color_tiggo7_pm_white_black
            CarColor.KIRMIZI_SIYAH -> R.string.car_color_tiggo7_pm_red_black
            else -> color.label
        }
    } else if (model == CarModel.TIGGO) {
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
    } else if (model == CarModel.TIGGO8_PM) {
        when (color) {
            CarColor.SIYAH -> R.string.car_color_inci_siyah
            CarColor.BEYAZ -> R.string.car_color_inci_beyazi
            CarColor.GUMUS -> R.string.car_color_gumus_gri
            CarColor.MAVI -> R.string.car_color_gece_mavisi
            else -> color.label
        }
    } else color.label

    fun bodyColor(model: CarModel, color: CarColor): Int = if (model == CarModel.OMODA5) {
        OmodaPaint.option(color).body
    } else if (model == CarModel.JAECOO7) {
        when (color) {
            CarColor.SIYAH -> 0xFF17191C.toInt()
            CarColor.BEYAZ -> 0xFFE5E6E0.toInt()
            CarColor.GUMUS, CarColor.GUMUS_SIYAH -> 0xFFB4B9BD.toInt()
            CarColor.GOLGE_GRI, CarColor.GRAFIT -> 0xFF818B8D.toInt()
            CarColor.MODEL_YESILI, CarColor.KUZEY_YESILI -> CarColor.MODEL_YESILI.swatch
            CarColor.KIRMIZI, CarColor.KIRMIZI_SIYAH -> 0xFFA52635.toInt()
            else -> color.swatch
        }
    } else if (model == CarModel.TIGGO7_PM) {
        when (color) {
            CarColor.KIRMIZI, CarColor.KIRMIZI_SIYAH -> 0xFFB51F32.toInt()
            CarColor.BEYAZ, CarColor.BEYAZ_SIYAH -> 0xFFE8E7E3.toInt()
            CarColor.SIYAH -> 0xFF202124.toInt()
            CarColor.ARTEMIS_SIYAH -> 0xFF101114.toInt()
            CarColor.TEKNOLOJI_GRI -> 0xFF777D82.toInt()
            else -> color.swatch
        }
    } else if (model == CarModel.TIGGO) {
        when (color) {
            CarColor.SIYAH -> 0xFF0D0D0D.toInt()
            CarColor.BEYAZ, CarColor.BEYAZ_SIYAH -> 0xFFF5F5F5.toInt()
            CarColor.GUMUS -> 0xFFA9ADB1.toInt()
            CarColor.TEKNOLOJI_GRI -> 0xFF83878C.toInt()
            CarColor.GOLGE_GRI -> 0xFF4A4E54.toInt()
            else -> color.swatch
        }
    } else if (model == CarModel.TIGGO8_PM) {
        when (color) {
            CarColor.SIYAH -> 0xFF101216.toInt()          // BAB Ink / Obsidian Black
            CarColor.BEYAZ -> 0xFFF3F2EC.toInt()          // WAA Khaki / Pearl White
            CarColor.GUMUS -> 0xFFB0B5BC.toInt()          // SAA Nasdaq Silver
            CarColor.TEKNOLOJI_GRI -> 0xFF6F757C.toInt()  // GAA Technology / Phantom Grey
            CarColor.YILDIZ_MORU -> 0xFF3E2B52.toInt()    // PAA Starry Purple
            CarColor.MAVI -> 0xFF1B345E.toInt()           // LAA Deep Sea Blue
            CarColor.ZUMRUT_YESILI -> 0xFF1B4A40.toInt()  // Aurora Green
            else -> color.swatch
        }
    } else if (color == CarColor.BEYAZ_SIYAH) CarColor.BEYAZ.swatch else color.swatch
}

package com.mapcontrol.launcher

import com.mapcontrol.R

/** MapControl preference keys mapped to the Omoda GLB's named material variants. */
internal object OmodaPaint {
    data class Option(val variant: String, val label: Int, val body: Int)
    val roofBlack = 0xFF111316.toInt()
    val options = linkedMapOf(
        CarColor.KIRMIZI to Option("red", R.string.car_color_kirmizi, 0xFFB51D2E.toInt()),
        CarColor.SIYAH to Option("black", R.string.car_color_siyah, roofBlack),
        CarColor.BEYAZ to Option("white", R.string.car_color_beyaz, 0xFFF2F2EF.toInt()),
        CarColor.TEKNOLOJI_GRI to Option("gray", R.string.car_color_omoda_gray, 0xFF62686D.toInt()),
        CarColor.GUMUS to Option("silver", R.string.car_color_gumus, 0xFFB8BDC3.toInt()),
        CarColor.KUZEY_YESILI to Option("green", R.string.car_color_omoda_green, 0xFF52645B.toInt()),
        CarColor.GUMUS_SIYAH to Option("silver_black", R.string.car_color_omoda_silver_black, 0xFFB8BDC3.toInt()),
        CarColor.BEYAZ_SIYAH to Option("white_black", R.string.car_color_omoda_white_black, 0xFFF2F2EF.toInt()),
    )
    val defaultColor = CarColor.GUMUS_SIYAH

    fun option(color: CarColor): Option = options[color] ?: options.getValue(defaultColor)
}

package com.mapcontrol.launcher

import java.time.LocalDate

/** Yılbaşı kar efekti sezonu: 15 Aralık - 2 Ocak (dahil). Saf mantık; JVM'de sınanır. */
object SnowSeason {

    fun isActive(month: Int, day: Int): Boolean = when (month) {
        12 -> day >= 15
        1 -> day <= 2
        else -> false
    }

    /** Cihazın yerel tarihine göre. */
    fun isActiveNow(): Boolean {
        val today = LocalDate.now()
        return isActive(today.monthValue, today.dayOfMonth)
    }
}

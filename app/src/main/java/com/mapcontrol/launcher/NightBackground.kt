package com.mapcontrol.launcher

import android.content.Context

/** Saved color for the localized light behind the vehicle. */
object NightBackground {
    private const val KEY = "night_background"
    var index: Int = 1
        private set
    @JvmStatic fun get(context: Context): Int = context.applicationContext
        .getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        .getInt(KEY, 1).coerceIn(0, 3)
    @JvmStatic fun set(context: Context, value: Int) {
        index = value.coerceIn(0, 3)
        context.applicationContext.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY, index).apply()
    }
    fun load(context: Context) { index = get(context) }
    fun glowColor(): Int = if (LauncherTheme.night) {
        intArrayOf(0, 0x703D5876, 0x705F2C42, 0x70653A2C)[index]
    } else {
        intArrayOf(0, 0x60627F9D, 0x608F526D, 0x60906449)[index]
    }
}
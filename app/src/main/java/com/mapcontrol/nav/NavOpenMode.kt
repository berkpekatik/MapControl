package com.mapcontrol.nav

/** "Navigasyonla birlikte aç" kartının seçenekleri; iki tercihten okunur. */
enum class NavOpenMode(val autoProjection: Boolean, val smart: Boolean) {
    OFF(false, false),
    OPEN(true, false),
    SMART(true, true);

    companion object {
        @JvmStatic
        fun of(autoProjection: Boolean, smart: Boolean): NavOpenMode = when {
            !autoProjection -> OFF
            smart -> SMART
            else -> OPEN
        }
    }
}

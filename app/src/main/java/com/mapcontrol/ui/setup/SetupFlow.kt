package com.mapcontrol.ui.setup

/** Only visits screens the user actually chose. Back follows that same path. */
internal enum class Step(val section: Int) {
    LANGUAGE(0), TERMS(1), VEHICLE(2), APPEARANCE(2), WIFI(3), APPS(3), INSTALL(3),
    DISPLAY(4), QUICK(4), ACCESS(4), DRIVE(5), ASSISTS(6),
    CLIMATE(7), MOBILE(8), PAIR(8), PAIR_WIFI(8), HOME(9), STARTUP(10), MENU(11), FINISH(12);

    companion object {
        fun installPath() = generateSequence(LANGUAGE) { if (it == APPS) null else it.next() }.toList()
    }

    val isWifi get() = this == WIFI || this == PAIR_WIFI

    fun next(yes: Boolean = true): Step = when (this) {
        LANGUAGE -> TERMS
        TERMS -> VEHICLE
        VEHICLE -> APPEARANCE
        APPEARANCE -> WIFI
        WIFI -> if (yes) APPS else DRIVE
        APPS -> if (yes) DISPLAY else DRIVE
        INSTALL -> APPS
        DISPLAY -> if (yes) QUICK else DRIVE
        QUICK -> if (yes) ACCESS else DRIVE
        ACCESS -> DRIVE
        DRIVE -> ASSISTS
        ASSISTS -> CLIMATE
        CLIMATE -> MOBILE
        MOBILE -> if (yes) PAIR else HOME
        PAIR -> if (yes) HOME else PAIR_WIFI
        PAIR_WIFI -> if (yes) PAIR else HOME
        HOME -> STARTUP
        STARTUP -> MENU
        MENU -> FINISH
        FINISH -> error("Already at the last step")
    }
}

/** Suggestions only. These are Launcher overrides, not vehicle or screen configuration. */
internal object SetupVehicles {
    fun suggestions(firmware: String): List<Int> = when {
        firmware.contains("CHERY_T1EJ", true) -> listOf(2)
        firmware.contains("CHERY_T18T28", true) -> listOf(3, 4)
        firmware.contains("CHERY_T19C", true) -> listOf(5, 6, 1)
        else -> emptyList()
    }
}

internal object SetupMaps {
    val packages = listOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps", "com.google.android.apps.maps",
        "com.waze", "com.sygic.aura", "com.here.app.maps", "net.osmand", "net.osmand.plus",
        "app.organicmaps", "com.tomtom.gplay.navapp", "ru.dublgis.dgismobile", "com.mapswithme.maps.pro")
}

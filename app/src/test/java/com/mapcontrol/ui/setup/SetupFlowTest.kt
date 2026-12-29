package com.mapcontrol.ui.setup

import com.mapcontrol.launcher.CarModel
import com.mapcontrol.launcher.VehicleProfile
import org.junit.Assert.*
import org.junit.Test

class SetupFlowTest {
    @Test fun languageIsFollowedByConsentAndVehicleDetails() {
        assertEquals(Step.TERMS, Step.LANGUAGE.next())
        assertEquals(Step.VEHICLE, Step.TERMS.next())
        assertEquals(Step.APPEARANCE, Step.VEHICLE.next())
        assertEquals(Step.WIFI, Step.APPEARANCE.next())
    }

    @Test fun returningFromAndroidInstallerRestoresDetailsBeforeWifi() {
        assertEquals(listOf(Step.LANGUAGE, Step.TERMS, Step.VEHICLE, Step.APPEARANCE, Step.WIFI, Step.APPS),
            Step.installPath())
    }

    @Test fun skippingDownloadsOrPairingStillAllowsDriveMemoryAndLauncher() {
        assertEquals(Step.DRIVE, Step.WIFI.next(false))
        assertEquals(Step.ASSISTS, Step.DRIVE.next())
        assertEquals(Step.CLIMATE, Step.ASSISTS.next())
        assertEquals(Step.MOBILE, Step.CLIMATE.next())
        assertEquals(Step.MOBILE, Step.CLIMATE.next(false))
        assertEquals(Step.HOME, Step.MOBILE.next(false))
        assertEquals(Step.STARTUP, Step.HOME.next(false))
        assertEquals(Step.STARTUP, Step.HOME.next(true))
        assertEquals(Step.MENU, Step.STARTUP.next(false))
        assertEquals(Step.MENU, Step.STARTUP.next(true))
        assertEquals(Step.FINISH, Step.MENU.next())
    }

    @Test fun pairingCanReconnectWithoutReopeningDownloads() {
        assertEquals(Step.PAIR, Step.MOBILE.next())
        assertEquals(Step.PAIR_WIFI, Step.PAIR.next(false))
        assertTrue(Step.PAIR_WIFI.isWifi)
        assertEquals(Step.PAIR, Step.PAIR_WIFI.next())
        assertEquals(Step.HOME, Step.PAIR_WIFI.next(false))
        assertEquals(Step.HOME, Step.PAIR.next())
    }

    @Test fun projectionRequiresAnAppAndQuickSetupIsOptional() {
        assertEquals(Step.APPS, Step.WIFI.next(true))
        assertEquals(Step.DRIVE, Step.APPS.next(false))
        assertEquals(Step.DISPLAY, Step.APPS.next(true))
        assertEquals(Step.DRIVE, Step.DISPLAY.next(false))
        assertEquals(Step.QUICK, Step.DISPLAY.next(true))
        assertEquals(Step.ACCESS, Step.QUICK.next(true))
        assertEquals(Step.DRIVE, Step.ACCESS.next())
        assertEquals(Step.DRIVE, Step.QUICK.next(false))
    }

    @Test fun firmwareSuggestsOnlyAndDoesNotForceAnAmbiguousModel() {
        fun models(build: String) = SetupVehicles.suggestions(build).map { CarModel.choose(it, VehicleProfile.TIGGO7) }
        assertEquals(listOf(CarModel.JAECOO7), models("chery_t1ej_V1.1"))
        assertEquals(listOf(CarModel.TIGGO8, CarModel.TIGGO8_PM), models("HU CHERY_T18T28"))
        val t19 = models("CHERY_T19C_2026")
        assertTrue(CarModel.TIGGO7_PM in t19 && CarModel.OMODA5 in t19)
        assertTrue(models("unknown").isEmpty())
    }
}

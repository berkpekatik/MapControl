package com.mapcontrol.ui.setup

import com.mapcontrol.ui.builder.StartupFeature
import org.junit.Assert.*
import org.junit.Test

class StartupFeatureTest {
    @Test fun sharesTheDriveMemoryValuesIncludingTheSeparateChildLockAction() {
        val values = StartupFeature.values().associate { it.key to it.value(true) }
        assertEquals(mapOf(
            "issSetting" to 0, "spdLimitSetting" to 2, "ldwSetting" to 2, "ldpSetting" to 2,
            "fcwSetting" to 2, "aebSetting" to 2, "cpdSetting" to 2, "childLockSetting" to 1
        ), values)
        assertTrue(StartupFeature.values().all { it.value(false) == -1 })
    }

    @Test fun disablingCollisionWarningAndEmergencyBrakingRequiresConfirmation() {
        assertEquals(setOf(StartupFeature.FCW, StartupFeature.AEB),
            StartupFeature.values().filter { it.needsConfirmation(true) }.toSet())
        assertFalse(StartupFeature.values().any { it.needsConfirmation(false) })
    }
}

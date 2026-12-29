package com.mapcontrol.nav

import org.junit.Assert.assertEquals
import org.junit.Test

class NavOpenModeTest {

    @Test
    fun fourPreferenceCombinations() {
        assertEquals(NavOpenMode.OFF, NavOpenMode.of(autoProjection = false, smart = false))
        // Telefon arayüzü yalnız ilk tercihi kapatır: Akıllı da durmalı.
        assertEquals(NavOpenMode.OFF, NavOpenMode.of(autoProjection = false, smart = true))
        assertEquals(NavOpenMode.OPEN, NavOpenMode.of(autoProjection = true, smart = false))
        assertEquals(NavOpenMode.SMART, NavOpenMode.of(autoProjection = true, smart = true))
    }

    @Test
    fun everyModeReadsBackFromWhatItWrites() {
        for (mode in NavOpenMode.values()) {
            assertEquals(mode, NavOpenMode.of(mode.autoProjection, mode.smart))
        }
    }
}

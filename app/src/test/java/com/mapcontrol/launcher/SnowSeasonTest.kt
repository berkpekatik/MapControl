package com.mapcontrol.launcher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnowSeasonTest {
    @Test
    fun boundaries() {
        assertFalse(SnowSeason.isActive(12, 14))
        assertTrue(SnowSeason.isActive(12, 15))
        assertTrue(SnowSeason.isActive(12, 31))
        assertTrue(SnowSeason.isActive(1, 1))
        assertTrue(SnowSeason.isActive(1, 2))
        assertFalse(SnowSeason.isActive(1, 3))
    }

    @Test
    fun outOfSeason() {
        assertFalse(SnowSeason.isActive(7, 20))
        assertFalse(SnowSeason.isActive(11, 30))
        assertFalse(SnowSeason.isActive(2, 1))
    }
}

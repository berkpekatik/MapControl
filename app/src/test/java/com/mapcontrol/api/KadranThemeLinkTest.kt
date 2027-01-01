package com.mapcontrol.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KadranThemeLinkTest {
    private val maps = listOf("harita" to "246,192,1028,602", "mini_harita" to "695,245,1225,565")

    @Test
    fun readsWhenARowSaysSo() {
        assertTrue(readsApproach(listOf("yaklasma" to "1")))
        assertTrue(readsApproach(listOf(maps[0], "yaklasma" to "1", maps[1])))
    }

    @Test
    fun anythingElseIsNo() {
        assertFalse(readsApproach(listOf("yaklasma" to "0")))
        assertFalse(readsApproach(emptyList()))
        assertFalse(readsApproach(maps))
        assertFalse(readsApproach(listOf(null to "1", "yaklasma" to null, null to null)))
    }
}

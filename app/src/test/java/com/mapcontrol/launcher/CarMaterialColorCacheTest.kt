package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class CarMaterialColorCacheTest {
    @Test fun firstUploadIncludingBlackIsNotSkippedAndEachComponentCanChange() {
        val cache = CarMaterialColorCache()
        val material = Any()
        assertFalse(cache.matches(material, 0f, 0f, 0f))
        cache.remember(material, 0f, 0f, 0f)
        assertTrue(cache.matches(material, 0f, 0f, 0f))
        for (rgb in listOf(floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 1f, 0f), floatArrayOf(0f, 0f, 1f))) {
            assertFalse(cache.matches(material, rgb[0], rgb[1], rgb[2]))
        }
    }

    @Test fun equalButDistinctMaterialObjectsDoNotShareAnUpload() {
        data class MaterialKey(val name: String)
        val first = MaterialKey("lamp")
        val second = MaterialKey("lamp")
        val cache = CarMaterialColorCache()
        cache.remember(first, 1f, 0.28f, 0.01f)
        assertFalse(cache.matches(second, 1f, 0.28f, 0.01f))
        cache.remember(second, 0f, 0f, 0f)
        assertTrue(cache.matches(first, 1f, 0.28f, 0.01f))
    }

    @Test fun emissiveAndBaseColorRemainIndependentAndReloadForcesAnUpload() {
        val base = CarMaterialColorCache()
        val emissive = CarMaterialColorCache()
        val material = Any()
        base.remember(material, 0.8f, 0.82f, 0.84f)
        assertFalse(emissive.matches(material, 0.8f, 0.82f, 0.84f))
        emissive.remember(material, 1f, 0.28f, 0.01f)
        assertTrue(base.matches(material, 0.8f, 0.82f, 0.84f))
        emissive.clear()
        assertFalse(emissive.matches(material, 1f, 0.28f, 0.01f))
    }
}

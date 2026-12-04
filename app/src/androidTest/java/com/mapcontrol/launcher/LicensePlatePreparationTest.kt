package com.mapcontrol.launcher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LicensePlatePreparationTest {
    @Test fun modelPreparationIncludesSuffixedPaintWithoutChangingOtherMaterials() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bytes = context.assets.open("models/tiggo8_2026_prestige.glb").use { it.readBytes() }
        val original = GlbModelData.read(bytes).document.getJSONArray("materials")
        val plate = LicensePlate.bitmap(context, "34 ABC 123")
        val prepared = try { ModelPreparation.prepare(bytes, plate) } finally { plate.recycle() }
        val materials = GlbModelData.read(prepared).document.getJSONArray("materials")
        var painted = 0
        for (i in 0 until materials.length()) {
            val material = materials.getJSONObject(i)
            val name = material.optString("name")
            when (name.substringBefore('.')) {
                "Mat_Body_Paint", "Car paint" -> {
                    painted++
                    assertEquals(0.10, material.getJSONObject("pbrMetallicRoughness").getDouble("roughnessFactor"), 0.0001)
                    assertEquals(0.85, material.getJSONObject("extensions")
                        .getJSONObject("KHR_materials_clearcoat").getDouble("clearcoatFactor"), 0.0001)
                }
                "NumberPlate" -> assertTrue(material.getJSONObject("extensions").has("KHR_materials_unlit"))
                else -> assertEquals(original.getJSONObject(i).toString(), material.toString())
            }
        }
        assertTrue("Verify the body and suffixed door-frame paint materials", painted >= 2)
    }

    @Test fun preparingOnlyThePlatePreservesBodyPaintSettings() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bytes = context.assets.open("models/tiggo8_2026_prestige.glb").use { it.readBytes() }
        val original = GlbModelData.read(bytes).document.getJSONArray("materials")
        val plate = LicensePlate.bitmap(context)
        val prepared = try {
            GlbModelData.read(bytes).also { LicensePlate.embed(it, plate) }.encode()
        } finally {
            plate.recycle()
        }
        val materials = GlbModelData.read(prepared).document.getJSONArray("materials")
        for (i in 0 until materials.length()) {
            if (original.getJSONObject(i).optString("name") != "NumberPlate") {
                assertEquals(original.getJSONObject(i).toString(), materials.getJSONObject(i).toString())
            }
        }
    }
}

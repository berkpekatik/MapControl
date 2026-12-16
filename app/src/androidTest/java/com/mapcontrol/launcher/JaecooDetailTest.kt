package com.mapcontrol.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class JaecooDetailTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun mirrorsAndExteriorRailsUseDedicatedMaterials() {
        val context = instrumentation.targetContext
        val document = GlbModelData.read(context.assets.open(JaecooModelAssets.ASSET).use { it.readBytes() }).document
        val nodes = document.getJSONArray("nodes")
        val meshes = document.getJSONArray("meshes")
        val materials = document.getJSONArray("materials")
        val names = (0 until nodes.length()).associateBy { nodes.getJSONObject(it).getString("name") }
        val materialNames = (0 until materials.length()).map { materials.getJSONObject(it).getString("name") }
        assertTrue(materialNames.containsAll(listOf(
            "Roof_Exterior_Rail_Black", "Roof_Glass_Smoked", "Mat_J7_Roof_Paint",
            "Mirror_Gloss_Cap", "Mirror_Satin_Stalk", "Mirror_Lower_Shell",
        )))

        for ((side, door) in listOf("L" to "FL", "R" to "FR")) {
            val opticIndex = names.getValue("Mirror_Optics_$side")
            val children = nodes.getJSONObject(names.getValue("Door_${door}_Pivot")).getJSONArray("children")
            assertTrue((0 until children.length()).any { children.getInt(it) == opticIndex })
            val optic = nodes.getJSONObject(opticIndex)
            val primitives = meshes.getJSONObject(optic.getInt("mesh")).getJSONArray("primitives")
            val lens = (0 until primitives.length()).map { primitives.getJSONObject(it) }
                .single { materialNames[it.getInt("material")] == "Mat_J7_MirrorTurn_$side" }
            val accessor = document.getJSONArray("accessors").getJSONObject(lens.getJSONObject("attributes").getInt("POSITION"))
            val width = accessor.getJSONArray("max").getDouble(2) - accessor.getJSONArray("min").getDouble(2)
            assertTrue("Mirror lens spans the housing", width > .15)
        }
    }

    @Test fun allNinePaintsReachTheExistingSceneWithoutReloadingIt() {
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val colorKey = CarColorPrefs.key(CarModel.JAECOO7)
        val oldColor = prefs.getString(colorKey, null)
        val old3d = prefs.all["jaecoo7_3d"] as? Boolean
        val oldModel = CarModel.demoOverride
        val oldProfile = VehicleProfile.demoOverride
        prefs.edit().putBoolean("jaecoo7_3d", true).commit()
        val activity = instrumentation.startActivitySync(Intent(context, HomeLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("launcher_demo", true)
            .putExtra(CarModel.EXTRA_MODEL, "jaecoo7")
            .putExtra(VehicleProfile.EXTRA_PROFILE, "portrait")) as HomeLauncherActivity
        try {
            val assetField = Car3DStageView::class.java.getDeclaredField("asset").apply { isAccessible = true }
            val colorField = Car3DStageView::class.java.getDeclaredField("currentColor").apply { isAccessible = true }
            var scene: Car3DStageView? = null
            var asset: Any? = null
            val end = SystemClock.uptimeMillis() + 15_000
            while (asset == null && SystemClock.uptimeMillis() < end) {
                instrumentation.runOnMainSync {
                    scene = sceneIn(activity.window.decorView)
                    asset = scene?.let(assetField::get)
                }
                if (asset == null) SystemClock.sleep(100)
            }
            assertNotNull("The J7 scene must be loaded", asset)
            val colors = JaecooModelAssets.colors
            assertEquals(9, colors.distinct().size)
            assertEquals(4, colors.count { CarPaintPalette.isTwoTone(CarModel.JAECOO7, it) })
            assertEquals(
                CarPaintPalette.bodyColor(CarModel.JAECOO7, CarColor.MODEL_YESILI),
                CarPaintPalette.bodyColor(CarModel.JAECOO7, CarColor.KUZEY_YESILI),
            )

            for (paint in colors) {
                instrumentation.runOnMainSync { CarColorPrefs.set(activity, paint) }
                instrumentation.waitForIdleSync()
                instrumentation.runOnMainSync {
                    assertEquals(paint, colorField.get(scene))
                    assertSame(asset, assetField.get(sceneIn(activity.window.decorView)))
                }
                if (InstrumentationRegistry.getArguments().getString("captureJaecooPaint") == "true") {
                    SystemClock.sleep(if (paint == colors.first()) 1_200 else 300)
                    val screenshot = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
                    val file = File(context.filesDir, "j7-paint-${paint.key}.png")
                    file.outputStream().use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    screenshot.recycle()
                }
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            prefs.edit().apply {
                if (oldColor == null) remove(colorKey) else putString(colorKey, oldColor)
                if (old3d == null) remove("jaecoo7_3d") else putBoolean("jaecoo7_3d", old3d)
            }.commit()
            CarModel.demoOverride = oldModel
            VehicleProfile.demoOverride = oldProfile
        }
    }

    private fun sceneIn(view: View): Car3DStageView? {
        if (view is Car3DStageView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) sceneIn(view.getChildAt(i))?.let { return it }
        }
        return null
    }
}

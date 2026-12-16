package com.mapcontrol.launcher

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ContextThemeWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mapcontrol.R
import com.google.android.filament.View as FilamentView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JaecooModelTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test fun previewAssetHasFourIndependentWindowsAndOneSharedWheelMesh() {
        assumeTrue(JaecooModelAssets.isAvailable(context))
        val bytes = context.assets.open(JaecooModelAssets.ASSET).use { it.readBytes() }
        val document = GlbModelData.read(bytes).document
        val nodes = document.getJSONArray("nodes")
        val byName = (0 until nodes.length()).associateBy { nodes.getJSONObject(it).getString("name") }
        val meshes = mutableSetOf<Int>()
        for (side in listOf("FL", "FR", "RL", "RR")) {
            val window = byName.getValue("Glass_$side")
            val children = nodes.getJSONObject(byName.getValue("Door_${side}_Pivot")).getJSONArray("children")
            assertTrue((0 until children.length()).any { children.getInt(it) == window })
            assertTrue(CarTapProjection.tapOutlines(bytes).getValue("Glass_$side").size >= 5)
            meshes.add(nodes.getJSONObject(byName.getValue("Wheel_$side")).getInt("mesh"))
        }
        assertEquals(1, meshes.size)
        val geometry = document.getJSONArray("meshes")
        for (plate in listOf("Plate_Front", "Plate_Rear")) {
            val index = nodes.getJSONObject(byName.getValue(plate)).getInt("mesh")
            val primitive = geometry.getJSONObject(index).getJSONArray("primitives").getJSONObject(0)
            assertTrue("$plate needs UVs after compression",
                primitive.getJSONObject("attributes").has("TEXCOORD_0"))
        }
        assertTrue("Trunk_Pivot" in byName)
        assertTrue("Sunroof_Glass" in byName)
        assertTrue(byName.keys.any { it.endsWith("Fixed_Panorama_12") })
        assertFalse("Hood_Pivot" in byName)
    }

    @Test fun launcherRoutesVehicleStateAndFallsBackToRaster() {
        assumeTrue(JaecooModelAssets.isAvailable(context))
        val previousActive = CarModel.active
        val previousDemo = CarModel.demoOverride
        val previousSelection = HomeScreenPrefs.carModelIndex(context)
        val preferences = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val previous3d = preferences.all["jaecoo7_3d"] as? Boolean
        try {
            CarModel.demoOverride = null
            HomeScreenPrefs.setCarModelIndex(context, 2)
            HomeScreenPrefs.setModel3d(context, true)
            assertEquals(CarModel.JAECOO7, CarModel.resolve(context))
            instrumentation.runOnMainSync {
                val wrapper = ContextThemeWrapper(context, R.style.Theme_MapControl)
                val view = LauncherCarView(wrapper)
                try {
                    assertTrue(view.is3d)
                    val scene = view.getChildAt(0) as Car3DStageView
                    fun field(name: String) = scene.javaClass.getDeclaredField(name).apply { isAccessible = true }
                    val windows = listOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RR)
                    view.setOpen(setOf(CarPart.DOOR_FL, CarPart.TRUNK, CarPart.HOOD), false)
                    view.setGlass(windows, false, false)
                    view.setRoof(RoofState(shade = .8f, glass = .5f), false)
                    val open = field("partCurrent").get(scene) as FloatArray
                    val glass = field("glassCurrent").get(scene) as FloatArray
                    assertEquals(1f, open[CarPart.DOOR_FL.ordinal], 0f)
                    assertEquals(1f, open[CarPart.TRUNK.ordinal], 0f)
                    assertEquals(0f, open[CarPart.HOOD.ordinal], 0f)
                    assertEquals(listOf(1f, 0f, 0f, 1f), glass.toList())
                    assertEquals(.5f, field("roofSlideCurrent").getFloat(scene), 0f)
                    view.setRoof(RoofState(shade = 1f, tilt = true), false)
                    assertEquals(1f, field("roofTiltCurrent").getFloat(scene), 0f)
                } finally {
                    view.destroy()
                }
                HomeScreenPrefs.setModel3d(context, false)
                val fallback = LauncherCarView(wrapper)
                try {
                    assertFalse(fallback.is3d)
                    assertTrue(fallback.getChildAt(0) is CarStageView)
                } finally {
                    fallback.destroy()
                }
            }
        } finally {
            CarModel.demoOverride = previousDemo
            CarModel.active = previousActive
            HomeScreenPrefs.setCarModelIndex(context, previousSelection)
            preferences.edit().apply {
                if (previous3d == null) remove("jaecoo7_3d") else putBoolean("jaecoo7_3d", previous3d)
            }.commit()
        }
    }

    @Test fun smokedGlassKeepsItsCorrectParentAndDoesNotTintTheFrontWindows() {
        assumeTrue(JaecooModelAssets.isAvailable(context))
        val document = GlbModelData.read(context.assets.open(JaecooModelAssets.ASSET).use { it.readBytes() }).document
        val nodes = document.getJSONArray("nodes")
        val meshes = document.getJSONArray("meshes")
        val materials = document.getJSONArray("materials")
        val names = (0 until nodes.length()).associateBy { nodes.getJSONObject(it).getString("name") }

        fun glassMaterial(node: String): org.json.JSONObject {
            val mesh = meshes.getJSONObject(nodes.getJSONObject(names.getValue(node)).getInt("mesh"))
            return materials.getJSONObject(mesh.getJSONArray("primitives").getJSONObject(0).getInt("material"))
        }
        fun opacity(material: org.json.JSONObject): Double = material.getJSONObject("pbrMetallicRoughness")
            .getJSONArray("baseColorFactor").getDouble(3)

        val front = glassMaterial("Glass_FL")
        assertEquals("Window_Glass", front.getString("name"))
        assertEquals(front.getString("name"), glassMaterial("Glass_FR").getString("name"))
        for ((node, materialName) in listOf(
            "Glass_RL" to "Rear_Side_Glass_Smoked", "Glass_RR" to "Rear_Side_Glass_Smoked",
            "J7_Fixed_Rear_Quarter_Glass_16" to "Rear_Side_Glass_Smoked",
            "Trunk_Pivot_Hatch_Glass_16" to "Hatch_Glass_Smoked",
            "Sunroof_Glass_Sliding_Panorama_12" to "Roof_Glass_Smoked",
            "J7_Fixed_Panorama_12" to "Roof_Glass_Smoked",
        )) {
            val material = glassMaterial(node)
            assertEquals(node, materialName, material.getString("name"))
            assertEquals(node, "BLEND", material.getString("alphaMode"))
            assertTrue(node, opacity(material) > opacity(front))
        }
        val hatchChildren = nodes.getJSONObject(names.getValue("Trunk_Pivot")).getJSONArray("children")
        assertTrue((0 until hatchChildren.length()).any { hatchChildren.getInt(it) == names.getValue("Trunk_Pivot_Hatch_Glass_16") })
    }

    @Test fun rearOpticsAndRoofGuidesFollowTheirMountingPanels() {
        assumeTrue(JaecooModelAssets.isAvailable(context))
        val document = GlbModelData.read(context.assets.open(JaecooModelAssets.ASSET).use { it.readBytes() }).document
        val nodes = document.getJSONArray("nodes")
        val byName = (0 until nodes.length()).associateBy { nodes.getJSONObject(it).getString("name") }

        fun assertChildren(parent: String, vararg expected: String) {
            val children = nodes.getJSONObject(byName.getValue(parent)).getJSONArray("children")
            val names = (0 until children.length()).map { nodes.getJSONObject(children.getInt(it)).getString("name") }
            for (child in expected) assertTrue("$child should follow $parent", child in names)
        }

        assertChildren("Trunk_Pivot", "Trunk_Pivot_TailBar_2", "Trunk_Pivot_ThirdBrake_2",
            "Trunk_Pivot_PlateLight_L_2", "Trunk_Pivot_PlateLight_R_2", "Plate_Rear",
            "Trunk_Pivot_Roof_Paint_0", "RearHatchTurn_L", "RearHatchTurn_R", "Reverse_L", "Reverse_R")
        assertChildren("J7", "J7_RearOuter_L_2", "J7_RearOuter_R_2", "J7_RearFog_2",
            "J7_Roof_Paint_0", "Display_Platform",
            "RearTurn_L", "RearTurn_R", "RearBrake_L", "RearBrake_R", "Panorama_Guide_Rails", "Sunroof_Deflector")
        assertChildren("Sunroof_Glass", "Panorama_Sliding_Shoes")
        assertChildren("Sunroof_Deflector", "Panorama_Deflector")
    }

    @Test fun activityLoadsPreviewWithFourSamplesAndUpdatesPlateInPlace() {
        assumeTrue(JaecooModelAssets.isAvailable(context))
        val previousPlate = LicensePlate.currentNumber(context)
        val preferences = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val colorKey = CarColorPrefs.key(CarModel.JAECOO7)
        val previousColor = preferences.getString(colorKey, null)
        val previous3d = preferences.all["jaecoo7_3d"] as? Boolean
        preferences.edit().putBoolean("jaecoo7_3d", true).commit()
        val activity = instrumentation.startActivitySync(Intent(context, HomeLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("launcher_demo", true)
            .putExtra(CarModel.EXTRA_MODEL, "jaecoo7")
            .putExtra(VehicleProfile.EXTRA_PROFILE, "portrait")) as HomeLauncherActivity
        try {
            val viewField = Car3DStageView::class.java.getDeclaredField("filamentView").apply { isAccessible = true }
            val assetField = Car3DStageView::class.java.getDeclaredField("asset").apply { isAccessible = true }
            val plateField = Car3DStageView::class.java.getDeclaredField("loadedPlateNumber").apply { isAccessible = true }
            var scene: Car3DStageView? = null
            var asset: Any? = null
            var portraitWindow = false
            val end = SystemClock.uptimeMillis() + 15_000
            while ((asset == null || !portraitWindow) && SystemClock.uptimeMillis() < end) {
                instrumentation.runOnMainSync {
                    val window = activity.window.decorView
                    portraitWindow = window.width > 0 && window.height > window.width
                    scene = findScene(window)
                    asset = scene?.let(assetField::get)
                }
                if (asset == null || !portraitWindow) SystemClock.sleep(100)
            }
            assertTrue("J7 demo window should be portrait", portraitWindow)
            assertNotNull("J7 GLB should be attached to the active launcher", asset)
            val running = checkNotNull(scene)
            instrumentation.runOnMainSync {
                val msaa = (viewField.get(running) as FilamentView).multiSampleAntiAliasingOptions
                assertTrue(msaa.enabled)
                assertEquals(4, msaa.sampleCount)
                val window = activity.window.decorView
                android.util.Log.i("JaecooModelTest",
                    "J7 ${window.width}x${window.height}, viewport ${running.width}x${running.height}, MSAA ${msaa.sampleCount}x")
                LicensePlate.setNumber(context, "34 ABC 123")
                for (paint in JaecooModelAssets.colors) CarColorPrefs.set(context, paint)
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertEquals("34 ABC 123", plateField.get(running))
                assertSame(asset, assetField.get(running))
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            LicensePlate.setNumber(context, previousPlate)
            preferences.edit().apply {
                if (previousColor == null) remove(colorKey) else putString(colorKey, previousColor)
                if (previous3d == null) remove("jaecoo7_3d") else putBoolean("jaecoo7_3d", previous3d)
            }.commit()
            CarModel.demoOverride = null
            VehicleProfile.demoOverride = null
        }
    }

    private fun findScene(view: View): Car3DStageView? {
        if (view is Car3DStageView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findScene(view.getChildAt(i))?.let { return it }
        }
        return null
    }
}

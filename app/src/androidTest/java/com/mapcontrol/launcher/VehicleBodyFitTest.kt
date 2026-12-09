package com.mapcontrol.launcher

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.graphics.Bitmap
import java.io.File
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.filament.Engine
import com.google.android.filament.gltfio.FilamentAsset
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VehicleBodyFitTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test fun bothModelsHaveClippedGlassWithoutAnUnclippedPaneBelowTheDoor() {
        for (file in listOf("tiggo_8_pro_max.glb", "tiggo7_2026_prestige.glb")) {
            val doc = GlbModelData.read(context.assets.open("models/$file").use { it.readBytes() }).document
            val nodes = doc.getJSONArray("nodes")
            val named = (0 until nodes.length()).associateBy { nodes.getJSONObject(it).optString("name") }
            for (side in listOf("FL", "FR", "RL", "RR")) {
                assertFalse("The container must not keep the original unclipped pane",
                    nodes.getJSONObject(named.getValue("Glass_$side")).has("mesh"))
                for (step in 0 until 32) {
                    val frame = nodes.getJSONObject(named.getValue("Glass_${side}_Frame_${step.toString().padStart(2, '0')}"))
                    assertTrue("Retain each aperture-clipped pose", frame.has("mesh"))
                }
                assertFalse("Fully lowered glass must have no renderable", named.containsKey("Glass_${side}_Frame_32"))
            }
        }
    }

    @Test fun proMaxTailgateKeepsCameraPlatformAndScenePositionFixed() {
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val previousPrefs = prefs.all
        val previousModel = CarModel.active
        val previousOverride = CarModel.demoOverride
        val previousProfile = VehicleProfile.demoOverride
        HomeScreenPrefs.setCarModelIndex(context, 4)
        HomeScreenPrefs.setModel3d(context, true)
        val activity = instrumentation.startActivitySync(Intent(context, HomeLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(LauncherDemo.EXTRA, true).putExtra(LauncherDemo.EXTRA_STILL, true)
            .putExtra(CarModel.EXTRA_MODEL, "tiggo8_pm").putExtra(LauncherDemo.EXTRA_OPEN, "")) as HomeLauncherActivity
        try {
            var stage: SahneStage? = null
            var car: Car3DStageView? = null
            val until = SystemClock.uptimeMillis() + 20_000
            while (car == null && SystemClock.uptimeMillis() < until) {
                instrumentation.runOnMainSync {
                    stage = find(activity.window.decorView, SahneStage::class.java)
                    val view = find(activity.window.decorView, Car3DStageView::class.java)
                    if (view != null && field(view, "asset") != null) car = view
                }
                if (car == null) SystemClock.sleep(50)
            }
            assertNotNull(stage); assertNotNull(car)
            val scene = car!!
            waitForSceneIdle(scene)
            saveScreen("vehicle-fit-trunk-closed.png")
            lateinit var beforePlatform: FloatArray
            lateinit var camera: List<Float>
            lateinit var rect: List<Int>
            instrumentation.runOnMainSync {
                assertEquals("Native 3D must never reserve sideways raster-art space", 0f,
                    field(stage!!, "trunkShiftNeed") as Float, 0f)
                val asset = field(scene, "asset") as FilamentAsset
                val engine = field(scene, "engine") as Engine
                val tm = engine.transformManager
                beforePlatform = tm.getWorldTransform(tm.getInstance(asset.getFirstEntityByName("Showroom_Platform")), FloatArray(16))
                camera = listOf("camYaw", "camPitch", "camDist").map { field(scene, it) as Float }
                rect = listOf(scene.left, scene.top, scene.width, scene.height)
                LauncherDemo.previewWindows(listOf("trunk"), true)
                scene.setOpen(setOf(CarPart.TRUNK), true)
                val toggle = SahneStage::class.java.getDeclaredMethod("setTrunkOpen", Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                    .apply { isAccessible = true }
                // Also exercise stale layout space from before the first 3D measure.
                SahneStage::class.java.getDeclaredField("trunkShiftNeed").apply { isAccessible = true }.setFloat(stage, 100f)
                toggle.invoke(stage, true, false)
                assertEquals(0f, (field(stage!!, "car") as View).translationX, 0f)
            }
            waitForSceneIdle(scene)
            saveScreen("vehicle-fit-trunk-open.png")
            instrumentation.runOnMainSync {
                val asset = field(scene, "asset") as FilamentAsset
                val engine = field(scene, "engine") as Engine
                val tm = engine.transformManager
                assertArrayEquals(beforePlatform, tm.getWorldTransform(tm.getInstance(asset.getFirstEntityByName("Showroom_Platform")), FloatArray(16)), 0f)
                assertEquals(camera, listOf("camYaw", "camPitch", "camDist").map { field(scene, it) as Float })
                assertEquals(rect, listOf(scene.left, scene.top, scene.width, scene.height))
                assertEquals(0f, (field(stage!!, "car") as View).translationX, 0f)
                val frames = field(scene, "glassFrameEntities") as Array<*>
                LauncherDemo.previewWindows(listOf("wlf", "wrf", "wlr", "wrr"), true)
                scene.setGlass(listOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RF, BodyPart.WINDOW_LR, BodyPart.WINDOW_RR), false)
                assertTrue(frames.all { (it as IntArray).all { entity -> entity != 0 } })
            }
            SystemClock.sleep(150)
            instrumentation.runOnMainSync {
                val frames = field(scene, "glassFrameEntities") as Array<*>
                val hidden = field(scene, "hiddenSceneEntities") as Set<*>
                assertTrue("Fully lowered panes must be absent from the scene", frames.all { (it as IntArray).all(hidden::contains) })
            }
        } finally {
            instrumentation.runOnMainSync {
                LauncherDemo.applyFrom(activity, Intent().putExtra(LauncherDemo.EXTRA, false))
                activity.finish()
            }
            val keys = setOf("car_model", "tiggo8_pm_3d")
            prefs.edit().apply {
                for (key in keys) when (val value = previousPrefs[key]) {
                    is Int -> putInt(key, value)
                    is Boolean -> putBoolean(key, value)
                    else -> remove(key)
                }
            }.commit()
            CarModel.active = previousModel; CarModel.demoOverride = previousOverride; VehicleProfile.demoOverride = previousProfile
        }
    }

    private fun field(obj: Any, name: String): Any? = obj.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(obj)
    private fun waitForSceneIdle(scene: Car3DStageView) {
        val deadline = SystemClock.uptimeMillis() + 20_000
        while (SystemClock.uptimeMillis() < deadline) {
            var idle = false
            instrumentation.runOnMainSync {
                idle = (field(scene, "framePacer") as CarFramePacer).pendingFrames == 0 &&
                    (field(scene, "lastFrameNs") as Long) > 0 && field(scene, "rendering") == false
            }
            if (idle) return
            SystemClock.sleep(50)
        }
        fail("The native scene did not finish rendering its stable pose")
    }
    private fun saveScreen(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        assertNotNull("The comparison must contain an actual rendered GPU frame", bitmap)
        File(context.cacheDir, name).outputStream().use { bitmap!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap!!.recycle()
    }
    private fun <T : View> find(view: View, type: Class<T>): T? {
        if (type.isInstance(view)) return type.cast(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i), type)?.let { return it }
        return null
    }
}

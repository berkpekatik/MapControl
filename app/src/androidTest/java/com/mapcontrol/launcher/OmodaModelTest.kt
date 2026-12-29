package com.mapcontrol.launcher

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import java.io.File
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.Scene
import com.mapcontrol.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OmodaModelTest {
    @Test fun rasterUsesIndependentBodyFramesWithoutGlassMotion() {
        val ins = InstrumentationRegistry.getInstrumentation()
        val context = ins.targetContext
        val override = CarModel.demoOverride
        val profile = VehicleProfile.demoOverride
        val oldModel = CarModel.active
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val saved = prefs.all["omoda5_3d"] as? Boolean
        prefs.edit().putBoolean("omoda5_3d",false).commit()
        val activity = ins.startActivitySync(Intent(context,HomeLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(LauncherDemo.EXTRA,true).putExtra(LauncherDemo.EXTRA_STILL,true)
            .putExtra(CarModel.EXTRA_MODEL,"omoda5").putExtra(VehicleProfile.EXTRA_PROFILE,"tiggo7"))
        try {
            val capture = InstrumentationRegistry.getArguments().getString("omodaV3Captures") == "true"
            val folder = File(context.filesDir,"omoda-raster")
            if (capture) folder.mkdirs()
            SystemClock.sleep(550)
            ins.runOnMainSync {
                val view = checkNotNull(findCarView(activity.window.decorView,CarStageView::class.java))
                assertTrue(view.width > 0 && view.height > 0)
                fun bitmap() = Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888).also {
                    view.draw(Canvas(it))
                }
                fun capture(name: String, open: Set<CarPart>): Bitmap {
                    view.setOpen(open,false)
                    return bitmap().also { image ->
                        if (capture) File(folder,"$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
                    }
                }
                val closed = capture("kapali",emptySet())
                for (part in CarPart.values()) {
                    val frame = capture(part.asset,setOf(part))
                    assertFalse("${part.asset} must change the 2D art",closed.sameAs(frame))
                    frame.recycle()
                }
                val all = capture("tum-parcalar",CarPart.values().toSet())
                view.setGlass(listOf(BodyPart.WINDOW_LF,BodyPart.WINDOW_RF),true,false)
                view.setRoof(RoofState(shade = null,tilt = true),false)
                val withoutGlassMotion = bitmap()
                assertTrue(all.sameAs(withoutGlassMotion))
                val closedAgain = capture("kapali-tekrar",emptySet())
                assertTrue(closed.sameAs(closedAgain))
                for (img in listOf(closed,all,withoutGlassMotion,closedAgain)) img.recycle()
            }
        } finally {
            ins.runOnMainSync { activity.finish() }
            CarModel.demoOverride = override
            VehicleProfile.demoOverride = profile
            CarModel.active = oldModel
            prefs.edit().apply {
                if (saved == null) remove("omoda5_3d") else putBoolean("omoda5_3d",saved)
            }.commit()
        }
    }

    @Test fun omodaHasItsOwnSaved2dAnd3dSetting() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val saved = prefs.all["omoda5_3d"] as? Boolean
        val oldOverride = CarModel.demoOverride
        val tiggo3d = HomeScreenPrefs.model3d(context, CarModel.TIGGO7_PM)
        try {
            CarModel.demoOverride = CarModel.OMODA5
            assertTrue(HomeScreenPrefs.supportsModel3d(context))
            assertEquals(R.string.home_screen_omoda5_3d, HomeScreenPrefs.model3dTitle(context))
            HomeScreenPrefs.setModel3d(context, false)
            assertFalse(HomeScreenPrefs.model3d(context))
            HomeScreenPrefs.setModel3d(context, true)
            assertTrue(HomeScreenPrefs.model3d(context))
            assertEquals(tiggo3d, HomeScreenPrefs.model3d(context, CarModel.TIGGO7_PM))
        } finally {
            prefs.edit().apply {
                if (saved == null) remove("omoda5_3d") else putBoolean("omoda5_3d", saved)
            }.commit()
            CarModel.demoOverride = oldOverride
        }
    }

    @Test fun launcherAppliesEveryPaintWithoutChangingGlassOrGrille() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val oldOverride = CarModel.demoOverride
        val oldProfile = VehicleProfile.demoOverride
        val oldModel = CarModel.active
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, android.content.Context.MODE_PRIVATE)
        val saved = prefs.all["omoda5_3d"] as? Boolean
        prefs.edit().putBoolean("omoda5_3d", true).commit()
        val loadStarted = SystemClock.elapsedRealtime()
        val activity = instrumentation.startActivitySync(Intent(context, HomeLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(LauncherDemo.EXTRA, true)
            .putExtra(LauncherDemo.EXTRA_STILL, true)
            .putExtra(CarModel.EXTRA_MODEL, "omoda5")
            .putExtra(VehicleProfile.EXTRA_PROFILE, "tiggo7")) as HomeLauncherActivity
        val assetField = Car3DStageView::class.java.getDeclaredField("asset").apply { isAccessible = true }
        try {
            var stage: Car3DStageView? = null
            val deadline = SystemClock.uptimeMillis() + 40_000
            while (stage == null && SystemClock.uptimeMillis() < deadline) {
                instrumentation.runOnMainSync {
                    stage = findScene(activity.window.decorView)?.takeIf { assetField.get(it) != null }
                }
                if (stage == null) SystemClock.sleep(100)
            }
            assertNotNull("The launcher must load the real Omoda GLB", stage)
            val view = checkNotNull(stage)
            val loadMs = SystemClock.elapsedRealtime() - loadStarted
            instrumentation.runOnMainSync {
                val loaded = assetField.get(view) as FilamentAsset
                assertEquals(CarModel.OMODA5, view.model)
                for (node in listOf("Showroom_Platform", "Sunroof_Glass", "Pool_HeadBeam", "Pool_FogBeam",
                    "Door_FL_Pivot", "Door_FR_Pivot", "Door_RL_Pivot", "Door_RR_Pivot", "Glass_FL_Frame_00", "Glass_FR_Frame_00",
                    "Glass_RL_Frame_00", "Glass_RR_Frame_00", "Hood_Pivot", "Trunk_Pivot", "Omoda_EngineBay",
                    "Cargo_Floor", "FrontGuide_L", "FrontGuide_R", "ThirdBrake",
                    "RedOuter_L", "RedInner_L", "RedOuter_R", "RedInner_R", "RearFog", "Reverse_L", "Reverse_R")) {
                    assertTrue("Missing $node", loaded.getFirstEntityByName(node) != 0)
                }
                for (side in listOf("L", "R")) for (zone in 0 until OmodaLighting.REAR_ZONES) {
                    assertTrue(loaded.getFirstEntityByName("RearTurn_${side}_$zone") != 0)
                }
                assertEquals(OmodaPaint.options.values.map { it.variant }, loaded.instance.materialVariantNames.toList())
                val manager = loaded.engine.renderableManager
                fun material(node: String): String {
                    val entity = loaded.getFirstEntityByName(node)
                    val instance = manager.getInstance(entity)
                    assertTrue("Missing renderable $node", instance != 0)
                    return manager.getMaterialInstanceAt(instance, 0).name
                }
                val fixedNodes = listOf("grille", "roofTrim", "frontGlass_20_9", "rim", "Plate_Front")
                val fixedMaterials = fixedNodes.map(::material)
                view.setLights(CarLights(head = true, brake = true, hazard = true))
                val colors = OmodaPaint.options.keys.toList()
                for (color in colors + colors.reversed()) {
                    view.setColor(color)
                    val variant = OmodaPaint.option(color).variant
                    val body = variant.substringBefore('_')
                    val roof = if (CarPaintPalette.isTwoTone(color)) "roofBlack" else body
                    val expectedBody = if (body == "silver") "Mat_Omoda_Body_Paint" else "Mat_Omoda_Body_Paint_$body"
                    val expectedRoof = if (roof == "roofBlack") "Mat_Omoda_Roof_Paint" else "Mat_Omoda_Roof_Paint_$roof"
                    assertEquals(expectedBody, material("body"))
                    assertEquals(expectedRoof, material("roof"))
                    assertEquals(fixedMaterials, fixedNodes.map(::material))
                }
            }
            verifyArticulation(view)
            val args = InstrumentationRegistry.getArguments()
            if (args.getString("omodaBench") == "true") {
                benchmark(activity.window,view,File(context.filesDir,"omoda-bench.txt"),loadMs)
            }
            if (args.getString("omodaCaptures") == "true") captureLighting(view, File(context.filesDir, "omoda-lighting"))
            if (args.getString("omodaV3Captures") == "true") captureLighting(view, File(context.filesDir, "omoda-v3"), audit = true)
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
            CarModel.demoOverride = oldOverride
            VehicleProfile.demoOverride = oldProfile
            CarModel.active = oldModel
            prefs.edit().apply {
                if (saved == null) remove("omoda5_3d") else putBoolean("omoda5_3d", saved)
            }.commit()
        }
    }

    private val sides = listOf("FL", "FR", "RL", "RR")
    private val doors = setOf(CarPart.DOOR_FL, CarPart.DOOR_FR, CarPart.DOOR_RL, CarPart.DOOR_RR)

    private fun verifyArticulation(view: Car3DStageView) {
        val ins = InstrumentationRegistry.getInstrumentation()
        val asset = sceneField("asset").get(view) as FilamentAsset
        val tm = asset.engine.transformManager
        val moving = listOf("Hood_Pivot", "Trunk_Pivot", "Sunroof_Glass") + sides.map { "Door_${it}_Pivot" }
        fun matrix(name: String) = tm.getWorldTransform(tm.getInstance(asset.getFirstEntityByName(name)), FloatArray(16))
        fun isUnder(node: String, owner: String): Boolean {
            val root = asset.getFirstEntityByName(owner)
            var entity = asset.getFirstEntityByName(node)
            while (entity != 0) {
                if (entity == root) return true
                entity = tm.getParent(tm.getInstance(entity))
            }
            return false
        }
        val closed = HashMap<String, FloatArray>()
        ins.runOnMainSync {
            for (side in sides) {
                assertTrue(isUnder("Glass_${side}_Frame_00", "Door_${side}_Pivot"))
                assertTrue(isUnder("Door_${side}_dash", "Door_${side}_Pivot"))
            }
            for (node in listOf("Plate_Rear", "Rear_CHERY", "Trunk_rearGlass_20_2", "RedInner_L", "RearTurn_R_2")) {
                assertTrue("$node must follow the tailgate", isUnder(node, "Trunk_Pivot"))
            }
            for (node in listOf("RedOuter_L", "RearTurn_R_3", "RearFog")) {
                assertFalse("$node must stay on the body", isUnder(node, "Trunk_Pivot"))
            }
            assertTrue(isUnder("Hood_AcousticFelt", "Hood_Pivot"))
            assertFalse(isUnder("Omoda_EngineBay", "Hood_Pivot"))
            view.setOpen(emptySet(), false)
            view.setRoof(null, false)
        }
        SystemClock.sleep(300)
        val all = doors + setOf(CarPart.HOOD, CarPart.TRUNK)
        val glass = listOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RF, BodyPart.WINDOW_LR, BodyPart.WINDOW_RR)
        ins.runOnMainSync {
            for (name in moving) closed[name] = matrix(name)
            view.setOpen(all, false)
            view.setRoof(RoofState(shade = null, tilt = true), false)
            view.setGlass(glass, true)
        }
        SystemClock.sleep(300)
        ins.runOnMainSync {
            for (name in moving) assertFalse("$name must rotate", closed.getValue(name).contentEquals(matrix(name)))
            val roof = matrix("Sunroof_Glass")
            assertArrayEquals(closed.getValue("Sunroof_Glass").copyOfRange(12, 15), roof.copyOfRange(12, 15), 0.0001f)
            for (color in OmodaPaint.options.keys) {
                view.setColor(color)
                assertArrayEquals(roof, matrix("Sunroof_Glass"), 0.0001f)
            }
        }
        for (parts in listOf(emptySet(), all, emptySet())) {
            ins.runOnMainSync {
                view.setOpen(parts, true)
                view.setRoof(if (parts.isEmpty()) null else RoofState(shade = null, tilt = true), true)
            }
            SystemClock.sleep(80)
        }
        SystemClock.sleep(2_150)
        ins.runOnMainSync {
            for (name in moving) assertArrayEquals(name, closed.getValue(name), matrix(name), 0.0001f)
            assertFalse(sceneField("engineBayVisible").getBoolean(view))
            assertTrue((sceneField("activeGlassFrames").get(view) as IntArray).all { it == 32 })
            view.setGlass(emptyList(), false)
            view.setColor(CarColorPrefs.get(view.context, CarModel.OMODA5))
        }
    }

    private fun sceneField(name: String) = Car3DStageView::class.java.getDeclaredField(name).apply { isAccessible = true }

    private fun benchmark(window: Window, view: Car3DStageView, file: File, loadMs: Long) {
        val ins = InstrumentationRegistry.getInstrumentation()
        val scene = sceneField("scene").get(view) as Scene
        val asset = sceneField("asset").get(view) as FilamentAsset
        fun primitives() = asset.entities.sumOf { e ->
            val manager = asset.engine.renderableManager
            if (scene.hasEntity(e) && manager.hasComponent(e)) manager.getPrimitiveCount(manager.getInstance(e)) else 0
        }
        var closed = 0
        val total = mutableListOf<Long>()
        val gpu = mutableListOf<Long>()
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            total.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION))
            if (Build.VERSION.SDK_INT >= 31) gpu.add(metrics.getMetric(FrameMetrics.GPU_DURATION))
        }
        ins.runOnMainSync {
            view.setLights(CarLights.OFF)
            closed = primitives()
            window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
            view.setOpen(doors + setOf(CarPart.HOOD, CarPart.TRUNK), true)
            view.setRoof(RoofState(shade = null, tilt = true), true)
            view.setLights(CarLights(head = true, hazard = true))
        }
        SystemClock.sleep(3_000)
        val summary = StringBuilder("activity_asset_ms=$loadMs\n")
        ins.runOnMainSync {
            val open = primitives()
            window.removeOnFrameMetricsAvailableListener(listener)
            fun stats(samples: List<Long>) = samples.filter { it > 0 }.sorted().let {
                if (it.isEmpty()) "n=0" else "n=${it.size}; median_ns=${it[it.size/2]}; p95_ns=${it[(it.size-1)*95/100]}"
            }
            summary.append("closed_primitives=$closed\nopen_primitives=$open\n")
            summary.append("window_total_${stats(total)}\nwindow_gpu_${stats(gpu)}\n")
            view.setOpen(emptySet(), false)
            view.setRoof(null, false)
            view.setLights(CarLights.OFF)
        }
        file.writeText(summary.toString())
    }

    private fun captureLighting(view: Car3DStageView, output: File, audit: Boolean = false) {
        val ins = InstrumentationRegistry.getInstrumentation()
        output.mkdirs()
        fun field(name: String) = sceneField(name)
        val update = Car3DStageView::class.java.getDeclaredMethod(
            "updateTurnBlinkEmissive", Long::class.javaPrimitiveType, CarLampPolicy.State::class.java,
        ).apply { isAccessible = true }
        fun shot(name: String, yaw: Float, pitch: Float, raw: String, phase: Long? = null,
                 roof: Boolean = false, doors: Boolean = false, off: Boolean = false,
                 distance: Float = 4.45f, parts: Set<CarPart> = emptySet(), glass: Float = 0f) {
            val region = IntArray(4)
            ins.runOnMainSync {
                val lights = CarLights.parse(raw)
                val mode = if (off) CarLampMode.ALWAYS_OFF else CarLampMode.VEHICLE
                field("lampMode").set(view, mode)
                field("camYaw").setFloat(view,yaw)
                field("camPitch").setFloat(view,pitch)
                field("camDist").setFloat(view,distance)
                field("cameraDirty").setBoolean(view,true)
                view.setLights(lights)
                if (phase != null) {
                    field("blinkStartMs").setLong(view, 0L)
                    update.invoke(view,phase,CarLampPolicy.resolve(mode,lights))
                    field("blinking").setBoolean(view,false)
                }
                view.setRoof(if (roof) RoofState(shade = null, tilt = true) else null,false)
                view.setOpen(if (doors) setOf(CarPart.DOOR_FL, CarPart.DOOR_RL) else parts,false)
                (field("glassCurrent").get(view) as FloatArray).fill(glass)
                (field("glassTarget").get(view) as FloatArray).fill(glass)
                view.getLocationOnScreen(region)
                region[2] = view.width
                region[3] = view.height
            }
            SystemClock.sleep(550)
            val screen = checkNotNull(ins.uiAutomation.takeScreenshot())
            val x = region[0].coerceIn(0, screen.width - 1)
            val y = region[1].coerceIn(0, screen.height - 1)
            val width = (region[0] + region[2] - x).coerceIn(1, screen.width - x)
            val height = (region[1] + region[3] - y).coerceIn(1, screen.height - y)
            val crop = Bitmap.createBitmap(screen,x,y,width,height)
            try {
                File(output,"$name.png").outputStream().use { crop.compress(Bitmap.CompressFormat.PNG,100,it) }
            } finally {
                if (crop !== screen) crop.recycle()
                screen.recycle()
            }
        }
        if (audit) {
            shot("on-drl",0f,10f,"")
            shot("on-kehribar",0f,10f,"hazard",275L)
            shot("kaput",25f,35f,"",distance = 5.8f,parts = setOf(CarPart.HOOD))
            shot("kaput-yan",56f,19f,"",distance = 5.85f,parts = setOf(CarPart.HOOD))
            shot("bagaj",173f,15f,"head,brake,hazard",265L,distance = 6.3f,parts = setOf(CarPart.TRUNK))
            shot("bagaj-yan",136f,21f,"head",distance = 6.3f,parts = setOf(CarPart.TRUNK))
            shot("bagaj-ici",180f,26f,"",distance = 4.8f,parts = setOf(CarPart.TRUNK))
            shot("tavan-kapali",45f,66f,"",distance = 6.2f)
            shot("tavan-kalkik",45f,66f,"",roof = true,distance = 6.2f)
            shot("tavan-kalkik-yan",86f,13f,"",roof = true,distance = 6.6f)
            for ((side,yaw) in listOf("sol" to -83f,"sag" to 83f)) {
                for (fraction in listOf(0,25,50,75,100)) {
                    shot("cam-$side-$fraction",yaw,10f,"",distance = 6.45f,glass = fraction/100f)
                    shot("cam-$side-acik-$fraction",yaw,19f,"",distance = 7.0f,parts = this.doors,glass = fraction/100f)
                }
            }
            val all = this.doors + setOf(CarPart.HOOD, CarPart.TRUNK)
            shot("tum-parcalar",38f,24f,"hazard",265L,roof = true,distance = 7.6f,parts = all,glass = 1f)
            shot("tum-parcalar-arka",142f,30f,"brake,hazard",265L,roof = true,distance = 7.6f,parts = all,glass = 1f)
            for ((name,part,yaw) in listOf(Triple("sol-on",CarPart.DOOR_FL,-118f),Triple("sol-arka",CarPart.DOOR_RL,-125f),
                Triple("sag-on",CarPart.DOOR_FR,118f),Triple("sag-arka",CarPart.DOOR_RR,125f))) {
                shot("kapi-$name",yaw,23f,"",distance = 6.0f,parts = setOf(part))
            }
            val asset = field("asset").get(view) as FilamentAsset
            val scene = field("scene").get(view) as Scene
            var showroom = IntArray(0)
            ins.runOnMainSync {
                val tm = asset.engine.transformManager
                val root = asset.getFirstEntityByName("Showroom_Root")
                showroom = asset.entities.filter { e ->
                    var ancestor = e
                    while (ancestor != 0 && ancestor != root) ancestor = tm.getParent(tm.getInstance(ancestor))
                    ancestor == root && scene.hasEntity(e)
                }.toIntArray()
                scene.removeEntities(showroom)
            }
            shot("alt",118f,-27f,"",distance = 7.0f,parts = this.doors,glass = 1f)
            ins.runOnMainSync { scene.addEntities(showroom) }
            shot("kapali-arka",180f,13f,"head,brake",distance = 6.3f)
            return
        }
        val front = linkedMapOf("drl" to "", "sol" to "left", "sag" to "right",
            "dortlu" to "hazard", "kisa" to "head", "uzun" to "head,high_beam", "sis" to "front_fog")
        shot("on-kapali",0f,10f,"",off = true)
        for ((name,state) in front) shot("on-$name",0f,10f,state,if (name in setOf("sol","sag","dortlu")) 275L else null)
        shot("huzme-kapali",38f,24f,"",off = true,distance = 6.3f)
        shot("huzme-kisa",38f,24f,"head",distance = 6.3f)
        shot("huzme-uzun",38f,24f,"head,high_beam",distance = 6.3f)
        shot("huzme-sis",38f,24f,"front_fog",distance = 6.3f)
        val rear = linkedMapOf("park" to "head", "fren" to "brake", "park-fren" to "head,brake",
            "sol" to "head,left", "sag" to "head,right", "dortlu" to "head,hazard", "fren-dortlu" to "brake,hazard",
            "sis" to "rear_fog", "geri" to "reverse", "fren-sis" to "brake,rear_fog", "geri-dortlu" to "reverse,hazard")
        shot("arka-kapali",180f,11f,"",off = true)
        for ((name,state) in rear) shot("arka-$name",180f,11f,state,
            if (name in setOf("sol","sag","dortlu","fren-dortlu","geri-dortlu")) 295L else null)
        for (phase in listOf(749L,0L,55L,120L,205L,265L,375L)) {
            shot("sinyal-${phase.toString().padStart(3,'0')}",180f,11f,"hazard",phase)
        }
        shot("sunroof-acik",48f,67f,"",roof = true)
        shot("sol-kapilar-acik",-57f,22f,"",doors = true)
    }

    private fun findScene(view: View): Car3DStageView? = findCarView(view,Car3DStageView::class.java)

    private fun <T : View> findCarView(view: View, type: Class<T>): T? {
        if (type.isInstance(view)) return type.cast(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findCarView(view.getChildAt(i),type)?.let { return it }
        }
        return null
    }
}

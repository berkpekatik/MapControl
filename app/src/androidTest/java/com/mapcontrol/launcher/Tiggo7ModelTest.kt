package com.mapcontrol.launcher

import android.content.Context
import android.view.ContextThemeWrapper
import com.mapcontrol.R
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class Tiggo7ModelTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun repeatedOpeningsDoNotWakeTheSceneButNonAnimatedUpdatesStillSnap() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = Car3DStageView(ContextThemeWrapper(context, R.style.Theme_MapControl))
            try {
                val pacer = Car3DStageView::class.java.getDeclaredField("framePacer").apply { isAccessible = true }
                    .get(view) as CarFramePacer
                fun drain() { while (pacer.pendingFrames > 0) pacer.onFrameResult(rendered = true) }
                drain()
                view.setOpen(emptySet(), true)
                assertEquals("The first state must still be synchronized", 4, pacer.pendingFrames)
                drain()
                view.setOpen(emptySet(), true)
                assertEquals(0, pacer.pendingFrames)

                view.setOpen(setOf(CarPart.DOOR_FL), false)
                drain()
                view.setOpen(emptySet(), true)
                val current = Car3DStageView::class.java.getDeclaredField("partCurrent").apply { isAccessible = true }
                    .get(view) as FloatArray
                assertEquals(1f, current[CarPart.DOOR_FL.ordinal], 0f)
                drain()
                view.setOpen(emptySet(), true)
                assertEquals(0, pacer.pendingFrames)
                view.setOpen(emptySet(), false)
                assertEquals(4, pacer.pendingFrames)
                assertEquals("An explicit snap must not leave a door mid-animation", 0f, current[CarPart.DOOR_FL.ordinal], 0f)
            } finally { view.destroy() }
        }
    }

    @Test fun repeatedRoofStatesSleepButTimingCorrectionsAndSnapsStillApply() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val view = Car3DStageView(ContextThemeWrapper(context, R.style.Theme_MapControl))
            try {
                val pacer = Car3DStageView::class.java.getDeclaredField("framePacer").apply { isAccessible = true }
                    .get(view) as CarFramePacer
                fun drain() { while (pacer.pendingFrames > 0) pacer.onFrameResult(rendered = true) }
                drain()
                view.setRoof(null, true)
                assertEquals(6, pacer.pendingFrames)
                drain()
                view.setRoof(null, true)
                assertEquals(0, pacer.pendingFrames)

                val roof = RoofState(shade = 1f, shadeMs = 1000L, glass = 0.4f, glassDir = 1)
                view.setRoof(roof, true)
                drain()
                view.setRoof(roof.copy(), true)
                assertEquals(0, pacer.pendingFrames)
                val correction = roof.copy(shadeMs = 900L)
                view.setRoof(correction, true)
                assertEquals("Remaining shade time is part of the state", 6, pacer.pendingFrames)
                drain()
                view.setRoof(correction, false)
                val slide = Car3DStageView::class.java.getDeclaredField("roofSlideCurrent").apply { isAccessible = true }
                assertEquals(0.4f, slide.getFloat(view), 0f)
                assertEquals(6, pacer.pendingFrames)
            } finally { view.destroy() }
        }
    }

    @Test fun headlampCoversAndRecessedHousingsRemainIndependentOfBodyPaint() {
        val bytes = context.assets.open("models/tiggo7_2026_prestige.glb").use { it.readBytes() }
        val model = GlbModelData.read(bytes).document
        val materials = model.getJSONArray("materials")
        fun material(name: String): Int = (0 until materials.length()).first {
            materials.getJSONObject(it).getString("name") == name
        }
        val coverIndex = material("Mat_T7_Headlamp_Cover")
        val housingIndex = material("Mat_T7_Headlamp_Housing")
        for (index in listOf(coverIndex, housingIndex)) {
            val value = materials.getJSONObject(index)
            assertFalse(ModelPreparation.isPaintMaterial(value.getString("name")))
            val rgb = value.getJSONObject("pbrMetallicRoughness").getJSONArray("baseColorFactor")
            assertEquals(rgb.getDouble(0), rgb.getDouble(1), 0.0)
            assertEquals(rgb.getDouble(1), rgb.getDouble(2), 0.0)
        }
        assertEquals("BLEND", materials.getJSONObject(coverIndex).getString("alphaMode"))
        val nodes = model.getJSONArray("nodes")
        val housingNodeIndex = (0 until nodes.length()).first {
            nodes.getJSONObject(it).getString("name") == "Headlamp_Inner_Housing"
        }
        val housingNode = nodes.getJSONObject(housingNodeIndex)
        assertEquals(-2.0, housingNode.getJSONArray("translation").getDouble(1), 0.0)
        val body = (0 until nodes.length()).map { nodes.getJSONObject(it) }.first {
            it.getString("name") == "Mesh_fixed"
        }
        val children = body.getJSONArray("children")
        assertTrue((0 until children.length()).any { children.getInt(it) == housingNodeIndex })
        val meshes = model.getJSONArray("meshes")
        val coverPrimitives = meshes.getJSONObject(body.getInt("mesh")).getJSONArray("primitives")
        val cover = (0 until coverPrimitives.length()).map { coverPrimitives.getJSONObject(it) }
            .first { it.getInt("material") == coverIndex }
        val housing = meshes.getJSONObject(housingNode.getInt("mesh")).getJSONArray("primitives").getJSONObject(0)
        assertEquals(housingIndex, housing.getInt("material"))
        // Draco exports can store identical contours in separate accessors and
        // buffers. Compare geometry metadata rather than serialization IDs.
        val accessors = model.getJSONArray("accessors")
        val coverPosition = accessors.getJSONObject(cover.getJSONObject("attributes").getInt("POSITION"))
        val housingPosition = accessors.getJSONObject(housing.getJSONObject("attributes").getInt("POSITION"))
        assertEquals(coverPosition.getInt("count"), housingPosition.getInt("count"))
        for (bound in listOf("min", "max")) for (axis in 0..2) {
            assertEquals("The lining must follow the existing lens contours",
                coverPosition.getJSONArray(bound).getDouble(axis), housingPosition.getJSONArray(bound).getDouble(axis), 0.0001)
        }
    }

    @Test fun distributedModelRetainsItsSourceLicenseAndCreatorAttribution() {
        val bytes = context.assets.open("models/tiggo7_2026_prestige.glb").use { it.readBytes() }
        val source = GlbModelData.read(bytes).document.getJSONObject("asset").getJSONObject("extras")
        assertTrue(source.getString("author").contains("vinishows-1753d1"))
        assertTrue(source.getString("license").contains("CC-BY-4.0"))
        assertEquals("https://sketchfab.com/3d-models/chery-tiggo-7-pro-2026-5257c2750cc84f8b97beeaaf7d5d43ca", source.getString("source"))
        assertTrue(source.getString("modifications").isNotBlank())
        val credits = context.assets.open("models/tiggo7_model_attribution.txt").bufferedReader().use { it.readText() }
        assertTrue(credits.contains(source.getString("source")))
        assertTrue(credits.contains("https://creativecommons.org/licenses/by/4.0/"))
        assertTrue(credits.contains("vinishows-1753d1"))
    }

    @Test fun normalVehicleSelectionBuildsTheMatching3dSceneWithoutDemo() {
        val previousOverride = CarModel.demoOverride
        val previousModel = CarModel.active
        val previousSelection = HomeScreenPrefs.carModelIndex(context)
        val prefs = context.getSharedPreferences("launcher_settings", Context.MODE_PRIVATE)
        val previous7 = prefs.all["tiggo7_3d"] as? Boolean
        val previous8 = HomeScreenPrefs.tiggo8Model3d(context)
        try {
            assertFalse("Normal model selection must work without a demo", LauncherDemo.enabled)
            CarModel.demoOverride = CarModel.TIGGO8 // A stale preview must not pin the selected model.
            for ((selection, expected) in listOf(1 to CarModel.TIGGO, 3 to CarModel.TIGGO8, 1 to CarModel.TIGGO)) {
                HomeScreenPrefs.setCarModelIndex(context, selection)
                HomeScreenPrefs.setModel3d(context, true)
                assertEquals(expected, CarModel.resolve(context))
                InstrumentationRegistry.getInstrumentation().runOnMainSync {
                    val view = LauncherCarView(ContextThemeWrapper(context, R.style.Theme_MapControl))
                    try {
                        assertTrue(view.is3d)
                        assertEquals(expected, (view.getChildAt(0) as Car3DStageView).model)
                    } finally { view.destroy() }
                }
            }
        } finally {
            HomeScreenPrefs.setCarModelIndex(context, previousSelection)
            HomeScreenPrefs.setTiggo8Model3d(context, previous8)
            prefs.edit().apply {
                if (previous7 == null) remove("tiggo7_3d") else putBoolean("tiggo7_3d", previous7)
            }.commit()
            CarModel.active = previousModel
            CarModel.demoOverride = previousOverride
        }
    }

    @Test fun filamentLoadsTheSceneAndScrubsDoorsAndTrunkIndependently() {
        val bytes = context.assets.open("models/tiggo7_2026_prestige.glb").use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            Filament.init()
            Gltfio.init()
            val engine = Engine.create()
            val provider = UbershaderProvider(engine)
            val loader = AssetLoader(engine, provider, EntityManager.get())
            val resources = ResourceLoader(engine)
            val asset = checkNotNull(loader.createAsset(buffer))
            try {
                resources.loadResources(asset)
                val animator = asset.instance.animator
                val transforms = engine.transformManager
                fun pose(name: String): FloatArray {
                    val entity = asset.getFirstEntityByName(name)
                    assertNotEquals("Missing $name", 0, entity)
                    return transforms.getTransform(transforms.getInstance(entity), FloatArray(16))
                }
                fun apply(name: String, fraction: Float) {
                    val clip = (0 until animator.animationCount).single { animator.getAnimationName(it) == name }
                    animator.applyAnimation(clip, (animator.getAnimationDuration(clip) - 0.0001f) * fraction)
                }
                // Animator must remain usable after the loader releases its original JSON/binary data.
                asset.releaseSourceData()
                apply("front_left_door_open", 0f)
                val closed = pose("Door_FL")
                apply("front_left_door_open", 1f)
                val opened = pose("Door_FL")
                assertFalse("The door must physically move", closed.contentEquals(opened))
                apply("front_right_door_open", 1f)
                apply("trunk_open", 0f)
                val trunkClosed = pose("Trunk")
                val rodClosed = pose("60_car_L_Rod_plastic_1")
                apply("trunk_open", 1f)
                assertFalse(trunkClosed.contentEquals(pose("Trunk")))
                assertFalse("Trunk supports must follow its lid", rodClosed.contentEquals(pose("60_car_L_Rod_plastic_1")))
                assertArrayEquals("Other clips must preserve the open left door", opened, pose("Door_FL"), 0f)
                apply("front_left_door_open", 0f)
                assertArrayEquals(closed, pose("Door_FL"), 0.00001f)
                assertNotEquals(0, asset.getFirstEntityByName("Showroom_Platform"))
            } finally {
                loader.destroyAsset(asset)
                resources.evictResourceData()
                resources.destroy()
                loader.destroy()
                provider.destroyMaterials()
                provider.destroy()
                engine.destroy()
            }
        }
    }

    @Test fun modelContainsShowroomAndIndependentOpeningClipsIncludingTrunkStruts() {
        val bytes = context.assets.open("models/tiggo7_2026_prestige.glb").use { it.readBytes() }
        val glb = GlbModelData.read(bytes)
        val document = glb.document
        val nodes = document.getJSONArray("nodes")
        val names = (0 until nodes.length()).map { nodes.getJSONObject(it).optString("name") }.toSet()
        val sourceMaterials = document.getJSONArray("materials")
        val optical = (0 until sourceMaterials.length()).map { sourceMaterials.getJSONObject(it) }
            .filter { it.optString("name") == "Mat_T7_OpticalLens" }
        assertTrue(optical.isNotEmpty())
        assertTrue("Clear covers must reveal the lamp geometry", optical.all {
            it.getJSONObject("pbrMetallicRoughness").getJSONArray("baseColorFactor").getDouble(3) < 0.1
        })
        val meshes = document.getJSONArray("meshes")
        for (name in listOf("headlight_map_c", "headlight_map_c001")) {
            val node = (0 until nodes.length()).map { nodes.getJSONObject(it) }.single { it.optString("name") == name }
            val primitives = meshes.getJSONObject(node.getInt("mesh")).getJSONArray("primitives")
            val lampMaterials = (0 until primitives.length()).map { sourceMaterials.getJSONObject(primitives.getJSONObject(it).getInt("material")).getString("name") }
            assertTrue("Headlight projector must be independent from DRL", "Mat_Light_Head" in lampMaterials)
            assertTrue(lampMaterials.any { it.startsWith("Mat_T7_DRL_") })
            val side = if (name.endsWith("001")) "R" else "L"
            var previousCenter = 0f
            val binary = ByteBuffer.wrap(glb.binary).order(ByteOrder.LITTLE_ENDIAN)
            val accessors = document.getJSONArray("accessors")
            val views = document.getJSONArray("bufferViews")
            for (zone in 0 until 7) {
                val primitive = (0 until primitives.length()).map { primitives.getJSONObject(it) }.single {
                    sourceMaterials.getJSONObject(it.getInt("material")).getString("name") == "Mat_T7_Turn_${side}_$zone"
                }
                val position = accessors.getJSONObject(primitive.getJSONObject("attributes").getInt("POSITION"))
                val x = if (primitive.optJSONObject("extensions")?.has("KHR_draco_mesh_compression") == true) {
                    // Draco stores each decoded primitive's bounds in its POSITION accessor.
                    // The native loader test above verifies the compressed geometry can be decoded.
                    listOf(position.getJSONArray("min").getDouble(0).toFloat(),
                        position.getJSONArray("max").getDouble(0).toFloat())
                } else {
                    val positionView = views.getJSONObject(position.getInt("bufferView"))
                    val positionStart = positionView.optInt("byteOffset") + position.optInt("byteOffset")
                    val stride = positionView.optInt("byteStride", 12)
                    val indices = accessors.getJSONObject(primitive.getInt("indices"))
                    val indexView = views.getJSONObject(indices.getInt("bufferView"))
                    val start = indexView.optInt("byteOffset") + indices.optInt("byteOffset")
                    assertEquals(5125, indices.getInt("componentType"))
                    (0 until indices.getInt("count")).map { i ->
                        val vertex = binary.getInt(start + i * 4)
                        binary.getFloat(positionStart + vertex * stride)
                    }
                }
                assertTrue("Only a narrow tooth may turn amber, never the full DRL outline", x.maxOrNull()!! - x.minOrNull()!! < 1.2f)
                val center = kotlin.math.abs(x.average().toFloat())
                assertTrue("Segments must be ordered from grille to outside on both sides", center > previousCenter)
                previousCenter = center
            }
        }
        for (name in listOf("Showroom_Platform", "Ground_ContactShadow", "Pool_HeadBeam", "Hood_Pivot",
            "Tiggo7_EngineBay", "T7 1.6 TGDI engine cover", "T7 battery casing", "T7 air filter ribbed lid",
            "T7 coolant expansion tank", "T7 bonnet acoustic felt",
            "Sunroof_Glass", "Sunshade_Panel", "Glass_FL", "Glass_FR", "Glass_RL", "Glass_RR",
            "Wheel_Roll_FL", "Wheel_Roll_FR", "Wheel_Roll_RL", "Wheel_Roll_RR")) {
            assertTrue("Missing scene binding: $name", name in names)
        }
        val animations = document.getJSONArray("animations")
        val openingNodes = HashSet<Int>()
        for (name in listOf("front_left_door_open", "front_right_door_open", "rear_left_door_open", "rear_right_door_open", "trunk_open")) {
            val clip = (0 until animations.length()).map { animations.getJSONObject(it) }.single { it.getString("name") == name }
            val channels = clip.getJSONArray("channels")
            val targets = (0 until channels.length()).map { channels.getJSONObject(it).getJSONObject("target").getInt("node") }.toSet()
            assertTrue("Clips must not reset another door's pose", openingNodes.intersect(targets).isEmpty())
            openingNodes.addAll(targets)
            if (name == "trunk_open") assertEquals("Lid plus its four support rods", 5, targets.size)
        }
        val plate = LicensePlate.bitmap(context, "34 ABC 123")
        val prepared = try { ModelPreparation.prepare(bytes, plate) } finally { plate.recycle() }
        val materials = GlbModelData.read(prepared).document.getJSONArray("materials")
        val paint = (0 until materials.length()).map { materials.getJSONObject(it) }.filter { ModelPreparation.isPaintMaterial(it.optString("name")) }
        assertTrue(paint.isNotEmpty())
        assertTrue(paint.all { it.getJSONObject("extensions").has("KHR_materials_clearcoat") })
        assertTrue((0 until materials.length()).any { materials.getJSONObject(it).optString("name") == "NumberPlate" })
    }

    @Test fun normalTiggoSelectionUsesIndependent3dSettingsAndRebuildSignature() {
        val previousOverride = CarModel.demoOverride
        val prefs = context.getSharedPreferences("launcher_settings", Context.MODE_PRIVATE)
        val previous7 = prefs.all["tiggo7_3d"] as? Boolean
        val previous8 = HomeScreenPrefs.tiggo8Model3d(context)
        val previousJ7 = prefs.all["jaecoo7_3d"] as? Boolean
        try {
            prefs.edit().remove("jaecoo7_3d").commit()
            CarModel.demoOverride = CarModel.TIGGO
            HomeScreenPrefs.setModel3d(context, true)
            val threeD = HomeScreenPrefs.signature(context)
            assertTrue(HomeScreenPrefs.supportsModel3d(context))
            assertTrue(HomeScreenPrefs.supportsLicensePlate(context))
            HomeScreenPrefs.setModel3d(context, false)
            assertNotEquals(threeD, HomeScreenPrefs.signature(context))
            assertFalse(HomeScreenPrefs.supportsLicensePlate(context))
            CarModel.demoOverride = CarModel.TIGGO8
            assertEquals(previous8, HomeScreenPrefs.model3d(context))
            HomeScreenPrefs.setModel3d(context, true)
            CarModel.demoOverride = CarModel.TIGGO
            assertFalse("Tiggo 8 must not change Tiggo 7's saved 2D selection", HomeScreenPrefs.model3d(context))
            assertFalse(HomeScreenPrefs.model3d(context, CarModel.JAECOO7))
        } finally {
            HomeScreenPrefs.setTiggo8Model3d(context, previous8)
            prefs.edit().apply {
                if (previous7 == null) remove("tiggo7_3d") else putBoolean("tiggo7_3d", previous7)
                if (previousJ7 == null) remove("jaecoo7_3d") else putBoolean("jaecoo7_3d", previousJ7)
            }.commit()
            CarModel.demoOverride = previousOverride
        }
    }
}

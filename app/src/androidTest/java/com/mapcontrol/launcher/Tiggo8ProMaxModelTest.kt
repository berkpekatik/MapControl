package com.mapcontrol.launcher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Tiggo8ProMaxModelTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test fun hoodPreviewStateAlsoReachesTheReadOnlyDetailSheet() {
        instrumentation.runOnMainSync {
            val previouslyOpen = "hood" in LauncherDemo.openParts
            try {
                LauncherDemo.previewWindows(listOf("hood"), true)
                assertTrue(ReadOnlyDemo.extra().hoodOpen())
                LauncherDemo.previewWindows(listOf("hood"), false)
                assertFalse(ReadOnlyDemo.extra().hoodOpen())
            } finally {
                LauncherDemo.previewWindows(listOf("hood"), previouslyOpen)
            }
        }
    }

    @Test fun preparedProMaxLoadsInFilamentWithIndependentHardwareAndAllSignalZones() {
        val bitmap = LicensePlate.bitmap(context, "34 ABC 123")
        val bytes = try {
            ModelPreparation.prepare(context.assets.open("models/tiggo_8_pro_max.glb").use { it.readBytes() }, bitmap)
        } finally { bitmap.recycle() }
        assertTrue("Keep the complete prepared model below 5 MiB", bytes.size < 5 * 1024 * 1024)
        val document = GlbModelData.read(bytes).document
        val materials = document.getJSONArray("materials")
        val names = (0 until materials.length()).map { materials.getJSONObject(it).getString("name") }.toSet()
        for (side in listOf("L", "R")) {
            for (zone in 0..5) assertTrue("Missing rear $side/$zone", "Mat_Light_Rear_Turn_${side}_$zone" in names)
            for (zone in 0..6) assertTrue("Missing shared headlamp $side/$zone", "Mat_T7_Turn_${side}_$zone" in names)
        }
        val nodes = document.getJSONArray("nodes")
        val nodeNames = (0 until nodes.length()).map { nodes.getJSONObject(it).optString("name") }.toSet()
        assertTrue("The uploaded rear body must replace the approximation", "T8_Upload_Rear_Body" in nodeNames)
        assertTrue("Keep the actual Tiggo 7 optical assembly", "T8PM_T7_Front_Lamps" in nodeNames)
        assertTrue("Retain the Pro Max wheels", "T8PM_19in_Wheels" in nodeNames)
        assertFalse("Remove the old headlamp approximation", "T8PM_Headlamp_Assembly" in nodeNames)
        assertFalse("Remove the old exhaust approximation", "T8PM_Quad_Exhaust" in nodeNames)
        val meshes = document.getJSONArray("meshes")
        val hoodPaint = (0 until materials.length()).single {
            materials.getJSONObject(it).getString("name") == "Mat_Body_Paint.HoodShell"
        }
        assertTrue("The open hood's metal underside must remain visible from the front",
            materials.getJSONObject(hoodPaint).getBoolean("doubleSided"))
        assertTrue("The hood underside must follow the selected body colour",
            ModelPreparation.isPaintMaterial(materials.getJSONObject(hoodPaint).getString("name")))
        val hood = (0 until nodes.length()).map { nodes.getJSONObject(it) }
            .single { it.optString("name") == "Hood_Pivot" }
        for (i in 0 until meshes.length()) {
            val parts = meshes.getJSONObject(i).getJSONArray("primitives")
            val hasHoodPaint = (0 until parts.length()).any { parts.getJSONObject(it).getInt("material") == hoodPaint }
            assertEquals("Two-sided hood paint must stay scoped to the hood", i == hood.getInt("mesh"), hasHoodPaint)
        }
        for (name in listOf("Door_FL_Pivot", "Door_FR_Pivot", "Door_RL_Pivot", "Door_RR_Pivot")) {
            val door = (0 until nodes.length()).map { nodes.getJSONObject(it) }.single { it.optString("name") == name }
            val mesh = meshes.getJSONObject(door.getInt("mesh"))
            assertTrue("The metal return beside each weatherstrip must be painted: $name",
                mesh.getJSONObject("extras").getInt("mapcontrol_painted_jamb_faces") > 0)
            assertTrue("Retain the original rubber ring independently of body paint: $name",
                mesh.getJSONObject("extras").getInt("mapcontrol_black_weatherstrip_faces") > 0)
            assertTrue("Keep the backing beside the interior pull handle: $name",
                mesh.getJSONObject("extras").getInt("mapcontrol_upper_backing_faces") > 0)
            val parts = mesh.getJSONArray("primitives")
            val finishes = (0 until parts.length()).map {
                materials.getJSONObject(parts.getJSONObject(it).getInt("material")).getString("name")
            }
            assertTrue("Door steel must use dynamic body paint", "Mat_Body_Paint" in finishes)
            assertTrue("Preserve separate black weatherstrips and door trim", "Mat_T8_BlackPlastic.DoorInner" in finishes)
        }
        val doorInner = (0 until materials.length()).map { materials.getJSONObject(it) }
            .single { it.getString("name") == "Mat_T8_BlackPlastic.DoorInner" }
        assertTrue("Door cards must not disappear when seen from behind", doorInner.getBoolean("doubleSided"))
        assertFalse("Rubber and door cards must not follow body paint", ModelPreparation.isPaintMaterial(doorInner.getString("name")))
        val body = (0 until nodes.length()).map { nodes.getJSONObject(it) }
            .single { it.optString("name") == "Tiggo8PM_Body" }
        val sills = meshes.getJSONObject(body.getInt("mesh")).getJSONObject("extras")
            .getJSONObject("mapcontrol_painted_sill_faces")
        for (side in listOf("L", "R")) assertTrue("The exposed metal sill must be painted on both sides", sills.getInt(side) > 0)
        val apertures = meshes.getJSONObject(body.getInt("mesh")).getJSONObject("extras")
            .getJSONObject("mapcontrol_painted_aperture_faces")
        for (side in listOf("L", "R")) assertTrue("Paint the entire referenced aperture stamping, including pillar returns",
            apertures.getInt(side) > sills.getInt(side))
        var plates = 0
        for (i in 0 until meshes.length()) {
            val parts = meshes.getJSONObject(i).getJSONArray("primitives")
            for (j in 0 until parts.length()) {
                val part = parts.getJSONObject(j)
                if (materials.getJSONObject(part.getInt("material")).getString("name") != "NumberPlate") continue
                plates++
                assertTrue("Optimization must preserve live plate texture coordinates", part.getJSONObject("attributes").has("TEXCOORD_0"))
            }
        }
        assertEquals("Both front and donor rear plates remain editable", 2, plates)
        val donorMaterials = GlbModelData.read(context.assets.open("models/tiggo7_2026_prestige.glb")
            .use { it.readBytes() }).document.getJSONArray("materials")
        for (name in listOf("Mat_Sunshade_Fabric", "Mat_Sunshade_Pleat", "Mat_T7_Rear_Privacy_Glass")) {
            fun lookup(array: org.json.JSONArray) = (0 until array.length()).map { array.getJSONObject(it) }
                .single { it.getString("name") == name }
            val source = lookup(donorMaterials)
            val target = lookup(materials)
            val sourcePbr = source.getJSONObject("pbrMetallicRoughness")
            val targetPbr = target.getJSONObject("pbrMetallicRoughness")
            for (channel in 0..3) assertEquals("Keep the actual T7 roof/privacy colour: $name",
                sourcePbr.getJSONArray("baseColorFactor").getDouble(channel),
                targetPbr.getJSONArray("baseColorFactor").getDouble(channel), 0.00001)
            assertEquals(sourcePbr.getDouble("roughnessFactor"), targetPbr.getDouble("roughnessFactor"), 0.00001)
        }
        val roofGlass = (0 until materials.length()).map { materials.getJSONObject(it) }
            .single { it.getString("name") == "Mat_T7_Panoramic_Glass" }
        assertEquals("BLEND", roofGlass.getString("alphaMode"))
        val roofTint = roofGlass.getJSONObject("pbrMetallicRoughness").getJSONArray("baseColorFactor")
        assertTrue("Open blind must reveal the cabin through darker smoked glass", roofTint.getDouble(3) in 0.62..0.72)
        val fogIndex = (0 until materials.length()).single { materials.getJSONObject(it).getString("name") == "Mat_T7_Fog_Projector" }
        val fogParts = (0 until meshes.length()).flatMap { i ->
            val parts = meshes.getJSONObject(i).getJSONArray("primitives")
            (0 until parts.length()).map { parts.getJSONObject(it) }
        }.filter { it.getInt("material") == fogIndex }
        assertTrue("The original lower bumper LED strips must be bound as fog lamps", fogParts.isNotEmpty())
        for (part in fogParts) {
            val positions = document.getJSONArray("accessors").getJSONObject(part.getJSONObject("attributes").getInt("POSITION"))
            assertTrue(positions.getJSONArray("min").getDouble(0) > 2.0)
            assertTrue(positions.getJSONArray("max").getDouble(1) < 0.60)
        }
        val fogBeam = (0 until nodes.length()).map { nodes.getJSONObject(it) }
            .single { it.getString("name") == "Pool_FogBeam" }
        val beamParts = meshes.getJSONObject(fogBeam.getInt("mesh")).getJSONArray("primitives")
        for (i in 0 until beamParts.length()) {
            val positions = document.getJSONArray("accessors").getJSONObject(beamParts.getJSONObject(i)
                .getJSONObject("attributes").getInt("POSITION"))
            assertTrue("Fog beam must start at the LED strip's height", positions.getJSONArray("min").getDouble(1) > 0.50)
            assertTrue(positions.getJSONArray("max").getDouble(1) < 0.58)
        }
        val headliner = (0 until nodes.length()).map { nodes.getJSONObject(it) }
            .single { it.getString("name") == "T8PM_Headliner" }
        val linerParts = meshes.getJSONObject(headliner.getInt("mesh")).getJSONArray("primitives")
        for (i in 0 until linerParts.length()) {
            val positions = document.getJSONArray("accessors").getJSONObject(linerParts.getJSONObject(i)
                .getJSONObject("attributes").getInt("POSITION"))
            assertTrue("Inner surround must stay behind the windscreen edge", positions.getJSONArray("max").getDouble(0) <= 0.301)
            assertTrue("Inner surround must stay inside the PM roof shoulders", positions.getJSONArray("max").getDouble(2) <= 0.521)
            assertTrue(positions.getJSONArray("min").getDouble(2) >= -0.521)
        }
        for (name in listOf("Glass_RL_Frame_00", "Glass_RR_Frame_00")) {
            val glass = (0 until nodes.length()).map { nodes.getJSONObject(it) }.single { it.getString("name") == name }
            val parts = meshes.getJSONObject(glass.getInt("mesh")).getJSONArray("primitives")
            for (i in 0 until parts.length()) assertEquals("Rear windows must use their own privacy material",
                "Mat_T7_Rear_Privacy_Glass", materials.getJSONObject(parts.getJSONObject(i).getInt("material")).getString("name"))
        }
        val outerLamps = (0 until nodes.length()).map { nodes.getJSONObject(it) }
            .single { it.optString("name") == "T8PM_Rear_Outer_Lamps" }
        val primitives = document.getJSONArray("meshes").getJSONObject(outerLamps.getInt("mesh")).getJSONArray("primitives")
        val ruby = (0 until primitives.length()).map { primitives.getJSONObject(it) }.single {
            materials.getJSONObject(it.getInt("material")).getString("name") == "Mat_T8PM_Smoked_Ruby_Housing"
        }
        val lensBounds = document.getJSONArray("accessors").getJSONObject(ruby.getJSONObject("attributes").getInt("POSITION"))
        assertTrue("Red lens must wrap forward onto the quarter panel", lensBounds.getJSONArray("max").getDouble(0) > -1.85)
        assertTrue(lensBounds.getJSONArray("min").getDouble(2) < -0.80)
        assertTrue(lensBounds.getJSONArray("max").getDouble(2) > 0.80)
        fun linear(channel: Int): Double {
            val value = channel / 255.0
            return if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        for ((materialName, rgb) in listOf(
            "Mat_Seat_Leather_Brown" to listOf(92, 58, 40),
            "Mat_Console_Leather_Brown" to listOf(92, 58, 40),
            "Mat_Door_Leather_Brown" to listOf(92, 58, 40),
            "Mat_T8_Upload_Leather_brown" to listOf(92, 58, 40),
            "Mat_Leather_Stitching" to listOf(166, 123, 91),
            "Mat_Door_Interior" to listOf(35, 36, 38),
        )) {
            val material = (0 until materials.length()).map { materials.getJSONObject(it) }
                .single { it.getString("name") == materialName }
            val color = material.getJSONObject("pbrMetallicRoughness").getJSONArray("baseColorFactor")
            for (channel in 0..2) assertEquals("Preserve supplied sRGB upholstery colour: $materialName",
                linear(rgb[channel]), color.getDouble(channel), 0.00001)
        }
        val buffer = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
        instrumentation.runOnMainSync {
            Filament.init()
            Gltfio.init()
            val engine = Engine.create()
            val provider = UbershaderProvider(engine)
            val loader = AssetLoader(engine, provider, EntityManager.get())
            val resources = ResourceLoader(engine)
            val asset = checkNotNull(loader.createAsset(buffer))
            try {
                resources.loadResources(asset)
                asset.releaseSourceData()
                val tm = engine.transformManager
                for (name in listOf("Door_FL_Pivot", "Door_FR_Pivot", "Door_RL_Pivot", "Door_RR_Pivot",
                    "Hood_Pivot", "Trunk_Pivot", "Glass_FL", "Glass_FR", "Glass_RL", "Glass_RR",
                    "Sunroof_Glass", "Sunroof_Deflector", "Sunroof_Deflector_Mesh", "Sunroof_Tilt_Legs",
                    "Sunshade_Panel", "Sunshade_Bar", "Tiggo7_EngineBay", "Showroom_Platform",
                    "T8PM_Third_Row_Seats", "T8PM_Tiggo8ProMax_Badge", "T8PM_EngineBay_Trim")) {
                    val entity = asset.getFirstEntityByName(name)
                    assertNotEquals("Missing $name", 0, entity)
                    assertNotEquals("Missing transform for $name", 0, tm.getInstance(entity))
                }
                val shade = asset.getFirstEntityByName("Sunshade_Panel")
                val shadeBasis = tm.getTransform(tm.getInstance(shade), FloatArray(16))
                assertEquals("The blind starts from a full-length basis", 1f, shadeBasis[0], 0.001f)
                assertTrue("The cloth must retain the inclined Tiggo 7 rail", shadeBasis[1] < -0.02f)

                // Every finish reuses the loaded PBR program and existing geometry.
                // This guards the no-extra-material/pass contract on Filament 1.56.
                val rm = engine.renderableManager
                var paintBindings = 0
                for (entity in asset.entities) {
                    val instance = rm.getInstance(entity)
                    if (instance == 0) continue
                    val primitiveCount = rm.getPrimitiveCount(instance)
                    for (p in 0 until primitiveCount) {
                        val material = rm.getMaterialInstanceAt(instance, p)
                        if (!ModelPreparation.isPaintMaterial(material.name)) continue
                        paintBindings++
                        val program = material.material.nativeObject
                        for (parameter in listOf("metallicFactor", "roughnessFactor", "clearCoatFactor", "clearCoatRoughnessFactor")) {
                            assertTrue("Existing paint program must support $parameter", material.material.hasParameter(parameter))
                        }
                        for (color in CarPaintPalette.colors(CarModel.TIGGO8_PM, true)) {
                            CarPaintFinish.applyTo(material, checkNotNull(CarPaintFinish.forColor(CarModel.TIGGO8_PM, color)))
                            assertEquals("Finish updates must keep the same shader program", program, material.material.nativeObject)
                        }
                    }
                    assertEquals("Finish updates must not add draw primitives", primitiveCount, rm.getPrimitiveCount(instance))
                }
                assertTrue(paintBindings > 0)
                val lid = asset.getFirstEntityByName("Trunk_Pivot")
                val lidInstance = tm.getInstance(lid)
                val animator = asset.instance.animator
                assertEquals("Retain the lid and all five support clips", 6, animator.animationCount)
                val trunkClip = (0 until animator.animationCount).single {
                    animator.getAnimationName(it) == "Trunk|Take 001|BaseLayer"
                }
                fun pose(fraction: Float) {
                    for (i in 0 until animator.animationCount) {
                        val duration = animator.getAnimationDuration(i)
                        animator.applyAnimation(i, (duration * fraction).coerceAtMost(duration - 0.0001f))
                    }
                }
                pose(0f)
                val original = tm.getTransform(lidInstance, FloatArray(16))
                val rig = tm.getInstance(asset.getFirstEntityByName("T8_Upload_Rear_Rig"))
                val worldClosed = tm.getWorldTransform(lidInstance, FloatArray(16))
                val badge = tm.getInstance(asset.getFirstEntityByName("T8PM_Tiggo8ProMax_Badge"))
                val badgeClosed = tm.getWorldTransform(badge, FloatArray(16))
                val thirdRow = tm.getInstance(asset.getFirstEntityByName("T8PM_Third_Row_Seats"))
                val rowClosed = tm.getWorldTransform(thirdRow, FloatArray(16))
                val support = tm.getInstance(asset.getFirstEntityByName("60_car_L_Rod_plastic_1"))
                val supportClosed = tm.getTransform(support, FloatArray(16))
                assertTrue(animator.getAnimationDuration(trunkClip) > 0f)
                pose(1f)
                val worldOpened = tm.getWorldTransform(lidInstance, FloatArray(16))
                assertFalse("Native clip must move the lid", original.contentEquals(tm.getTransform(lidInstance, FloatArray(16))))
                assertFalse("Native supports must move with the lid", supportClosed.contentEquals(tm.getTransform(support, FloatArray(16))))
                assertNotEquals("Keep the source coordinate rig", 0, rig)
                assertTrue("Native opening must remain finite", worldOpened.all { it.isFinite() })
                assertFalse("The complete rig must open in world space", worldClosed.contentEquals(worldOpened))
                assertFalse("The new badge must follow the native tailgate", badgeClosed.contentEquals(tm.getWorldTransform(badge, FloatArray(16))))
                assertArrayEquals("Third-row seats must stay in the body while the lid opens", rowClosed, tm.getWorldTransform(thirdRow, FloatArray(16)), 0.001f)
                pose(0f)
                val closedAgain = tm.getTransform(lidInstance, FloatArray(16))
                for (i in original.indices) assertEquals("Closing must return to the source rest pose", original[i], closedAgain[i], 0.001f)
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
}

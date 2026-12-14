package com.mapcontrol.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mapcontrol.R
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class LauncherCarRenderingTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun context(): Context = ContextThemeWrapper(instrumentation.targetContext, R.style.Theme_MapControl)

    @Test fun bodyPaintIncludesExportedMaterialCopies() {
        assertTrue(Car3DStageView.isPaintMaterial("Mat_Body_Paint"))
        assertTrue(Car3DStageView.isPaintMaterial("Mat_Body_Paint.001"))
        assertFalse(Car3DStageView.isPaintMaterial("Mat_Body_PaintTrim"))
    }

    @Test fun reverseGearDoesNotAddRasterLampEffects() {
        instrumentation.runOnMainSync {
            val previous = CarModel.active
            try {
                for (model in CarModel.values()) {
                    CarModel.active = model
                    val car = CarStageView(context())
                    try {
                        car.setLights(CarLights(head = true, brake = true))
                        val forward = draw(car)
                        car.setLights(CarLights(head = true, brake = true, reverse = true))
                        val reverse = draw(car)
                        try { assertTrue("Reverse lamps must stay hidden for $model", forward.sameAs(reverse)) }
                        finally { forward.recycle(); reverse.recycle() }
                    } finally { car.setActive(false) }
                }
            } finally { CarModel.active = previous }
        }
    }

    @Test fun tiggo8BeamPreferenceDoesNotHideOtherModelsBeams() {
        instrumentation.runOnMainSync {
            val context = context()
            val previousModel = CarModel.active
            val previousBeam = HomeScreenPrefs.headlightBeam(context)
            try {
                for (model in CarModel.values().filter { it != CarModel.TIGGO8 }) {
                    CarModel.active = model
                    fun render(beam: Boolean): Bitmap {
                        HomeScreenPrefs.setHeadlightBeam(context, beam)
                        val car = CarStageView(context)
                        try { car.setLights(CarLights(head = true)); return draw(car) }
                        finally { car.setActive(false) }
                    }
                    val shown = render(true)
                    val hidden = render(false)
                    try { assertTrue("Tiggo 8 preference must not change $model", shown.sameAs(hidden)) }
                    finally { shown.recycle(); hidden.recycle() }
                }
            } finally {
                HomeScreenPrefs.setHeadlightBeam(context, previousBeam)
                CarModel.active = previousModel
            }
        }
    }

    @Test fun plateIsEmbeddedOnceAtTheModelResolutionWithMipFiltering() {
        assertEmbeddedPlate("models/tiggo7_2026_prestige.glb", CarModel.TIGGO, 512)
        assertEmbeddedPlate("models/tiggo_7_pro_max.glb", CarModel.TIGGO7_PM, 512)
        assertEmbeddedPlate("models/tiggo_8_pro_max.glb", CarModel.TIGGO8_PM, 512)
        assertEmbeddedPlate("models/tiggo8_3d.glb", CarModel.TIGGO8, 1024)
    }

    private fun assertEmbeddedPlate(path: String, model: CarModel, expectedWidth: Int) {
        val context = context()
        val input = context.assets.open(path).use { it.readBytes() }
        val beforeLength = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        val before = JSONObject(String(input, 20, beforeLength, Charsets.UTF_8))
        val plate = LicensePlate.bitmap(context, "34 ABC 123", model)
        val bytes = try {
            GlbModelData.read(input).also { LicensePlate.embed(it, plate) }.encode()
        } finally {
            plate.recycle()
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(bytes.size, buffer.getInt(8))
        val jsonLength = buffer.getInt(12)
        val document = JSONObject(String(bytes, 20, jsonLength, Charsets.UTF_8))
        assertEquals(before.getJSONArray("images").length() + 1, document.getJSONArray("images").length())
        val materials = document.getJSONArray("materials")
        val material = (0 until materials.length()).map { materials.getJSONObject(it) }.first { it.optString("name") == "NumberPlate" }
        val textureIndex = material.getJSONObject("pbrMetallicRoughness").getJSONObject("baseColorTexture").getInt("index")
        val texture = document.getJSONArray("textures").getJSONObject(textureIndex)
        val sampler = document.getJSONArray("samplers").getJSONObject(texture.getInt("sampler"))
        assertEquals(9987, sampler.getInt("minFilter"))
        val image = document.getJSONArray("images").getJSONObject(texture.getInt("source"))
        val view = document.getJSONArray("bufferViews").getJSONObject(image.getInt("bufferView"))
        val decoded = BitmapFactory.decodeByteArray(bytes, 28 + jsonLength + view.getInt("byteOffset"), view.getInt("byteLength"))
        assertNotNull(decoded)
        try {
            assertEquals(expectedWidth, decoded.width)
            assertEquals(expectedWidth / 4, decoded.height)
        } finally {
            decoded.recycle()
        }
    }

    @Test fun failed3DLoadShowsRasterAndPreservesOpeningsAndHalfShade() {
        instrumentation.runOnMainSync {
            val ctx = context()
            val previous = CarModel.active
            val previous3d = HomeScreenPrefs.tiggo8Model3d(ctx)
            CarModel.active = CarModel.TIGGO8
            HomeScreenPrefs.setTiggo8Model3d(ctx, true)
            val wrapper = LauncherCarView(ctx)
            var reference: CarStageView? = null
            try {
                wrapper.setOpen(setOf(CarPart.DOOR_FL, CarPart.TRUNK), false)
                wrapper.setRoof(RoofState(shade = 0.5f), false)
                wrapper.setFloorReflection(true)
                wrapper.flatAlpha = true
                val failed = wrapper.getChildAt(0) as Car3DStageView
                failed.onLoadFailed!!.invoke(IllegalStateException("simulated corrupt GLB"))
                val fallback = wrapper.getChildAt(0) as CarStageView
                assertFalse(wrapper.clipChildren)
                assertFalse(wrapper.clipToPadding)
                assertFalse(wrapper.hasOverlappingRendering())
                assertFalse(fallback.hasOverlappingRendering())
                reference = CarStageView(ctx).apply {
                    setOpen(setOf(CarPart.DOOR_FL, CarPart.TRUNK), false)
                    setRoof(RoofState(shade = 0.5f), false)
                    setFloorReflection(true)
                }
                val actual = draw(fallback)
                val expected = draw(reference)
                try { assertTrue("Fallback must preserve the visible vehicle state", actual.sameAs(expected)) }
                finally { actual.recycle(); expected.recycle() }
            } finally {
                wrapper.destroy()
                reference?.setActive(false)
                HomeScreenPrefs.setTiggo8Model3d(ctx, previous3d)
                CarModel.active = previous
            }
        }
    }

    @Test fun screenHorizontalDragOrbitsWithoutTiltingInRotatedLayout() {
        instrumentation.runOnMainSync {
            val car = Car3DStageView(context())
            val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 200f, 200f, 0).apply {
                offsetLocation(-100f, 100f)
            }
            val move = MotionEvent.obtain(0, 16, MotionEvent.ACTION_MOVE, 150f, 200f, 0).apply {
                offsetLocation(-50f, 50f)
            }
            val cancel = MotionEvent.obtain(0, 32, MotionEvent.ACTION_CANCEL, 150f, 200f, 0)
            try {
                // Rotated/local coordinates move vertically; the finger moves left on screen.
                assertEquals(down.x, move.x, 0f)
                assertEquals(down.rawY, move.rawY, 0f)
                val yaw = cameraField(car, "camYaw")
                val pitch = cameraField(car, "camPitch")
                car.onTouchEvent(down)
                car.onTouchEvent(move)
                assertTrue(cameraField(car, "camYaw") < yaw)
                assertEquals(pitch, cameraField(car, "camPitch"), 0f)
                car.onTouchEvent(cancel)
            } finally {
                down.recycle(); move.recycle(); cancel.recycle()
                car.destroy()
            }
        }
    }

    private fun cameraField(car: Car3DStageView, name: String): Float =
        Car3DStageView::class.java.getDeclaredField(name).apply { isAccessible = true }.getFloat(car)

    private fun draw(view: View): Bitmap {
        val size = View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)
        view.measure(size, size)
        view.layout(0, 0, 1000, 1000)
        return Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }
}

package com.mapcontrol.launcher

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarTapProjectionTest {

    private val center = floatArrayOf(0f, 0.8f, 0f)

    private fun camera(x: Float, y: Float, z: Float) =
        CarTapProjection.Camera(floatArrayOf(x, y, z), center, 28.0, 1000, 800)

    private val left = CarTapProjection.windowFace(0, floatArrayOf(0.63f, 1.11f, -0.02f), floatArrayOf(0.78f, 1.54f, 0.85f))
    private val right = CarTapProjection.windowFace(1, floatArrayOf(-0.78f, 1.11f, -0.02f), floatArrayOf(-0.63f, 1.54f, 0.85f))
    private val roof = CarTapProjection.roofFace(0.55f, 1.66f, -1.3f, 0.3f)
    private val faces = listOf(left, right, roof)

    private fun tapMiddle(c: CarTapProjection.Camera, f: CarTapProjection.Face): GlassTarget? {
        val o = CarTapProjection.outline(c, f) ?: return null
        val x = o.sumOf { it[0].toDouble() }.toFloat() / o.size
        val y = o.sumOf { it[1].toDouble() }.toFloat() / o.size
        return CarTapProjection.hit(c, faces, x, y)?.target
    }

    @Test fun centreProjectsToMiddle() {
        val p = CarTapProjection.project(camera(9f, 3f, 0f), center)!!
        assertEquals(500f, p[0], 0.5f)
        assertEquals(400f, p[1], 0.5f)
    }

    @Test fun onlyFacingSideIsTappable() {
        val fromLeft = camera(9f, 2.5f, 3f)
        assertEquals(GlassTarget.Window(0), tapMiddle(fromLeft, left))
        assertNull(CarTapProjection.outline(fromLeft, right))
        val fromRight = camera(-9f, 2.5f, 3f)
        assertEquals(GlassTarget.Window(1), tapMiddle(fromRight, right))
        assertNull(CarTapProjection.outline(fromRight, left))
    }

    @Test fun roofIsTappableFromAboveAndOutsideMisses() {
        val c = camera(7f, 4f, 6f)
        assertEquals(GlassTarget.Roof, tapMiddle(c, roof))
        assertNull(CarTapProjection.hit(c, faces, 5f, 790f))
    }

    // Synthetic outlines exercise the asset extras, slope and rear-window corner
    // without requiring the retired third-party GLB in the unit test suite.
    private val glb: ByteArray by lazy {
        val nodes = JSONArray()
        for ((i, name) in windowNames.withIndex()) {
            val side = if (i % 2 == 0) 1.0 else -1.0
            val front = i < 2
            val back = if (front) 0.0 else -0.88
            val nose = if (front) .88 else -.10
            val outline = JSONArray(listOf(
                .78 * side, .31, back,
                .78 * side, .30, nose,
                .75 * side, .38, nose - .03,
                .63 * side, .73, nose - .43,
                .63 * side, .73, back + .10,
                .70 * side, .57, back + .01,
            ))
            nodes.put(JSONObject().put("children", JSONArray(listOf(nodes.length() + 1)))
                .put("translation", JSONArray(listOf(0.0, .8, 0.0))))
            nodes.put(JSONObject().put("name", name)
                .put("extras", JSONObject().put("tapOutline", outline)))
        }
        val bytes = JSONObject().put("nodes", nodes).toString().toByteArray()
        ByteBuffer.allocate(20 + bytes.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46546c67).putInt(2).putInt(20 + bytes.size)
            .putInt(bytes.size).putInt(0x4e4f534a).put(bytes).array()
    }

    /** Camın model uzayındaki hattı: düğüm koordinatı + kapı düğümünün ötelemesi (camlar kapının çocuğu, dönüş yok). */
    private fun worldOutline(name: String): List<FloatArray> {
        val len = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN).getInt(12)
        val nodes = JSONObject(String(glb, 20, len, Charsets.UTF_8)).getJSONArray("nodes")
        val index = (0 until nodes.length()).first { nodes.getJSONObject(it).optString("name") == name }
        val parent = (0 until nodes.length()).map { nodes.getJSONObject(it) }
            .first { n -> n.optJSONArray("children")?.let { c -> (0 until c.length()).any { c.getInt(it) == index } } == true }
        val t = parent.getJSONArray("translation")
        val m = FloatArray(16).also { it[0] = 1f; it[5] = 1f; it[10] = 1f; it[15] = 1f }
        for (k in 0..2) m[12 + k] = t.getDouble(k).toFloat()
        return CarTapProjection.transform(m, CarTapProjection.tapOutlines(glb).getValue(name))
    }

    private val windowNames = listOf("GlassFL", "GlassFR", "GlassRL", "GlassRR")

    @Test fun everyWindowHasItsOwnOutline() {
        val all = CarTapProjection.tapOutlines(glb)
        for (n in windowNames) assertTrue("$n: ${all[n]?.size}", (all[n]?.size ?: 0) >= 5)
    }

    @Test fun tappingTheMiddleOfEachWindowHitsIt() {
        val faces = windowNames.mapIndexed { i, n -> CarTapProjection.outlineFace(i, worldOutline(n)) }
        for ((i, f) in faces.withIndex()) {
            val side = if (f.corners[0][0] > 0f) 1f else -1f
            for (c in listOf(camera(9f * side, 2.5f, 3f), camera(9f * side, 2f, -3f), camera(9f * side, 1.6f, 0f))) {
                val mid = FloatArray(3) { k -> f.corners.sumOf { it[k].toDouble() }.toFloat() / f.corners.size }
                val p = CarTapProjection.project(c, mid)!!
                assertEquals("cam $i", GlassTarget.Window(i), CarTapProjection.hit(c, faces, p[0], p[1])?.target)
            }
        }
    }

    @Test fun doorPanelJustBelowTheGlassDoesNotOpenTheMenu() {
        val faces = windowNames.mapIndexed { i, n -> CarTapProjection.outlineFace(i, worldOutline(n)) }
        for (f in faces) {
            val side = if (f.corners[0][0] > 0f) 1f else -1f
            val c = camera(9f * side, 2f, 0f)
            val low = f.corners.minByOrNull { it[1] }!!
            val mid = FloatArray(3) { k -> f.corners.sumOf { it[k].toDouble() }.toFloat() / f.corners.size }
            // kapı sacı: camın orta boyunda, alt kenarın 8 cm altında, dış yüzde
            val p = CarTapProjection.project(c, floatArrayOf(low[0] + 0.03f * side, low[1] - 0.08f, mid[2]))!!
            assertNull(CarTapProjection.hit(c, faces, p[0], p[1]))
        }
    }

    @Test fun frontCornerOutsideTheSlopedGlassNoLongerHits() {
        // Ön camın ön ucu aynaya doğru alçalır; kutudan dörtgen bu üst köşeyi de cam sayıyordu (A direği/ayna).
        for ((i, n) in listOf(0 to "GlassFL", 1 to "GlassFR")) {
            val line = worldOutline(n)
            val lo = FloatArray(3) { k -> line.minOf { it[k] } }
            val hi = FloatArray(3) { k -> line.maxOf { it[k] } }
            val side = if (lo[0] > 0f) 1f else -1f
            val c = camera(9f * side, 2f, 0f)
            val corner = floatArrayOf(if (side > 0) hi[0] else lo[0], hi[1] - 0.04f, hi[2] - 0.04f)
            val p = CarTapProjection.project(c, corner)!!
            assertEquals(GlassTarget.Window(i), CarTapProjection.hit(c, listOf(CarTapProjection.windowFace(i, lo, hi)), p[0], p[1])?.target)
            assertNull(CarTapProjection.hit(c, listOf(CarTapProjection.outlineFace(i, line)), p[0], p[1]))
        }
    }

    @Test fun transformAppliesRotationThenTranslation() {
        // z ekseni etrafında 90° (sütun öncelikli) + (1, 2, 3) öteleme: (1, 0, 0) -> (0, 1, 0) + öteleme
        val m = floatArrayOf(0f, 1f, 0f, 0f, -1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 2f, 3f, 1f)
        val p = CarTapProjection.transform(m, listOf(floatArrayOf(1f, 0f, 0f))).single()
        assertEquals(1f, p[0], 1e-6f)
        assertEquals(3f, p[1], 1e-6f)
        assertEquals(3f, p[2], 1e-6f)
    }

    @Test fun unreadableGlbHasNoOutlines() {
        assertTrue(CarTapProjection.tapOutlines(byteArrayOf(1, 2, 3)).isEmpty())
        assertTrue(CarTapProjection.tapOutlines(ByteArray(64)).isEmpty())
    }

    @Test fun forwardWindowIsOnTheNoseSide() {
        // Sol yandan bakınca burun (+z) ekranda solda.
        val c = camera(10f, 2f, 0f)
        val front = CarTapProjection.project(c, floatArrayOf(0.7f, 1.3f, 0.8f))!!
        val rear = CarTapProjection.project(c, floatArrayOf(0.7f, 1.3f, -0.8f))!!
        assertEquals(true, front[0] < rear[0])
    }
}

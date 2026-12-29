package com.mapcontrol.launcher

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassMathTest {

    @Test
    fun unknownKeysFallBackToSafeDefaults() {
        assertEquals(CardStyle.CLASSIC, CardStyle.fromKey(null))
        assertEquals(CardStyle.CLASSIC, CardStyle.fromKey("bogus"))
        assertEquals(CardStyle.GLASS, CardStyle.fromKey("glass"))
        assertEquals(GlassGround.DRIVE, GlassGround.fromKey(null))
        assertEquals(GlassGround.COLORFUL, GlassGround.fromKey("colorful"))
        assertEquals(GlassLevel.MEDIUM, GlassLevel.fromKey("x"))
        assertEquals(GlassLevel.HIGH, GlassLevel.fromKey("high"))
    }

    @Test
    fun moreTransparentLevelsUseLowerTintAlpha() {
        for (night in listOf(true, false)) {
            val low = GlassMath.tintAlpha(GlassLevel.LOW, night)
            val mid = GlassMath.tintAlpha(GlassLevel.MEDIUM, night)
            val high = GlassMath.tintAlpha(GlassLevel.HIGH, night)
            assertTrue(low > mid && mid > high)
        }
    }

    @Test
    fun dayTintIsMoreOpaqueThanNight() {
        for (level in GlassLevel.values()) {
            assertTrue(GlassMath.tintAlpha(level, night = false) > GlassMath.tintAlpha(level, night = true))
        }
    }

    @Test
    fun tintStopsStayInRange() {
        for (level in GlassLevel.values()) for (night in listOf(true, false)) {
            val (top, bottom) = GlassMath.tintStops(level, night)
            assertTrue(top in 0f..1f && bottom in 0f..1f && top < bottom)
        }
    }

    @Test
    fun withAlphaKeepsRgbAndSetsAlpha() {
        assertEquals(0x80123456.toInt(), GlassMath.withAlpha(0xFF123456.toInt(), 0.5f))
        assertEquals(0x00123456, GlassMath.withAlpha(0xFF123456.toInt(), -1f))
        assertEquals(0xFF123456.toInt(), GlassMath.withAlpha(0x00123456, 2f))
    }

    @Test
    fun backgroundGroundAddsNoBlobs() {
        assertTrue(GlassMath.blobs(GlassGround.BACKGROUND, true, 0xFF00FF00.toInt()).isEmpty())
    }

    @Test
    fun driveGroundUsesAccentOrDefaultBlue() {
        val accent = 0xFF1F9D55.toInt()
        GlassMath.blobs(GlassGround.DRIVE, true, accent).forEach {
            assertEquals(accent and 0x00FFFFFF, it.color and 0x00FFFFFF)
        }
        GlassMath.blobs(GlassGround.DRIVE, true, null).forEach {
            assertEquals(GlassMath.DEFAULT_DRIVE_NIGHT and 0x00FFFFFF, it.color and 0x00FFFFFF)
        }
        GlassMath.blobs(GlassGround.DRIVE, false, null).forEach {
            assertEquals(GlassMath.DEFAULT_DRIVE_DAY and 0x00FFFFFF, it.color and 0x00FFFFFF)
        }
    }

    @Test
    fun blobsAreTranslucent() {
        for (ground in GlassGround.values()) for (night in listOf(true, false)) {
            GlassMath.blobs(ground, night, null).forEach {
                val a = it.color ushr 24
                assertTrue("alpha $a", a in 1..254)
            }
        }
    }

    @Test
    fun sourceRectScalesToBitmap() {
        val r = GlassMath.sourceRect(80f, 160f, 400f, 640f, 1920, 720, 240, 90)
        assertArrayEquals(floatArrayOf(10f, 20f, 50f, 80f), r, 0.0001f)
    }

    @Test
    fun sourceRectClampsToBitmap() {
        val r = GlassMath.sourceRect(-40f, -8f, 2000f, 800f, 1920, 720, 240, 90)
        assertArrayEquals(floatArrayOf(0f, 0f, 240f, 90f), r, 0.0001f)
    }

    @Test
    fun sourceRectWithEmptyRootIsEmpty() {
        assertArrayEquals(floatArrayOf(0f, 0f, 0f, 0f), GlassMath.sourceRect(0f, 0f, 10f, 10f, 0, 0, 240, 90), 0f)
    }

    @Test
    fun blurKeepsUniformImageUnchanged() {
        val c = 0xFF336699.toInt()
        val px = IntArray(20 * 10) { c }
        GlassMath.boxBlur(px, 20, 10, 3)
        assertTrue(px.all { it == c })
    }

    @Test
    fun blurSpreadsASinglePointAndKeepsItsTotal() {
        val w = 15
        val h = 15
        val px = IntArray(w * h) { 0xFF000000.toInt() }
        px[7 * w + 7] = 0xFFFFFFFF.toInt()
        GlassMath.boxBlur(px, w, h, 2, passes = 1)
        val centre = px[7 * w + 7] and 0xFF
        val neighbour = px[7 * w + 8] and 0xFF
        val far = px[0] and 0xFF
        assertTrue(centre in 1..254)
        assertEquals(centre, neighbour)
        assertEquals(0, far)
        // Tek geçişli 5x5 kutu: nokta 25 piksele eşit (tamsayı bölmeyle aşağı yuvarlanmış) dağılır.
        assertEquals(255 / 5 / 5, centre)
        assertTrue(px.all { it ushr 24 == 0xFF })
    }

    @Test
    fun blurIgnoresInvalidInput() {
        val px = intArrayOf(1, 2, 3)
        GlassMath.boxBlur(px, 2, 2, 3)
        assertArrayEquals(intArrayOf(1, 2, 3), px)
        GlassMath.boxBlur(px, 3, 1, 0)
        assertArrayEquals(intArrayOf(1, 2, 3), px)
    }
}

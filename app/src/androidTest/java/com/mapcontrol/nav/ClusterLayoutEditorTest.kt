package com.mapcontrol.nav

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mapcontrol.api.KadranInstallCheck
import com.mapcontrol.manager.ClusterDisplayManager
import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea
import com.mapcontrol.nav.ClusterNavOverlayOffsets.Provider
import com.mapcontrol.nav.ClusterNavOverlayOffsets.Style
import com.mapcontrol.util.AppLaunchHelper
import com.mapcontrol.util.ClusterLayoutProfile
import com.mapcontrol.util.TargetPackageStore
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClusterLayoutEditorTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test fun onlyActiveLoaderAllowsAreaNine() {
        val expected = InstrumentationRegistry.getArguments().getString("loaderActive")
        assumeTrue(expected != null)
        val enabled = expected.toBoolean()
        assertEquals(enabled, KadranInstallCheck.isLoaderActive(context))
        assertEquals(if (enabled) DisplayArea.MINI_MAP else DisplayArea.DEFAULT,
            ClusterDisplayManager.availableArea(context, DisplayArea.MINI_MAP))
        assertEquals(DisplayArea.DEFAULT, ClusterDisplayManager.availableArea(context, DisplayArea.DEFAULT))
    }

    @Test fun profilesSeparateViewsAndGeometries() {
        val box = intArrayOf(622, 179, 1298, 574)
        val mini = ClusterLayoutProfile(DisplayArea.MINI_MAP, box)
        val full = ClusterLayoutProfile(DisplayArea.DEFAULT, box)
        val unknown = ClusterLayoutProfile(DisplayArea.MINI_MAP, null)
        assertNotEquals(full.suffix(), mini.suffix())
        assertNotEquals(unknown.suffix(), mini.suffix())
        assertEquals(mini.suffix(), ClusterLayoutProfile(DisplayArea.MINI_MAP, box.clone()).suffix())
        box[0]++
        assertNotEquals(mini.suffix(), ClusterLayoutProfile(DisplayArea.MINI_MAP, box).suffix())
    }

    @Test fun editingIsLocalUntilSave() {
        instrumentation.runOnMainSync {
            val profile = ClusterLayoutProfile(DisplayArea.DEFAULT, intArrayOf(460, 92, 1460, 600))
            val prefs = TargetPackageStore.prefs(context)
            val before = prefs.all.filterKeys { it.endsWith(profile.suffix()) }
            val view = ClusterLayoutPreview(context, Provider.GOOGLE, AppLaunchHelper.GOOGLE_MAPS_PACKAGE, profile)
            if (InstrumentationRegistry.getArguments().getString("mapWindow") == "true") {
                assertTrue("Harita alanı sistem çubukları düşülmeden hesaplanmalı", view.adjustable)
            }
            val bitmap = Bitmap.createBitmap(960, 360, Bitmap.Config.ARGB_8888)
            view.layout(0, 0, 960, 360)
            view.reset()
            for (style in Style.values()) {
                view.changeStyle(style)
                if (style == Style.THEME) {
                    assertFalse(view.blocked)
                    val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 480f, 180f, 0)
                    try { assertFalse(view.onTouchEvent(down)) } finally { down.recycle() }
                }
                view.resize(300)
                assertEquals(150, view.card.scalePercent)
                view.draw(Canvas(bitmap))
                view.resize(1)
                assertEquals(50, view.card.scalePercent)
            }
            view.reset()
            assertEquals(100, view.card.scalePercent)
            assertEquals(before, prefs.all.filterKeys { it.endsWith(profile.suffix()) })
            bitmap.recycle()
        }
    }

    @Test fun themeChoiceIsScopedToOneAppAndProfileAndKeepsCardPosition() {
        instrumentation.runOnMainSync {
            val prefs = TargetPackageStore.prefs(context)
            val box = intArrayOf(695, 245, 1225, 565)
            val full = ClusterLayoutProfile(DisplayArea.DEFAULT, box)
            val mini = ClusterLayoutProfile(DisplayArea.MINI_MAP, box)
            val fullStyle = ClusterNavOverlayOffsets.styleFor(context, Provider.GOOGLE, full)
            val yandexStyle = ClusterNavOverlayOffsets.styleFor(context, Provider.YANDEX, mini)
            val key = ClusterNavOverlayOffsets.GOOGLE_STYLE + mini.suffix()
            val before = prefs.all.filterKeys { it.endsWith(mini.suffix()) }
            try {
                val edit = prefs.edit()
                ClusterNavOverlayOffsets.save(edit, context, Provider.GOOGLE, mini, Style.THEME,
                    ClusterNavOverlayOffsets.defaultCardLayout())
                edit.apply()
                assertEquals(Style.THEME, ClusterNavOverlayOffsets.styleFor(context, Provider.GOOGLE, mini))
                assertEquals(fullStyle, ClusterNavOverlayOffsets.styleFor(context, Provider.GOOGLE, full))
                assertEquals(yandexStyle, ClusterNavOverlayOffsets.styleFor(context, Provider.YANDEX, mini))
                assertEquals(before - key, prefs.all.filterKeys { it.endsWith(mini.suffix()) } - key)
            } finally {
                prefs.edit().putString(key, before[key] as String?).apply()
            }
        }
    }

    @Test fun mapHandlesMoveOnlyTheChosenCornerAndBodyMovesTheWholeWindow() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("mapWindow") == "true")
        instrumentation.runOnMainSync {
            val google = AppLaunchHelper.GOOGLE_MAPS_PACKAGE
            val mini = ClusterLayoutProfile(DisplayArea.MINI_MAP, intArrayOf(622, 179, 1298, 574))
            val view = ClusterLayoutPreview(context, Provider.GOOGLE, google, mini)
            val prefs = TargetPackageStore.prefs(context)
            val before = prefs.all.filterKeys { it.endsWith(mini.suffix()) }
            val start = intArrayOf(0, 0, 1920, 574)
            view.layout(0, 0, 960, 360)
            view.toggleMap()
            assertTrue(view.mapMode)
            assertArrayEquals(start, view.windowBox)
            val fit = (360 - 52 * context.resources.displayMetrics.density) / 720
            fun drag(x: Int, y: Int, dx: Int, dy: Int) {
                fun send(action: Int, u: Int, v: Int) {
                    val e = MotionEvent.obtain(0, 0, action, 480 + (u - 960) * fit, 180 + (v - 360) * fit, 0)
                    try { assertTrue(view.onTouchEvent(e)) } finally { e.recycle() }
                }
                send(MotionEvent.ACTION_DOWN, x, y)
                send(MotionEvent.ACTION_MOVE, x + dx, y + dy)
                send(MotionEvent.ACTION_UP, x + dx, y + dy)
            }
            drag(0, 0, 100, 50)
            assertArrayEquals(intArrayOf(100, 50, 1920, 574), view.windowBox)
            drag(1920, 50, -120, 20)
            assertArrayEquals(intArrayOf(100, 70, 1800, 574), view.windowBox)
            drag(100, 574, 80, 20)
            assertArrayEquals(intArrayOf(180, 70, 1800, 594), view.windowBox)
            drag(1800, 594, -200, -90)
            assertArrayEquals(intArrayOf(180, 70, 1600, 504), view.windowBox)
            drag(960, 300, 220, 90)
            assertArrayEquals(intArrayOf(400, 160, 1820, 594), view.windowBox)
            assertTrue(view.mapChanged)
            assertFalse(view.cardChanged)
            assertFalse(view.arrowOutside)
            drag(400, 160, 1200, 200)
            assertTrue(view.arrowOutside)
            view.reset()
            assertFalse(view.arrowOutside)
            assertArrayEquals(start, view.windowBox)
            assertFalse(view.mapChanged)
            assertTrue(view.isAutomatic)
            assertEquals(before, prefs.all.filterKeys { it.endsWith(mini.suffix()) })
            val noMini = ClusterLayoutProfile(DisplayArea.MINI_MAP, null)
            val missing = ClusterLayoutPreview(context, Provider.GOOGLE, google, noMini)
            missing.toggleMap()
            assertFalse(missing.mapMode)
            assertNull(missing.windowBox)
        }
    }
}

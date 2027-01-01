package com.mapcontrol.api

import android.database.MatrixCursor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KadranGaugeProviderTest {
    private val full = DisplayArea.DEFAULT
    private val mini = DisplayArea.MINI_MAP

    @Test fun legacyProviderCannotSupplyMiniCoordinates() {
        MatrixCursor(arrayOf("sol", "ust", "sag", "alt")).use { cursor ->
            assertNull(KadranGauge.read(cursor, mini))
            cursor.addRow(arrayOf(724, 101, 1196, 579))
            assertNull(KadranGauge.read(cursor, mini))
            assertArrayEquals(intArrayOf(724, 101, 1196, 579), KadranGauge.read(cursor, full))
        }
        MatrixCursor(arrayOf("mini_sol", "mini_ust", "mini_sag", "mini_alt")).use { cursor ->
            cursor.addRow(arrayOf(0, 100, 1921, 500))
            assertNull(KadranGauge.read(cursor, mini))
        }
    }

    @Test fun approachRequiresTheConnectedTheme() {
        val expected = InstrumentationRegistry.getArguments().getString("approach")
        assumeTrue(expected != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val answers = ArrayBlockingQueue<Boolean>(1)
        val link = KadranThemeLink(instrumentation.targetContext) { answers.offer(it) }
        instrumentation.runOnMainSync { link.start() }
        try {
            assertEquals(expected.toBoolean(), answers.poll(8, TimeUnit.SECONDS))
        } finally {
            instrumentation.runOnMainSync { link.stop() }
        }
    }

    // Yalnız iki debug APK ve örnek Kadran kaydı bulunan yalıtılmış emülatörde.
    @Test fun installedGaugeReturnsIndependentOpenings() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("miniOpening") && args.containsKey("fullOpening"))
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        for (area in listOf(mini, full, mini)) {
            val expected = args.getString(if (area == mini) "miniOpening" else "fullOpening")!!
            val actual = KadranGauge.opening(ctx, area)
            if (expected == "none") assertNull(actual)
            else assertArrayEquals(expected.split(',').map(String::toInt).toIntArray(), actual)
        }
    }
}

package com.mapcontrol.ui.setup

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.view.allViews
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mapcontrol.R
import com.mapcontrol.launcher.HomeScreenPrefs
import com.mapcontrol.ui.activity.MainActivity
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SetupClimateScreenTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capture") != "true") return
        ins.waitForIdleSync()
        android.os.SystemClock.sleep(250)
        val screen = checkNotNull(ins.uiAutomation.takeScreenshot())
        File(context.cacheDir, "setup-climate-$name.png").outputStream().use {
            screen.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        screen.recycle()
    }

    @Test fun swapConfirmRestoreAndSkip() {
        val original = HomeScreenPrefs.climateWholeDegree(context)
        val activity = ins.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ins.waitForIdleSync()
        try {
            lateinit var climate: SetupClimate
            lateinit var page: SetupPage
            var advanced = false
            fun draw() {
                page = SetupPage(activity, Step.CLIMATE) {}
                climate.show(page) { advanced = true }
                activity.setContentView(page.root)
            }
            fun texts() = page.root.allViews.filterIsInstance<TextView>()
            fun button(res: Int) = texts().first { it.text == activity.getString(res) }
            fun radios() = texts().filterIsInstance<RadioButton>().toList()
            ins.runOnMainSync {
                HomeScreenPrefs.setClimateWholeDegree(context, false)
                climate = SetupClimate(activity, null, ::draw)
                draw()
                assertTrue(radios().isEmpty())
                climate.update(16)
                assertEquals(2, radios().size)
                assertFalse(button(R.string.setup_climate_save).isEnabled)
            }
            capture("half")
            ins.runOnMainSync {
                radios().last().performClick()
                assertNotNull(button(R.string.launcher_climate_hi))
                assertFalse(advanced)
                assertFalse(HomeScreenPrefs.climateWholeDegree(context))
                assertFalse(button(R.string.setup_climate_save).isEnabled)
            }
            capture("hi")
            ins.runOnMainSync {
                climate.update(6)
                assertTrue(texts().any { it.text == "21 °C" })
                radios().first().performClick()
                assertTrue(button(R.string.setup_climate_save).isEnabled)
            }
            capture("whole")
            ins.runOnMainSync {
                button(R.string.setup_climate_save).performClick()
                assertTrue(advanced)
                assertFalse(HomeScreenPrefs.climateWholeDegree(context))
                val saved = Bundle()
                climate.save(saved)
                climate = SetupClimate(activity, saved, ::draw)
                climate.apply()
                assertTrue(HomeScreenPrefs.climateWholeDegree(context))
                climate = SetupClimate(activity, Bundle(), ::draw)
                climate.update(5)
                assertTrue(texts().any { it.text == "20 °C" })
                radios().last().performClick()
                button(R.string.setup_skip).performClick()
                climate.apply()
                assertTrue(HomeScreenPrefs.climateWholeDegree(context))
            }
        } finally {
            ins.runOnMainSync {
                HomeScreenPrefs.setClimateWholeDegree(context, original)
                activity.finish()
            }
        }
    }
}

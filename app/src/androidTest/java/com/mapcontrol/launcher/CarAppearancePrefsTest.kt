package com.mapcontrol.launcher

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.app.AlertDialog
import android.widget.EditText
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CarAppearancePrefsTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test fun paintChoicesAreStoredSeparatelyAndOldPreferencesRemainReadable() {
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val keys = CarModel.values().map(CarColorPrefs::key) + CarColorPrefs.KEY
        val before = keys.associateWith { prefs.getString(it, null) }
        val selection = HomeScreenPrefs.carModelIndex(context)
        val override = CarModel.demoOverride
        val previous3d = prefs.all["tiggo7_3d"] as? Boolean
        val previousTiggo8 = prefs.all["tiggo8_3d"] as? Boolean
        try {
            // Model paints apply to the 3D scene; Tiggo 7 starts in 2D, so enable it here.
            prefs.edit().apply { keys.forEach { remove(it) }; putString(CarColorPrefs.KEY, "bambu"); putBoolean("tiggo7_3d", true); putBoolean("tiggo8_3d", true) }.commit()
            assertEquals(CarColor.GOLGE_GRI, CarColorPrefs.get(context, CarModel.TIGGO))
            assertEquals(CarColor.BAMBU, CarColorPrefs.get(context, CarModel.TIGGO8))
            HomeScreenPrefs.setCarModelIndex(context, 1)
            CarColorPrefs.set(context, CarColor.TEKNOLOJI_GRI)
            HomeScreenPrefs.setCarModelIndex(context, 3)
            CarColorPrefs.set(context, CarColor.BAMBU)
            HomeScreenPrefs.setCarModelIndex(context, 1)
            assertEquals(CarColor.TEKNOLOJI_GRI, CarColorPrefs.get(context))
            HomeScreenPrefs.setCarModelIndex(context, 3)
            assertEquals(CarColor.BAMBU, CarColorPrefs.get(context))
            prefs.edit().putString(CarColorPrefs.key(CarModel.TIGGO8), "mavi").commit()
            assertEquals(CarColor.KUM_GRI, CarColorPrefs.get(context))
            assertEquals("kum_gri", prefs.getString(CarColorPrefs.key(CarModel.TIGGO8), null))
            assertEquals("bambu", prefs.getString(CarColorPrefs.KEY, null))
        } finally {
            prefs.edit().apply {
                before.forEach { (key, value) -> if (value == null) remove(key) else putString(key, value) }
                if (previous3d == null) remove("tiggo7_3d") else putBoolean("tiggo7_3d", previous3d)
                if (previousTiggo8 == null) remove("tiggo8_3d") else putBoolean("tiggo8_3d", previousTiggo8)
            }.commit()
            HomeScreenPrefs.setCarModelIndex(context, selection)
            CarModel.demoOverride = override
        }
    }

    @Test fun savingAPlateUpdatesTheLiveSceneWithoutReloadingTheGlb() {
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val selection = HomeScreenPrefs.carModelIndex(context)
        val previous3d = prefs.all["tiggo7_3d"] as? Boolean
        val previousModel = CarModel.active
        val previousOverride = CarModel.demoOverride
        val previousProfile = VehicleProfile.demoOverride
        val oldNumber = LicensePlate.currentNumber(context)
        HomeScreenPrefs.setCarModelIndex(context, 1)
        HomeScreenPrefs.setModel3d(context, true)
        val activity = instrumentation.startActivitySync(Intent(context, HomeLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(LauncherDemo.EXTRA, true).putExtra(LauncherDemo.EXTRA_STILL, true)
            .putExtra(VehicleProfile.EXTRA_PROFILE, "tiggo7").putExtra(CarModel.EXTRA_MODEL, "tiggo")) as HomeLauncherActivity
        try {
            var scene: Car3DStageView? = null
            val deadline = SystemClock.uptimeMillis() + 20_000
            while (scene == null && SystemClock.uptimeMillis() < deadline) {
                instrumentation.runOnMainSync {
                    findScene(activity.window.decorView)?.let { if (field(it, "asset") != null) scene = it }
                }
                if (scene == null) SystemClock.sleep(50)
            }
            assertNotNull("The 12.3-inch Tiggo 7 scene must load", scene)
            val car = scene!!
            val asset = field(car, "asset")
            val signature = HomeScreenPrefs.signature(context)
            lateinit var dialog: AlertDialog
            instrumentation.runOnMainSync { dialog = LicensePlate.showEditor(activity) }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val input = findInput(dialog.window!!.decorView)!!
                val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                input.setText("82ABC123")
                assertFalse("An invalid province disables Save", save.isEnabled)
                save.performClick()
                assertTrue("Invalid input must leave the editor open", dialog.isShowing)
                assertEquals(oldNumber, LicensePlate.currentNumber(context))
                assertFalse(LicensePlate.setNumber(context, "01ABC12345"))
                assertEquals(oldNumber, LicensePlate.currentNumber(context))
                input.setText("01abc01")
                assertEquals("01 ABC 01", input.text.toString())
                assertTrue(save.isEnabled)
                for ((raw, formatted) in listOf(
                    "01AB01" to "01 AB 01",
                    "01AB052" to "01 AB 052",
                    "01AB5252" to "01 AB 5252",
                    "01abc0001" to "01 ABC 0001"
                )) {
                    input.setText(raw)
                    assertEquals(formatted, input.text.toString())
                    assertTrue("Save must accept $raw", save.isEnabled)
                }
                input.setText("01abc1234")
                assertEquals("01 ABC 1234", input.text.toString())
                save.performClick()
                assertFalse(dialog.isShowing)
            }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertEquals("01 ABC 1234", field(car, "loadedPlateNumber"))
                assertNotNull("A live plate texture must be uploaded", field(car, "plateTexture"))
                assertSame("Changing the plate must keep the same vehicle asset", asset, field(car, "asset"))
            }
            assertEquals("The plate must not require rebuilding the launcher", signature, HomeScreenPrefs.signature(context))
        } finally {
            instrumentation.runOnMainSync {
                LicensePlate.setNumber(context, oldNumber)
                LauncherDemo.applyFrom(activity, Intent().putExtra(LauncherDemo.EXTRA, false))
                activity.finish()
            }
            HomeScreenPrefs.setCarModelIndex(context, selection)
            prefs.edit().apply { if (previous3d == null) remove("tiggo7_3d") else putBoolean("tiggo7_3d", previous3d) }.commit()
            CarModel.active = previousModel
            CarModel.demoOverride = previousOverride
            VehicleProfile.demoOverride = previousProfile
        }
    }

    private fun field(car: Car3DStageView, name: String): Any? =
        Car3DStageView::class.java.getDeclaredField(name).apply { isAccessible = true }.get(car)

    private fun findInput(view: View): EditText? {
        if (view is EditText) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findInput(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun findScene(view: View): Car3DStageView? {
        if (view is Car3DStageView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findScene(view.getChildAt(i))?.let { return it }
        return null
    }
}

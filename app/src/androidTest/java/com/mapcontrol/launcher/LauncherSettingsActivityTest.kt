package com.mapcontrol.launcher

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mapcontrol.R
import com.mapcontrol.audio.AudioEqualizerController
import com.mapcontrol.ui.activity.MainActivity
import com.mapcontrol.ui.menu.MenuTabs
import com.mapcontrol.ui.setup.SetupAssistant
import com.mapcontrol.util.SplitScreenLauncher
import com.mapcontrol.util.SplitScreenStore
import com.mapcontrol.util.TargetPackageStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherSettingsActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun withSettings(test: (LauncherSettingsActivity) -> Unit) = withSetup {
        val host = instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, LauncherSettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as LauncherSettingsActivity
        try {
            test(host)
        } finally {
            instrumentation.runOnMainSync { host.finish() }
            instrumentation.waitForIdleSync()
        }
    }

    private fun withSetup(test: () -> Unit) {
        val context = instrumentation.targetContext
        val prefs = TargetPackageStore.prefs(context)
        val keys = listOf(
            "disclaimerAccepted", SetupAssistant.COMPLETED,
            "appManagementDisclaimerAccepted", "splitScreenBetaWarningSeen",
        )
        val audio = AudioEqualizerController.read(context)
        val axis = SplitScreenStore.getAxis(context)
        val ratio = SplitScreenStore.getRatio(context)
        val previous = prefs.all
        val setup = prefs.edit()
        keys.forEach { setup.putBoolean(it, true) }
        setup.commit()
        try {
            test()
        } finally {
            SplitScreenStore.setAxis(context, axis)
            SplitScreenStore.setRatio(context, ratio)
            if (audio.supported) {
                AudioEqualizerController.update(context, audio.enabled, audio.gainMb, audio.bands, audio.preset)
            }
            val restore = prefs.edit()
            keys.forEach { if (it in previous) restore.putBoolean(it, previous[it] as Boolean) else restore.remove(it) }
            restore.commit()
        }
    }

    private fun LauncherSettingsActivity.label(id: Int) = (window.decorView as ViewGroup)
        .descendants.filterIsInstance<TextView>().first { it.text.toString() == getString(id) }

    @Test fun unknownLinkFallsBackToHomeAndRecreationKeepsTheVisiblePage() = withSetup {
        val intent = Intent(instrumentation.targetContext, LauncherSettingsActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, -77)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<LauncherSettingsActivity>(intent).use { scenario ->
            scenario.onActivity { host ->
                assertTrue((host.label(R.string.launcher_home_settings).parent as View).isSelected)
                assertTrue((host.label(R.string.side_rail_web).parent as View).performClick())
                assertTrue(host.label(R.string.transfer_seg_app).performClick())
            }
            scenario.recreate()
            scenario.onActivity { host ->
                assertTrue((host.label(R.string.side_rail_web).parent as View).isSelected)
                assertTrue(host.label(R.string.transfer_app_regenerate).isShown)
                assertTrue((host.label(R.string.side_rail_split_screen).parent as View).performClick())
            }
            scenario.recreate()
            scenario.onActivity { host ->
                assertTrue((host.label(R.string.side_rail_split_screen).parent as View).isSelected)
                assertTrue(host.label(R.string.split_axis_title).isShown)
            }
        }
    }

    @Test fun rapidSwitchesKeepOneSelectedPageAndOneVisibleBody() = withSettings { host ->
        val pages = listOf(R.string.side_rail_web, R.string.side_rail_equalizer, R.string.side_rail_split_screen)
        val audio = if (AudioEqualizerController.read(host).supported)
            R.string.equalizer_main_card_title else R.string.equalizer_unsupported
        val bodies = listOf(R.string.transfer_seg_browser, audio, R.string.split_axis_title)
        repeat(40) { cycle ->
            instrumentation.runOnMainSync {
                val buttons = pages.map { host.label(it).parent as View }
                for ((index, button) in buttons.withIndex()) {
                    assertTrue(button.performClick())
                    assertTrue(button.performClick())
                    assertEquals(1, buttons.count { it.isSelected })
                    assertTrue(button.isSelected)
                    assertTrue(host.label(bodies[index]).isShown)
                    if (index == 0) {
                        if (cycle % 2 == 0) host.label(R.string.transfer_seg_app).performClick()
                        host.label(R.string.transfer_seg_browser).performClick()
                    }
                }
                assertFalse(host.isFinishing)
            }
        }
    }

    @Test fun directTransferLinkSurvivesRecreation() = withSetup {
        val intent = Intent(instrumentation.targetContext, LauncherSettingsActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN_TAB, MenuTabs.FILE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ActivityScenario.launch<LauncherSettingsActivity>(intent).use { scenario ->
            scenario.onActivity { assertTrue(it.label(R.string.transfer_seg_browser).isShown) }
            scenario.recreate()
            scenario.onActivity { assertTrue(it.label(R.string.transfer_seg_browser).isShown) }
        }
    }

    @Test fun widgetLinksSelectLauncherPagesInPlace() = withSettings { host ->
        val features = AppMapControlFeatures(host)
        val links = listOf(
            MapControlTab.WEB to R.string.side_rail_web,
            MapControlTab.EQUALIZER to R.string.side_rail_equalizer,
            MapControlTab.SPLIT_SCREEN to R.string.side_rail_split_screen,
        )
        for ((tab, title) in links) {
            instrumentation.runOnMainSync { features.openTab(host, tab) }
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                assertTrue(tab.name, (host.label(title).parent as View).isSelected)
            }
        }
    }

    @Test fun sharedPagesReplaceTheContentInTheSameWindow() = withSettings { host ->
        val context = instrumentation.targetContext
        val audio = AudioEqualizerController.read(context)
        instrumentation.runOnMainSync {
            fun label(id: Int) = host.label(id)
            fun select(id: Int) {
                val button = label(id).parent as View
                assertTrue(button.performClick())
                assertTrue(button.isSelected)
                assertFalse(host.isFinishing)
            }
            val home = label(R.string.settings_launcher_home_link)
            assertTrue((label(R.string.launcher_home_settings).parent as View).isSelected)
            select(R.string.side_rail_wifi)
            assertFalse(home.isAttachedToWindow)
            label(R.string.wifi_saved_networks)
            select(R.string.side_rail_projection)
            label(R.string.projection_change_app)
            select(R.string.side_rail_drive_mode)
            label(R.string.drive_modes_4x4)
            select(R.string.side_rail_web)
            assertTrue(label(R.string.transfer_seg_app).performClick())
            assertTrue(label(R.string.transfer_app_regenerate).isShown)
            assertTrue(label(R.string.transfer_seg_browser).performClick())
            assertFalse(label(R.string.transfer_app_regenerate).isShown)
            select(R.string.side_rail_equalizer)
            if (audio.supported) {
                assertTrue(label(R.string.equalizer_preset_flat).performClick())
                assertTrue(label(R.string.equalizer_preset_bass).performClick())
                assertEquals(AudioEqualizerController.PRESET_BASS, AudioEqualizerController.read(context).preset)
            } else {
                label(R.string.equalizer_unsupported)
            }
            select(R.string.side_rail_split_screen)
            assertTrue((label(R.string.split_axis_stack).parent as View).performClick())
            assertTrue((label(R.string.split_ratio_c).parent as View).performClick())
            assertEquals(SplitScreenLauncher.Axis.TOP_BOTTOM, SplitScreenStore.getAxis(context))
            assertEquals(SplitScreenLauncher.Ratio.RIGHT_THIRD, SplitScreenStore.getRatio(context))
            select(R.string.side_rail_equalizer)
            if (audio.supported) assertTrue(label(R.string.equalizer_preset_bass).isSelected)
            select(R.string.dialog_app_mgmt_title)
            label(R.string.apps_tab_installed)
            select(R.string.launcher_home_settings)
            label(R.string.settings_launcher_home_link)
            label(R.string.launcher_advanced_settings)
        }
    }
}

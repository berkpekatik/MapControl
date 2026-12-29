package com.mapcontrol.ui.activity;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import java.io.File;
import java.io.FileOutputStream;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.mapcontrol.R;
import com.mapcontrol.ui.menu.MenuTabs;
import com.mapcontrol.util.TargetPackageStore;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class SharedHeaderNavigationTest {
    private Object field(Object activity, String name) {
        try {
            Field field = activity.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(activity);
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }
    private void call(MainActivity activity, String name, Class<?> arg, Object value) {
        try {
            Method method = MainActivity.class.getDeclaredMethod(name, arg);
            method.setAccessible(true);
            method.invoke(activity, value);
        } catch (Exception failure) { throw new AssertionError(failure); }
    }
    private void screenshot(Instrumentation instrumentation, Context context, String name) throws Exception {
        instrumentation.waitForIdleSync();
        Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull(screenshot);
        File folder = new File(context.getFilesDir(), "ui-qa");
        assertTrue(folder.isDirectory() || folder.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(folder, name))) {
            screenshot.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally { screenshot.recycle(); }
    }

    @Test public void categoryTransitionCoversOnlyBodyAndKeepsHeaderInstance() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        SharedPreferences prefs = TargetPackageStore.prefs(context);
        Map<String, ?> before = prefs.getAll();
        prefs.edit().putBoolean("disclaimerAccepted", true)
                .putBoolean("appManagementDisclaimerAccepted", true).putBoolean("onboardingCompleted", true)
                .putBoolean("launcherModeEnabled", false).putBoolean("floatingBackButtonEnabled", false)
                .putBoolean("bootAutoStart", false).commit();
        MainActivity activity = null;
        try {
            activity = (MainActivity) instrumentation.startActivitySync(
                    new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            MainActivity host = activity;
            long deadline = System.currentTimeMillis() + 15000;
            View[] header = new View[1];
            while (header[0] == null && System.currentTimeMillis() < deadline) {
                instrumentation.runOnMainSync(() -> header[0] = host.getWindow().getDecorView().findViewWithTag("shared_header"));
                Thread.sleep(50);
            }
            assertNotNull(header[0]);
            instrumentation.waitForIdleSync();
            View[] modeChip = new View[1];
            ViewGroup[] statuses = new ViewGroup[1];
            instrumentation.runOnMainSync(() -> {
                Object topBar = field(host, "topBarBuilder");
                modeChip[0] = (View) field(topBar, "chipDriveMode");
                statuses[0] = (ViewGroup) field(topBar, "statusContainer");
                assertSame(statuses[0], modeChip[0].getParent());
                assertTrue(statuses[0].isShown());
                call(host, "crossfadeContent", Runnable.class, (Runnable) () -> call(host, "switchTab", int.class, 6));
                try {
                    Map<?, ?> veils = (Map<?, ?>) field(host, "transitionVeils");
                    assertTrue(veils.containsKey(field(host, "tabContentArea")));
                    assertFalse(veils.containsKey(field(host, "mainContent")));
                    assertFalse(veils.containsKey(header[0]));
                } catch (Exception failure) { throw new AssertionError(failure); }
            });
            Thread.sleep(600);
            instrumentation.runOnMainSync(() -> {
                assertSame(header[0], host.getWindow().getDecorView().findViewWithTag("shared_header"));
                assertEquals(host.getString(R.string.side_rail_drive_mode),
                        ((TextView) header[0].findViewWithTag("header_title")).getText().toString());
                assertSame(modeChip[0], field(field(host, "topBarBuilder"), "chipDriveMode"));
                call(host, "switchTab", int.class, 9);
                assertSame(header[0], host.getWindow().getDecorView().findViewWithTag("shared_header"));
                assertEquals(host.getString(R.string.side_rail_vehicle_info),
                        ((TextView) header[0].findViewWithTag("header_title")).getText().toString());
            });
            screenshot(instrumentation, context, "normal-header.png");
            instrumentation.runOnMainSync(() -> {
                int[] tabs = {MenuTabs.FILE, MenuTabs.EQUALIZER, MenuTabs.SPLIT_SCREEN};
                int[] titles = {R.string.side_rail_web, R.string.side_rail_equalizer, R.string.side_rail_split_screen};
                ViewGroup content = (ViewGroup) field(host, "tabContentArea");
                for (int i = 0; i < tabs.length; i++) {
                    View previous = content.getChildAt(0);
                    call(host, "switchTab", int.class, tabs[i]);
                    assertEquals(1, content.getChildCount());
                    assertNotSame(previous, content.getChildAt(0));
                    assertSame(header[0], host.getWindow().getDecorView().findViewWithTag("shared_header"));
                    assertEquals(host.getString(titles[i]),
                            ((TextView) header[0].findViewWithTag("header_title")).getText().toString());
                    assertSame(statuses[0], field(field(host, "topBarBuilder"), "statusContainer"));
                    assertTrue(statuses[0].isShown());
                    assertSame(statuses[0], modeChip[0].getParent());
                }
            });
        } finally {
            if (activity != null) {
                MainActivity host = activity;
                instrumentation.runOnMainSync(host::finish);
                instrumentation.waitForIdleSync();
            }
            SharedPreferences.Editor restore = prefs.edit();
            for (String key : new String[]{"disclaimerAccepted", "appManagementDisclaimerAccepted", "onboardingCompleted",
                    "launcherModeEnabled", "floatingBackButtonEnabled", "bootAutoStart"}) {
                if (before.containsKey(key)) restore.putBoolean(key, (Boolean) before.get(key));
                else restore.remove(key);
            }
            restore.commit();
        }
    }
}

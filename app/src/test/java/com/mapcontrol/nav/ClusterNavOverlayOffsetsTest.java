package com.mapcontrol.nav;

import android.content.SharedPreferences;

import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;
import com.mapcontrol.trip.AutomationBackupTest.FakePrefs;
import com.mapcontrol.util.ClusterLayoutProfile;

import org.junit.Test;

import static com.mapcontrol.nav.ClusterNavOverlayOffsets.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class ClusterNavOverlayOffsetsTest {
    private final SharedPreferences prefs = new FakePrefs();
    private final ClusterLayoutProfile mini = new ClusterLayoutProfile(
            DisplayArea.MINI_MAP, new int[]{695, 245, 1225, 565});
    private final ClusterLayoutProfile full = new ClusterLayoutProfile(
            DisplayArea.DEFAULT, new int[]{510, 150, 1410, 570});
    private final ClusterLayoutProfile updated = new ClusterLayoutProfile(
            DisplayArea.MINI_MAP, new int[]{696, 245, 1225, 565});
    private final ClusterLayoutProfile unknown = new ClusterLayoutProfile(DisplayArea.DEFAULT, null);

    private void select(Provider provider, ClusterLayoutProfile profile, Style style) {
        SharedPreferences.Editor edit = prefs.edit();
        saveStyle(edit, provider, profile, style);
        edit.apply();
    }

    @Test public void themeAppliesToBothAreasAndNewOpeningsOnlyForTheSelectedApp() {
        select(Provider.GOOGLE, mini, Style.SLIM);
        select(Provider.GOOGLE, full, Style.GLASS);
        select(Provider.YANDEX, full, Style.DETAIL);
        select(Provider.GOOGLE, mini, Style.THEME);
        assertEquals(Style.THEME, styleFor(prefs, Provider.GOOGLE, mini));
        assertEquals(Style.THEME, styleFor(prefs, Provider.GOOGLE, full));
        assertEquals(Style.THEME, styleFor(prefs, Provider.GOOGLE, updated));
        assertEquals(Style.THEME, styleFor(prefs, Provider.GOOGLE, unknown));
        assertEquals(Style.DETAIL, styleFor(prefs, Provider.YANDEX, full));
        assertEquals(Style.SLIM, cardStyle(prefs, Provider.GOOGLE, mini));
        assertEquals(Style.GLASS, cardStyle(prefs, Provider.GOOGLE, full));

        select(Provider.YANDEX, full, Style.THEME);
        select(Provider.GOOGLE, full, Style.DETAIL);
        assertEquals(Style.SLIM, styleFor(prefs, Provider.GOOGLE, mini));
        assertEquals(Style.DETAIL, styleFor(prefs, Provider.GOOGLE, full));
        assertEquals(Style.THEME, styleFor(prefs, Provider.YANDEX, mini));
    }

    @Test public void unrelatedOrInvalidKeysCannotEnableTheTheme() {
        String invalid = GOOGLE_STYLE + "_DEFAULT_0,0,1921,720";
        String other = YANDEX_STYLE + mini.suffix() + "_other";
        prefs.edit().putString(invalid, "THEME").putString(other, "THEME").apply();
        assertEquals(Style.DETAIL, styleFor(prefs, Provider.GOOGLE, full));
        assertEquals(Style.DETAIL, styleFor(prefs, Provider.YANDEX, mini));
        assertEquals("THEME", prefs.getString(invalid, null));
        assertEquals("THEME", prefs.getString(other, null));
    }

    @Test public void normalStylesKeepTheirAreaOpeningAndSetupDefault() {
        select(Provider.YANDEX, null, Style.GLASS);
        select(Provider.YANDEX, full, Style.SLIM);
        select(Provider.YANDEX, mini, Style.DETAIL);
        select(Provider.YANDEX, full, Style.THEME);
        select(Provider.YANDEX, updated, Style.GLASS);
        assertEquals(Style.SLIM, styleFor(prefs, Provider.YANDEX, full));
        assertEquals(Style.DETAIL, styleFor(prefs, Provider.YANDEX, mini));
        assertEquals(Style.GLASS, styleFor(prefs, Provider.YANDEX, unknown));
    }

    @Test public void existingThemeIsFoundEvenWhenAnotherLayoutOpensFirstAndDoesNotReturnAfterOptOut() {
        prefs.edit().putString(GOOGLE_STYLE + mini.suffix(), "THEME")
                .putString(GOOGLE_STYLE + full.suffix(), "SLIM")
                .putString(GOOGLE_STYLE, "GLASS").putString(YANDEX_STYLE, "THEME").apply();
        assertEquals(Style.THEME, styleFor(prefs, Provider.GOOGLE, updated));
        assertEquals(Style.THEME, styleFor(prefs, Provider.GOOGLE, full));
        assertEquals(Style.THEME, styleFor(prefs, Provider.YANDEX, full));
        assertFalse(prefs.contains(GOOGLE_STYLE + mini.suffix()));

        select(Provider.GOOGLE, updated, Style.DETAIL);
        assertEquals(Style.GLASS, styleFor(prefs, Provider.GOOGLE, mini));
        assertEquals(Style.SLIM, styleFor(prefs, Provider.GOOGLE, full));
        assertEquals(Style.DETAIL, styleFor(prefs, Provider.GOOGLE, updated));
        assertEquals(Style.THEME, styleFor(prefs, Provider.YANDEX, mini));
    }
}

package com.mapcontrol.vehicle;

import android.content.Context;
import android.content.SharedPreferences;

import com.mapcontrol.vehicle.DriveAutomationProfiles.Profile;

import java.util.List;

/** Sürüş Otomasyonu ayarları ({@code drive_automation_prefs}). */
public final class DriveAutomationStore {

    public static final String PREFS_NAME = "drive_automation_prefs";
    public static final String KEY_ENABLED = "drive_auto_enabled";
    public static final String KEY_COUNTDOWN_SEC = "drive_auto_countdown_sec";
    public static final String KEY_ACTIVE_PROFILE = "drive_auto_active_profile";
    public static final String KEY_PROFILES_JSON = "drive_auto_profiles_json";
    public static final String KEY_NOTICE_POS = "drive_auto_notice_pos";
    /** Aracın sürüş modu penceresini her mod değişiminde kapat ({@link DriveModeWindowDismisser}); varsayılan kapalı. */
    public static final String KEY_CLOSE_OEM_DIALOG = "drive_auto_close_oem_dialog";

    public static final int DEFAULT_COUNTDOWN_SEC = 3;
    public static final int MAX_COUNTDOWN_SEC = 10;

    private DriveAutomationStore() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context c) {
        return prefs(c).getBoolean(KEY_ENABLED, false);
    }

    public static void setEnabled(Context c, boolean enabled) {
        prefs(c).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public static int getCountdownSec(Context c) {
        int v = prefs(c).getInt(KEY_COUNTDOWN_SEC, DEFAULT_COUNTDOWN_SEC);
        return Math.max(0, Math.min(MAX_COUNTDOWN_SEC, v));
    }

    public static void setCountdownSec(Context c, int sec) {
        prefs(c).edit().putInt(KEY_COUNTDOWN_SEC, Math.max(0, Math.min(MAX_COUNTDOWN_SEC, sec))).apply();
    }

    /** Orta ekran bildirim kartı konumu, bkz. {@link DriveAutomationProfiles#noticeGravity}. */
    public static int getNoticePos(Context c) {
        return DriveAutomationProfiles.clampNoticePos(
                prefs(c).getInt(KEY_NOTICE_POS, DriveAutomationProfiles.DEFAULT_NOTICE_POS));
    }

    public static void setNoticePos(Context c, int pos) {
        prefs(c).edit().putInt(KEY_NOTICE_POS, DriveAutomationProfiles.clampNoticePos(pos)).apply();
    }

    public static boolean isCloseOemDialog(Context c) {
        return prefs(c).getBoolean(KEY_CLOSE_OEM_DIALOG, false);
    }

    public static void setCloseOemDialog(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_CLOSE_OEM_DIALOG, on).apply();
    }

    public static List<Profile> getProfiles(Context c) {
        return DriveAutomationProfiles.fromJson(prefs(c).getString(KEY_PROFILES_JSON, null));
    }

    /** Geçersiz bir profil varsa hiçbir şey yazılmaz. */
    public static void saveProfiles(Context c, List<Profile> profiles) {
        if (profiles == null || profiles.isEmpty()) throw new IllegalArgumentException("empty");
        for (Profile p : profiles) {
            String err = DriveAutomationProfiles.validate(p.rules);
            if (err != null) throw new IllegalArgumentException(err);
        }
        prefs(c).edit().putString(KEY_PROFILES_JSON, DriveAutomationProfiles.toJson(profiles)).apply();
    }

    /** Kayıtlı id bulunamazsa ilk profil. */
    public static Profile getActiveProfile(Context c) {
        List<Profile> all = getProfiles(c);
        String id = prefs(c).getString(KEY_ACTIVE_PROFILE, null);
        for (Profile p : all) {
            if (p.id.equals(id)) return p;
        }
        return all.get(0);
    }

    public static void setActiveProfileId(Context c, String id) {
        prefs(c).edit().putString(KEY_ACTIVE_PROFILE, id).apply();
    }

    public static void registerListener(Context c, SharedPreferences.OnSharedPreferenceChangeListener l) {
        prefs(c).registerOnSharedPreferenceChangeListener(l);
    }

    public static void unregisterListener(Context c, SharedPreferences.OnSharedPreferenceChangeListener l) {
        prefs(c).unregisterOnSharedPreferenceChangeListener(l);
    }
}

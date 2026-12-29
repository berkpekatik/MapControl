package com.mapcontrol.vehicle;

import android.content.SharedPreferences;

/** Restart preference shared by the setup assistant, drive tab and power listener. */
public final class DriveModeMemory {
    private static final String MODE = "driveModeSetting";
    private static final String RESTORE_ECO = "driveModeRestoreEco";

    private DriveModeMemory() {}

    public static int forRestart(SharedPreferences prefs) {
        return forRestart(prefs.getInt(MODE, -1), prefs.getBoolean(RESTORE_ECO, false));
    }

    // Older versions displayed a saved Eco choice but left the vehicle unchanged at startup.
    static int forRestart(int mode, boolean restoreEco) {
        if (mode == DriveModeStyle.ECO && !restoreEco) return -1;
        return DriveModeStyle.isThemed(mode) ? mode : -1;
    }

    public static SharedPreferences.Editor select(SharedPreferences.Editor editor, int mode) {
        return editor.putInt(MODE, mode).putBoolean(RESTORE_ECO, mode == DriveModeStyle.ECO);
    }
}

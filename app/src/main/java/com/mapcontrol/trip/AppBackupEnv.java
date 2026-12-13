package com.mapcontrol.trip;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.DisplayMetrics;

/** {@link AppBackup.Env}'in araçtaki karşılığı: gerçek tercih dosyaları, yüklü paketler ve ekran. */
public final class AppBackupEnv implements AppBackup.Env {

    private final Context context;

    public AppBackupEnv(Context context) {
        this.context = context.getApplicationContext() != null ? context.getApplicationContext() : context;
    }

    @Override
    public SharedPreferences prefs(String file) {
        return context.getSharedPreferences(file, Context.MODE_PRIVATE);
    }

    @Override
    public boolean applyCameraSetting(String key, Object value) {
        com.mapcontrol.dvr.DvrController dvr = com.mapcontrol.dvr.DvrController.get(context);
        if (value instanceof Boolean
                && (com.mapcontrol.dvr.ipc.DvrKeys.AUTO_INTERNAL.equals(key)
                || com.mapcontrol.dvr.ipc.DvrKeys.AUTO_USB.equals(key))) {
            dvr.setBoolSetting(key, (Boolean) value);
            return true;
        }
        if (value instanceof Integer && com.mapcontrol.dvr.ipc.DvrKeys.RES_INDEX.equals(key)) {
            dvr.setIntSetting(key, (Integer) value);
            return true;
        }
        return false;
    }

    @Override
    public boolean isInstalled(String packageName) {
        try {
            context.getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override
    public int screenWidth() {
        DisplayMetrics m = context.getResources().getDisplayMetrics();
        return Math.max(m.widthPixels, m.heightPixels);
    }

    @Override
    public int screenHeight() {
        DisplayMetrics m = context.getResources().getDisplayMetrics();
        return Math.min(m.widthPixels, m.heightPixels);
    }
}

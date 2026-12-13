package com.mapcontrol;

import android.app.Application;
import android.content.Context;

/** Bu surecin rolu: ana surec, kamera sureci (:cam) ya da diger. */
public enum ProcessRole {
    MAIN("main"),
    CAM("cam"),
    OTHER("other");

    private final String tag;

    ProcessRole(String tag) {
        this.tag = tag;
    }

    public String tag() {
        return tag;
    }

    /** Saf mantik: bilinmeyen (null) ad ana surec davranisini korur. */
    public static ProcessRole of(String processName, String packageName) {
        if (processName == null || processName.equals(packageName)) {
            return MAIN;
        }
        if (processName.equals(packageName + ":cam")) {
            return CAM;
        }
        return OTHER;
    }

    private static volatile ProcessRole cached;

    public static ProcessRole current(Context context) {
        ProcessRole r = cached;
        if (r == null) {
            String name = null;
            try {
                name = Application.getProcessName();
            } catch (Throwable ignored) {
            }
            r = of(name, context.getPackageName());
            cached = r;
        }
        return r;
    }

    /** Context'siz rol; surec adindan ({@link BuildConfig#APPLICATION_ID} ile) okunur. */
    public static ProcessRole currentNoContext() {
        ProcessRole r = cached;
        if (r == null) {
            String name = null;
            try {
                name = Application.getProcessName();
            } catch (Throwable ignored) {
            }
            r = of(name, BuildConfig.APPLICATION_ID);
            cached = r;
        }
        return r;
    }

    /**
     * Kamera motoru/hub/native yalniz :cam surecinde kullanilir. Baska surecte debug'da
     * {@link IllegalStateException}; surumde uyari kaydi ve devam (kamera yine calisir).
     * Surumde hicbir yerde firlatmaz.
     */
    public static void requireCam(String what, boolean throwInDebug) {
        if (currentNoContext() == CAM) {
            return;
        }
        String msg = what + " yalniz :cam surecinde kullanilir";
        if (throwInDebug && BuildConfig.DEBUG) {
            throw new IllegalStateException(msg);
        }
        try {
            android.util.Log.w("ProcessRole", msg);
            GlitchTip.reportWarning(msg, java.util.Collections.<String, String>emptyMap());
        } catch (Throwable ignored) {
        }
    }
}

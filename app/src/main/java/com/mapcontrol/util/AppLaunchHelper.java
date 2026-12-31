package com.mapcontrol.util;

import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.util.Log;
import android.view.Display;

public final class AppLaunchHelper {
    private static final String TAG = "AppLaunchHelper";

    public static final String GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps";
    /** Yandex kümesi: sırayla denenir, hangisi kuruluysa o açar. */
    public static final String[] YANDEX_PACKAGES = {"ru.yandex.yandexmaps", "ru.yandex.yandexnavi"};
    /**
     * Google Maps car/cluster surface.
     */
    static final String GOOGLE_MAPS_CLUSTER_ACTIVITY =
            "com.google.android.apps.gmm.car.embedded.auxiliarymap.EmbeddedClusterActivity";
    public static final String YANDEX_MAPS_PACKAGE = "ru.yandex.yandexmaps";
    /**
     * Yandex Haritalar gösterge ekranı; yalnız patch'li sürümde (27.0.2) vardır.
     * Dış APK'daki sınıf adıdır, bizim paketimiz değil: dev'de de birebir {@code com.mapcontrol} kalmalı
     * (public'ten taşırken com.mapcontrol'a çevirme; sync-to-public.sh yalnız mapcontrol'ı çevirdiği için dokunmaz).
     */
    static final String YANDEX_MAPS_CLUSTER_ACTIVITY = "com.mapcontrol.cluster.ClusterActivity";

    private AppLaunchHelper() {}

    /**
     * Cluster / secondary display id (same search strategy as ClusterDisplayManager).
     */
    public static int getClusterDisplayId(Context context) {
        try {
            DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) {
                return 2;
            }
            Display[] displays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
            if (displays.length == 0) {
                displays = dm.getDisplays();
            }
            for (Display d : displays) {
                if (d.getDisplayId() != Display.DEFAULT_DISPLAY) {
                    return d.getDisplayId();
                }
            }
        } catch (Exception ignored) {
        }
        return 2;
    }

    /** Paketin gösterge için ayrı etkinliğinin sınıf adı; böyle bir etkinliği bilinmiyorsa null. */
    static String clusterActivityFor(String packageName) {
        if (GOOGLE_MAPS_PACKAGE.equals(packageName)) {
            return GOOGLE_MAPS_CLUSTER_ACTIVITY;
        }
        if (YANDEX_MAPS_PACKAGE.equals(packageName)) {
            return YANDEX_MAPS_CLUSTER_ACTIVITY;
        }
        return null;
    }

    /**
     * Paket göstergeyi ayrı bir etkinlikle mi gösterir (ana ekrandaki uygulama yerinde kalır, taşınmamalı).
     * Google Haritalar için her zaman evet; Yandex Haritalar için yalnız kurulu sürüm etkinliği içeriyorsa.
     */
    public static boolean hasOwnClusterScreen(Context context, String packageName) {
        // Google için bilerek çözümlemeye bakılmaz: eski davranış (hep yerinde bırak) korunur.
        if (GOOGLE_MAPS_PACKAGE.equals(packageName)) {
            return true;
        }
        String activity = clusterActivityFor(packageName);
        return activity != null && context.getPackageManager()
                .resolveActivity(new Intent().setComponent(new ComponentName(packageName, activity)), 0) != null;
    }

    /**
     * Relaunch app on default display. Skips {@code com.mapcontrol}.
     */
    public static void moveAppToDefaultDisplay(Context context, String packageName) {
        if (packageName == null || "com.mapcontrol".equals(packageName)) {
            return;
        }
        PackageManager pm = context.getPackageManager();
        Intent intent = pm.getLaunchIntentForPackage(packageName);
        if (intent == null) {
            return;
        }
        ActivityOptions opts = ActivityOptions.makeBasic();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            opts.setLaunchDisplayId(Display.DEFAULT_DISPLAY);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        context.startActivity(intent, opts.toBundle());
    }

    /**
     * Launch package on a specific display. Uses {@link Intent#FLAG_ACTIVITY_NEW_TASK} OR'd with {@code additionalFlags}.
     * On a non-default display, a package with its own cluster activity (see {@link #clusterActivityFor}) is started
     * through it first, then through the normal launcher.
     */
    public static void launchAppOnDisplay(Context context, String packageName, int displayId, int additionalFlags) {
        launchAppOnDisplay(context, packageName, displayId, additionalFlags, null);
    }

    /** [box]: gösterge etkinliğinin serbest penceresi ({@link ClusterMapPlacer}); null ise tam ekran. Yalnız yeni görevde uygulanır. */
    static void launchAppOnDisplay(Context context, String packageName, int displayId, int additionalFlags, Rect box) {
        Intent intent = buildLaunchIntent(context, packageName, displayId);
        if (intent == null) {
            return;
        }
        boolean embedded = isClusterScreenIntent(intent);
        try {
            startOnDisplay(context, intent, displayId, additionalFlags, embedded ? box : null);
            if (embedded) {
                Log.i(TAG, packageName + " cluster activity started on display " + displayId);
            }
        } catch (ActivityNotFoundException | SecurityException e) {
            if (!embedded) {
                Log.w(TAG, "launchAppOnDisplay failed for " + packageName, e);
                return;
            }
            Log.w(TAG, packageName + " cluster activity failed, falling back to launcher", e);
            Intent fallback = context.getPackageManager().getLaunchIntentForPackage(packageName);
            if (fallback == null) {
                return;
            }
            try {
                startOnDisplay(context, fallback, displayId, additionalFlags, null);
            } catch (ActivityNotFoundException | SecurityException e2) {
                Log.w(TAG, packageName + " launcher fallback failed", e2);
            }
        }
    }

    /**
     * Cluster display + Google or Yandex Maps: the cluster activity when the installed build exports it.
     * Default display and every other package stay on the normal launcher intent.
     */
    private static Intent buildLaunchIntent(Context context, String packageName, int displayId) {
        PackageManager pm = context.getPackageManager();
        String activity = clusterActivityFor(packageName);
        if (activity != null && displayId != Display.DEFAULT_DISPLAY) {
            Intent embedded = new Intent();
            embedded.setComponent(new ComponentName(packageName, activity));
            if (pm.resolveActivity(embedded, 0) != null) {
                return embedded;
            }
            Log.w(TAG, packageName + " cluster activity not resolvable, using launcher");
        }
        return pm.getLaunchIntentForPackage(packageName);
    }

    private static boolean isClusterScreenIntent(Intent intent) {
        ComponentName component = intent.getComponent();
        return component != null && component.getClassName().equals(clusterActivityFor(component.getPackageName()));
    }

    private static void startOnDisplay(Context context, Intent intent, int displayId, int additionalFlags, Rect box) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | additionalFlags);
        if (box != null) {
            context.startActivity(intent, SplitScreenLauncher.windowingOptions(
                    box, SplitScreenLauncher.WINDOWING_MODE_FREEFORM, displayId));
            return;
        }
        ActivityOptions opts = ActivityOptions.makeBasic();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            opts.setLaunchDisplayId(displayId);
        }
        context.startActivity(intent, opts.toBundle());
    }
}

package com.mapcontrol.api;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.PatternMatcher;

import java.util.Set;

/** MapControl yalnızca kendi anahtarıyla imzalı, kurulu olandan yeni Kadran APK'sını kurar. */
public final class KadranInstallCheck {
    static final String LOADER = "com.mapcontrol.kzbyukleyici";
    /** Kadran'ın kendi temizliğini yapıp kaldırma ekranını açan penceresi. */
    public static final String ACTION_UNINSTALL = "com.mapcontrol.action.KADRAN_UNINSTALL";

    private KadranInstallCheck() {
    }

    public static IntentFilter loaderChanges() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        filter.addDataScheme("package");
        filter.addDataSchemeSpecificPart(LOADER, PatternMatcher.PATTERN_LITERAL);
        return filter;
    }

    /** Kadran uygulaması kurulu ve etkin mi; kaldırılmış ya da devre dışı bırakılmışsa false. */
    public static boolean isLoaderActive(Context context) {
        try {
            return context.getPackageManager().getApplicationInfo(LOADER, 0).enabled;
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return false;
        }
    }

    /** Paketi kaldıracak niyet: izinli ve pencereli Kadran'da kendi penceresi, diğer her durumda Android'in ekranı. */
    public static Intent uninstallIntent(Context context, String packageName) {
        boolean hasWindow = false;
        boolean permitted = false;
        if (LOADER.equals(packageName)) {
            ResolveInfo window = context.getPackageManager().resolveActivity(
                    new Intent(ACTION_UNINSTALL).setPackage(LOADER), PackageManager.MATCH_DEFAULT_ONLY);
            ActivityInfo activity = window == null ? null : window.activityInfo;
            hasWindow = activity != null;
            permitted = hasWindow && (activity.permission == null || activity.permission.isEmpty()
                    || context.checkSelfPermission(activity.permission) == PackageManager.PERMISSION_GRANTED);
        }
        Intent intent = useLoaderWindow(packageName, hasWindow, permitted)
                ? new Intent(ACTION_UNINSTALL).setPackage(LOADER)
                : new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + packageName));
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    static boolean useLoaderWindow(String packageName, boolean hasWindow, boolean permitted) {
        return LOADER.equals(packageName) && hasWindow && permitted;
    }

    /** Kurulabilirse null, değilse kısa sebep. */
    static String reject(String apkPackage, long apkVersion, Set<String> apkSigners,
                         long installedVersion, Set<String> ownSigners) {
        if (!LOADER.equals(apkPackage)) return "package";
        if (ownSigners.isEmpty() || !ownSigners.equals(apkSigners)) return "signature";
        if (apkVersion <= installedVersion) return "version";
        return null;
    }
}

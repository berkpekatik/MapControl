package com.mapcontrol.api;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.PatternMatcher;

import java.util.Set;

/** MapControl yalnızca kendi anahtarıyla imzalı, kurulu olandan yeni Kadran APK'sını kurar. */
public final class KadranInstallCheck {
    static final String LOADER = "com.mapcontrol.kzbyukleyici";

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

    /** Kurulabilirse null, değilse kısa sebep. */
    static String reject(String apkPackage, long apkVersion, Set<String> apkSigners,
                         long installedVersion, Set<String> ownSigners) {
        if (!LOADER.equals(apkPackage)) return "package";
        if (ownSigners.isEmpty() || !ownSigners.equals(apkSigners)) return "signature";
        if (apkVersion <= installedVersion) return "version";
        return null;
    }
}

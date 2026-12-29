package com.mapcontrol.api;

import java.util.Set;

/** MapControl yalnızca kendi anahtarıyla imzalı, kurulu olandan yeni Kadran APK'sını kurar. */
final class KadranInstallCheck {
    static final String LOADER = "com.mapcontrol.kzbyukleyici";

    private KadranInstallCheck() {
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

package com.mapcontrol.ext;

import android.util.Log;

/** {@link DevExtensions} uygulamasını yansımayla bulur; yoksa ya da kurulamıyorsa null. */
public final class DevExtensionsLoader {
    private static final String TAG = "DevExtensions";
    private static final String IMPL = "com.mapcontrol.ext.DevExtensionsImpl";
    private static volatile boolean loaded;
    private static volatile DevExtensions instance;

    private DevExtensionsLoader() {
    }

    public static DevExtensions get() {
        if (!loaded) {
            synchronized (DevExtensionsLoader.class) {
                if (!loaded) {
                    instance = load(IMPL);
                    loaded = true;
                }
            }
        }
        return instance;
    }

    static DevExtensions load(String className) {
        try {
            Class<?> type = Class.forName(className);
            if (!DevExtensions.class.isAssignableFrom(type)) {
                return null;
            }
            return (DevExtensions) type.getDeclaredConstructor().newInstance();
        } catch (ClassNotFoundException e) {
            return null;
        } catch (Throwable t) {
            try {
                Log.w(TAG, "uzantı yüklenemedi: " + t);
            } catch (Throwable ignored) {
                // birim testte android.util.Log yok
            }
            return null;
        }
    }
}

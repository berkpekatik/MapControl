package com.mapcontrol.dvr;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;

/**
 * turnCam* ayarlarini camera360 dosyasindan turn_camera dosyasina tasir.
 * camera360'in tek yazari :cam sureci oldugu icin kaynak dosyaya ASLA yazilmaz.
 */
public final class TurnCamPrefsMigration {
    static final String SOURCE = "camera360";
    static final String TARGET = "turn_camera";
    static final String MARKER = "migrated_v1";
    private static final String PREFIX = "turnCam";

    private TurnCamPrefsMigration() {}

    /** Yalniz turnCam ile baslayan anahtarlari yeni bir map olarak dondurur. */
    static Map<String, Object> pick(Map<String, ?> camera360All) {
        Map<String, Object> out = new HashMap<>();
        if (camera360All == null) return out;
        for (Map.Entry<String, ?> e : camera360All.entrySet()) {
            String k = e.getKey();
            if (k != null && k.startsWith(PREFIX)) out.put(k, e.getValue());
        }
        return out;
    }

    public static void migrateOnce(Context c) {
        SharedPreferences target = c.getSharedPreferences(TARGET, Context.MODE_PRIVATE);
        if (target.contains(MARKER)) return;
        SharedPreferences source = c.getSharedPreferences(SOURCE, Context.MODE_PRIVATE);
        Map<String, Object> picked = pick(source.getAll());
        SharedPreferences.Editor ed = target.edit();
        for (Map.Entry<String, Object> e : picked.entrySet()) {
            Object v = e.getValue();
            String k = e.getKey();
            if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) ed.putInt(k, (Integer) v);
            else if (v instanceof Float) ed.putFloat(k, (Float) v);
            else if (v instanceof Long) ed.putLong(k, (Long) v);
            else if (v instanceof String) ed.putString(k, (String) v);
        }
        ed.putBoolean(MARKER, true);
        ed.commit();
    }
}

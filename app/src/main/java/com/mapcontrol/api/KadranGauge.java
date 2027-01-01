package com.mapcontrol.api;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;
import com.mapcontrol.util.ClusterMapWindow;

/** Kadran uygulamasının göstergeye bağladığı kadranın harita açıklığı; Kadran'ın salt okunur sağlayıcısından gelir. */
public final class KadranGauge {
    private static final String TAG = "KadranGauge";

    /** Kadran bağlanınca, onaylanınca ya da kaldırılınca Kadran yollar; veri taşımaz, açıklık yeniden okunur. */
    public static final String ACTION_CHANGED = "com.mapcontrol.action.KADRAN_CHANGED";
    public static final String PERMISSION = "com.mapcontrol.permission.KADRAN_SESSION";

    private static final String WINDOW = "content://com.mapcontrol.kzbyukleyici.harita/pencere";
    private static final String[] MINI_COLUMNS = {"mini_sol", "mini_ust", "mini_sag", "mini_alt"};
    private static final String[] COLUMNS = {"sol", "ust", "sag", "alt"};

    static String windowUri(DisplayArea area) {
        return area == DisplayArea.MINI_MAP ? WINDOW + "/9" : WINDOW;
    }

    static String[] columns(DisplayArea area) {
        return area == DisplayArea.MINI_MAP ? MINI_COLUMNS : COLUMNS;
    }

    private KadranGauge() {
    }

    /**
     * Açıklık {@code [sol, üst, sağ, alt]} (1920x720). Kadran kurulu değilse, sürümü eskiyse, onaylı kadran bağlı değilse ya da
     * kadranın açıklığı bilinmiyorsa {@code null}. Kadran'ın sürecini başlatabilir, ana iş parçacığında çağrılmaz.
     */
    public static int[] opening(Context context, DisplayArea area) {
        if (area == DisplayArea.MINI_MAP && !KadranInstallCheck.isLoaderActive(context)) return null;
        String[] names = columns(area);
        try (Cursor c = context.getContentResolver().query(Uri.parse(windowUri(area)), names, null, null, null)) {
            return read(c, area);
        } catch (RuntimeException e) {
            Log.w(TAG, "opening unreadable: " + e);
            return null;
        }
    }

    static int[] read(Cursor c, DisplayArea area) {
        String[] names = columns(area);
        if (c == null || !c.moveToFirst()) {
            return null;
        }
        int[] opening = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            // Eski Kadran /9 isteğine de tam haritanın sütunlarını verir.
            int index = c.getColumnIndex(names[i]);
            if (index < 0 || c.isNull(index)) return null;
            opening[i] = c.getInt(index);
        }
        return ClusterMapWindow.isValid(opening) ? opening : null;
    }
}

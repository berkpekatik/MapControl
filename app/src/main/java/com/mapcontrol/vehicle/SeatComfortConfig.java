package com.mapcontrol.vehicle;

import android.content.Context;
import android.util.Log;

import com.mapcontrol.launcher.HomeScreenPrefs;
import com.mapcontrol.vehicle.material.OemEolConfigReader;

/**
 * Koltuk ısıtma / soğutma için araç yapılandırmasına bağlı kurallar. OEM klima uygulamasından
 * ({@code com.desaysv.svhvac}, T19C yazılımı, Omoda 5 Pro dökümü, "ChairModel" / {@code ChairPageView}) alındı:
 *
 * <ul>
 *   <li>Kademe sayısı: {@code combo.config[1] == 12} (T19FL) ve uluslararası ({@code configs5[6] != 0}) ise koltuk yalnızca
 *       2 kademelidir; aksi halde 3. 2 kademeli araçta 3. kademe (yazma değeri 4) geçersizdir.</li>
 *   <li>Uyandırma: OEM her koltuk yazmasından önce {@code MODULE_HVAC / ID_AC_DISPLAY_ACTIVE (9) = 1} gönderir. Hangi aracın
 *       bunu gerektirdiği model kodundan güvenle ayrılamadığı (OEM görsellerine göre 7 = T19C kupe gövde, 12 = T19FL) ve
 *       Tiggo 7'de bu değer OEM klima panelini açtığı için karar kullanıcıdadır: Ana ekran → "Koltuk komutunda klimayı
 *       uyandır" ({@link HomeScreenPrefs#seatClimateWake}), varsayılan kapalı.</li>
 * </ul>
 *
 * Yapılandırma bir kez okunur ve saklanır; okunamazsa eski davranış (3 kademe) korunur.
 */
public final class SeatComfortConfig {

    private static final String TAG = "SeatComfortConfig";

    public static final int MODEL_T19FL = 12;

    /** Yapılandırma okunamadıysa yeniden denemeden önce beklenecek süre (her yoklamada VDBus'a gitmemek için). */
    private static final long RETRY_MS = 60_000L;

    private static volatile Snapshot cached;
    private static volatile Snapshot lastUnknown;
    private static volatile long lastAttemptMs;

    private SeatComfortConfig() {
    }

    /** Saf karar: aracın koltuk kademe sayısı (2 ya da 3). */
    public static int maxLevelFor(int modelCode, int countryOrRegion) {
        return modelCode == MODEL_T19FL && countryOrRegion != 0 ? 2 : ClimateAutomationStore.LEVEL_MAX;
    }

    /** Kademe 0..3'ü bu aracın üst sınırına indirir (0 = kapalı korunur). */
    public static int clampLevel(int level, int maxLevel) {
        return Math.max(0, Math.min(level, maxLevel));
    }

    /** Bu aracın koltuk kademe sayısı; yapılandırma okunamazsa 3. */
    public static int maxLevel() {
        return snapshot().maxLevel;
    }

    /** Koltuk / direksiyon yazmasından önce HVAC 9 ← 1 uyandırması gönderilsin mi: yalnız kullanıcı açtıysa. */
    public static boolean needsHvacWake(Context context) {
        return HomeScreenPrefs.seatClimateWake(context);
    }

    private static Snapshot snapshot() {
        Snapshot s = cached;
        if (s != null) {
            return s;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        Snapshot unknown = lastUnknown;
        if (unknown != null && now - lastAttemptMs < RETRY_MS) {
            return unknown;
        }
        lastAttemptMs = now;
        s = read();
        if (s.known) {
            cached = s;
        } else {
            lastUnknown = s;
        }
        return s;
    }

    private static Snapshot read() {
        try {
            int[] combo = OemEolConfigReader.readComboConfigBytes();
            int[] cfg5 = OemEolConfigReader.readConfig5Bytes();
            if (combo == null || combo.length < 2 || cfg5 == null || cfg5.length < 8) {
                return Snapshot.UNKNOWN;
            }
            int model = combo[1];
            int region = cfg5[6] & 255;
            Snapshot s = new Snapshot(true, maxLevelFor(model, region));
            Log.i(TAG, "model=" + model + ", bölge=" + region + " → kademe=" + s.maxLevel);
            return s;
        } catch (Throwable t) {
            Log.w(TAG, "koltuk yapılandırması okunamadı", t);
            return Snapshot.UNKNOWN;
        }
    }

    private static final class Snapshot {
        static final Snapshot UNKNOWN = new Snapshot(false, ClimateAutomationStore.LEVEL_MAX);

        final boolean known;
        final int maxLevel;

        Snapshot(boolean known, int maxLevel) {
            this.known = known;
            this.maxLevel = maxLevel;
        }
    }
}

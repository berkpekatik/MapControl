package com.mapcontrol.vehicle;

import android.util.Log;

import com.mapcontrol.vehicle.material.OemEolConfigReader;

/**
 * Koltuk ısıtma / soğutma için araç yapılandırmasına bağlı kurallar. OEM klima uygulamasından
 * ({@code com.desaysv.svhvac}, T19C yazılımı, Omoda 5 Pro dökümü, "ChairModel" / {@code ChairPageView}) alındı:
 *
 * <ul>
 *   <li>Kademe sayısı: {@code combo.config[1] == 12} (T19FL) ve uluslararası ({@code configs5[6] != 0}) ise koltuk yalnızca
 *       2 kademelidir; aksi halde 3. 2 kademeli araçta 3. kademe (yazma değeri 4) geçersizdir.</li>
 *   <li>Uyandırma: OEM her koltuk yazmasından önce {@code MODULE_HVAC / ID_AC_DISPLAY_ACTIVE (9) = 1} gönderir; yalnız
 *       PN 703002433AA / 703002435AA ve {@code combo[1] == 5 && configs6[3] & 31 != 0 && configs5[6] != 0} göndermez.
 *       Koltuk yazması uyandırmasız doğrulanmış Tiggo 7'de (T19C, model 7) de gönderilmez.</li>
 * </ul>
 *
 * Yapılandırma bir kez okunur ve saklanır; okunamazsa eski davranış (3 kademe, uyandırma yok) korunur.
 */
public final class SeatComfortConfig {

    private static final String TAG = "SeatComfortConfig";

    public static final int MODEL_T19C = 7;
    public static final int MODEL_T19FL = 12;
    public static final int MODEL_M1E = 5;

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

    /** Saf karar: koltuk yazmasından önce HVAC 9 = 1 gönderilmeli mi (OEM {@code ChairModel.i1()}). */
    public static boolean needsHvacWakeFor(String pn, int modelCode, int config6Byte3, int countryOrRegion) {
        if ("703002433AA".equals(pn) || "703002435AA".equals(pn)) {
            return false;
        }
        // Tiggo 7 (T19C): koltuk yazması uyandırmasız araçta doğrulandı; HVAC 9 = 1 orada OEM klima panelini açabildiği
        // için gönderilmez (bkz. WidgetWritePolicy PANEL_ACTIVE).
        if (modelCode == MODEL_T19C) {
            return false;
        }
        boolean m1eVariant = modelCode == MODEL_M1E && (config6Byte3 & 31) != 0 && countryOrRegion != 0;
        return !m1eVariant;
    }

    /** Kademe 0..3'ü bu aracın üst sınırına indirir (0 = kapalı korunur). */
    public static int clampLevel(int level, int maxLevel) {
        return Math.max(0, Math.min(level, maxLevel));
    }

    /** Bu aracın koltuk kademe sayısı; yapılandırma okunamazsa 3. */
    public static int maxLevel() {
        return snapshot().maxLevel;
    }

    /** Bu araçta koltuk yazmasından önce HVAC uyandırması gerekiyor mu; yapılandırma okunamazsa false. */
    public static boolean needsHvacWake() {
        return snapshot().hvacWake;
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
            int[] cfg6 = OemEolConfigReader.readConfig6Bytes();
            if (combo == null || combo.length < 2 || cfg5 == null || cfg5.length < 8) {
                return Snapshot.UNKNOWN;
            }
            int model = combo[1];
            int region = cfg5[6] & 255;
            int cfg6Byte3 = cfg6 != null && cfg6.length >= 8 ? cfg6[3] : 0;
            String pn = OemEolConfigReader.readProjectPn();
            Snapshot s = new Snapshot(true, maxLevelFor(model, region),
                    needsHvacWakeFor(pn, model, cfg6Byte3, region));
            Log.i(TAG, "model=" + model + ", bölge=" + region + ", configs6[3]=" + cfg6Byte3 + ", PN=" + pn
                    + " → kademe=" + s.maxLevel + ", hvac9 uyandırma=" + s.hvacWake);
            return s;
        } catch (Throwable t) {
            Log.w(TAG, "koltuk yapılandırması okunamadı", t);
            return Snapshot.UNKNOWN;
        }
    }

    private static final class Snapshot {
        static final Snapshot UNKNOWN = new Snapshot(false, ClimateAutomationStore.LEVEL_MAX, false);

        final boolean known;
        final int maxLevel;
        final boolean hvacWake;

        Snapshot(boolean known, int maxLevel, boolean hvacWake) {
            this.known = known;
            this.maxLevel = maxLevel;
            this.hvacWake = hvacWake;
        }
    }
}

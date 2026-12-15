package com.mapcontrol.vehicle;

/**
 * Hız limit uyarı yöntemi: CarSetting {@code ID_CAR_SPD_LIMIT_WARN_SET} (201), iki değerli dizi.
 *
 * <p>OEM araç ayarları (com.desaysv.vehiclesetting, Sürüş Asistanı → uyarı yöntemi) seçimi
 * {@code [a+1, b+1]} olarak yazar ve geri bildirimi aynı biçimde okur: {@code [2,2]} = seçenek 0
 * (uygulamanın "kapalı" dediği), {@code [1,2]} = seçenek 1, {@code [1,1]} = seçenek 2 (varsayılan).
 * OEM uygulaması bu ayarı kendisi saklamaz; değer araçtan gelir ve araç her kontakta varsayılana
 * dönebilir. Bu yüzden açılıştaki tek yazma, araç tarafı hazır olmadan giderse ya da araç sonradan
 * sıfırlarsa kaybolur. Burada okuyup doğrulayarak birkaç kez yeniden yazılır.
 */
public final class SpeedLimitWarning {
    private SpeedLimitWarning() {
    }

    /** Uygulamanın gönderdiği "sesli uyarı kapalı" değeri. */
    public static final int[] OFF = {2, 2};

    /** Kayıtlı ayardaki "aktif" değeri ({@code spdLimitSetting}). */
    public static final int SETTING_ACTIVE = 2;

    /**
     * Kontak açıldıktan sonra doğrulama zamanları (ms). Araç değeri geri alırsa ya da yazma
     * kaybolursa her adımda yeniden gönderilir; son adım 2 dakikada.
     */
    public static final long[] VERIFY_DELAYS_MS = {3_000L, 8_000L, 15_000L, 30_000L, 60_000L, 120_000L};

    /** Araçtan okunan değer kapalı mı? Yanıt yoksa (null) ya da biçim beklenmedikse false. */
    public static boolean isOff(int[] values) {
        return values != null && values.length >= 2 && values[0] == OFF[0] && values[1] == OFF[1];
    }

    /**
     * Doğrulama adımı yeniden yazmalı mı? Yalnızca ayar aktif ve kontak açıkken (güç modu 2). Araç farklı bir değer
     * okursa her adımda yazılır. Okuma boşsa (null: araç 201'i okutmuyor ya da cevap yok) yalnız ilk adımda
     * ({@code firstStep}) bir kez yazılır: 201'i okutmayan araçta kontak başına yazma sayısı 1'den 7'ye çıkmasın.
     */
    public static boolean needsRewrite(int setting, int powerMode, int[] readBack, boolean firstStep) {
        if (setting != SETTING_ACTIVE || powerMode != 2) {
            return false;
        }
        if (readBack == null) {
            return firstStep;
        }
        return !isOff(readBack);
    }
}

package com.mapcontrol.nav;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.View;

import androidx.annotation.Nullable;

import com.mapcontrol.util.AppLaunchHelper;
import com.mapcontrol.util.ClusterLayoutProfile;
import com.mapcontrol.util.ClusterMapPlacer;

/**
 * Cluster navigasyon kartı: konum (dp) ve boyut (%).
 * Konum aralığı cluster ekran boyutuna göre hesaplanır.
 */
public final class ClusterNavOverlayOffsets {

    public static final String PREFS = "MapControlPrefs";
    public static final int SCALE_MIN_PERCENT = 50;
    public static final int SCALE_MAX_PERCENT = 150;
    public static final int SCALE_DEFAULT_PERCENT = 100;

    /** @deprecated Eski ortak ofset; yeni kurulumda kullanılmaz. */
    private static final String LEGACY_GOOGLE_OFFSET_X_DP = "google_maps_cluster_nav_overlay_offset_x_dp";
    private static final String LEGACY_GOOGLE_OFFSET_Y_DP = "google_maps_cluster_nav_overlay_offset_y_dp";
    private static final String LEGACY_YANDEX_OFFSET_X_DP = "yandex_cluster_nav_overlay_offset_x_dp";
    private static final String LEGACY_YANDEX_OFFSET_Y_DP = "yandex_cluster_nav_overlay_offset_y_dp";

    private static final String GOOGLE_CARD_X = "google_cluster_nav_card_offset_x_dp";
    private static final String GOOGLE_CARD_Y = "google_cluster_nav_card_offset_y_dp";
    private static final String GOOGLE_CARD_SCALE = "google_cluster_nav_card_scale_pct";

    private static final String YANDEX_CARD_X = "yandex_cluster_nav_card_offset_x_dp";
    private static final String YANDEX_CARD_Y = "yandex_cluster_nav_card_offset_y_dp";
    private static final String YANDEX_CARD_SCALE = "yandex_cluster_nav_card_scale_pct";

    public enum Provider {
        GOOGLE,
        YANDEX
    }

    /** THEME seçilince kart çizilmez, yol tarifi kadranın kendi alanlarına gider. */
    public enum Style {
        DETAIL,
        SLIM,
        GLASS,
        THEME
    }

    static final String GOOGLE_STYLE = "google_cluster_nav_card_style";
    static final String YANDEX_STYLE = "yandex_cluster_nav_card_style";

    public static Style getStyle(Context context, Provider provider) {
        return styleFor(context, provider, ClusterMapPlacer.profile(context));
    }

    static Style styleFor(Context context, Provider provider, ClusterLayoutProfile profile) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String key = provider == Provider.GOOGLE ? GOOGLE_STYLE : YANDEX_STYLE;
        String v = prefs.getString(key + profile.suffix(), prefs.getString(key, Style.DETAIL.name()));
        try {
            return Style.valueOf(v);
        } catch (IllegalArgumentException e) {
            return Style.DETAIL;
        }
    }

    public static void setStyle(Context context, Provider provider, Style style) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(provider == Provider.GOOGLE ? GOOGLE_STYLE : YANDEX_STYLE, style.name())
                .apply();
    }

    public static final class CardLayout {
        public int offsetXDp;
        public int offsetYDp;
        public int scalePercent;

        public CardLayout(int offsetXDp, int offsetYDp, int scalePercent) {
            this.offsetXDp = offsetXDp;
            this.offsetYDp = offsetYDp;
            this.scalePercent = scalePercent;
        }
    }

    private ClusterNavOverlayOffsets() {
    }

    public static CardLayout defaultCardLayout() {
        return new CardLayout(0, 0, SCALE_DEFAULT_PERCENT);
    }

    /** Kartın ekran içinde kalacağı X/Y kaydırma aralığı (dp, varsayılan konuma göre). */
    public static final class Bounds {
        public final int minX;
        public final int maxX;
        public final int minY;
        public final int maxY;

        Bounds(int minX, int maxX, int minY, int maxY) {
            this.minX = minX;
            this.maxX = Math.max(minX, maxX);
            this.minY = minY;
            this.maxY = Math.max(minY, maxY);
        }
    }

    /**
     * Kart yatayda ortalı, dikeyde üstten sabit boşlukla başlar; sol üst köşe etrafında ölçeklenir.
     * Sınırlar kartı cluster ekranının dışına taşmayacak şekilde hesaplanır.
     */
    static Bounds getBounds(Context context, Provider provider, Style style, int scalePercent) {
        DisplayMetrics m = getClusterDisplayMetrics(context);
        float screenW = m.widthPixels / m.density;
        float screenH = m.heightPixels / m.density;
        float scale = clampScale(scalePercent) / 100f;
        float cardW = ClusterNavCardStyle.widthDp(style);
        float cardH = ClusterNavCardStyle.heightDp(style);
        float top = ClusterNavCardStyle.topMarginDp(provider);
        int minX = -Math.round((screenW - cardW) / 2f);
        int maxX = Math.round((screenW + cardW) / 2f - cardW * scale);
        int minY = -Math.round(top);
        int maxY = Math.round(screenH - top - cardH * scale);
        return new Bounds(minX, maxX, minY, maxY);
    }

    public static int clampOffset(int offsetDp, int min, int max) {
        return Math.max(min, Math.min(max, offsetDp));
    }

    public static int clampScale(int scalePercent) {
        return Math.max(SCALE_MIN_PERCENT, Math.min(SCALE_MAX_PERCENT, scalePercent));
    }

    static CardLayout getCardLayout(Context context, Provider provider, ClusterLayoutProfile profile) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean google = provider == Provider.GOOGLE;
        String suffix = profile.suffix();
        String x = google ? GOOGLE_CARD_X : YANDEX_CARD_X;
        String y = google ? GOOGLE_CARD_Y : YANDEX_CARD_Y;
        String scale = google ? GOOGLE_CARD_SCALE : YANDEX_CARD_SCALE;
        // İlk düzenlemeye dek önceki sürümün uygulama başına kayıtlı konumunu koru.
        int oldX = prefs.getInt(google ? LEGACY_GOOGLE_OFFSET_X_DP : LEGACY_YANDEX_OFFSET_X_DP, 0);
        int oldY = prefs.getInt(google ? LEGACY_GOOGLE_OFFSET_Y_DP : LEGACY_YANDEX_OFFSET_Y_DP, 0);
        int percent = clampScale(prefs.getInt(scale + suffix, prefs.getInt(scale, SCALE_DEFAULT_PERCENT)));
        Bounds b = getBounds(context, provider, styleFor(context, provider, profile), percent);
        return new CardLayout(
                clampOffset(prefs.getInt(x + suffix, prefs.getInt(x, oldX)), b.minX, b.maxX),
                clampOffset(prefs.getInt(y + suffix, prefs.getInt(y, oldY)), b.minY, b.maxY), percent);
    }

    static void save(SharedPreferences.Editor edit, Context context, Provider provider,
                     ClusterLayoutProfile profile, Style style, CardLayout layout) {
        boolean google = provider == Provider.GOOGLE;
        String suffix = profile.suffix();
        edit.putString((google ? GOOGLE_STYLE : YANDEX_STYLE) + suffix, style.name());
        // Temanın sabit göstergesi, normal karta dönüldüğünde kullanılacak konumu değiştirmez.
        if (style == Style.THEME) return;
        int scale = clampScale(layout.scalePercent);
        Bounds b = getBounds(context, provider, style, scale);
        edit.putInt((google ? GOOGLE_CARD_X : YANDEX_CARD_X) + suffix,
                        clampOffset(layout.offsetXDp, b.minX, b.maxX))
                .putInt((google ? GOOGLE_CARD_Y : YANDEX_CARD_Y) + suffix,
                        clampOffset(layout.offsetYDp, b.minY, b.maxY))
                .putInt((google ? GOOGLE_CARD_SCALE : YANDEX_CARD_SCALE) + suffix, scale);
    }

    public static void applyTranslationAndScale(View card, Context measureContext,
            int offsetXDp, int offsetYDp, int scalePercent) {
        if (card == null) {
            return;
        }
        float density = measureContext.getResources().getDisplayMetrics().density;
        float scale = clampScale(scalePercent) / 100f;
        card.setPivotX(0f);
        card.setPivotY(0f);
        card.setScaleX(scale);
        card.setScaleY(scale);
        card.setTranslationX(Math.round(offsetXDp * density));
        card.setTranslationY(Math.round(offsetYDp * density));
    }

    static DisplayMetrics getClusterDisplayMetrics(Context context) {
        Display cluster = findClusterDisplay(context);
        if (cluster != null) {
            // getMetrics: sistem çubuklarını (gezinme çubuğu vb.) düşer; overlay bu alana çizilir.
            DisplayMetrics metrics = new DisplayMetrics();
            cluster.getMetrics(metrics);
            return metrics;
        }
        return context.getResources().getDisplayMetrics();
    }

    @Nullable
    private static Display findClusterDisplay(Context context) {
        try {
            int displayId = AppLaunchHelper.getClusterDisplayId(context);
            DisplayManager dm = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            if (dm == null) {
                return null;
            }
            for (Display d : dm.getDisplays()) {
                if (d.getDisplayId() == displayId) {
                    return d;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}

package com.mapcontrol.util;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.mapcontrol.R;

/**
 * Bölme açıkken iki pencerenin sınırında duran küçük "Bölmeyi kapat" düğmesi. Dokununca
 * {@link SplitScreenLauncher#close} çalışır; düğme bölme kapanınca kaybolur. Üstte gösterme izni yoksa gösterilmez (Bölünmüş Ekran sekmesindeki düğme kalır).
 */
final class SplitCloseButton {

    private static final String TAG = "SplitCloseButton";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static TextView shown;

    private SplitCloseButton() {
    }

    /** [first]: ilk pencerenin sınırları; düğme onun ikinci pencereye bakan kenarına ortalanır. */
    static void show(@NonNull Context context, @NonNull Rect first, boolean sideBySide) {
        final Context app = context.getApplicationContext();
        final Rect part = new Rect(first);
        MAIN.post(() -> {
            remove();
            if (!Settings.canDrawOverlays(app)) {
                return;
            }
            float dp = app.getResources().getDisplayMetrics().density;
            int width = Math.round(200 * dp);
            int height = Math.round(56 * dp);

            TextView button = new TextView(app);
            button.setText(app.getString(R.string.split_close_overlay));
            button.setTextColor(Color.WHITE);
            button.setTextSize(17);
            button.setGravity(Gravity.CENTER);
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xE6202428);
            background.setCornerRadius(height / 2f);
            background.setStroke(Math.max(1, Math.round(dp)), 0x66FFFFFF);
            button.setBackground(background);
            button.setOnClickListener(v -> SplitScreenLauncher.close(app, null));

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    width, height,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.LEFT;
            // Yan yana: sınırın üstünde; üst/alt: sınırın sağ ucunda (haritanın orta kontrollerini örtmesin).
            params.x = sideBySide ? part.right - width / 2 : part.right - width - Math.round(16 * dp);
            params.y = sideBySide ? part.top + Math.round(8 * dp) : part.bottom - height / 2;
            try {
                ((WindowManager) app.getSystemService(Context.WINDOW_SERVICE)).addView(button, params);
                shown = button;
            } catch (RuntimeException e) {
                Log.w(TAG, "overlay eklenemedi: " + e.getClass().getSimpleName());
            }
        });
    }

    static void hide() {
        MAIN.post(SplitCloseButton::remove);
    }

    private static void remove() {
        if (shown == null) {
            return;
        }
        try {
            ((WindowManager) shown.getContext().getSystemService(Context.WINDOW_SERVICE)).removeView(shown);
        } catch (RuntimeException e) {
            Log.w(TAG, "overlay kaldırılamadı: " + e.getClass().getSimpleName());
        }
        shown = null;
    }
}

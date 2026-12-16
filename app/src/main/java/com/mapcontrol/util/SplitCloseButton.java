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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.mapcontrol.R;

/**
 * Bölme açıkken iki pencerenin sınırında duran küçük "Bölmeyi kapat" düğmesi. Dokununca
 * {@link SplitScreenLauncher#close} çalışır; düğme bölme kapanınca kaybolur. Üstte gösterme izni yoksa gösterilmez (Bölünmüş Ekran sekmesindeki düğme kalır).
 * Sürüklenebilir: altında kalan uygulama düğmesine erişmek için kullanıcı onu ekranda başka yere taşır; yer
 * ({@link SplitScreenStore} içinde, hareket aralığının oranı olarak) saklanır ve sonraki bölmelerde kullanılır.
 */
final class SplitCloseButton {

    private static final String TAG = "SplitCloseButton";
    private static Handler main;
    private static TextView shown;
    /** Kayıtlı konum yok: varsayılan (pencere sınırı) kullanılır. */
    static final float NO_POSITION = -1f;

    private SplitCloseButton() {
    }

    /** Tembel: JVM birim testleri bu sınıfın saf hesaplarını Looper olmadan yükleyebilsin. */
    private static synchronized Handler main() {
        if (main == null) {
            main = new Handler(Looper.getMainLooper());
        }
        return main;
    }

    /** [first]: ilk pencerenin sınırları; düğme onun ikinci pencereye bakan kenarına ortalanır. */
    static void show(@NonNull Context context, @NonNull Rect first, boolean sideBySide) {
        final Context app = context.getApplicationContext();
        final Rect part = new Rect(first);
        main().post(() -> {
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
            int defaultX = sideBySide ? part.right - width / 2 : part.right - width - Math.round(16 * dp);
            int defaultY = sideBySide ? part.top + Math.round(8 * dp) : part.bottom - height / 2;
            // Sistem çubukları (gezinme tuşları, durum çubuğu) dışında kalsın: onların üstüne bırakılınca tuşları örtüyordu.
            Rect area = SplitScreenLauncher.usableBounds(app);
            if (area.isEmpty()) {
                area.set(0, 0, app.getResources().getDisplayMetrics().widthPixels,
                        app.getResources().getDisplayMetrics().heightPixels);
            }
            final Rect bounds = new Rect(area);
            params.x = axisPosition(SplitScreenStore.getCloseButtonX(app), defaultX, bounds.left, bounds.right, width);
            params.y = axisPosition(SplitScreenStore.getCloseButtonY(app), defaultY, bounds.top, bounds.bottom, height);
            button.setOnTouchListener(new DragListener(app, params, bounds));
            try {
                ((WindowManager) app.getSystemService(Context.WINDOW_SERVICE)).addView(button, params);
                shown = button;
            } catch (RuntimeException e) {
                Log.w(TAG, "overlay eklenemedi: " + e.getClass().getSimpleName());
            }
        });
    }

    /**
     * Basılı tutup çekince düğmeyi taşır, bırakınca yeri kaydeder. Parmak dokunma eşiğini aşmadıysa olay
     * tıklamaya bırakılır (bölme kapanır).
     */
    private static final class DragListener implements View.OnTouchListener {
        private final Context app;
        private final WindowManager.LayoutParams params;
        private final Rect bounds;
        private final int slop;
        private float downX;
        private float downY;
        private int startX;
        private int startY;
        private boolean dragging;

        DragListener(Context app, WindowManager.LayoutParams params, Rect bounds) {
            this.app = app;
            this.params = params;
            this.bounds = bounds;
            this.slop = ViewConfiguration.get(app).getScaledTouchSlop();
        }

        @Override
        public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = params.x;
                    startY = params.y;
                    dragging = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (!dragging && Math.hypot(dx, dy) < slop) {
                        return false;
                    }
                    if (!dragging) {
                        dragging = true;
                        v.setPressed(false);
                        v.cancelLongPress();
                    }
                    params.x = axisPosition(NO_POSITION, startX + Math.round(dx), bounds.left, bounds.right, params.width);
                    params.y = axisPosition(NO_POSITION, startY + Math.round(dy), bounds.top, bounds.bottom, params.height);
                    try {
                        ((WindowManager) app.getSystemService(Context.WINDOW_SERVICE)).updateViewLayout(v, params);
                    } catch (RuntimeException ex) {
                        Log.w(TAG, "overlay taşınamadı: " + ex.getClass().getSimpleName());
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!dragging) {
                        return false;
                    }
                    dragging = false;
                    SplitScreenStore.setCloseButtonPosition(app,
                            fraction(params.x, bounds.left, bounds.right, params.width),
                            fraction(params.y, bounds.top, bounds.bottom, params.height));
                    return true;
                default:
                    return dragging;
            }
        }
    }

    /**
     * Tek eksende sol/üst konum, [start, end) alanı içinde. [saved] hareket aralığının (0 = baş, 1 = son) oranıdır;
     * {@link #NO_POSITION} ise [defaultPos] kullanılır. Sonuç düğme alandan taşmayacak şekilde sınırlanır.
     */
    static int axisPosition(float saved, int defaultPos, int start, int end, int size) {
        int range = Math.max(0, end - start - size);
        int pos = saved < 0f ? defaultPos : start + Math.round(Math.min(1f, saved) * range);
        return Math.max(start, Math.min(start + range, pos));
    }

    /** [axisPosition] tersi: konumu hareket aralığının oranına çevirir (0..1). */
    static float fraction(int pos, int start, int end, int size) {
        int range = end - start - size;
        if (range <= 0) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, (pos - start) / (float) range));
    }

    static void hide() {
        main().post(SplitCloseButton::remove);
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

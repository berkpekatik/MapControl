package com.mapcontrol.vehicle;

import android.content.Context;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.mapcontrol.R;
import com.mapcontrol.util.AppLaunchHelper;
import com.mapcontrol.util.ClusterNavigationState;

/**
 * Sürüş Otomasyonu geri sayım kartı: 84 dp mini halka, içinde yön + mod ("↓ Eco") ve saniye. Cluster
 * projeksiyonu açıksa cluster ekranında (dokunulmaz, yalnız bilgi), değilse orta ekranda; iki ekranda da
 * kullanıcının seçtiği konumda (varsayılan sağ üst). Orta ekranda halkaya dokunmak iptal eder.
 * Ses yok. preview(): ayar ekranında konumu göstermek için 3 sn'lik örnek kart.
 */
public final class DriveModeNoticeOverlay {

    private static final String TAG = "DriveModeNotice";
    private static volatile DriveModeNoticeOverlay instance;

    private final Context appContext;
    private final Handler main = new Handler(Looper.getMainLooper());

    private WindowManager windowManager;
    private View root;
    private TextView label;
    private TextView ringText;
    private CountdownRing ring;
    private int ringTotal;
    private boolean onCluster;
    private Runnable cancelAction;
    private long previewUntil;
    private final Runnable endPreview = () -> {
        previewUntil = 0;
        hideOnMain();
    };

    private DriveModeNoticeOverlay(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public static DriveModeNoticeOverlay getInstance(Context context) {
        if (instance == null) {
            synchronized (DriveModeNoticeOverlay.class) {
                if (instance == null) instance = new DriveModeNoticeOverlay(context);
            }
        }
        return instance;
    }

    /** İlk çağrıda kartı ekler, sonrakilerde yalnız sayıyı günceller. Herhangi bir iş parçacığından. */
    public void showCountdown(int mode, int secondsLeft, boolean down, Runnable onCancel) {
        main.post(() -> {
            if (previewUntil != 0) {
                main.removeCallbacks(endPreview);
                previewUntil = 0;
                hideOnMain();
            }
            showOnMain(mode, secondsLeft, down, onCancel, ClusterNavigationState.getLastKnownOpen());
        });
    }

    /** Önizleme sürerken motorun her tick'teki gizlemesi önizlemeyi kapatmaz. */
    public void hide() {
        main.post(() -> {
            if (SystemClock.uptimeMillis() < previewUntil) return;
            hideOnMain();
        });
    }

    /** Ayar ekranı: seçili konumda 3 sn örnek kart, gerçek kartın çıkacağı ekranda (cluster açıksa orada). */
    public void preview(int mode) {
        main.post(() -> {
            main.removeCallbacks(endPreview);
            hideOnMain();
            previewUntil = SystemClock.uptimeMillis() + 3000;
            showOnMain(mode, 3, false, endPreview, ClusterNavigationState.getLastKnownOpen());
            main.postDelayed(endPreview, 3000);
        });
    }

    public static String modeName(int mode) {
        switch (mode) {
            case DriveAutomationProfiles.MODE_ECO: return "Eco";
            case DriveAutomationProfiles.MODE_NORMAL: return "Normal";
            case DriveAutomationProfiles.MODE_SPORT: return "Sport";
            case 3: return "Snow";
            case 4: return "Mud";
            case 5: return "Offroad";
            case 7: return "Sand";
            default: return "?";
        }
    }

    private void showOnMain(int mode, int secondsLeft, boolean down, Runnable onCancel, boolean wantCluster) {
        cancelAction = onCancel;
        if (root != null && wantCluster != onCluster) hideOnMain();
        boolean fresh = root == null;
        if (fresh && !attach(wantCluster)) return;
        int left = Math.max(0, secondsLeft);
        if (fresh || left > ringTotal) ringTotal = Math.max(1, left);
        label.setText((down ? "↓ " : "↑ ") + modeName(mode));
        label.setTextColor(modeColor(mode));
        ring.setColor(modeColor(mode));
        ringText.setText(String.valueOf(left));
        ring.animateTo(left / (float) ringTotal, fresh);
    }

    private boolean attach(boolean cluster) {
        if (!Settings.canDrawOverlays(appContext)) {
            Log.w(TAG, "overlay izni yok, bildirim gösterilmedi");
            return false;
        }
        try {
            Context ctx = cluster ? clusterContext() : appContext;
            if (ctx == null) {
                if (!cluster) return false;
                cluster = false;
                ctx = appContext;
            }
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            if (wm == null) return false;

            View card = buildCard(ctx, !cluster);
            int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
            if (cluster) flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    flags,
                    PixelFormat.TRANSLUCENT);
            int pos = DriveAutomationStore.getNoticePos(appContext);
            lp.gravity = DriveAutomationProfiles.noticeGravity(pos);
            lp.x = dp(ctx, DriveAutomationProfiles.noticeHorizontalMarginDp(pos));
            lp.y = dp(ctx, DriveAutomationProfiles.noticeVerticalMarginDp(pos));
            wm.addView(card, lp);
            windowManager = wm;
            root = card;
            onCluster = cluster;
            return true;
        } catch (Exception e) {
            Log.e(TAG, "bildirim eklenemedi", e);
            hideOnMain();
            return false;
        }
    }

    private Context clusterContext() {
        int displayId = AppLaunchHelper.getClusterDisplayId(appContext);
        DisplayManager dm = (DisplayManager) appContext.getSystemService(Context.DISPLAY_SERVICE);
        if (dm == null) return null;
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() == displayId) return appContext.createDisplayContext(d);
        }
        return null;
    }

    private View buildCard(Context ctx, boolean withCancel) {
        int size = dp(ctx, 84);
        FrameLayout card = new FrameLayout(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.argb(235, 20, 26, 33));
        card.setBackground(bg);
        card.setElevation(dp(ctx, 6));

        ring = new CountdownRing(ctx, dp(ctx, 5));
        card.addView(ring, new FrameLayout.LayoutParams(size, size));

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setGravity(Gravity.CENTER);
        label = new TextView(ctx);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        texts.addView(label);
        ringText = new TextView(ctx);
        ringText.setTextColor(Color.WHITE);
        ringText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        ringText.setTypeface(Typeface.DEFAULT_BOLD);
        ringText.setGravity(Gravity.CENTER);
        ringText.setIncludeFontPadding(false);
        texts.addView(ringText);
        card.addView(texts, new FrameLayout.LayoutParams(size, size));

        if (withCancel) {
            card.setClickable(true);
            card.setContentDescription(ctx.getString(R.string.drive_auto_notice_cancel));
            card.setOnClickListener(v -> {
                Runnable r = cancelAction;
                hideOnMain();
                if (r != null) r.run();
            });
        }
        return card;
    }

    private void hideOnMain() {
        if (root != null && windowManager != null) {
            try {
                windowManager.removeView(root);
            } catch (Exception ignored) {
            }
        }
        root = null;
        label = null;
        ringText = null;
        if (ring != null) ring.cancel();
        ring = null;
        windowManager = null;
        cancelAction = null;
    }

    private static int modeColor(int mode) {
        switch (mode) {
            case DriveAutomationProfiles.MODE_NORMAL: return Color.rgb(0x3D, 0x8B, 0xFD);
            case DriveAutomationProfiles.MODE_SPORT: return Color.rgb(0xFF, 0x5A, 0x4E);
            default: return Color.rgb(0x34, 0xC7, 0x7B);
        }
    }

    /** Geri sayımla boşalan halka; her saniyelik güncellemede 1 sn boyunca akıcı ilerler. */
    private static final class CountdownRing extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private final float stroke;
        private float progress = 1f;
        private ValueAnimator animator;

        CountdownRing(Context ctx, float stroke) {
            super(ctx);
            this.stroke = stroke;
            track.setStyle(Paint.Style.STROKE);
            track.setStrokeWidth(stroke);
            track.setColor(Color.argb(50, 255, 255, 255));
            arc.setStyle(Paint.Style.STROKE);
            arc.setStrokeWidth(stroke);
            arc.setStrokeCap(Paint.Cap.ROUND);
        }

        void setColor(int color) {
            arc.setColor(color);
            invalidate();
        }

        void animateTo(float target, boolean jump) {
            cancel();
            if (jump) {
                progress = target;
                invalidate();
                return;
            }
            animator = ValueAnimator.ofFloat(progress, target);
            animator.setDuration(950);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> {
                progress = (float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }

        void cancel() {
            if (animator != null) animator.cancel();
            animator = null;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float half = stroke / 2f;
            bounds.set(half, half, getWidth() - half, getHeight() - half);
            canvas.drawOval(bounds, track);
            canvas.drawArc(bounds, -90f, 360f * Math.max(0f, Math.min(1f, progress)), false, arc);
        }
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }
}

package com.mapcontrol.nav;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.mapcontrol.R;
import com.mapcontrol.launcher.ManeuverArrowView;
import com.mapcontrol.launcher.NavManeuver;
import com.mapcontrol.ui.theme.UiStyles;

/**
 * Ayarlardaki kart seçicisi için önizleme: cluster'ı çizen fabrikanın ({@link ClusterNavCardStyle})
 * ürettiği gerçek kart, örnek veriyle doldurulup kutuya sığacak şekilde küçültülür ve ortalanır.
 * Kadran temasında kart yoktur; yerine küçük bir kadran çizilir.
 */
public final class ClusterNavStylePreview extends FrameLayout {

    /** İnce çizgi gerçekte çok geniş; bu genişlikte çizilir ki küçültülünce yazısı okunabilsin. */
    private static final int MAX_PREVIEW_WIDTH_DP = 400;

    private static final int GAUGE_DP = 150;

    private final View card;
    private final int previewWidthPx;

    public ClusterNavStylePreview(Context context, ClusterNavOverlayOffsets.Style style) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
        boolean theme = style == ClusterNavOverlayOffsets.Style.THEME;
        previewWidthPx = ClusterNavCardStyle.dp(context,
                theme ? GAUGE_DP : Math.min(ClusterNavCardStyle.widthDp(style), MAX_PREVIEW_WIDTH_DP));
        card = theme ? createGauge(context, previewWidthPx) : createSampleCard(context, style);
        addView(card, new LayoutParams(previewWidthPx, LayoutParams.WRAP_CONTENT));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private static View createSampleCard(Context context, ClusterNavOverlayOffsets.Style style) {
        ClusterNavCardStyle.NavCard c = ClusterNavCardStyle.createNavCard(context, style);
        c.distance.setText("300 m");
        if (c.arrow != null) {
            c.arrow.set(NavManeuver.RIGHT, null);
            c.arrow.setVisibility(VISIBLE);
        }
        c.street.setText("Atatürk Cd.");
        c.status.setVisibility(GONE);
        c.etaStatus.setVisibility(GONE);
        c.etaDistance.value.setText("18 km");
        c.etaArrival.value.setText("14:52");
        c.etaTime.value.setText(context.getString(R.string.projection_cluster_preview_duration));
        return c.card;
    }

    private static View createGauge(Context context, int sizePx) {
        int color = UiStyles.color(context, R.color.textPrimary);
        LinearLayout gauge = new LinearLayout(context);
        gauge.setOrientation(LinearLayout.VERTICAL);
        gauge.setGravity(Gravity.CENTER);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(ClusterNavCardStyle.dp(context, 2), UiStyles.color(context, R.color.textHint));
        gauge.setBackground(ring);
        gauge.setMinimumHeight(sizePx);

        ManeuverArrowView arrow = new ManeuverArrowView(context, color);
        arrow.set(NavManeuver.RIGHT, null);
        int arrowPx = ClusterNavCardStyle.dp(context, 64);
        gauge.addView(arrow, new LinearLayout.LayoutParams(arrowPx, arrowPx));

        TextView distance = new TextView(context);
        distance.setText("300 m");
        distance.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        distance.setTextColor(color);
        gauge.addView(distance, ClusterNavCardStyle.wrapLp());
        return gauge;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
        // Kart kendi doğal yüksekliğinde ölçülür; kutuya sığdırma ölçekle yapılır (yoksa içerik kırpılır).
        card.measure(MeasureSpec.makeMeasureSpec(previewWidthPx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int w = right - left;
        int h = bottom - top;
        int cardW = card.getMeasuredWidth();
        int cardH = card.getMeasuredHeight();
        card.layout(0, 0, cardW, cardH);
        if (w <= 0 || h <= 0 || cardW <= 0 || cardH <= 0) {
            return;
        }
        float scale = Math.min(1f, Math.min((float) w / cardW, (float) h / cardH));
        card.setPivotX(0f);
        card.setPivotY(0f);
        card.setScaleX(scale);
        card.setScaleY(scale);
        card.setTranslationX((w - cardW * scale) / 2f);
        card.setTranslationY((h - cardH * scale) / 2f);
    }
}

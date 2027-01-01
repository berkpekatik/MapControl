package com.mapcontrol.nav;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.mapcontrol.R;
import com.mapcontrol.launcher.ManeuverArrowView;
import com.mapcontrol.launcher.NavManeuver;
import com.mapcontrol.ui.theme.UiStyles;

/** Önizlemede gerçek kartı örnek rota verileriyle gösterir. */
final class ClusterNavStylePreview {
    static View sample(Context context, ClusterNavOverlayOffsets.Style style) {
        if (style == ClusterNavOverlayOffsets.Style.THEME)
            return createGauge(context, ClusterNavCardStyle.dp(context, 150));
        ClusterNavCardStyle.NavCard c = ClusterNavCardStyle.createNavCard(context, style);
        c.distance.setText("300 m");
        if (c.arrow != null) {
            c.arrow.set(NavManeuver.RIGHT, null);
            c.arrow.setVisibility(View.VISIBLE);
        }
        c.street.setText("Atatürk Cd.");
        c.status.setVisibility(View.GONE);
        c.etaStatus.setVisibility(View.GONE);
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
}

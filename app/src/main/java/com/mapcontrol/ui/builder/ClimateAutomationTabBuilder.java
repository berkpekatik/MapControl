package com.mapcontrol.ui.builder;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.widget.AppCompatImageView;

import com.mapcontrol.R;
import com.mapcontrol.ui.theme.UiStyles;
import com.mapcontrol.vehicle.ClimateAutomationEngine;
import com.mapcontrol.vehicle.ClimateAutomationStore;

public class ClimateAutomationTabBuilder implements ClimateAutomationEngine.Listener {

    public interface Callback {
        void log(String message);
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final Callback callback;
    private final ClimateAutomationEngine engine;

    private TextView liveStatusView;
    private View liveStatusIndicator;
    private final java.util.Map<String, TextView> ruleStatusBadges = new java.util.HashMap<>();
    private final java.util.Map<String, TextView> conflictNotes = new java.util.HashMap<>();
    private final android.os.Handler uiHandler = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Motor yalnızca olaylarda durum yayınlar; geri sayım varken rozetleri saniyede bir yeniler. */
    private static final long COUNTDOWN_TICK_MS = 1_000L;
    private View rootView;
    private boolean countdownVisible;
    private boolean countdownTickScheduled;
    private final Runnable countdownTick = new Runnable() {
        @Override
        public void run() {
            countdownTickScheduled = false;
            if (rootView == null || !rootView.isAttachedToWindow()) {
                return;
            }
            if (rootView.isShown()) {
                updateRuleStatusBadges(engine.currentStatus());
            } else if (countdownVisible) {
                scheduleCountdownTick();
            }
        }
    };

    public ClimateAutomationTabBuilder(Context context, SharedPreferences prefs, Callback callback) {
        this.context = context;
        this.prefs = prefs;
        this.callback = callback;
        this.engine = ClimateAutomationEngine.getInstance(context);
    }

    public void release() {
        engine.removeListener(this);
        uiHandler.removeCallbacksAndMessages(null);
        countdownTickScheduled = false;
        rootView = null;
    }

    private void scheduleCountdownTick() {
        if (countdownTickScheduled || rootView == null || !rootView.isAttachedToWindow()) {
            return;
        }
        countdownTickScheduled = true;
        // Saniye sınırına hizala ki tüm kartlar aynı anda ve düzenli değişsin.
        long delay = COUNTDOWN_TICK_MS - (System.currentTimeMillis() % COUNTDOWN_TICK_MS);
        uiHandler.postDelayed(countdownTick, Math.max(50L, delay));
    }

    public LinearLayout build() {
        engine.removeListener(this);
        uiHandler.removeCallbacks(countdownTick);
        countdownTickScheduled = false;
        countdownVisible = false;
        ruleStatusBadges.clear();
        conflictNotes.clear();

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        rootView = root;
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (rootView == v) {
                    updateRuleStatusBadges(engine.currentStatus());
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (rootView == v) {
                    uiHandler.removeCallbacks(countdownTick);
                    countdownTickScheduled = false;
                }
            }
        });

        float density = context.getResources().getDisplayMetrics().density;
        boolean compactLayout = context.getResources().getConfiguration().screenWidthDp < 600;
        int pagePadding = dp(compactLayout ? 12 : 20, density);
        root.setPadding(pagePadding, dp(8, density), pagePadding, dp(24, density));

        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout titleIconBadge = new FrameLayout(context);
        GradientDrawable titleIconBackground = new GradientDrawable();
        titleIconBackground.setColor(UiStyles.color(context, R.color.surfaceCardInner));
        titleIconBackground.setCornerRadius(dp(16, density));
        titleIconBadge.setBackground(titleIconBackground);
        AppCompatImageView titleIcon = new AppCompatImageView(context);
        titleIcon.setImageResource(R.drawable.ic_mdi_thermometer);
        titleIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        titleIcon.setImageTintList(ColorStateList.valueOf(UiStyles.color(context, R.color.oemAccent)));
        int titleIconPx = dp(28, density);
        FrameLayout.LayoutParams titleIconLp = new FrameLayout.LayoutParams(titleIconPx, titleIconPx, Gravity.CENTER);
        titleIconBadge.addView(titleIcon, titleIconLp);
        titleRow.addView(titleIconBadge, new LinearLayout.LayoutParams(dp(52, density), dp(52, density)));

        LinearLayout heading = new LinearLayout(context);
        heading.setOrientation(LinearLayout.VERTICAL);
        heading.setPadding(dp(14, density), 0, 0, 0);
        TextView title = new TextView(context);
        title.setText(R.string.climate_auto_title);
        UiStyles.setTextSize(title, R.dimen.text_size_large);
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(title, Typeface.BOLD);
        heading.addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText(R.string.climate_auto_subtitle);
        UiStyles.setTextSize(subtitle, R.dimen.text_size_small);
        subtitle.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        if (compactLayout) {
            LinearLayout.LayoutParams subtitleLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            subtitleLp.topMargin = dp(8, density);
            subtitleLp.leftMargin = dp(4, density);
            subtitleLp.rightMargin = dp(4, density);
            root.addView(titleRow);
            root.addView(subtitle, subtitleLp);
        } else {
            heading.addView(subtitle, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        titleRow.addView(heading, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!compactLayout) {
            root.addView(titleRow);
        }

        // Live Sensor Status Card
        LinearLayout statusCard = new LinearLayout(context);
        statusCard.setOrientation(LinearLayout.HORIZONTAL);
        statusCard.setGravity(Gravity.CENTER_VERTICAL);
        statusCard.setPadding(dp(18, density), dp(16, density), dp(18, density), dp(16, density));
        statusCard.setBackground(createCardBackground(
                UiStyles.color(context, R.color.automationCardSurface),
                UiStyles.color(context, R.color.automationCardStroke), density, 20));
        statusCard.setElevation(dp(2, density));
        LinearLayout.LayoutParams statusCardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusCardLp.topMargin = dp(20, density);
        root.addView(statusCard, statusCardLp);

        AppCompatImageView statusIcon = new AppCompatImageView(context);
        statusIcon.setImageResource(R.drawable.ic_mdi_thermometer);
        statusIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        statusIcon.setImageTintList(ColorStateList.valueOf(UiStyles.color(context, R.color.oemAccent)));
        statusCard.addView(statusIcon, new LinearLayout.LayoutParams(dp(30, density), dp(30, density)));

        LinearLayout statusTextColumn = new LinearLayout(context);
        statusTextColumn.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams statusTextLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        statusTextLp.setMargins(dp(14, density), 0, dp(12, density), 0);
        statusCard.addView(statusTextColumn, statusTextLp);
        TextView sensorLabel = new TextView(context);
        sensorLabel.setText(R.string.climate_auto_sensor_label);
        UiStyles.setTextSize(sensorLabel, R.dimen.text_size_small);
        UiStyles.setFontStyle(sensorLabel, Typeface.BOLD);
        sensorLabel.setLetterSpacing(0.08f);
        sensorLabel.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        statusTextColumn.addView(sensorLabel);

        liveStatusView = new TextView(context);
        UiStyles.setTextSize(liveStatusView, R.dimen.text_size_medium);
        UiStyles.setFontStyle(liveStatusView, Typeface.BOLD);
        liveStatusView.setTextColor(UiStyles.color(context, R.color.automationText));
        LinearLayout.LayoutParams liveStatusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        liveStatusLp.topMargin = dp(4, density);
        statusTextColumn.addView(liveStatusView, liveStatusLp);
        liveStatusIndicator = new View(context);
        GradientDrawable indicatorBackground = new GradientDrawable();
        indicatorBackground.setShape(GradientDrawable.OVAL);
        indicatorBackground.setColor(UiStyles.color(context, R.color.statusWarning));
        liveStatusIndicator.setBackground(indicatorBackground);
        statusCard.addView(liveStatusIndicator, new LinearLayout.LayoutParams(dp(10, density), dp(10, density)));

        // Master Automation Switch Card
        LinearLayout masterCard = new LinearLayout(context);
        masterCard.setOrientation(LinearLayout.VERTICAL);
        masterCard.setPadding(dp(18, density), dp(14, density), dp(18, density), dp(14, density));
        masterCard.setBackground(createCardBackground(
                UiStyles.color(context, R.color.automationCardSurface),
                UiStyles.color(context, R.color.automationCardStroke), density, 20));
        masterCard.setElevation(dp(2, density));
        LinearLayout.LayoutParams masterCardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        masterCardLp.topMargin = dp(12, density);
        root.addView(masterCard, masterCardLp);

        LinearLayout masterRow = new LinearLayout(context);
        masterRow.setOrientation(LinearLayout.HORIZONTAL);
        masterRow.setGravity(Gravity.CENTER_VERTICAL);
        masterCard.addView(masterRow);

        LinearLayout masterText = new LinearLayout(context);
        masterText.setOrientation(LinearLayout.VERTICAL);
        masterRow.addView(masterText, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView masterTitle = new TextView(context);
        masterTitle.setText(R.string.climate_auto_master);
        UiStyles.setTextSize(masterTitle, R.dimen.text_size_normal);
        UiStyles.setFontStyle(masterTitle, Typeface.BOLD);
        masterTitle.setTextColor(UiStyles.color(context, R.color.automationText));
        masterText.addView(masterTitle);
        android.widget.CompoundButton masterSwitch = UiStyles.createLargeSwitch(context);
        masterSwitch.setChecked(ClimateAutomationStore.isMasterEnabled(prefs));
        masterRow.addView(masterSwitch, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        UiStyles.makeToggleRow(masterRow, masterSwitch);
        masterSwitch.setOnCheckedChangeListener((button, enabled) -> {
            ClimateAutomationStore.setMasterEnabled(prefs, enabled);
            if (enabled) {
                engine.notifyRulesChanged();
            } else {
                engine.disableAllRules();
            }
            callback.log(enabled
                    ? context.getString(R.string.climate_auto_log_on)
                    : context.getString(R.string.climate_auto_log_off));
        });

        // Short-stop re-arm cooldown adjustable control inside master card
        View cooldownDivider = new View(context);
        cooldownDivider.setBackgroundColor(UiStyles.color(context, R.color.automationCardStroke));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1, density));
        divLp.topMargin = dp(12, density);
        divLp.bottomMargin = dp(12, density);
        masterCard.addView(cooldownDivider, divLp);

        LinearLayout cooldownHeaderRow = new LinearLayout(context);
        cooldownHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        cooldownHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        masterCard.addView(cooldownHeaderRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView cooldownTitle = new TextView(context);
        cooldownTitle.setText(R.string.climate_auto_rearm_cooldown_title);
        UiStyles.setTextSize(cooldownTitle, R.dimen.text_size_small);
        UiStyles.setFontStyle(cooldownTitle, Typeface.BOLD);
        cooldownTitle.setTextColor(UiStyles.color(context, R.color.automationText));
        LinearLayout.LayoutParams cooldownTitleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cooldownTitleLp.rightMargin = dp(12, density);
        cooldownHeaderRow.addView(cooldownTitle, cooldownTitleLp);

        LinearLayout cooldownStepper = new LinearLayout(context);
        cooldownStepper.setOrientation(LinearLayout.HORIZONTAL);
        cooldownStepper.setGravity(Gravity.CENTER_VERTICAL);
        cooldownHeaderRow.addView(cooldownStepper, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView cooldownDesc = new TextView(context);
        UiStyles.setTextSize(cooldownDesc, R.dimen.text_size_small);
        cooldownDesc.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        LinearLayout.LayoutParams cooldownDescLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cooldownDescLp.topMargin = dp(6, density);
        masterCard.addView(cooldownDesc, cooldownDescLp);

        final int chipAccent = UiStyles.color(context, R.color.oemAccent);
        final int stepBtnSize = dp(40, density);
        TextView cooldownMinus = new TextView(context);
        cooldownMinus.setText("−");
        UiStyles.setTextSize(cooldownMinus, R.dimen.text_size_medium);
        UiStyles.setFontStyle(cooldownMinus, Typeface.BOLD);
        cooldownMinus.setGravity(Gravity.CENTER);
        cooldownMinus.setTextColor(UiStyles.color(context, R.color.automationText));
        GradientDrawable minusBg = new GradientDrawable();
        minusBg.setColor(UiStyles.color(context, R.color.surfaceCardInner));
        minusBg.setCornerRadius(dp(10, density));
        minusBg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
        cooldownMinus.setBackground(minusBg);
        cooldownStepper.addView(cooldownMinus, new LinearLayout.LayoutParams(stepBtnSize, stepBtnSize));

        TextView cooldownValueBadge = new TextView(context);
        UiStyles.setTextSize(cooldownValueBadge, R.dimen.text_size_small);
        UiStyles.setFontStyle(cooldownValueBadge, Typeface.BOLD);
        cooldownValueBadge.setGravity(Gravity.CENTER);
        cooldownValueBadge.setSingleLine(true);
        cooldownValueBadge.setMinWidth(dp(78, density));
        cooldownValueBadge.setPadding(dp(10, density), dp(8, density), dp(10, density), dp(8, density));
        LinearLayout.LayoutParams valueBadgeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, stepBtnSize);
        valueBadgeLp.leftMargin = dp(6, density);
        valueBadgeLp.rightMargin = dp(6, density);
        cooldownStepper.addView(cooldownValueBadge, valueBadgeLp);

        TextView cooldownPlus = new TextView(context);
        cooldownPlus.setText("+");
        UiStyles.setTextSize(cooldownPlus, R.dimen.text_size_medium);
        UiStyles.setFontStyle(cooldownPlus, Typeface.BOLD);
        cooldownPlus.setGravity(Gravity.CENTER);
        cooldownPlus.setTextColor(UiStyles.color(context, R.color.automationText));
        GradientDrawable plusBg = new GradientDrawable();
        plusBg.setColor(UiStyles.color(context, R.color.surfaceCardInner));
        plusBg.setCornerRadius(dp(10, density));
        plusBg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
        cooldownPlus.setBackground(plusBg);
        cooldownStepper.addView(cooldownPlus, new LinearLayout.LayoutParams(stepBtnSize, stepBtnSize));

        final int[] cooldownValue = {ClimateAutomationStore.getRearmCooldownMinutes(prefs)};
        final SeekBar[] cooldownSeekRef = new SeekBar[1];
        final Runnable refreshCooldownUi = () -> {
            int minutes = cooldownValue[0];
            cooldownDesc.setText(minutes <= 0
                    ? context.getString(R.string.climate_auto_rearm_cooldown_desc_off)
                    : context.getString(R.string.climate_auto_rearm_cooldown_desc_min, minutes));
            cooldownValueBadge.setText(minutes <= 0
                    ? context.getString(R.string.climate_auto_rearm_cooldown_chip_off)
                    : context.getString(R.string.climate_auto_rearm_cooldown_chip_min, minutes));
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(dp(10, density));
            if (minutes > 0) {
                badgeBg.setColor((chipAccent & 0x00FFFFFF) | 0x24000000);
                badgeBg.setStroke(dp(1, density), chipAccent);
                cooldownValueBadge.setTextColor(chipAccent);
            } else {
                badgeBg.setColor(android.graphics.Color.TRANSPARENT);
                badgeBg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
                cooldownValueBadge.setTextColor(UiStyles.color(context, R.color.automationTextMuted));
            }
            cooldownValueBadge.setBackground(badgeBg);
            cooldownMinus.setAlpha(minutes > 0 ? 1f : 0.4f);
            cooldownPlus.setAlpha(minutes < ClimateAutomationStore.REARM_COOLDOWN_MAX_MINUTES ? 1f : 0.4f);
        };
        final ProgressConsumer commitCooldown = minutes -> {
            int clamped = Math.max(0, Math.min(ClimateAutomationStore.REARM_COOLDOWN_MAX_MINUTES, minutes));
            cooldownValue[0] = clamped;
            if (cooldownSeekRef[0] != null && cooldownSeekRef[0].getProgress() != clamped) {
                cooldownSeekRef[0].setProgress(clamped);
            }
            ClimateAutomationStore.setRearmCooldownMinutes(prefs, clamped);
            refreshCooldownUi.run();
            engine.notifyRearmCooldownChanged();
            callback.log(context.getString(R.string.climate_auto_rearm_cooldown_title) + ": "
                    + (clamped <= 0
                    ? context.getString(R.string.climate_auto_rearm_cooldown_chip_off)
                    : context.getString(R.string.climate_auto_rearm_cooldown_chip_min, clamped)));
        };

        cooldownMinus.setOnClickListener(v -> {
            if (cooldownValue[0] > 0) {
                commitCooldown.accept(cooldownValue[0] - 1);
            }
        });
        cooldownPlus.setOnClickListener(v -> {
            if (cooldownValue[0] < ClimateAutomationStore.REARM_COOLDOWN_MAX_MINUTES) {
                commitCooldown.accept(cooldownValue[0] + 1);
            }
        });

        cooldownSeekRef[0] = buildSeekBar(0, ClimateAutomationStore.REARM_COOLDOWN_MAX_MINUTES, cooldownValue[0],
                progress -> {
                    cooldownValue[0] = progress;
                    refreshCooldownUi.run();
                },
                commitCooldown);
        masterCard.addView(cooldownSeekRef[0]);
        refreshCooldownUi.run();

        root.addView(buildDualSeatCard(
                R.string.climate_auto_driver_section,
                ClimateAutomationStore.DRIVER_HEAT, R.string.climate_auto_driver_heat, R.drawable.ic_climate_seat_heat,
                ClimateAutomationStore.DRIVER_VENT, R.string.climate_auto_driver_vent, R.drawable.ic_climate_seat_cooling,
                density, compactLayout));

        root.addView(buildDualSeatCard(
                R.string.climate_auto_passenger_section,
                ClimateAutomationStore.PASSENGER_HEAT, R.string.climate_auto_passenger_heat, R.drawable.ic_climate_seat_heat,
                ClimateAutomationStore.PASSENGER_VENT, R.string.climate_auto_passenger_vent, R.drawable.ic_climate_seat_cooling,
                density, compactLayout));

        if (ClimateAutomationStore.showRearSeatHeat(
                com.mapcontrol.launcher.VehicleProfile.Companion.detectFromDisplay(context)
                        == com.mapcontrol.launcher.VehicleProfile.TIGGO8,
                ClimateAutomationStore.getRule(prefs, ClimateAutomationStore.REAR_LEFT_HEAT).enabled,
                ClimateAutomationStore.getRule(prefs, ClimateAutomationStore.REAR_RIGHT_HEAT).enabled)) {
            root.addView(buildDualSeatCard(
                    R.string.climate_auto_rear_section,
                    ClimateAutomationStore.REAR_LEFT_HEAT, R.string.climate_auto_rear_left_heat, R.drawable.ic_climate_seat_heat,
                    ClimateAutomationStore.REAR_RIGHT_HEAT, R.string.climate_auto_rear_right_heat, R.drawable.ic_climate_seat_heat,
                    density, compactLayout));
        }

        // SECTION 3: OTHER CONTROLS (CAM & DİREKSİYON) - Direksiyon, Ön Cam, Arka Cam
        root.addView(buildOtherControlsCard(density, compactLayout));

        engine.addListener(this);
        return root;
    }

    /**
     * Sürücü veya Yolcu tarafı için büyük modern ana kart oluşturur.
     * İçinde Isıtma ve Havalandırma kutucukları yan yana (2 sütun) konumlandırılır.
     */
    private LinearLayout buildDualSeatCard(int sectionTitleRes,
                                          String heatId, int heatTitleRes, int heatIconRes,
                                          String ventId, int ventTitleRes, int ventIconRes,
                                          float density, boolean compactLayout) {
        LinearLayout outerCard = new LinearLayout(context);
        outerCard.setOrientation(LinearLayout.VERTICAL);
        outerCard.setPadding(dp(16, density), dp(16, density), dp(16, density), dp(16, density));
        
        GradientDrawable outerBg = new GradientDrawable();
        outerBg.setColor(UiStyles.color(context, R.color.automationPanel));
        outerBg.setCornerRadius(dp(22, density));
        outerBg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
        outerCard.setBackground(outerBg);
        outerCard.setElevation(dp(2, density));

        LinearLayout.LayoutParams outerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        outerLp.topMargin = dp(16, density);
        outerCard.setLayoutParams(outerLp);

        // Bölüm Başlığı (Örn: Sürücü Tarafı)
        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(4, density), 0, dp(4, density), dp(12, density));

        TextView sectionTitle = new TextView(context);
        sectionTitle.setText(context.getString(sectionTitleRes));
        UiStyles.setTextSize(sectionTitle, R.dimen.text_size_medium);
        UiStyles.setFontStyle(sectionTitle, Typeface.BOLD);
        sectionTitle.setTextColor(UiStyles.color(context, R.color.automationText));
        headerRow.addView(sectionTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView seatBadge = new TextView(context);
        int badgeRes = heatId.contains("driver")
                ? R.string.climate_auto_badge_driver
                : (heatId.contains("rear") ? R.string.climate_auto_badge_rear : R.string.climate_auto_badge_passenger);
        seatBadge.setText(badgeRes);
        UiStyles.setTextSize(seatBadge, R.dimen.text_size_small);
        UiStyles.setFontStyle(seatBadge, Typeface.BOLD);
        seatBadge.setTextColor(UiStyles.color(context, R.color.oemAccent));
        seatBadge.setPadding(dp(8, density), dp(3, density), dp(8, density), dp(3, density));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor((UiStyles.color(context, R.color.oemAccent) & 0x00FFFFFF) | 0x22000000);
        badgeBg.setCornerRadius(dp(8, density));
        seatBadge.setBackground(badgeBg);
        headerRow.addView(seatBadge);

        outerCard.addView(headerRow);

        // Yan yana 2 alt kart içeren satır
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);

        FrameLayout heatCard = buildRuleCard(heatId, heatTitleRes, heatIconRes, density, compactLayout);
        FrameLayout ventCard = buildRuleCard(ventId, ventTitleRes, ventIconRes, density, compactLayout);

        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p1.rightMargin = dp(6, density);
        row.addView(heatCard, p1);

        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p2.leftMargin = dp(6, density);
        row.addView(ventCard, p2);

        outerCard.addView(row);
        return outerCard;
    }

    /**
     * Direksiyon ısıtma, ön cam ve arka cam gibi diğer yardımcı kuralları barındıran kart.
     */
    private LinearLayout buildOtherControlsCard(float density, boolean compactLayout) {
        LinearLayout outerCard = new LinearLayout(context);
        outerCard.setOrientation(LinearLayout.VERTICAL);
        outerCard.setPadding(dp(16, density), dp(16, density), dp(16, density), dp(16, density));

        GradientDrawable outerBg = new GradientDrawable();
        outerBg.setColor(UiStyles.color(context, R.color.automationPanel));
        outerBg.setCornerRadius(dp(22, density));
        outerBg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
        outerCard.setBackground(outerBg);
        outerCard.setElevation(dp(2, density));

        LinearLayout.LayoutParams outerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        outerLp.topMargin = dp(16, density);
        outerCard.setLayoutParams(outerLp);

        TextView sectionTitle = new TextView(context);
        sectionTitle.setText(R.string.climate_auto_other_section);
        UiStyles.setTextSize(sectionTitle, R.dimen.text_size_medium);
        UiStyles.setFontStyle(sectionTitle, Typeface.BOLD);
        sectionTitle.setTextColor(UiStyles.color(context, R.color.automationText));
        sectionTitle.setPadding(dp(4, density), 0, dp(4, density), dp(12, density));
        outerCard.addView(sectionTitle);

        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(columnsForWidth(context.getResources().getDisplayMetrics().widthPixels, density));
        grid.addOnLayoutChangeListener((view, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight, oldBottom) -> {
            int columns = columnsForWidth(right - left, density);
            if (columns != grid.getColumnCount()) {
                grid.setColumnCount(columns);
            }
        });
        grid.setUseDefaultMargins(false);

        Object[][] otherSpecs = {
                {ClimateAutomationStore.STEER_HEAT, R.string.climate_auto_steer_heat, R.drawable.ic_climate_steering_heat},
                {ClimateAutomationStore.WINDSHIELD, R.string.climate_auto_windshield, R.drawable.ic_climate_windshield_defrost},
                {ClimateAutomationStore.REAR_DEFROST, R.string.climate_auto_rear_defrost, R.drawable.ic_climate_rear_defrost}
        };

        for (Object[] spec : otherSpecs) {
            String id = (String) spec[0];
            int titleRes = (Integer) spec[1];
            int iconRes = (Integer) spec[2];
            FrameLayout card = buildRuleCard(id, titleRes, iconRes, density, compactLayout);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = GridLayout.LayoutParams.WRAP_CONTENT;
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            lp.setMargins(dp(6, density), dp(6, density), dp(6, density), dp(6, density));
            grid.addView(card, lp);
        }

        outerCard.addView(grid);
        return outerCard;
    }

    @Override
    public void onClimateStatus(ClimateAutomationEngine.Status status) {
        updateRuleStatusBadges(status);
        if (liveStatusView == null) {
            return;
        }
        if (!status.connected) {
            liveStatusView.setText(R.string.climate_auto_status_disconnected);
            setStatusIndicator(R.color.statusError);
            return;
        }
        if (status.outsideTempC == null) {
            liveStatusView.setText(R.string.climate_auto_status_no_temp);
            setStatusIndicator(R.color.statusWarning);
            return;
        }
        liveStatusView.setText(context.getString(R.string.climate_auto_status_temp, status.outsideTempC));
        setStatusIndicator(R.color.statusSuccess);
    }

    private void updateRuleStatusBadges(ClimateAutomationEngine.Status status) {
        if (ruleStatusBadges.isEmpty()) {
            return;
        }
        float density = context.getResources().getDisplayMetrics().density;
        boolean anyCountdown = false;
        for (java.util.Map.Entry<String, TextView> entry : ruleStatusBadges.entrySet()) {
            String id = entry.getKey();
            TextView badge = entry.getValue();
            ClimateAutomationEngine.RuleStatus rs = (status != null && status.ruleStatuses != null)
                    ? status.ruleStatuses.get(id)
                    : null;
            ClimateAutomationEngine.RuleRunState state = rs != null
                    ? rs.state
                    : ClimateAutomationEngine.RuleRunState.DISABLED;
            String text;
            int color;
            switch (state) {
                case ACTIVE:
                    if (rs.remainingMs > 0) {
                        text = context.getString(R.string.climate_auto_rule_status_active_countdown,
                                formatCountdown(rs.remainingMs));
                        anyCountdown = true;
                    } else {
                        text = context.getString(R.string.climate_auto_rule_status_active);
                    }
                    color = UiStyles.color(context, R.color.statusSuccess);
                    break;
                case MANUAL_OVERRIDE:
                    text = context.getString(R.string.climate_auto_rule_status_manual_off);
                    color = UiStyles.color(context, R.color.statusWarning);
                    break;
                case COMPLETED_TIMEOUT:
                    text = context.getString(R.string.climate_auto_rule_status_completed);
                    color = UiStyles.color(context, R.color.oemAccent);
                    break;
                case COOLDOWN_SKIPPED:
                    text = context.getString(R.string.climate_auto_rule_status_cooldown);
                    color = UiStyles.color(context, R.color.oemAccent);
                    break;
                case WAITING_TEMP:
                    text = context.getString(R.string.climate_auto_rule_status_waiting_temp);
                    color = UiStyles.color(context, R.color.textSecondaryCool);
                    break;
                case WAITING_START_DELAY:
                    text = context.getString(R.string.climate_auto_rule_status_waiting_start_delay,
                            formatCountdown(rs.remainingMs));
                    anyCountdown = rs.remainingMs > 0 || anyCountdown;
                    color = UiStyles.color(context, R.color.statusWarning);
                    break;
                case WAITING_ENGINE:
                    text = context.getString(R.string.climate_auto_rule_status_waiting_engine);
                    color = UiStyles.color(context, R.color.statusWarning);
                    break;
                case ACTIVATING:
                    text = context.getString(R.string.climate_auto_rule_status_activating);
                    color = UiStyles.color(context, R.color.oemAccent);
                    break;
                case WAITING_VEHICLE:
                    text = context.getString(R.string.climate_auto_rule_status_waiting_vehicle);
                    color = UiStyles.color(context, R.color.automationTextMuted);
                    break;
                case UNSUPPORTED:
                    text = (ClimateAutomationStore.WINDSHIELD.equals(entry.getKey())
                            && ClimateAutomationStore.isWindshieldHeatOnly(prefs))
                            ? context.getString(R.string.climate_auto_rule_status_no_windshield_heat)
                            : context.getString(R.string.climate_auto_rule_status_unsupported);
                    color = UiStyles.color(context, R.color.statusWarning);
                    break;
                case DISABLED:
                default:
                    text = context.getString(R.string.climate_auto_rule_status_off);
                    color = UiStyles.color(context, R.color.automationTextMuted);
                    break;
            }
            badge.setText(text);
            badge.setTextColor(color);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor((color & 0x00FFFFFF) | 0x1F000000);
            bg.setCornerRadius(dp(10, density));
            badge.setBackground(bg);
        }
        countdownVisible = anyCountdown;
        if (anyCountdown) {
            scheduleCountdownTick();
        }
    }

    /** 754000 ms → "12:34"; bir saati geçerse "1:02:03". Saniye yukarı yuvarlanır (00:00'a sıfırda düşer). */
    static String formatCountdown(long remainingMs) {
        long totalSec = Math.max(0L, (remainingMs + 999L) / 1000L);
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) {
            return String.format(java.util.Locale.ROOT, "%d:%02d:%02d", h, m, s);
        }
        return String.format(java.util.Locale.ROOT, "%02d:%02d", m, s);
    }

    private FrameLayout buildRuleCard(String id, int titleRes, int iconRes, float density,
                                      boolean compactLayout) {
        ClimateAutomationStore.Rule rule = ClimateAutomationStore.getRule(prefs, id);
        FrameLayout frame = new FrameLayout(context);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int cardPadding = dp(compactLayout ? 10 : 14, density);
        card.setPadding(cardPadding, cardPadding, cardPadding, dp(compactLayout ? 8 : 12, density));
        applyCardBackground(card, rule.enabled, density);
        card.setElevation(dp(2, density));

        final int accentColor = accentFor(id);
        View accentStrip = new View(context);
        GradientDrawable stripBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{accentColor, (accentColor & 0x00FFFFFF) | 0x33000000});
        stripBg.setCornerRadius(dp(3, density));
        accentStrip.setBackground(stripBg);
        LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(4, density));
        stripLp.bottomMargin = dp(8, density);
        card.addView(accentStrip, stripLp);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);

        AppCompatImageView icon = new AppCompatImageView(context);
        icon.setImageResource(getRuleIconResource(id, rule.tempC, iconRes));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int iconPx = dp(compactLayout ? 48 : 56, density);
        int badgePx = dp(compactLayout ? 84 : 96, density);
        FrameLayout iconBadge = new FrameLayout(context);
        GradientDrawable iconBackground = new GradientDrawable();
        iconBackground.setColor(UiStyles.color(context, R.color.automationIconSurface));
        iconBackground.setCornerRadius(dp(16, density));
        iconBackground.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
        iconBadge.setBackground(iconBackground);
        icon.setImageTintList(null);
        iconBadge.addView(icon, new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER));
        LinearLayout.LayoutParams iconBadgeLp = new LinearLayout.LayoutParams(badgePx, badgePx);
        iconBadgeLp.gravity = Gravity.CENTER_HORIZONTAL;
        iconBadgeLp.bottomMargin = dp(8, density);
        header.addView(iconBadge, iconBadgeLp);

        TextView name = new TextView(context);
        name.setText(titleRes);
        UiStyles.setTextSize(name, R.dimen.text_size_medium);
        UiStyles.setFontStyle(name, Typeface.BOLD);
        name.setTextColor(UiStyles.color(context, R.color.automationText));
        name.setGravity(Gravity.CENTER);
        name.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        name.setMaxLines(2);
        LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        header.addView(name, nameLp);

        android.widget.CompoundButton ruleSwitch = UiStyles.createLargeSwitch(context);
        ruleSwitch.setChecked(rule.enabled);
        LinearLayout switchRow = new LinearLayout(context);
        switchRow.setGravity(Gravity.CENTER);
        switchRow.setPadding(0, dp(6, density), 0, 0);
        switchRow.addView(ruleSwitch, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        header.addView(switchRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView statusBadge = new TextView(context);
        UiStyles.setTextSize(statusBadge, R.dimen.text_size_normal);
        statusBadge.setTypeface(null, Typeface.BOLD);
        statusBadge.setGravity(Gravity.CENTER);
        statusBadge.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        statusBadge.setPadding(dp(14, density), dp(6, density), dp(14, density), dp(6, density));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        badgeLp.gravity = Gravity.CENTER_HORIZONTAL;
        badgeLp.topMargin = dp(6, density);
        header.addView(statusBadge, badgeLp);
        ruleStatusBadges.put(id, statusBadge);
        UiStyles.makeToggleRow(header, ruleSwitch);
        card.addView(header);

        final boolean[] editingStartDelay = {false};
        final SeekBar[] timerBarRef = new SeekBar[1];

        LinearLayout timerTabsRow = new LinearLayout(context);
        timerTabsRow.setOrientation(LinearLayout.HORIZONTAL);
        timerTabsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams timerTabsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        timerTabsLp.topMargin = dp(8, density);
        timerTabsRow.setLayoutParams(timerTabsLp);

        TextView startDelayTab = new TextView(context);
        UiStyles.setTextSize(startDelayTab, R.dimen.text_size_small);
        startDelayTab.setGravity(Gravity.CENTER);
        startDelayTab.setMaxLines(2);
        startDelayTab.setPadding(dp(8, density), dp(8, density), dp(8, density), dp(8, density));
        LinearLayout.LayoutParams startTabLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        startTabLp.rightMargin = dp(4, density);
        timerTabsRow.addView(startDelayTab, startTabLp);

        TextView stopDelayTab = new TextView(context);
        UiStyles.setTextSize(stopDelayTab, R.dimen.text_size_small);
        stopDelayTab.setGravity(Gravity.CENTER);
        stopDelayTab.setMaxLines(2);
        stopDelayTab.setPadding(dp(8, density), dp(8, density), dp(8, density), dp(8, density));
        LinearLayout.LayoutParams stopTabLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        stopTabLp.leftMargin = dp(4, density);
        timerTabsRow.addView(stopDelayTab, stopTabLp);
        card.addView(timerTabsRow);

        TextView delayLabel = new TextView(context);
        UiStyles.setTextSize(delayLabel, R.dimen.text_size_small);
        delayLabel.setTextColor(UiStyles.color(context, R.color.automationTextMuted));
        delayLabel.setGravity(Gravity.CENTER);
        delayLabel.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        delayLabel.setPadding(0, dp(4, density), 0, 0);

        final int tabAccent = UiStyles.color(context, R.color.oemAccent);
        final Runnable refreshTimerUi = () -> {
            startDelayTab.setText(rule.startDelayMinutes == 0
                    ? context.getString(R.string.climate_auto_tab_start_now)
                    : context.getString(R.string.climate_auto_tab_start_min, rule.startDelayMinutes));
            stopDelayTab.setText(rule.delayMinutes == 0
                    ? context.getString(R.string.climate_auto_tab_stop_continuous)
                    : context.getString(R.string.climate_auto_tab_stop_min, rule.delayMinutes));

            boolean startSel = editingStartDelay[0];
            GradientDrawable startBg = new GradientDrawable();
            startBg.setCornerRadius(dp(8, density));
            if (startSel) {
                startBg.setColor((tabAccent & 0x00FFFFFF) | 0x24000000);
                startBg.setStroke(dp(1, density), tabAccent);
                startDelayTab.setTextColor(tabAccent);
                startDelayTab.setTypeface(null, Typeface.BOLD);
            } else {
                startBg.setColor(android.graphics.Color.TRANSPARENT);
                startBg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
                startDelayTab.setTextColor(UiStyles.color(context, R.color.automationTextMuted));
                startDelayTab.setTypeface(null, Typeface.NORMAL);
            }
            startDelayTab.setBackground(startBg);

            GradientDrawable stopBg = new GradientDrawable();
            stopBg.setCornerRadius(dp(8, density));
            if (!startSel) {
                stopBg.setColor((tabAccent & 0x00FFFFFF) | 0x24000000);
                stopBg.setStroke(dp(1, density), tabAccent);
                stopDelayTab.setTextColor(tabAccent);
                stopDelayTab.setTypeface(null, Typeface.BOLD);
            } else {
                stopBg.setColor(android.graphics.Color.TRANSPARENT);
                stopBg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
                stopDelayTab.setTextColor(UiStyles.color(context, R.color.automationTextMuted));
                stopDelayTab.setTypeface(null, Typeface.NORMAL);
            }
            stopDelayTab.setBackground(stopBg);

            delayLabel.setText(startSel
                    ? formatStartDelay(rule.startDelayMinutes)
                    : formatDelay(rule.delayMinutes));
        };

        startDelayTab.setOnClickListener(v -> {
            editingStartDelay[0] = true;
            if (timerBarRef[0] != null) {
                timerBarRef[0].setProgress(rule.startDelayMinutes);
            }
            refreshTimerUi.run();
        });
        stopDelayTab.setOnClickListener(v -> {
            editingStartDelay[0] = false;
            if (timerBarRef[0] != null) {
                timerBarRef[0].setProgress(rule.delayMinutes);
            }
            refreshTimerUi.run();
        });

        card.addView(delayLabel);
        timerBarRef[0] = buildSeekBar(0, ClimateAutomationStore.DELAY_MAX_MINUTES, rule.delayMinutes,
                progress -> {
                    if (editingStartDelay[0]) {
                        rule.startDelayMinutes = progress;
                    } else {
                        rule.delayMinutes = progress;
                    }
                    refreshTimerUi.run();
                },
                progress -> {
                    if (editingStartDelay[0]) {
                        rule.startDelayMinutes = progress;
                    } else {
                        rule.delayMinutes = progress;
                    }
                    refreshTimerUi.run();
                    saveRuleSilently(id, rule);
                });
        card.addView(timerBarRef[0]);
        refreshTimerUi.run();

        LinearLayout compareRow = new LinearLayout(context);
        compareRow.setOrientation(LinearLayout.HORIZONTAL);
        compareRow.setGravity(Gravity.CENTER_VERTICAL);
        compareRow.setPadding(0, dp(8, density), 0, 0);

        TextView compareChip = new TextView(context);
        UiStyles.setTextSize(compareChip, R.dimen.text_size_medium);
        UiStyles.setFontStyle(compareChip, Typeface.BOLD);
        compareChip.setPadding(dp(14, density), dp(6, density), dp(14, density), dp(6, density));
        compareChip.setTextColor(accentColor);
        GradientDrawable compareBg = new GradientDrawable();
        compareBg.setColor((accentColor & 0x00FFFFFF) | 0x1A000000);
        compareBg.setCornerRadius(dp(10, density));
        compareBg.setStroke(dp(1, density), (accentColor & 0x00FFFFFF) | 0x66000000);
        compareChip.setBackground(compareBg);
        compareChip.setContentDescription(context.getString(R.string.climate_auto_compare_hint));
        refreshCompareChip(compareChip, rule);
        compareRow.addView(compareChip);

        TextView conditionDesc = new TextView(context);
        UiStyles.setTextSize(conditionDesc, R.dimen.text_size_small);
        conditionDesc.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        conditionDesc.setPadding(dp(10, density), 0, dp(6, density), 0);
        conditionDesc.setText(formatConditionDesc(rule));
        compareRow.addView(conditionDesc, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (ClimateAutomationStore.WINDSHIELD.equals(id)) {
            TextView modeChip = new TextView(context);
            UiStyles.setTextSize(modeChip, R.dimen.text_size_small);
            UiStyles.setFontStyle(modeChip, Typeface.BOLD);
            modeChip.setPadding(dp(10, density), dp(5, density), dp(10, density), dp(5, density));
            modeChip.setSingleLine(true);

            Runnable refreshModeChip = () -> {
                boolean heatOnly = ClimateAutomationStore.isWindshieldHeatOnly(prefs);
                modeChip.setText(heatOnly
                        ? R.string.climate_auto_windshield_mode_heater
                        : R.string.climate_auto_windshield_mode_fan);
                int chipColor = heatOnly
                        ? UiStyles.color(context, R.color.oemAccent)
                        : UiStyles.color(context, R.color.textSecondaryCool);
                modeChip.setTextColor(chipColor);
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(heatOnly
                        ? ((chipColor & 0x00FFFFFF) | 0x22000000)
                        : UiStyles.color(context, R.color.surfaceCardInner));
                bg.setCornerRadius(dp(10, density));
                bg.setStroke(dp(1, density), heatOnly
                        ? ((chipColor & 0x00FFFFFF) | 0x88000000)
                        : UiStyles.color(context, R.color.automationCardStroke));
                modeChip.setBackground(bg);
            };
            refreshModeChip.run();
            modeChip.setOnClickListener(v -> {
                boolean next = !ClimateAutomationStore.isWindshieldHeatOnly(prefs);
                ClimateAutomationStore.setWindshieldHeatOnly(prefs, next);
                refreshModeChip.run();
                if (next) {
                    Toast.makeText(context,
                            R.string.climate_auto_windshield_mode_heater_toast,
                            Toast.LENGTH_LONG).show();
                }
                engine.notifyRuleChanged(id);
            });
            compareRow.addView(modeChip);
        }

        card.addView(compareRow);

        int tempProgress = rule.tempC - ClimateAutomationStore.TEMP_MIN;
        int tempMax = ClimateAutomationStore.TEMP_MAX - ClimateAutomationStore.TEMP_MIN;
        final SeekBar tempSeek = buildSeekBar(0, tempMax, tempProgress, null);
        card.addView(tempSeek);

        // Çakışma Bilgilendirme Uyarı Metni (Kullanıcı çakışan derece seçerse görünür)
        TextView conflictNote = new TextView(context);
        UiStyles.setTextSize(conflictNote, R.dimen.text_size_small);
        UiStyles.setFontStyle(conflictNote, Typeface.BOLD);
        conflictNote.setTextColor(0xFFFF4D4F); // Belirgin kırmızı/turuncu uyarı
        conflictNote.setPadding(0, dp(6, density), 0, 0);
        conflictNote.setVisibility(View.GONE);
        card.addView(conflictNote);
        conflictNotes.put(id, conflictNote);

        // Karşılaştırma koşulu tıklandığında kontrol
        compareChip.setOnClickListener(v -> {
            int newCompare = (rule.compare + 1) % 4;
            ClimateAutomationStore.Rule testRule = new ClimateAutomationStore.Rule();
            testRule.enabled = rule.enabled;
            testRule.tempC = rule.tempC;
            testRule.compare = newCompare;
            testRule.delayMinutes = rule.delayMinutes;
            testRule.level = rule.level;

            if (rule.enabled && ClimateAutomationStore.willConflict(id, testRule, prefs)) {
                // Çakışma var: Uyarı göster ve ayarı uygulama!
                showConflictRejectedWarning(id);
                return;
            }
            rule.compare = newCompare;
            refreshCompareChip(compareChip, rule);
            conditionDesc.setText(formatConditionDesc(rule));
            saveRuleSilently(id, rule);
        });

        // SeekBar değiştiğinde kontrol:
        tempSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            int originalTemp = rule.tempC;

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    int prospectiveTemp = ClimateAutomationStore.TEMP_MIN + progress;
                    refreshCompareChip(compareChip, prospectiveTemp, rule.compare);
                    conditionDesc.setText(formatConditionDesc(prospectiveTemp, rule.compare));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                originalTemp = rule.tempC;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int newTemp = ClimateAutomationStore.TEMP_MIN + seekBar.getProgress();
                ClimateAutomationStore.Rule testRule = new ClimateAutomationStore.Rule();
                testRule.enabled = rule.enabled;
                testRule.tempC = newTemp;
                testRule.compare = rule.compare;
                testRule.delayMinutes = rule.delayMinutes;
                testRule.level = rule.level;

                if (rule.enabled && ClimateAutomationStore.willConflict(id, testRule, prefs)) {
                    // Çakışma var: Değiştirilen ayar uygulanmaz, eski dereceye geri çekilir ve uyarı verilir!
                    seekBar.setProgress(originalTemp - ClimateAutomationStore.TEMP_MIN);
                    refreshCompareChip(compareChip, originalTemp, rule.compare);
                    conditionDesc.setText(formatConditionDesc(originalTemp, rule.compare));
                    showConflictRejectedWarning(id);
                    return;
                }

                rule.tempC = newTemp;
                icon.setImageResource(getRuleIconResource(id, rule.tempC, iconRes));
                refreshCompareChip(compareChip, rule);
                conditionDesc.setText(formatConditionDesc(rule));
                saveRuleSilently(id, rule);
            }
        });

        TextView levelLabel = null;
        SeekBar levelSeek = null;
        if (ClimateAutomationStore.usesHeatLevel(id)) {
            levelLabel = new TextView(context);
            UiStyles.setTextSize(levelLabel, R.dimen.text_size_small);
            levelLabel.setTextColor(UiStyles.color(context, R.color.automationTextMuted));
            levelLabel.setGravity(Gravity.CENTER);
            levelLabel.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            levelLabel.setPadding(0, dp(8, density), 0, 0);
            levelLabel.setText(context.getString(R.string.climate_auto_level, rule.level));
            levelLabel.setVisibility(rule.enabled ? View.VISIBLE : View.GONE);
            card.addView(levelLabel);
            TextView levelLabelRef = levelLabel;
            levelSeek = buildSeekBar(ClimateAutomationStore.LEVEL_MIN, ClimateAutomationStore.LEVEL_MAX, rule.level,
                    progress -> levelLabelRef.setText(context.getString(R.string.climate_auto_level, progress)),
                    progress -> {
                        rule.level = progress;
                        levelLabelRef.setText(context.getString(R.string.climate_auto_level, progress));
                        saveRuleSilently(id, rule);
                    });
            levelSeek.setVisibility(rule.enabled ? View.VISIBLE : View.GONE);
            card.addView(levelSeek);
        }
        final TextView shownLevelLabel = levelLabel;
        final SeekBar shownLevelSeek = levelSeek;

        final boolean[] revertingSwitch = {false};
        ruleSwitch.setOnCheckedChangeListener((button, enabled) -> {
            if (revertingSwitch[0]) {
                return;
            }
            if (enabled) {
                // Açılmak istenen kural mevcut açık eşiyle çakışıyor mu?
                ClimateAutomationStore.Rule testRule = new ClimateAutomationStore.Rule();
                testRule.enabled = true;
                testRule.startDelayMinutes = rule.startDelayMinutes;
                testRule.delayMinutes = rule.delayMinutes;
                testRule.compare = rule.compare;
                testRule.tempC = rule.tempC;
                testRule.level = rule.level;
                if (ClimateAutomationStore.willConflict(id, testRule, prefs)) {
                    // Diğer kural zaten açık ve dereceler çakışıyor: Bu kural açılamaz!
                    revertingSwitch[0] = true;
                    try {
                        ruleSwitch.setChecked(false);
                    } finally {
                        revertingSwitch[0] = false;
                    }
                    showConflictRejectedWarning(id);
                    return;
                }
            }
            rule.enabled = enabled;
            applyCardBackground(card, rule.enabled, density);
            int levelVisibility = enabled ? View.VISIBLE : View.GONE;
            if (shownLevelLabel != null) {
                shownLevelLabel.setVisibility(levelVisibility);
            }
            if (shownLevelSeek != null) {
                shownLevelSeek.setVisibility(levelVisibility);
            }
            ClimateAutomationStore.putRule(prefs, id, rule);
            if (enabled) {
                engine.notifyRuleChanged(id);
            } else {
                engine.disableRule(id);
            }
            callback.log(context.getString(titleRes) + ": "
                    + (rule.enabled
                    ? context.getString(R.string.assist_status_active)
                    : context.getString(R.string.assist_status_not_set)));
        });

        frame.addView(card);
        return frame;
    }

    private SeekBar buildSeekBar(int min, int max, int value, ProgressConsumer onChange) {
        return buildSeekBar(min, max, value, onChange, null);
    }

    private SeekBar buildSeekBar(int min, int max, int value,
                                 ProgressConsumer onChange, ProgressConsumer onStop) {
        float density = context.getResources().getDisplayMetrics().density;
        SeekBar bar = new SeekBar(context);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        int accent = UiStyles.color(context, R.color.oemAccent);
        int track = dp(8, density);
        int thumbSize = dp(34, density);
        bar.setMinHeight(track);
        bar.setMaxHeight(track);
        bar.setSplitTrack(false);
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(
                UiStyles.color(context, R.color.outline)));
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(accent);
        thumb.setSize(thumbSize, thumbSize);
        bar.setThumb(thumb);
        bar.setThumbOffset(thumbSize / 2);
        int side = thumbSize / 2;
        int vertical = dp(12, density);
        bar.setPadding(side, vertical, side, vertical);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(60, density));
        bar.setLayoutParams(lp);
        if (onChange != null || onStop != null) {
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser && onChange != null) {
                        onChange.accept(progress);
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    if (onStop != null) {
                        onStop.accept(seekBar.getProgress());
                    }
                }
            });
        }
        return bar;
    }

    private int getRuleIconResource(String id, int thresholdC, int defaultIconRes) {
        if (!ClimateAutomationStore.CLIMATE.equals(id)) {
            return defaultIconRes;
        }
        return thresholdC > 25 ? R.drawable.ic_climate_auto_hot : R.drawable.ic_climate_auto_cold;
    }

    private void applyCardBackground(LinearLayout card, boolean enabled, float density) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(18, density));
        if (enabled) {
            bg.setColor(UiStyles.color(context, R.color.automationCardSurface));
            bg.setStroke(dp(2, density), UiStyles.color(context, R.color.oemAccent));
        } else {
            bg.setColor(UiStyles.color(context, R.color.automationCardSurface));
            bg.setStroke(dp(1, density), UiStyles.color(context, R.color.automationCardStroke));
        }
        card.setBackground(bg);
    }

    private GradientDrawable createCardBackground(int fill, int stroke, float density, int radiusDp) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radiusDp, density));
        background.setStroke(dp(1, density), stroke);
        return background;
    }

    private void setStatusIndicator(int colorRes) {
        if (liveStatusIndicator != null) {
            GradientDrawable background = new GradientDrawable();
            background.setShape(GradientDrawable.OVAL);
            background.setColor(UiStyles.color(context, colorRes));
            liveStatusIndicator.setBackground(background);
        }
    }

    private int dp(int value, float density) {
        return Math.round(value * density);
    }

    private int columnsForWidth(int widthPx, float density) {
        int widthDp = Math.round(widthPx / density);
        if (widthDp < 600) {
            return 2;
        }
        if (widthDp < 900) {
            return 3;
        }
        return 3;
    }

    private void refreshCompareChip(TextView chip, ClimateAutomationStore.Rule rule) {
        chip.setText(compareSymbol(rule.compare) + " " + rule.tempC + "°");
    }

    private void refreshCompareChip(TextView chip, int tempC, int compare) {
        chip.setText(compareSymbol(compare) + " " + tempC + "°");
    }

    private String formatConditionDesc(ClimateAutomationStore.Rule rule) {
        return formatConditionDesc(rule.tempC, rule.compare);
    }

    private String formatConditionDesc(int tempC, int compare) {
        switch (compare) {
            case ClimateAutomationStore.CMP_LT:
                return context.getString(R.string.climate_auto_cond_lt, tempC);
            case ClimateAutomationStore.CMP_LTE:
                return context.getString(R.string.climate_auto_cond_lte, tempC);
            case ClimateAutomationStore.CMP_GT:
                return context.getString(R.string.climate_auto_cond_gt, tempC);
            case ClimateAutomationStore.CMP_GTE:
                return context.getString(R.string.climate_auto_cond_gte, tempC);
            default:
                return tempC + "°C";
        }
    }

    private String compareSymbol(int compare) {
        switch (compare) {
            case ClimateAutomationStore.CMP_LTE:
                return "≤";
            case ClimateAutomationStore.CMP_GT:
                return ">";
            case ClimateAutomationStore.CMP_GTE:
                return "≥";
            case ClimateAutomationStore.CMP_LT:
            default:
                return "<";
        }
    }

    private String formatDelay(int minutes) {
        if (minutes <= 0) {
            return context.getString(R.string.climate_auto_delay_off);
        }
        return context.getString(R.string.climate_auto_delay, minutes);
    }

    private String formatStartDelay(int minutes) {
        if (minutes <= 0) {
            return context.getString(R.string.climate_auto_start_delay_now);
        }
        return context.getString(R.string.climate_auto_start_delay_min, minutes);
    }

    private String formatTemp(int tempC) {
        return context.getString(R.string.climate_auto_temp, tempC);
    }

    private void saveRuleSilently(String id, ClimateAutomationStore.Rule rule) {
        ClimateAutomationStore.putRule(prefs, id, rule);
        engine.notifyRuleChanged(id);
    }

    /**
     * Kullanıcı çakışan bir ayar yaptığında uyarı metni gösterir ve Toast basar.
     */
    private void showConflictRejectedWarning(String id) {
        String msg = context.getString(R.string.climate_auto_conflict_rejected);
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();

        final TextView note = conflictNotes.get(id);
        if (note == null) {
            return;
        }
        note.setText("⚠ " + msg);
        note.setVisibility(View.VISIBLE);
        uiHandler.removeCallbacksAndMessages(note);
        uiHandler.postAtTime(() -> note.setVisibility(View.GONE),
                note, android.os.SystemClock.uptimeMillis() + 4500L);
    }

    /** Isıtma kartları kırmızı, havalandırma kartları mavi tonda; diğerleri marka rengi. */
    private int accentFor(String id) {
        if (ClimateAutomationStore.DRIVER_HEAT.equals(id)
                || ClimateAutomationStore.PASSENGER_HEAT.equals(id)
                || ClimateAutomationStore.REAR_LEFT_HEAT.equals(id)
                || ClimateAutomationStore.REAR_RIGHT_HEAT.equals(id)
                || ClimateAutomationStore.STEER_HEAT.equals(id)
                || ClimateAutomationStore.WINDSHIELD.equals(id)
                || ClimateAutomationStore.REAR_DEFROST.equals(id)) {
            return 0xFFEF4444; // Modern canlı kırmızı
        }
        if (ClimateAutomationStore.DRIVER_VENT.equals(id)
                || ClimateAutomationStore.PASSENGER_VENT.equals(id)) {
            return 0xFF38BDF8; // Modern canlı açık mavi / cyan
        }
        return UiStyles.color(context, R.color.oemAccent);
    }

    private interface ProgressConsumer {
        void accept(int progress);
    }
}

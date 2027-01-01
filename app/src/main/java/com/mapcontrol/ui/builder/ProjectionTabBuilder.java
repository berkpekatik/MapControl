package com.mapcontrol.ui.builder;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.view.Display;
import android.widget.Toast;

import androidx.appcompat.widget.AppCompatImageView;

import com.mapcontrol.R;
import com.mapcontrol.media.LauncherMediaController;
import com.mapcontrol.launcher.SahneFonts;
import com.mapcontrol.nav.ClusterNavOverlayOffsets;
import com.mapcontrol.nav.ClusterLayoutEditor;
import com.mapcontrol.nav.GoogleMapsNavNotificationCoordinator;
import com.mapcontrol.nav.GoogleMapsNavSnapshot;
import com.mapcontrol.nav.YandexClusterNavCoordinator;
import com.mapcontrol.nav.YandexClusterNavOverlay;
import com.mapcontrol.service.GlobalBackService;
import com.mapcontrol.ui.theme.UiStyles;
import com.mapcontrol.ui.theme.FeatureGridLayout;

import com.mapcontrol.api.KadranInstallCheck;
import com.mapcontrol.manager.CarSystemGestureController;
import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;
import com.mapcontrol.util.AppLaunchHelper;
import com.mapcontrol.util.ClusterNavigationState;
import com.mapcontrol.util.DialogHelper;
import com.mapcontrol.util.GestureConflicts;
import com.mapcontrol.util.ProjectionTargetApps;
import com.mapcontrol.util.UsageAccessHelper;

public class ProjectionTabBuilder {
    private static final int HERO_WIDE_MIN_DP = 1000;
    private static final int HERO_ACTIONS_WIDTH_DP = 440;

    public interface ProjectionCallback {
        void onOpenCluster(DisplayArea area);
        void onCloseCluster();
        void onSavePowerMode(int mode);
        void onStartKeyEventListener();
        void onStopKeyEventListener();
        String getTargetPackage();
        void onTargetPackageSelected(String packageName);
        boolean isSystemOrPrivApp(ApplicationInfo appInfo);
        void log(String message);
        /** "Ana Ekrana Al" sonrası cluster boşsa boot splash (ClusterDisplayManager + getAppOnDisplay2). */
        void onBringToMainDisplayCheckClusterSplash();
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final ProjectionCallback callback;
    private final Handler handler;

    private FeatureGridLayout featureGrid;
    private View hudNavigationCard;
    private ScrollView scrollView;
    private LinearLayout projectionTabContent;
    private TextView targetAppLabel;
    private TextView projectionStatusText;
    private View projectionStatusDot;
    private Button heroAction;
    private boolean heroActionBusy;
    private Button minimapAction;
    private LinearLayout mapKeyChoice;
    private Button editProjection;
    private TextView googleMapsNavSummaryText;

    public ProjectionTabBuilder(Context context, SharedPreferences prefs, ProjectionCallback callback) {
        this.context = context;
        this.prefs = prefs;
        this.callback = callback;
        this.handler = new Handler(Looper.getMainLooper());
        build();
    }

    public ScrollView build() {
        scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Color.TRANSPARENT);
        scrollView.setPadding(0, 0, 0, 0);
        scrollView.setFillViewport(true);

        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        int margin = UiStyles.dimenPx(context, R.dimen.oem_card_margin);
        outer.setPadding(margin, margin, margin, margin);

        projectionTabContent = new LinearLayout(context);
        projectionTabContent.setOrientation(LinearLayout.VERTICAL);
        int inner = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
        projectionTabContent.setPadding(inner, inner, inner, inner);

        outer.addView(projectionTabContent, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        scrollView.addView(outer, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        createClusterControlCard(projectionTabContent);

        FeatureGridLayout grid = new FeatureGridLayout(context);
        featureGrid = grid;
        hudNavigationCard = null;
        projectionTabContent.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        createPowerModeCard(grid);
        addStackedToggleCards(grid);
        createGoogleMapsNavCard(grid);
        createMapSwipeCard(grid);
        createGoogleMapsClusterCard(grid);
        createYandexClusterCard(grid);
        syncHudNavigationCard();
        // Donanım okuması arka planda tamamlanınca kart açık sekmede de görünür/gizlenir.
        final com.mapcontrol.nav.HudNavigationManager hud = com.mapcontrol.nav.HudNavigationManager.get(context);
        final Runnable hudChanged = this::syncHudNavigationCard;
        scrollView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final BroadcastReceiver loaderChanged = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    syncMinimapAction();
                }
            };
            @Override public void onViewAttachedToWindow(View v) {
                context.registerReceiver(loaderChanged, KadranInstallCheck.loaderChanges());
                syncMinimapAction();
                hud.addWatcher(hudChanged);
                hud.refresh();
            }
            @Override public void onViewDetachedFromWindow(View v) {
                context.unregisterReceiver(loaderChanged);
                hud.removeWatcher(hudChanged);
            }
        });

        handler.post(this::refreshProjectionStatusUi);

        return scrollView;
    }

    /** Tek satırlık iki anahtar, yüksek "Başlatma" kartının yanında üst üste durur; böylece kartlar boş uzamaz. */
    private void addStackedToggleCards(FeatureGridLayout grid) {
        LinearLayout stack = new LinearLayout(context);
        stack.setOrientation(LinearLayout.VERTICAL);
        createAutoCloseCard(stack);
        createMapKeyCard(stack);
        int gap = Math.round(12 * context.getResources().getDisplayMetrics().density);
        for (int i = 0; i < stack.getChildCount(); i++) {
            LinearLayout.LayoutParams lp =
                    (LinearLayout.LayoutParams) stack.getChildAt(i).getLayoutParams();
            lp.height = 0;
            lp.weight = 1f;
            lp.topMargin = i == 0 ? 0 : gap;
            lp.bottomMargin = 0;
        }
        grid.addCard(stack);
        createMapKeyChoice(grid);
    }

    private void createMapKeyChoice(FeatureGridLayout grid) {
        mapKeyChoice = createProjectionCard(grid);
        UiStyles.addTernarySegmentedControl(context, mapKeyChoice,
                context.getString(R.string.projection_key_default),
                new String[]{context.getString(R.string.projection_open),
                        context.getString(R.string.projection_send_9), context.getString(R.string.projection_key_last)},
                new String[]{context.getString(R.string.projection_key_full_hint),
                        context.getString(R.string.projection_key_mini_hint), context.getString(R.string.projection_key_last_hint)},
                new int[]{10, 9, 0}, prefs.getInt(ClusterNavigationState.KEY_PREFERRED_AREA, 10),
                id -> {
                    if (KadranInstallCheck.isLoaderActive(context)) {
                        prefs.edit().putInt(ClusterNavigationState.KEY_PREFERRED_AREA, id).apply();
                    }
                    syncMinimapAction();
                });
        TextView openHint = new TextView(context);
        openHint.setText(R.string.projection_key_open_hint);
        openHint.setTextColor(UiStyles.color(context, R.color.textHint));
        UiStyles.setTextSize(openHint, R.dimen.text_size_small);
        mapKeyChoice.addView(openHint, matchWrap());
        syncMinimapAction();
    }

    private LinearLayout createProjectionCard(FeatureGridLayout grid) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int padding = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
        card.setPadding(padding, padding, padding, padding);
        UiStyles.setGlassCardBackground(card);
        grid.addCard(card);
        return card;
    }

    private void addCardHeading(LinearLayout card, int titleRes, int descRes) {
        TextView title = new TextView(context);
        title.setText(titleRes);
        UiStyles.setTextSize(title, R.dimen.text_size_medium);
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(title, Typeface.BOLD);
        title.setPadding(0, 0, 0, UiStyles.dimenPx(context, R.dimen.spacing_tiny));
        card.addView(title, matchWrap());

        if (descRes > 0) {
            TextView desc = new TextView(context);
            desc.setText(descRes);
            UiStyles.setTextSize(desc, R.dimen.text_size_small);
            desc.setTextColor(UiStyles.color(context, R.color.textHint));
            desc.setPadding(0, 0, 0, UiStyles.dimenPx(context, R.dimen.spacing_small));
            card.addView(desc, matchWrap());
        }
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    /** Sayfanın odak noktası: kadran görseli, büyük yansıtma durumu, hedef uygulama ve tek ana eylem. */
    private void createClusterControlCard(LinearLayout parent) {
        float density = context.getResources().getDisplayMetrics().density;
        boolean wide = context.getResources().getConfiguration().screenWidthDp >= HERO_WIDE_MIN_DP;

        LinearLayout hero = new LinearLayout(context);
        hero.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        hero.setGravity(wide ? Gravity.CENTER_VERTICAL : Gravity.START);
        int padH = Math.round(28 * density);
        int padV = Math.round(24 * density);
        hero.setPadding(padH, padV, padH, padV);
        UiStyles.setGlassCardBackground(hero);
        LinearLayout.LayoutParams heroLp = matchWrap();
        // FeatureGridLayout kartlarının 6 dp dış boşluğuyla hizalı.
        int heroEdge = Math.round(6 * density);
        heroLp.setMargins(heroEdge, 0, heroEdge, heroEdge);
        parent.addView(hero, heroLp);

        if (wide) {
            ImageView art = new ImageView(context);
            art.setImageResource(R.drawable.launcher_art_cluster_mirror);
            art.setScaleType(ImageView.ScaleType.FIT_CENTER);
            art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(
                    Math.round(210 * density), Math.round(112 * density));
            artLp.setMarginEnd(Math.round(28 * density));
            hero.addView(art, artLp);
        }

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);

        LinearLayout statusRow = new LinearLayout(context);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        projectionStatusDot = new View(context);
        int dotPx = Math.round(12 * density);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotPx, dotPx);
        dotLp.setMarginEnd(Math.round(14 * density));
        statusRow.addView(projectionStatusDot, dotLp);

        projectionStatusText = new TextView(context);
        projectionStatusText.setText(R.string.projection_status_off);
        projectionStatusText.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 40f);
        projectionStatusText.setTypeface(SahneFonts.INSTANCE.get(context, 300));
        projectionStatusText.setSingleLine(true);
        projectionStatusText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        projectionStatusText.setTextColor(UiStyles.color(context, R.color.textPrimary));
        statusRow.addView(projectionStatusText, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(statusRow, matchWrap());

        LinearLayout targetRow = new LinearLayout(context);
        targetRow.setOrientation(LinearLayout.HORIZONTAL);
        targetRow.setGravity(Gravity.CENTER_VERTICAL);
        targetRow.setPadding(0, Math.round(8 * density), 0, 0);
        AppCompatImageView mapIcon = new AppCompatImageView(context);
        mapIcon.setImageResource(R.drawable.ic_mdi_map);
        mapIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        mapIcon.setImageTintList(ColorStateList.valueOf(UiStyles.color(context, R.color.textHint)));
        int mapIconPx = Math.round(22 * density);
        LinearLayout.LayoutParams mapIconLp = new LinearLayout.LayoutParams(mapIconPx, mapIconPx);
        mapIconLp.setMarginEnd(Math.round(10 * density));
        targetRow.addView(mapIcon, mapIconLp);

        targetAppLabel = new TextView(context);
        targetAppLabel.setText(R.string.common_not_selected);
        targetAppLabel.setTextColor(UiStyles.color(context, R.color.textHint));
        UiStyles.setTextSize(targetAppLabel, R.dimen.text_size_small);
        targetAppLabel.setSingleLine(true);
        targetAppLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        targetRow.addView(targetAppLabel, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        info.addView(targetRow, matchWrap());

        hero.addView(info, wide
                ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                : matchWrap());

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams actionsLp = wide
                ? new LinearLayout.LayoutParams(Math.round(HERO_ACTIONS_WIDTH_DP * density),
                        LinearLayout.LayoutParams.WRAP_CONTENT)
                : matchWrap();
        if (wide) {
            actionsLp.setMarginStart(Math.round(28 * density));
        } else {
            actionsLp.topMargin = Math.round(16 * density);
        }
        hero.addView(card, actionsLp);

        heroAction = new Button(context);
        card.addView(heroAction, matchWrap());
        applyHeroAction(ClusterNavigationState.getLastKnownOpen());

        Button sendNine = new Button(context);
        sendNine.setText(R.string.projection_send_9);
        UiStyles.styleOemButton(sendNine, UiStyles.color(context, R.color.surfaceCardInner));
        LinearLayout.LayoutParams miniParams = matchWrap();
        miniParams.topMargin = Math.round(10 * density);
        card.addView(sendNine, miniParams);
        minimapAction = sendNine;
        editProjection = new Button(context);
        UiStyles.styleOemButton(editProjection, UiStyles.color(context, R.color.surfaceCardInner));
        editProjection.setText(R.string.projection_layout_edit);
        editProjection.setOnClickListener(v -> {
            ClusterNavOverlayOffsets.Provider provider = selectedProvider();
            if (provider != null) ClusterLayoutEditor.show(context, provider, true);
        });
        LinearLayout.LayoutParams editParams = matchWrap();
        editParams.topMargin = Math.round(10 * density);
        card.addView(editProjection, editParams);
        syncMinimapAction();

        View.OnClickListener projectionClick = v -> {
            boolean mini = v == sendNine;
            if (mini && !KadranInstallCheck.isLoaderActive(context)) {
                syncMinimapAction();
                return;
            }
            boolean close = !mini && ClusterNavigationState.getLastKnownOpen();
            heroActionBusy = true;
            heroAction.setEnabled(false);
            heroAction.setAlpha(0.6f);
            sendNine.setEnabled(false);
            sendNine.setAlpha(0.6f);
            heroAction.setText(close ? R.string.projection_stopping : R.string.projection_projecting);
            if (close) {
                callback.onCloseCluster();
            } else {
                callback.onOpenCluster(mini ? DisplayArea.MINI_MAP : DisplayArea.DEFAULT);
            }
            handler.postDelayed(() -> {
                heroActionBusy = false;
                heroAction.setEnabled(true);
                heroAction.setAlpha(1f);
                sendNine.setEnabled(true);
                sendNine.setAlpha(1f);
                refreshProjectionStatusUi();
            }, 2500);
        };
        heroAction.setOnClickListener(projectionClick);
        sendNine.setOnClickListener(projectionClick);

        LinearLayout appButtons = new LinearLayout(context);
        appButtons.setOrientation(LinearLayout.HORIZONTAL);
        appButtons.setPadding(0, Math.round(10 * density), 0, 0);

        Button btnSelectApp = new Button(context);
        btnSelectApp.setText(R.string.projection_change_app);
        UiStyles.styleOemButton(btnSelectApp, UiStyles.color(context, R.color.surfaceCardInner));
        UiStyles.setTextSize(btnSelectApp, R.dimen.text_size_small);
        LinearLayout.LayoutParams selectParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        selectParams.setMarginEnd(Math.round(5 * density));
        appButtons.addView(btnSelectApp, selectParams);
        btnSelectApp.setOnClickListener(v -> selectTargetApp());

        Button btnLaunchOnCluster = new Button(context);
        btnLaunchOnCluster.setText(R.string.projection_launch_cluster);
        UiStyles.styleOemButton(btnLaunchOnCluster, UiStyles.color(context, R.color.surfaceCardInner));
        UiStyles.setTextSize(btnLaunchOnCluster, R.dimen.text_size_small);
        LinearLayout.LayoutParams launchParams = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        launchParams.setMarginStart(Math.round(5 * density));
        appButtons.addView(btnLaunchOnCluster, launchParams);
        btnLaunchOnCluster.setOnClickListener(v -> {
            String pkg = callback.getTargetPackage();
            if (pkg == null || pkg.trim().isEmpty()) {
                Toast.makeText(context, R.string.projection_select_app_first, Toast.LENGTH_SHORT).show();
                callback.log("Uygulama seçilmedi");
                return;
            }
            String trimmed = pkg.trim();
            if (context.getPackageManager().getLaunchIntentForPackage(trimmed) == null) {
                Toast.makeText(context, context.getString(R.string.projection_app_not_found, pkg), Toast.LENGTH_SHORT).show();
                callback.log("Launch intent bulunamadı: " + pkg);
                return;
            }
            try {
                AppLaunchHelper.launchAppOnDisplay(context, trimmed, Display.DEFAULT_DISPLAY, Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                callback.log("Uygulama başlatıldı (displayId=" + Display.DEFAULT_DISPLAY + "): " + pkg);
                callback.onBringToMainDisplayCheckClusterSplash();
            } catch (Exception e) {
                callback.log("launchSelectedAppOnDisplay hatası: " + e.getMessage());
                Toast.makeText(context, context.getString(R.string.common_error_prefix, e.getMessage()), Toast.LENGTH_SHORT).show();
            }
        });

        card.addView(appButtons, matchWrap());
    }

    private void createPowerModeCard(FeatureGridLayout grid) {
        LinearLayout card = createProjectionCard(grid);
        addCardHeading(card, R.string.projection_start_section, R.string.projection_start_desc);
        final UiStyles.TernarySegmentHandle[] powerHandle = new UiStyles.TernarySegmentHandle[1];
        powerHandle[0] = UiStyles.addTernarySegmentedControl(context, card,
                null,
                new String[]{
                        context.getString(R.string.projection_power_engine),
                        context.getString(R.string.projection_power_ready),
                        context.getString(R.string.projection_power_manual)
                },
                new String[]{
                        context.getString(R.string.projection_power_engine_help),
                        context.getString(R.string.projection_power_ready_help),
                        context.getString(R.string.projection_power_manual_help)
                },
                new int[]{2, 1, 0},
                prefs.getInt("powerModeSetting", 2),
                modeId -> {
                    callback.onSavePowerMode(modeId);
                    String modeName = modeId == 2 ? "Motor Çalışınca"
                            : (modeId == 1 ? "Araç Hazır Durumdayken" : "Elle Çalıştır");
                    callback.log("Navigasyon açma modu: " + modeName);
                });
        handler.post(() -> powerHandle[0].syncVisualFromModeId(prefs.getInt("powerModeSetting", 2)));
    }

    private void createAutoCloseCard(android.view.ViewGroup grid) {
        UiStyles.addBinarySegmentedControl(context, grid,
                context.getString(R.string.projection_stop_section),
                context.getString(R.string.common_yes),
                context.getString(R.string.common_no),
                context.getString(R.string.projection_auto_close_on_help),
                context.getString(R.string.projection_auto_close_off_help),
                prefs.getBoolean("autoCloseOnPowerOff", true),
                isEnabled -> {
                    prefs.edit().putBoolean("autoCloseOnPowerOff", isEnabled).apply();
                    callback.log(isEnabled
                            ? "Araç kapanınca otomatik kapatma açıldı"
                            : "Araç kapanınca otomatik kapatma kapatıldı");
                });
    }

    private void createMapKeyCard(android.view.ViewGroup grid) {
        UiStyles.addBinarySegmentedControl(context, grid,
                context.getString(R.string.projection_map_key_title),
                context.getString(R.string.common_on),
                context.getString(R.string.common_off),
                context.getString(R.string.projection_map_key_on_help),
                context.getString(R.string.projection_map_key_off_help),
                prefs.getBoolean("mapControlKeyEnabled", true),
                isEnabled -> {
                    prefs.edit().putBoolean("mapControlKeyEnabled", isEnabled).apply();
                    syncMinimapAction();
                    if (isEnabled) {
                        callback.log("Harita kontrol tuşu açıldı");
                        callback.onStartKeyEventListener();
                    } else {
                        callback.log("Harita kontrol tuşu kapatıldı");
                        callback.onStopKeyEventListener();
                    }
                });
    }

    private void createGoogleMapsNavCard(FeatureGridLayout grid) {
        final UiStyles.BinarySegmentHandle[] mapsNavHandle = new UiStyles.BinarySegmentHandle[1];
        mapsNavHandle[0] = UiStyles.addBinarySegmentedControl(context, grid,
                context.getString(R.string.projection_google_maps_nav_title),
                context.getString(R.string.common_on),
                context.getString(R.string.common_off),
                context.getString(R.string.projection_google_maps_nav_on_help),
                context.getString(R.string.projection_google_maps_nav_off_help),
                GoogleMapsNavNotificationCoordinator.isAutoProjectionEnabled(context),
                isEnabled -> {
                    if (isEnabled && !LauncherMediaController.isNotificationAccessEnabled(context)) {
                        LauncherMediaController controller = new LauncherMediaController(context);
                        controller.openNotificationAccessSettings();
                        Toast.makeText(context,
                                R.string.projection_google_maps_nav_need_access,
                                Toast.LENGTH_LONG).show();
                        mapsNavHandle[0].setLeftSelected(false);
                        callback.log("Google Maps bildirimi: bildirim erişimi kapalı");
                        return;
                    }
                    GoogleMapsNavNotificationCoordinator.setAutoProjectionEnabled(context, isEnabled);
                    callback.log(isEnabled
                            ? "Google Maps bildirimiyle otomatik yansıtma açıldı"
                            : "Google Maps bildirimiyle otomatik yansıtma kapatıldı");
                });
    }

    private void createMapSwipeCard(FeatureGridLayout grid) {
        final UiStyles.BinarySegmentHandle[] mapSwipeHandle = new UiStyles.BinarySegmentHandle[1];
        mapSwipeHandle[0] = UiStyles.addBinarySegmentedControl(context, grid,
                context.getString(R.string.projection_map_swipe_title),
                context.getString(R.string.common_on),
                context.getString(R.string.common_off),
                context.getString(R.string.projection_map_swipe_on_help),
                context.getString(R.string.projection_map_swipe_off_help),
                CarSystemGestureController.isEnabled(context),
                isEnabled -> {
                    if (isEnabled) {
                        int conflictOwner = GestureConflicts.findMapSwipeConflict(context);
                        if (conflictOwner != 0) {
                            mapSwipeHandle[0].syncVisualWithoutCommit(false);
                            prefs.edit().putBoolean(CarSystemGestureController.PREF_ENABLED, false).apply();
                            DialogHelper.showGestureConflict(context, conflictOwner);
                            callback.log("Harita kaydırma: hareket başka özellikte kullanılıyor");
                            return;
                        }
                    }
                    if (isEnabled && !UsageAccessHelper.hasPackageUsageAccess(context)) {
                        UsageAccessHelper.openUsageAccessSettings(context);
                        Toast.makeText(context,
                                R.string.projection_map_swipe_need_access,
                                Toast.LENGTH_LONG).show();
                        mapSwipeHandle[0].syncVisualWithoutCommit(false);
                        prefs.edit().putBoolean(CarSystemGestureController.PREF_ENABLED, false).apply();
                        callback.log("Harita kaydırma: kullanım erişimi kapalı");
                        return;
                    }
                    prefs.edit().putBoolean(CarSystemGestureController.PREF_ENABLED, isEnabled).apply();
                    callback.log(isEnabled
                            ? "Harita kaydırma açıldı"
                            : "Harita kaydırma kapatıldı");
                });
    }

    private void createGoogleMapsClusterCard(FeatureGridLayout grid) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        grid.addCard(card);
        UiStyles.addBinarySegmentedControl(context, card,
                context.getString(R.string.projection_google_maps_cluster_cards_title),
                context.getString(R.string.common_on),
                context.getString(R.string.common_off),
                context.getString(R.string.projection_google_maps_cluster_overlay_on_help),
                context.getString(R.string.projection_google_maps_cluster_overlay_off_help),
                GoogleMapsNavNotificationCoordinator.isClusterOverlayEnabled(context),
                isEnabled -> {
                    if (isEnabled && !LauncherMediaController.isNotificationAccessEnabled(context)) {
                        new LauncherMediaController(context).openNotificationAccessSettings();
                        Toast.makeText(context,
                                R.string.projection_google_maps_nav_need_access,
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    GoogleMapsNavNotificationCoordinator.setClusterOverlayEnabled(context, isEnabled);
                    callback.log(isEnabled
                            ? "Google Maps cluster kartları açıldı"
                            : "Google Maps cluster kartları kapatıldı");
                });

        addClusterOverlayLayoutSection(
                card,
                R.string.projection_google_cluster_position_title,
                ClusterNavOverlayOffsets.Provider.GOOGLE);
    }

    private void createYandexClusterCard(FeatureGridLayout grid) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        grid.addCard(card);
        final UiStyles.BinarySegmentHandle[] yandexHandle = new UiStyles.BinarySegmentHandle[1];
        yandexHandle[0] = UiStyles.addBinarySegmentedControl(context, card,
                context.getString(R.string.yandex_cluster_nav_section_title),
                context.getString(R.string.common_on),
                context.getString(R.string.common_off),
                context.getString(R.string.yandex_cluster_nav_help_on),
                context.getString(R.string.yandex_cluster_nav_help_off),
                YandexClusterNavOverlay.isEnabled(context),
                isEnabled -> {
                    if (!isEnabled) {
                        YandexClusterNavCoordinator.deactivate(context);
                        callback.log("Yandex cluster nav: Kapalı");
                        return;
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                            && !android.provider.Settings.canDrawOverlays(context)) {
                        try {
                            Intent intent = new Intent(
                                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
                            intent.setData(android.net.Uri.parse(
                                    "package:" + context.getPackageName()));
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(intent);
                            Toast.makeText(context,
                                    R.string.overlay_permission_toast,
                                    Toast.LENGTH_LONG).show();
                        } catch (Exception e) {
                            callback.log("İzin ayarlarına gidilemedi: " + e.getMessage());
                        }
                        yandexHandle[0].setLeftSelected(false);
                        return;
                    }
                    if (!GlobalBackService.isRegisteredInSystemAccessibilitySettings(context)) {
                        YandexClusterNavCoordinator.openAccessibilitySettings(context);
                        Toast.makeText(context,
                                R.string.yandex_cluster_nav_toast_accessibility,
                                Toast.LENGTH_LONG).show();
                        yandexHandle[0].setLeftSelected(false);
                        return;
                    }
                    YandexClusterNavCoordinator.ActivateResult result =
                            YandexClusterNavCoordinator.activate(context);
                    callback.log("Yandex cluster nav: Açık — " + result.name());
                    YandexClusterNavCoordinator.showActivateToast(context, result);
                    if (result == YandexClusterNavCoordinator.ActivateResult.SERVICE_CONNECTING) {
                        handler.postDelayed(() -> {
                            YandexClusterNavCoordinator.ActivateResult retry =
                                    YandexClusterNavCoordinator.syncNow(context);
                            YandexClusterNavCoordinator.showActivateToast(context, retry);
                            callback.log("Yandex cluster nav yeniden deneme: " + retry.name());
                        }, 500);
                    }
                });

        addClusterOverlayLayoutSection(
                card,
                R.string.projection_yandex_cluster_position_title,
                ClusterNavOverlayOffsets.Provider.YANDEX);
    }

    private void applyHeroAction(boolean open) {
        heroAction.setText(open ? R.string.projection_stop : R.string.projection_open);
        UiStyles.styleOemButton(heroAction,
                UiStyles.color(context, open ? R.color.buttonCta : R.color.buttonPrimary));
        heroAction.setMinHeight(UiStyles.dimenPx(context, R.dimen.button_height) + Math.round(
                16 * context.getResources().getDisplayMetrics().density));
    }

    /** Küçük harita alanı yalnız Kadran uygulamasının kadranlarında var; uygulama etkin değilse düğme gizlenir. */
    private void syncMinimapAction() {
        boolean active = KadranInstallCheck.isLoaderActive(context);
        if (minimapAction != null) {
            minimapAction.setVisibility(active ? View.VISIBLE : View.GONE);
        }
        if (mapKeyChoice != null) {
            mapKeyChoice.setVisibility(active && prefs.getBoolean("mapControlKeyEnabled", true)
                    ? View.VISIBLE : View.GONE);
        }
        if (editProjection != null) {
            editProjection.setVisibility(ClusterNavigationState.getLastKnownOpen() && selectedProvider() != null
                    && (active || ClusterNavigationState.getArea() != DisplayArea.MINI_MAP) ? View.VISIBLE : View.GONE);
        }
    }

    private ClusterNavOverlayOffsets.Provider selectedProvider() {
        String pkg = callback.getTargetPackage();
        if (AppLaunchHelper.GOOGLE_MAPS_PACKAGE.equals(pkg)) return ClusterNavOverlayOffsets.Provider.GOOGLE;
        if (AppLaunchHelper.YANDEX_MAPS_PACKAGE.equals(pkg)) return ClusterNavOverlayOffsets.Provider.YANDEX;
        return null;
    }

    private void syncHudNavigationCard() {
        boolean enabled = !com.mapcontrol.nav.HudNavigationManager.get(context).isKnownAbsent();
        if (enabled && hudNavigationCard == null && featureGrid != null) {
            hudNavigationCard = HudNavigationCard.create(context);
            featureGrid.addCard(hudNavigationCard);
        }
        if (hudNavigationCard != null) {
            hudNavigationCard.setVisibility(enabled ? View.VISIBLE : View.GONE);
        }
    }

    public void refreshProjectionStatusUi() {
        syncHudNavigationCard();
        syncMinimapAction();
        com.mapcontrol.nav.HudNavigationManager.get(context).refresh();
        if (projectionStatusText == null) {
            return;
        }
        boolean open = ClusterNavigationState.getLastKnownOpen();
        projectionStatusText.setText(open
                ? R.string.projection_status_on
                : R.string.projection_status_off);
        if (projectionStatusDot != null) {
            android.graphics.drawable.GradientDrawable dot =
                    new android.graphics.drawable.GradientDrawable();
            dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dot.setColor(UiStyles.color(context, open ? R.color.statusSuccess : R.color.switchTrackOff));
            projectionStatusDot.setBackground(dot);
        }
        if (heroAction != null && !heroActionBusy) {
            applyHeroAction(open);
        }
    }

    public void updateGoogleMapsNavSummary(GoogleMapsNavSnapshot snapshot) {
        if (googleMapsNavSummaryText == null) {
            return;
        }
        CharSequence next;
        if (snapshot == null || !snapshot.active) {
            next = contextText(R.string.projection_google_maps_nav_summary_idle);
        } else {
            String line = snapshot.formatSummaryLine();
            if (line == null || line.isEmpty()) {
                next = contextText(R.string.projection_google_maps_nav_summary_idle);
            } else {
                next = line;
            }
        }
        CharSequence current = googleMapsNavSummaryText.getText();
        if (current == null || !current.toString().contentEquals(next)) {
            googleMapsNavSummaryText.setText(next);
        }
    }

    private CharSequence contextText(int resId) {
        return googleMapsNavSummaryText.getContext().getText(resId);
    }

    private void addClusterOverlayLayoutSection(LinearLayout parent, int titleResId,
            ClusterNavOverlayOffsets.Provider provider) {
        Button edit = new Button(context);
        edit.setText(titleResId);
        UiStyles.styleOemButton(edit, UiStyles.color(context, R.color.surfaceCardInner));
        edit.setOnClickListener(v -> ClusterLayoutEditor.show(context, provider));
        parent.addView(edit, matchWrap());
    }

    private void refreshTargetLabel() {
        syncMinimapAction();
        if (targetAppLabel == null) return;
        String pkg = callback.getTargetPackage();
        if (pkg == null || pkg.trim().isEmpty()) {
            targetAppLabel.setText(R.string.common_not_selected);
        } else {
            targetAppLabel.setText(pkg.trim());
        }
    }

    /** Yüzen kontrol veya MainActivity extra ile hedef uygulama listesi (sekmedeki Değiştir ile aynı). */
    public void openTargetAppPicker() {
        selectTargetApp();
    }

    private void selectTargetApp() {
        try {
            callback.log("Yüklü uygulamalar listeleniyor...");
            java.util.List<ProjectionTargetApps.Row> rows = ProjectionTargetApps.loadSortedRows(context);
            if (rows.isEmpty()) {
                Toast.makeText(context, R.string.projection_list_failed, Toast.LENGTH_SHORT).show();
                return;
            }

            java.util.List<String> appNames = new java.util.ArrayList<>();
            java.util.List<String> sortedPackages = new java.util.ArrayList<>();
            for (ProjectionTargetApps.Row row : rows) {
                appNames.add(row.label + " (" + row.packageName + ")");
                sortedPackages.add(row.packageName);
            }

            String[] items = appNames.toArray(new String[0]);
            String titleText = context.getString(R.string.projection_installed_apps, items.length);

            DialogHelper.showAppSelectionDialog(
                    context,
                    titleText,
                    items,
                    sortedPackages,
                    null,
                    selectedPkg -> {
                        callback.onTargetPackageSelected(selectedPkg);
                        refreshTargetLabel();
                        Toast.makeText(context, context.getString(R.string.projection_selected, selectedPkg), Toast.LENGTH_SHORT).show();
                    },
                    null,
                    () -> {
                        callback.onTargetPackageSelected("");
                        refreshTargetLabel();
                        Toast.makeText(context, R.string.projection_target_cleared, Toast.LENGTH_SHORT).show();
                    }
            );
        } catch (Exception e) {
            callback.log("selectTargetApp hatası: " + e.getMessage());
            Toast.makeText(context, context.getString(R.string.common_error_prefix, e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    public ScrollView getScrollView() {
        return scrollView != null ? scrollView : build();
    }

    public LinearLayout getProjectionTabContent() {
        return projectionTabContent;
    }

    public TextView getTargetAppLabel() {
        refreshTargetLabel();
        return targetAppLabel;
    }
}

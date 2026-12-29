package com.mapcontrol.ui.builder;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.mapcontrol.BuildConfig;
import com.mapcontrol.R;
import com.mapcontrol.launcher.HomeScreenPrefs;
import com.mapcontrol.ui.theme.FeatureGridLayout;
import com.mapcontrol.ui.theme.UiStyles;
import com.mapcontrol.util.LauncherModeManager;

/**
 * "Ana ekran" sekmesi: widget'lı ana ekranın (launcher) tüm ayarları tek yerde — Launcher Modu,
 * görünüm, düzen ve sürüm. Değerler launcher ile aynı tercihlere {@link HomeScreenPrefs} üzerinden yazılır;
 * launcher bir sonraki öne gelişinde kendini yeniler. Renkler yalnızca {@link UiStyles#color} ile çözülür;
 * tema değişince {@link #rebuild()} çağrılır.
 */
public class HomeScreenTabBuilder {

    public interface Callback {
        void log(String message);
        /** Launcher Modu anahtarı değişti (Ayarlar sekmesindeki ile aynı akış). */
        void onLauncherModeChanged(boolean enabled);
    }

    private final Context context;
    private final Callback callback;
    private ScrollView scrollView;
    private LinearLayout content;

    public HomeScreenTabBuilder(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
        build();
    }

    public ScrollView build() {
        if (scrollView == null) {
            scrollView = new ScrollView(context);
            scrollView.setBackgroundColor(Color.TRANSPARENT);
            scrollView.setFillViewport(true);

            LinearLayout outer = new LinearLayout(context);
            outer.setOrientation(LinearLayout.VERTICAL);
            int margin = UiStyles.dimenPx(context, R.dimen.oem_card_margin);
            outer.setPadding(margin, margin, margin, margin);

            content = new LinearLayout(context);
            content.setOrientation(LinearLayout.VERTICAL);
            int inner = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
            content.setPadding(inner, inner, inner, inner);
            outer.addView(content, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            scrollView.addView(outer, new ScrollView.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        content.removeAllViews();

        boolean launcherModeOn = LauncherModeManager.isEnabled(context);
        FeatureGridLayout modeGrid = new FeatureGridLayout(context);
        content.addView(modeGrid);
        createLauncherModeSection(modeGrid);

        if (!launcherModeOn) {
            TextView hint = new TextView(context);
            hint.setText(R.string.home_screen_off_hint);
            UiStyles.setTextSize(hint, R.dimen.text_size_normal);
            hint.setTextColor(UiStyles.color(context, R.color.textHint));
            int pad = UiStyles.dimenPx(context, R.dimen.spacing_medium);
            hint.setPadding(pad, pad, pad, pad);
            content.addView(hint, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            return scrollView;
        }

        addSectionTitle(R.string.home_screen_appearance_title);
        FeatureGridLayout appearanceGrid = new FeatureGridLayout(context);
        content.addView(appearanceGrid);
        createThemeSection(appearanceGrid);
        createDriveAccentSection(appearanceGrid);
        createSportModeSection(appearanceGrid);
        createBottomBarSection(appearanceGrid);
        createAutoLayoutSection(appearanceGrid);
        createCarOrientationSection(appearanceGrid);
        createCar3dSection(appearanceGrid);
        createCarModelSection(appearanceGrid);
        createModel3dSection(appearanceGrid);
        createLicensePlateSection(appearanceGrid);
        createVehicleScreenSection(appearanceGrid);
        createClimateScaleSection(appearanceGrid);
        createSeatClimateWakeSection(appearanceGrid);
        createStartTypeSection(appearanceGrid);
        createCarColorSection(appearanceGrid);
        createRadioCommandSection(appearanceGrid);
        createHomeKeySection(appearanceGrid);
        createT7AirButtonsSection(appearanceGrid);

        addSectionTitle(R.string.home_screen_layout_title);
        FeatureGridLayout layoutGrid = new FeatureGridLayout(context);
        content.addView(layoutGrid);
        createLayoutSection(layoutGrid);

        addSectionTitle(R.string.home_screen_about_title);
        FeatureGridLayout aboutGrid = new FeatureGridLayout(context);
        content.addView(aboutGrid);
        createAboutSection(aboutGrid);
        return scrollView;
    }

    /** Tema ya da Launcher Modu değişince içeriği baştan kurar (kaydırma konumu korunur). */
    public void rebuild() {
        int scrollY = scrollView != null ? scrollView.getScrollY() : 0;
        build();
        if (scrollY > 0) {
            scrollView.post(() -> scrollView.scrollTo(0, scrollY));
        }
    }

    public ScrollView getScrollView() {
        return scrollView != null ? scrollView : build();
    }

    private void addSectionTitle(int titleRes) {
        TextView title = new TextView(context);
        title.setText(titleRes);
        UiStyles.setTextSize(title, R.dimen.text_size_large);
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(title, android.graphics.Typeface.BOLD);
        int pad = UiStyles.dimenPx(context, R.dimen.spacing_medium);
        title.setPadding(pad / 2, pad, pad / 2, pad / 2);
        content.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private LinearLayout createCard(FeatureGridLayout grid) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int padding = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
        card.setPadding(padding, padding, padding, padding);
        UiStyles.setGlassCardBackground(card);
        grid.addCard(card);
        return card;
    }

    private TextView createText(LinearLayout parent, CharSequence text, int sizeRes, int colorRes) {
        TextView view = new TextView(context);
        view.setText(text);
        UiStyles.setTextSize(view, sizeRes);
        view.setTextColor(UiStyles.color(context, colorRes));
        view.setPadding(0, 0, 0, UiStyles.dimenPx(context, R.dimen.spacing_small));
        parent.addView(view, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return view;
    }

    private void addButton(LinearLayout parent, int labelRes, int colorRes, View.OnClickListener onClick) {
        Button button = new Button(context);
        button.setText(labelRes);
        UiStyles.styleOemButton(button, UiStyles.color(context, colorRes));
        button.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiStyles.dimenPx(context, R.dimen.spacing_small);
        parent.addView(button, lp);
    }

    /** Launcher Modu: Ayarlar sekmesindeki anahtarla aynı akış ve aynı yardım metinleri. */
    private void createLauncherModeSection(FeatureGridLayout grid) {
        LinearLayout card = createCard(grid);
        UiStyles.addBinarySegmentedControl(context, card,
                context.getString(R.string.settings_launcher_mode_title),
                context.getString(R.string.common_yes), context.getString(R.string.common_no),
                context.getString(R.string.settings_launcher_mode_desc),
                context.getString(R.string.settings_launcher_mode_help_off),
                LauncherModeManager.isEnabled(context),
                enabled -> {
                    callback.log("Araç Launcher Modu: " + (enabled ? "Evet" : "Hayır"));
                    callback.onLauncherModeChanged(enabled);
                    rebuild();
                });

        TextView homeLink = new TextView(context);
        homeLink.setText(R.string.settings_launcher_home_link);
        UiStyles.setTextSize(homeLink, R.dimen.text_size_small);
        homeLink.setTextColor(UiStyles.color(context, R.color.accentHighlight));
        homeLink.setPadding(16, 4, 16, 16);
        homeLink.setOnClickListener(v -> {
            LauncherModeManager.logHomeResolutionState(context, callback::log);
            LauncherModeManager.openHomeChooser(context);
        });
        card.addView(homeLink, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    /** Tema: Otomatik / Gündüz / Gece (sıra {@code ThemeMode} sırası). */
    private void createThemeSection(FeatureGridLayout grid) {
        UiStyles.addTernarySegmentedControl(context, createCard(grid),
                context.getString(R.string.launcher_theme),
                new String[]{
                        context.getString(R.string.launcher_theme_auto),
                        context.getString(R.string.launcher_theme_day),
                        context.getString(R.string.launcher_theme_night)},
                new String[]{
                        context.getString(R.string.home_screen_theme_help_auto),
                        context.getString(R.string.home_screen_theme_help_day),
                        context.getString(R.string.home_screen_theme_help_night)},
                new int[]{0, 1, 2},
                HomeScreenPrefs.themeIndex(context),
                index -> {
                    HomeScreenPrefs.setThemeIndex(context, index);
                    if (context instanceof UiStyles.LocalTheme) {
                        ((UiStyles.LocalTheme) context).onThemePreferenceChanged();
                    }
                    callback.log("Ana ekran teması: " + index);
                });
    }

    private void createDriveAccentSection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.launcher_drive_theme),
                context.getString(R.string.common_on), context.getString(R.string.common_off),
                context.getString(R.string.home_screen_drive_theme_help_on),
                context.getString(R.string.home_screen_drive_theme_help_off),
                HomeScreenPrefs.driveAccent(context),
                on -> {
                    HomeScreenPrefs.setDriveAccent(context, on);
                    callback.log("Ana ekran sürüş rengi: " + on);
                });
    }

    /** Spor modu (deneysel, yalnız Sahne): araç Spor'dayken kronograf ekranı; varsayılan kapalı. */
    private void createSportModeSection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.launcher_sport_mode),
                context.getString(R.string.common_on), context.getString(R.string.common_off),
                context.getString(R.string.home_screen_sport_mode_help_on),
                context.getString(R.string.home_screen_sport_mode_help_off),
                HomeScreenPrefs.sportMode(context),
                on -> {
                    HomeScreenPrefs.setSportMode(context, on);
                    callback.log("Spor modu (deneysel): " + on);
                });
    }

    /** Alt çubuk: Orijinal / Bizimki / Gizli (sıra {@code BottomBarMode} sırası). */
    private void createBottomBarSection(FeatureGridLayout grid) {
        UiStyles.addTernarySegmentedControl(context, createCard(grid),
                context.getString(R.string.launcher_bottom_bar),
                new String[]{
                        context.getString(R.string.launcher_bottom_bar_original),
                        context.getString(R.string.launcher_bottom_bar_ours),
                        context.getString(R.string.launcher_bottom_bar_hidden)},
                new String[]{
                        context.getString(R.string.home_screen_bottom_bar_help_original),
                        context.getString(R.string.home_screen_bottom_bar_help_ours),
                        context.getString(R.string.home_screen_bottom_bar_help_hidden)},
                new int[]{0, 1, 2},
                HomeScreenPrefs.bottomBarIndex(context),
                index -> {
                    HomeScreenPrefs.setBottomBarIndex(context, index);
                    callback.log("Ana ekran alt çubuk: " + index);
                });
    }

    /** Klima derece hesabı: araca göre yarım ya da tam derece ölçeği; seçim alt çubuğun sonraki okumasında uygulanır. */
    private void createClimateScaleSection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_climate_scale),
                context.getString(R.string.home_screen_climate_scale_half),
                context.getString(R.string.home_screen_climate_scale_whole),
                context.getString(R.string.home_screen_climate_scale_help_half),
                context.getString(R.string.home_screen_climate_scale_help_whole),
                !HomeScreenPrefs.climateWholeDegree(context),
                half -> {
                    HomeScreenPrefs.setClimateWholeDegree(context, !half);
                    callback.log("Klima derece hesabı: " + (half ? "yarım" : "tam"));
                });
    }

    /**
     * Koltuk komutunda klimayı uyandır: koltuk ısıtma/soğutma ve direksiyon ısıtma yazmasından önce HVAC 9 ← 1 (OEM klima
     * uygulaması gibi). Bazı araçlarda (ör. Omoda 5 Pro) bu olmadan koltuk komutu tutmuyor; Tiggo 7'de klima panelini açar.
     * Varsayılan kapalı; her yazmada okunur.
     */
    private void createSeatClimateWakeSection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_seat_climate_wake),
                context.getString(R.string.common_on), context.getString(R.string.common_off),
                context.getString(R.string.home_screen_seat_climate_wake_help_on),
                context.getString(R.string.home_screen_seat_climate_wake_help_off),
                HomeScreenPrefs.seatClimateWake(context),
                on -> {
                    HomeScreenPrefs.setSeatClimateWake(context, on);
                    callback.log("Koltuk komutunda klimayı uyandır: " + on);
                });
    }

    /** Home tuşu: aracın alt çubuğundaki home MapControl launcher'a mı dönsün, aracın ana ekranında mı kalsın. */
    private void createHomeKeySection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_home_key),
                context.getString(R.string.home_screen_home_key_mapcontrol),
                context.getString(R.string.home_screen_home_key_car),
                context.getString(R.string.home_screen_home_key_help_mapcontrol),
                context.getString(R.string.home_screen_home_key_help_car),
                HomeScreenPrefs.homeKeyMapControl(context),
                mapcontrol -> {
                    HomeScreenPrefs.setHomeKeyMapControl(context, mapcontrol);
                    callback.log("Home tuşu: " + (mapcontrol ? "MapControl" : "araç"));
                });
    }

    /**
     * Klima hava tuşları: alt çubukta fanın iki yanında hava yönü ve devridaim düğmeleri. Tiggo 7 ve dikey ekranda
     * (Jaecoo) gösterilir (Tiggo 8'de düğmeler hep var); varsayılan kapalı, launcher bir sonraki açılışta yeniden kurulur.
     */
    private void createT7AirButtonsSection(FeatureGridLayout grid) {
        if (!com.mapcontrol.launcher.VehicleProfile.Companion.compute(context).getAirButtonsOptional()) {
            return;
        }
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_air_buttons),
                context.getString(R.string.common_on), context.getString(R.string.common_off),
                context.getString(R.string.home_screen_air_buttons_help_on),
                context.getString(R.string.home_screen_air_buttons_help_off),
                HomeScreenPrefs.t7AirButtons(context),
                on -> {
                    HomeScreenPrefs.setT7AirButtons(context, on);
                    callback.log("Klima hava tuşları: " + on);
                });
    }

    /** Radyo komut tipi: araca göre otomatik; AM/FM geçmiyorsa elle Tip 1 / Tip 2. */
    private void createRadioCommandSection(FeatureGridLayout grid) {
        UiStyles.addTernarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_radio_command),
                new String[]{
                        context.getString(R.string.home_screen_vehicle_auto),
                        context.getString(R.string.home_screen_radio_type1),
                        context.getString(R.string.home_screen_radio_type2)},
                new String[]{
                        context.getString(R.string.home_screen_radio_help_auto),
                        context.getString(R.string.home_screen_radio_help_type1),
                        context.getString(R.string.home_screen_radio_help_type2)},
                new int[]{com.mapcontrol.launcher.MediaPlayFormat.AUTO,
                        com.mapcontrol.launcher.MediaPlayFormat.SHORT,
                        com.mapcontrol.launcher.MediaPlayFormat.LONG},
                com.mapcontrol.launcher.MediaPlayFormat.mode(context),
                mode -> {
                    com.mapcontrol.launcher.MediaPlayFormat.setMode(context, mode);
                    callback.log("Radyo komut tipi: " + mode);
                });
    }

    /** Başlangıç tipi: launcher araç açılışında en erken mi, araç güç alınca mı gelsin. */
    private void createStartTypeSection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_start_type),
                context.getString(R.string.home_screen_start_earliest),
                context.getString(R.string.home_screen_start_power),
                context.getString(R.string.home_screen_start_help_earliest),
                context.getString(R.string.home_screen_start_help_power),
                HomeScreenPrefs.startEarliest(context),
                earliest -> {
                    HomeScreenPrefs.setStartEarliest(context, earliest);
                    callback.log("Ana ekran başlangıç tipi: " + (earliest ? "en erken" : "araç güç alınca"));
                });
    }

    /**
     * Ekran tipi (ana ekran düzeni; çizilen araç "Araç modeli"nden ayrıdır): Otomatik / Birleşik ekran / Orta ekran / Dikey ekran.
     * Kayıtlı değerler {@code HomeScreenPrefs.vehicleProfileIndex}: 0 = Otomatik, 1 = birleşik (TIGGO7), 2 = orta (TIGGO8),
     * 3 = dikey (PORTRAIT). Launcher bir sonraki açılışta yeniden kurulur.
     */
    private void createVehicleScreenSection(FeatureGridLayout grid) {
        UiStyles.addSegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_vehicle_screen),
                new String[]{
                        context.getString(R.string.home_screen_vehicle_auto),
                        context.getString(R.string.home_screen_vehicle_t7),
                        context.getString(R.string.home_screen_vehicle_t8),
                        context.getString(R.string.home_screen_vehicle_jaecoo)},
                new String[]{
                        context.getString(R.string.home_screen_vehicle_help_auto),
                        context.getString(R.string.home_screen_vehicle_help_t7),
                        context.getString(R.string.home_screen_vehicle_help_t8),
                        context.getString(R.string.home_screen_vehicle_help_jaecoo)},
                new int[]{0, 1, 2, 3},
                HomeScreenPrefs.vehicleProfileIndex(context),
                index -> {
                    HomeScreenPrefs.setVehicleProfileIndex(context, index);
                    callback.log("Ana ekran ekran tipi: " + index);
                    // "Klima hava tuşları" orta ekranda (Tiggo 8 düzeni) görünmez: seçime göre menüyü yeniden kur.
                    if (scrollView != null) scrollView.post(this::rebuild);
                }).useTwoRows();
    }

    /**
     * Araç rengi: Sahne'nin ortasındaki aracın boyası (Grafit / Siyah / Beyaz / Gümüş / Kırmızı / Mavi), renk örnekleri
     * satırı. Launcher açıksa araç hemen yeni renge geçer (yeniden kurulmaz).
     */
    private void createCarColorSection(FeatureGridLayout grid) {
        LinearLayout card = createCard(grid);
        int hPad = UiStyles.dimenPx(context, R.dimen.spacing_medium);
        TextView title = createText(card, HomeScreenPrefs.carColorTitle(context),
                R.dimen.text_size_medium, R.color.textPrimary);
        UiStyles.setFontStyle(title, android.graphics.Typeface.BOLD);
        title.setPadding(hPad, UiStyles.dimenPx(context, R.dimen.spacing_medium), hPad,
                UiStyles.dimenPx(context, R.dimen.spacing_small));
        float labelSp = context.getResources().getDimension(R.dimen.text_size_small)
                / context.getResources().getDisplayMetrics().scaledDensity;
        int outline = (UiStyles.color(context, R.color.textPrimary) & 0x00FFFFFF) | 0x40000000;
        card.addView(com.mapcontrol.launcher.CarColorSwatches.build(context,
                UiStyles.color(context, R.color.accentHighlight),
                UiStyles.color(context, R.color.textPrimary),
                outline, labelSp, 52,
                () -> {
                    callback.log("Ana ekran araç rengi: " + HomeScreenPrefs.carColorIndex(context));
                    rebuild();
                }), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView help = createText(card, context.getString(R.string.launcher_car_color_help),
                R.dimen.text_size_small, R.color.textHint);
        help.setPadding(hPad, UiStyles.dimenPx(context, R.dimen.spacing_small), hPad,
                UiStyles.dimenPx(context, R.dimen.spacing_medium));
    }

    private void createLicensePlateSection(FeatureGridLayout grid) {
        if (!HomeScreenPrefs.supportsLicensePlate(context)) return;
        LinearLayout card = createCard(grid);
        TextView title = createText(card, context.getString(R.string.home_screen_plate_title),
                R.dimen.text_size_medium, R.color.textPrimary);
        UiStyles.setFontStyle(title, android.graphics.Typeface.BOLD);
        String number = HomeScreenPrefs.licensePlateNumber(context);
        createText(card, number.isEmpty() ? context.getString(R.string.home_screen_plate_edit) : number,
                R.dimen.text_size_normal, R.color.textPrimary);
        createText(card, context.getString(R.string.home_screen_plate_help),
                R.dimen.text_size_small, R.color.textHint);
        addButton(card, R.string.home_screen_plate_edit, R.color.buttonSecondaryMuted,
                v -> HomeScreenPrefs.editLicensePlate(context, this::rebuild));
    }

    private void createCarOrientationSection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_car_orientation),
                context.getString(R.string.home_screen_car_horizontal),
                context.getString(R.string.home_screen_car_vertical),
                context.getString(R.string.home_screen_car_horizontal_help),
                context.getString(R.string.home_screen_car_vertical_help),
                !HomeScreenPrefs.carVertical(context),
                horizontal -> {
                    HomeScreenPrefs.setCarVertical(context, !horizontal);
                    callback.log("Ana ekran araç görünümü: " + (horizontal ? "yatay" : "dikey"));
                });
    }

    /** Ana ekrandaki araç: 2D fotoğraf ya da 3D model (3D yalnız Jaecoo 7'de; diğer modeller 2D kalır). */
    private void createCar3dSection(FeatureGridLayout grid) {
        // Ayar yalnız Jaecoo 7'yi etkiler; Tiggo 7/8'in kendi 3D kartı var (createModel3dSection). Model değişince sayfa yeniden kurulur.
        if (!HomeScreenPrefs.supportsCar3d(context)) {
            return;
        }
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_car_render),
                context.getString(R.string.home_screen_car_render_3d),
                context.getString(R.string.home_screen_car_render_2d),
                context.getString(R.string.home_screen_car_render_3d_help),
                context.getString(R.string.home_screen_car_render_2d_help),
                HomeScreenPrefs.car3d(context),
                threeD -> {
                    // Anahtar açık = soldaki seçenek (3D model).
                    HomeScreenPrefs.setCar3d(context, threeD);
                    callback.log("Ana ekran araç çizimi: " + (threeD ? "3D" : "2D"));
                });
    }

    /**
     * Araç modeli: Otomatik / Tiggo 7 / Tiggo 8 / Jaecoo 7 (Araç ekranı ile aynı sıra). Kayıtlı değerler
     * {@code HomeScreenPrefs.carModelIndex}: 0 = Otomatik, 1 = Tiggo 7, 2 = Jaecoo 7, 3 = Tiggo 8; yalnız
     * gösterim sırası farklıdır. Launcher bir sonraki açılışta yeniden kurulur.
     */
    private void createCarModelSection(FeatureGridLayout grid) {
        UiStyles.addSegmentedControl(context, createCard(grid),
                context.getString(R.string.home_screen_car_model),
                new String[]{
                        context.getString(R.string.home_screen_vehicle_auto),
                        context.getString(R.string.home_screen_car_model_tiggo),
                        context.getString(R.string.home_screen_car_model_tiggo7_pm),
                        context.getString(R.string.home_screen_car_model_tiggo8),
                        context.getString(R.string.home_screen_car_model_tiggo8_pm),
                        context.getString(R.string.home_screen_car_model_jaecoo7),
                        context.getString(R.string.home_screen_car_model_omoda5)},
                new String[]{
                        context.getString(R.string.home_screen_car_model_help_auto),
                        context.getString(R.string.home_screen_car_model_help_tiggo),
                        context.getString(R.string.home_screen_car_model_help_tiggo7_pm),
                        context.getString(R.string.home_screen_car_model_help_tiggo8),
                        context.getString(R.string.home_screen_car_model_help_tiggo8_pm),
                        context.getString(R.string.home_screen_car_model_help_jaecoo7),
                        context.getString(R.string.home_screen_car_model_help_omoda5)},
                new int[]{0, 1, 5, 3, 4, 2, 6},
                HomeScreenPrefs.carModelIndex(context),
                index -> {
                    HomeScreenPrefs.setCarModelIndex(context, index);
                    callback.log("Ana ekran araç modeli: " + index);
                    if (scrollView != null) scrollView.post(this::rebuild);
                }).useTwoRows();
    }

    /** Each Tiggo model has its own 3D/2D preference; both default to 3D. */
    private void createModel3dSection(FeatureGridLayout grid) {
        if (!HomeScreenPrefs.supportsModel3d(context)) {
            return;
        }
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(HomeScreenPrefs.model3dTitle(context)),
                context.getString(R.string.home_screen_tiggo8_3d_on),
                context.getString(R.string.home_screen_tiggo8_3d_off),
                context.getString(HomeScreenPrefs.model3dHelp(context, true)),
                context.getString(HomeScreenPrefs.model3dHelp(context, false)),
                HomeScreenPrefs.model3d(context),
                use3d -> {
                    HomeScreenPrefs.setModel3d(context, use3d);
                    callback.log("Araç 3D modeli: " + use3d);
                    if (scrollView != null) scrollView.post(this::rebuild);
                });
    }

    private void createAutoLayoutSection(FeatureGridLayout grid) {
        UiStyles.addBinarySegmentedControl(context, createCard(grid),
                context.getString(R.string.launcher_auto_drive_layout),
                context.getString(R.string.common_on), context.getString(R.string.common_off),
                context.getString(R.string.home_screen_auto_layout_help_on),
                context.getString(R.string.home_screen_auto_layout_help_off),
                HomeScreenPrefs.autoDriveLayout(context),
                on -> {
                    HomeScreenPrefs.setAutoDriveLayout(context, on);
                    callback.log("Ana ekran otomatik düzen: " + on);
                    rebuild(); // sıfırlama düğmeleri tek/çift düzene göre yeniden kurulur
                });
    }

    /** Düzen: launcher'ı doğrudan düzenleme modunda aç, Park / Sürüş düzenini varsayılana döndür. */
    private void createLayoutSection(FeatureGridLayout grid) {
        LinearLayout editCard = createCard(grid);
        TextView editTitle = createText(editCard, context.getString(R.string.launcher_edit_title),
                R.dimen.text_size_medium, R.color.textPrimary);
        UiStyles.setFontStyle(editTitle, android.graphics.Typeface.BOLD);
        createText(editCard, context.getString(R.string.home_screen_edit_desc),
                R.dimen.text_size_small, R.color.textHint);
        addButton(editCard, R.string.launcher_edit_title, R.color.accentHighlight,
                v -> HomeScreenPrefs.openEditor(context));

        LinearLayout resetCard = createCard(grid);
        // Tek düzende (ayrı sürüş düzeni kapalı) yalnızca ana ekranı (Park) sıfırlayan tek düğme gösterilir.
        boolean twoLayouts = HomeScreenPrefs.autoDriveLayout(context);
        addButton(resetCard, twoLayouts ? R.string.home_screen_reset_park : R.string.home_screen_reset_home,
                R.color.buttonSecondaryMuted, v -> confirmReset(false));
        if (twoLayouts) {
            addButton(resetCard, R.string.home_screen_reset_drive, R.color.buttonSecondaryMuted,
                    v -> confirmReset(true));
        }
    }

    private void confirmReset(boolean drive) {
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setMessage(drive ? R.string.home_screen_reset_drive_confirm
                        : HomeScreenPrefs.autoDriveLayout(context) ? R.string.home_screen_reset_park_confirm
                        : R.string.home_screen_reset_home_confirm)
                .setPositiveButton(R.string.home_screen_reset_button, (d, w) -> {
                    HomeScreenPrefs.resetLayout(context, drive);
                    callback.log("Ana ekran " + (drive ? "Sürüş" : "Park") + " düzeni sıfırlandı");
                    Toast.makeText(context, R.string.home_screen_reset_done, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.wifi_cancel, (d, w) -> d.dismiss())
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(UiStyles.color(context, R.color.surfaceColor)));
        }
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(UiStyles.color(context, R.color.accentHighlight));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(UiStyles.color(context, R.color.textDialogButtonSecondary));
    }

    private void createAboutSection(FeatureGridLayout grid) {
        LinearLayout card = createCard(grid);
        createText(card, context.getString(R.string.home_screen_version_line,
                BuildConfig.VERSION_NAME, BuildConfig.GIT_SHA),
                R.dimen.text_size_normal, R.color.textPrimary);
    }
}

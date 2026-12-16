package com.mapcontrol.launcher

import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import com.mapcontrol.R
import com.mapcontrol.trip.AppBackup

/**
 * MapControl'ın "Ana ekran" sekmesi için Java'dan çağrılan ince katman: launcher ayarlarını aynı tercih
 * anahtarlarıyla (ThemeMode, DriveAccent, LauncherBottomBar, DriveLayoutPrefs, SahneStore, VehicleProfile) okur ve yazar.
 * Launcher bu değerlerin [signature]'ı değişmişse öne gelirken kendini yeniden kurar (bkz. HomeLauncherActivity.onResume).
 */
object HomeScreenPrefs {

    /** MapControl "Ana ekran" sekmesinden gelir: launcher açılışta düzenleme moduna girer (bir kez tüketilir). */
    const val EXTRA_OPEN_EDIT = "launcher_open_edit"
    private const val PREFS_NAME = "launcher_settings"
    private const val KEY_LAYOUT_RESET_GEN = "layout_reset_gen"
    private const val KEY_VEHICLE_PROFILE = "vehicle_profile"
    private const val KEY_CLIMATE_WHOLE_DEGREE = "climate_whole_degree"
    private const val KEY_START_EARLIEST = "launcherStartEarliest"
    private const val KEY_HOME_KEY_MAPCONTROL = "homeKeyMapControl"
    private const val KEY_CAR_VERTICAL = "car_vertical"
    private const val KEY_CAR_MODEL = "car_model"
    private const val KEY_CAR_3D = "car_3d"
    private const val KEY_T7_AIR_BUTTONS = "t7_air_buttons"
    private const val KEY_SEAT_CLIMATE_WAKE = "seat_climate_wake"
    const val KEY_HEADLIGHT_BEAM = "headlight_beam"
    const val KEY_CAR_LAMP_MODE = "car_lamp_mode"
    private const val KEY_TIGGO8_3D = "tiggo8_3d"
    private const val KEY_TIGGO8_PM_3D = "tiggo8_pm_3d"
    private const val KEY_TIGGO7_PM_3D = "tiggo7_pm_3d"
    private const val KEY_JAECOO7_3D = "jaecoo7_3d"
    private const val KEY_OMODA5_3D = "omoda5_3d"
    private const val KEY_TIGGO7_3D = "tiggo7_3d"

    /** "Araç ekranı": 0 = Otomatik (ekrandan), 1 = Tiggo 7, 2 = Tiggo 8, 3 = Dikey (Jaecoo). Launcher bir sonraki öne gelişinde yeniden kurulur. */
    @JvmStatic fun vehicleProfileIndex(context: Context): Int =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_VEHICLE_PROFILE, VehicleProfile.OVERRIDE_AUTO).coerceIn(0, VehicleProfile.OVERRIDE_MAX)

    @JvmStatic fun setVehicleProfileIndex(context: Context, index: Int) {
        VehicleProfile.demoOverride = null
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putInt(KEY_VEHICLE_PROFILE, index.coerceIn(0, VehicleProfile.OVERRIDE_MAX)).apply()
    }

    /** "Klima derece hesabı": true = tam derece ölçeği (en üst ham 16 = HI), false = yarım derece (varsayılan). */
    /** Ana ekrandaki araç dikey (burun yukarı) mı; varsayılan ekran profilini izler, elle seçim korunur. */
    @JvmStatic fun carVertical(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_CAR_VERTICAL, VehicleProfile.compute(context).portrait)

    @JvmStatic fun setCarVertical(context: Context, vertical: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_CAR_VERTICAL, vertical).apply()
    }

    /** Ana ekrandaki araç 3D model mi (modelin 3D hali varsa; [CarModel.scene3d]); varsayılan kapalı (2D). */
    @JvmStatic fun car3d(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_CAR_3D, false)

    @JvmStatic fun setCar3d(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_CAR_3D, on).apply()
    }

    /**
     * "Araç modeli": 0 = Otomatik (araç ekranından), 1 = Tiggo 7, 2 = Jaecoo 7, 3 = Tiggo 8 ([CarModel.choose]). Launcher bir sonraki öne gelişinde
     * yeniden kurulur. Aralık dışı kayıtlı değer Otomatik sayılır (en yakın seçeneğe yuvarlanmaz).
     */
    @JvmStatic fun carModelIndex(context: Context): Int =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_CAR_MODEL, CarModel.OVERRIDE_AUTO)
            .let { if (it in CarModel.OVERRIDE_AUTO..CarModel.OVERRIDE_MAX) it else CarModel.OVERRIDE_AUTO }

    @JvmStatic @StringRes fun model3dTitle(context: Context): Int = when (CarModel.compute(context)) {
        CarModel.JAECOO7 -> R.string.home_screen_jaecoo7_3d
        CarModel.OMODA5 -> R.string.home_screen_omoda5_3d
        CarModel.TIGGO7_PM -> R.string.home_screen_tiggo7_pm_3d
        CarModel.TIGGO8, CarModel.TIGGO8_PM -> R.string.home_screen_tiggo8_3d
        else -> R.string.home_screen_tiggo7_3d
    }

    @JvmStatic @StringRes fun model3dHelp(context: Context, enabled: Boolean): Int =
        when (CarModel.compute(context)) {
            CarModel.JAECOO7 -> if (enabled) R.string.home_screen_jaecoo7_3d_help_on else R.string.home_screen_jaecoo7_3d_help_off
            CarModel.OMODA5 -> if (enabled) R.string.home_screen_omoda5_3d_help_on else R.string.home_screen_omoda5_3d_help_off
            CarModel.TIGGO7_PM -> if (enabled) R.string.home_screen_tiggo7_pm_3d_help_on else R.string.home_screen_tiggo7_pm_3d_help_off
            CarModel.TIGGO8, CarModel.TIGGO8_PM -> if (enabled) R.string.home_screen_tiggo8_3d_help_on else R.string.home_screen_tiggo8_3d_help_off
            else -> if (enabled) R.string.home_screen_tiggo7_3d_help_on else R.string.home_screen_tiggo7_3d_help_off
        }

    @JvmStatic fun supportsModel3d(context: Context): Boolean = when (CarModel.compute(context)) {
        CarModel.JAECOO7 -> JaecooModelAssets.isAvailable(context)
        else -> true
    }

    /** Independent 3D/2D selections: changing Tiggo 7 never changes the saved Tiggo 8 choice. Tiggo 7, Omoda 5 and Jaecoo 7 start in 2D until tested on the car. */
    @JvmStatic fun model3d(context: Context): Boolean = model3d(context, CarModel.compute(context))

    fun model3d(context: Context, model: CarModel): Boolean = when (model) {
        CarModel.JAECOO7 -> JaecooModelAssets.isAvailable(context) &&
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_JAECOO7_3D, false)
        CarModel.OMODA5 -> context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_OMODA5_3D, false)
        CarModel.TIGGO7_PM -> context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_TIGGO7_PM_3D, true)
        CarModel.TIGGO -> context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_TIGGO7_3D, false)
        CarModel.TIGGO8 -> tiggo8Model3d(context)
        CarModel.TIGGO8_PM -> context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_TIGGO8_PM_3D, true)
    }

    @JvmStatic fun setModel3d(context: Context, use3d: Boolean) {
        val key = when (CarModel.compute(context)) {
            CarModel.JAECOO7 -> KEY_JAECOO7_3D
            CarModel.OMODA5 -> KEY_OMODA5_3D
            CarModel.TIGGO7_PM -> KEY_TIGGO7_PM_3D
            CarModel.TIGGO -> KEY_TIGGO7_3D
            CarModel.TIGGO8 -> KEY_TIGGO8_3D
            CarModel.TIGGO8_PM -> KEY_TIGGO8_PM_3D
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(key, use3d).apply()
    }

    @JvmStatic fun is3dActive(context: Context): Boolean = model3d(context)

    /** "Tiggo 8 3D modeli": true = etkileşimli 3D sahne, false = klasik 2D üstten görünüm (varsayılan). */
    @JvmStatic fun tiggo8Model3d(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_TIGGO8_3D, false)

    @JvmStatic fun setTiggo8Model3d(context: Context, use3d: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_TIGGO8_3D, use3d).apply()
    }

    @JvmStatic fun supportsLicensePlate(context: Context): Boolean = is3dActive(context) || hasCarLayer3d(context)

    /** Shared editor for the home-screen settings card and the launcher's direct Plate button. */
    @JvmStatic fun editLicensePlate(context: Context, onSaved: Runnable?) {
        LicensePlate.showEditor(context) { onSaved?.run() }
    }

    @JvmStatic fun licensePlateNumber(context: Context): String = LicensePlate.currentNumber(context)

    /** Both Tiggo scenes use the same optional headlight beam. */
    @JvmStatic fun supportsHeadlightBeam(context: Context): Boolean = is3dActive(context) || hasCarLayer3d(context)

    /** Seçili modelin ana ekran 3D katmanı var mı ([CarModel.scene3d]; yalnız Jaecoo 7). "Araç çizimi" ayarı yalnız o zaman gösterilir. */
    @JvmStatic fun supportsCar3d(context: Context): Boolean = CarModel.compute(context).scene3d != null

    /** Jaecoo 3D katmanı seçili mi (plaka ve far huzmesi ayarı onda da geçerli). */
    private fun hasCarLayer3d(context: Context): Boolean = supportsCar3d(context) && car3d(context)

    @JvmStatic fun setCarModelIndex(context: Context, index: Int) {
        // A manual selection must also win over an earlier emulator/demo preview.
        CarModel.demoOverride = null
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putInt(KEY_CAR_MODEL, index.coerceIn(0, CarModel.OVERRIDE_MAX)).apply()
    }

    /**
     * "Klima hava tuşları" (Tiggo 7 ve dikey ekranda menüde görünür; anahtar adı tarihsel): alt çubukta hava yönü ve devridaim düğmeleri.
     * Varsayılan kapalı; Tiggo 8'de düğmeler her zaman vardır ([VehicleProfile.showsAirButtons]). İmzaya girer.
     */
    @JvmStatic fun t7AirButtons(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_T7_AIR_BUTTONS, false)

    @JvmStatic fun setT7AirButtons(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_T7_AIR_BUTTONS, on).apply()
    }

    /** "Far ışık hüzmesi": true = farlar açıkken öndeki ışık hüzmesi gösterilir (varsayılan), false = yalnız far lambaları yanar. */
    @JvmStatic fun headlightBeam(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_HEADLIGHT_BEAM, true)

    @JvmStatic fun setHeadlightBeam(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_HEADLIGHT_BEAM, on).apply()
    }

    /** "Araç ışıkları": 0 = Araç durumu (varsayılan), 1 = Her zaman açık, 2 = Kapalı. */
    @JvmStatic fun carLampMode(context: Context): Int =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_CAR_LAMP_MODE, CarLampMode.VEHICLE.index)
            .let { CarLampMode.fromIndex(it).index }

    @JvmStatic fun setCarLampMode(context: Context, mode: Int) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(KEY_CAR_LAMP_MODE, CarLampMode.fromIndex(mode).index).apply()
    }

    /**
     * "Koltuk komutunda klimayı uyandır": true = koltuk ısıtma/soğutma ve direksiyon ısıtma yazmasından önce HVAC 9 ← 1
     * gönderilir (OEM klima uygulaması gibi; bazı araçlarda, ör. Omoda 5 Pro, bu olmadan koltuk komutu tutmuyor). Varsayılan
     * kapalı: Tiggo 7'de bu değer OEM klima panelini açar ve hangi aracın gerektirdiği model kodundan güvenle ayrılamıyor.
     * Launcher ve konfor otomasyonu ([com.mapcontrol.vehicle.ClimateAutomationEngine]) her yazmada okur; yeniden kurulum gerekmez.
     */
    @JvmStatic fun seatClimateWake(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_SEAT_CLIMATE_WAKE, false)

    @JvmStatic fun setSeatClimateWake(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_SEAT_CLIMATE_WAKE, on).apply()
    }

    @JvmStatic fun climateWholeDegree(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_CLIMATE_WHOLE_DEGREE, false)

    @JvmStatic fun setClimateWholeDegree(context: Context, whole: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY_CLIMATE_WHOLE_DEGREE, whole).apply()
        ClimateMath.scale = if (whole) ClimateTempScale.WHOLE else ClimateTempScale.HALF
    }

    /** "Home tuşu": true = aracın home tuşu MapControl launcher'a döner (varsayılan), false = aracın kendi ana ekranında kalır. */
    @JvmStatic fun homeKeyMapControl(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(AppBackup.FILE_MAIN, Context.MODE_PRIVATE).getBoolean(KEY_HOME_KEY_MAPCONTROL, true)

    @JvmStatic fun setHomeKeyMapControl(context: Context, mapcontrol: Boolean) {
        context.applicationContext.getSharedPreferences(AppBackup.FILE_MAIN, Context.MODE_PRIVATE).edit().putBoolean(KEY_HOME_KEY_MAPCONTROL, mapcontrol).apply()
    }

    /** "Başlangıç tipi": true = en erken (güç okunmadan, servis başlar başlamaz; varsayılan), false = araç güç alınca. */
    @JvmStatic fun startEarliest(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(AppBackup.FILE_MAIN, Context.MODE_PRIVATE).getBoolean(KEY_START_EARLIEST, true)

    @JvmStatic fun setStartEarliest(context: Context, earliest: Boolean) {
        context.applicationContext.getSharedPreferences(AppBackup.FILE_MAIN, Context.MODE_PRIVATE).edit().putBoolean(KEY_START_EARLIEST, earliest).apply()
    }

    /** Süreç açılışında kayıtlı ölçeği uygular. */
    @JvmStatic fun applyClimateScale(context: Context) = setClimateWholeDegree(context, climateWholeDegree(context))

    @JvmStatic fun themeIndex(context: Context): Int = ThemeMode.read(context).ordinal

    @JvmStatic fun setThemeIndex(context: Context, index: Int) {
        ThemeMode.values().getOrNull(index)?.let { ThemeMode.write(context, it) }
    }

    @JvmStatic fun driveAccent(context: Context): Boolean = DriveAccent.enabled(context)

    @JvmStatic fun setDriveAccent(context: Context, on: Boolean) = DriveAccent.setEnabled(context, on)

    @JvmStatic fun sportMode(context: Context): Boolean = SportModePrefs.enabled(context)

    @JvmStatic fun setSportMode(context: Context, on: Boolean) = SportModePrefs.setEnabled(context, on)

    @JvmStatic fun bottomBarIndex(context: Context): Int = LauncherBottomBar.mode(context).ordinal

    @JvmStatic fun setBottomBarIndex(context: Context, index: Int) {
        BottomBarMode.values().getOrNull(index)?.let { LauncherBottomBar.setMode(context, it) }
    }

    /**
     * "Araç rengi" (sıra [CarColor] sırası: Grafit, Siyah, Beyaz, Gümüş, Kırmızı, Mavi ve 3D modellerde Bambu). İmzaya girmez: açık launcher
     * tercih dinleyicisiyle görselleri canlı değiştirir, yeniden kurulmaz.
     */
    @JvmStatic fun carColorIndex(context: Context): Int = CarColorPrefs.get(context).ordinal

    @JvmStatic fun carColorTitle(context: Context): String {
        val modelName = when (CarModel.compute(context)) {
            CarModel.OMODA5 -> R.string.home_screen_car_model_omoda5
            CarModel.TIGGO7_PM -> com.mapcontrol.R.string.home_screen_car_model_tiggo7_pm
            CarModel.TIGGO -> com.mapcontrol.R.string.home_screen_car_model_tiggo
            CarModel.TIGGO8 -> com.mapcontrol.R.string.home_screen_car_model_tiggo8
            CarModel.TIGGO8_PM -> com.mapcontrol.R.string.home_screen_car_model_tiggo8_pm
            CarModel.JAECOO7 -> com.mapcontrol.R.string.home_screen_car_model_jaecoo7
        }
        return context.getString(com.mapcontrol.R.string.home_screen_car_color_model, context.getString(modelName))
    }

    @JvmStatic fun autoDriveLayout(context: Context): Boolean = DriveLayoutPrefs.get(context)

    @JvmStatic fun setAutoDriveLayout(context: Context, on: Boolean) = DriveLayoutPrefs.set(context, on)

    /** Sahne'nin Park ya da Sürüş düzenini varsayılana döndürür (düzenleme modundaki "Varsayılan" ile aynı depo). */
    @JvmStatic fun resetLayout(context: Context, drive: Boolean) {
        val mode = if (drive) LayoutMode.DRIVE else LayoutMode.PARK
        SahneStore(context, mode).reset()
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_LAYOUT_RESET_GEN, prefs.getInt(KEY_LAYOUT_RESET_GEN, 0) + 1).apply()
    }

    /** Launcher'ın kurulumda okuduğu tercihlerin özeti; farklıysa açık launcher yeniden kurulmalıdır. */
    @JvmStatic fun signature(context: Context): String {
        val gen = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getInt(KEY_LAYOUT_RESET_GEN, 0)
        return "${themeIndex(context)}|${driveAccent(context)}|${bottomBarIndex(context)}|${autoDriveLayout(context)}|$gen|${VehicleProfile.compute(context).key}|${carVertical(context)}|${car3d(context)}|${CarModel.compute(context).key}|${model3d(context)}|${t7AirButtons(context)}|${NightBackground.get(context)}"
    }

    /** Ana ekranı doğrudan düzenleme modunda açar. */
    @JvmStatic fun openEditor(context: Context) {
        context.startActivity(
            Intent(context, HomeLauncherActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_OPEN_EDIT, true),
        )
    }
}

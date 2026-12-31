package com.mapcontrol.trip;

import android.content.SharedPreferences;

import com.mapcontrol.launcher.Profiles;
import com.mapcontrol.launcher.SahneSlots;
import com.mapcontrol.launcher.TurkishPlateFormat;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * MapControl'ün kullanıcı tercihlerinin yedeği ve geri yüklemesi ({@link AutomationBackup} belgesindeki {@code app}
 * bölümü). Yalnızca aşağıdaki izin listesindeki anahtarlar yedeklenir; gizli veri (oturum, eşleşme anahtarı, araç
 * kimliği, yüz profilleri), çalışma durumu ve yasal onaylar bilerek listede yoktur.
 *
 * <pre>
 * "app": {"screen":{"w":1920,"h":720},
 *   "power":{"mode":2,"bootAutoStart":true,...}, "projection":{...}, "floating":{...}, "clusterOverlay":{...},
 *   "launcher":{...}, "welcome":{...}, "look":{...}, "equalizer":{...}, "camera":{...}, "sunroofOverlay":{...},
 *   "split":{...}, "vehicleModel":{...}, "dms":{"enabled":true},
 *   "home":{"profile":2,"carColor":"mavi",...},
 *   "profile1":{"theme":"night","parkTiggo8":"v3|...","tileApps":{"app":"com.waze"},...}, "profile2":{...}, "profile3":{...}}
 * </pre>
 *
 * <b>Ana ekran (launcher).</b> {@code home} profilden bağımsız tercihleri, {@code profile1..3} her sürücü profilinin
 * kendi düzenini ve görünümünü taşır (profil 2/3 tercihleri {@code _p2}/{@code _p3} ekiyle saklanır, bkz.
 * {@link Profiles}). Sahne düzenleri araç ekranı başına ayrı dosyadadır (Tiggo 7 / Tiggo 8 / dikey); her biri kendi
 * dosyasına döner, araç kendi ekranınınkini okur. Çalışma durumu (oturum haritası, çökme koruması, demo), araçtan
 * algılanan yapılandırma ({@code launcher_car_config}), cihaza özel değerler (BT adresi, sabitlenmiş kişiler,
 * fotoğraflar) bilerek yoktur.
 *
 * <b>Dışa aktarma.</b> Yalnızca aracın tercih dosyasında gerçekten yazılı olan alanlar çıkar; hiç dokunulmamış bir
 * ayar belgeye girmez ve geri yüklemede varsayılanında kalır.
 *
 * <b>Geri yükleme.</b> Önce her alan türüne ve aralığına göre doğrulanır; tek alan geçersizse hiçbiri yazılmaz.
 * Doğrulanan ama bu araçta uygulanamayacak alanlar atlanır ve {@link Plan#skipped} içinde bildirilir:
 * <ul>
 *   <li>Ekrana bağlı alanlar (pencere konumları, kümedeki kart konumu/ölçeği): belgedeki ekran çözünürlüğü bu
 *       aracınkiyle aynı değilse.</li>
 *   <li>Uygulama paketi içeren alanlar: paket bu araçta yüklü değilse.</li>
 * </ul>
 * Belgede olmayan bölüm ya da alan olduğu gibi kalır.
 *
 * <b>Sürüm uyumu.</b> Bu sürümün tanımadığı bölüm ya da alan (daha yeni bir sürümde alınmış yedek) hata sayılmaz:
 * atlanır ve {@link Plan#skipped} içinde bildirilir ({@code yeniBolum}, {@code power.yeniAlan}). Tanınan alanın
 * geçersiz değeri ise eskisi gibi tüm geri yüklemeyi durdurur.
 */
public final class AppBackup {

    public static final String FILE_MAIN = "MapControlPrefs";
    public static final String FILE_CAMERA = "camera360";
    public static final String FILE_SPLIT = "mapcontrol_split_screen";
    public static final String FILE_LOCALE = "mapcontrol_locale";
    public static final String FILE_SUNROOF = "sunroof_automation_prefs";
    public static final String FILE_LAUNCHER = "launcher_settings";
    public static final String FILE_PROFILE = "launcher_profile";
    public static final String FILE_NAV = "launcher_nav";
    public static final String FILE_SPORT = "launcher_sport";
    public static final String FILE_BT_AUTO = "launcher_bt_auto";
    public static final String FILE_DRIVE_LAYOUT = "launcher_drive_layout";
    public static final String FILE_MEDIA_FLIP = "launcher_media_flip";
    public static final String FILE_TILE_APPS = "launcher_tile_apps";
    public static final String FILE_SAHNE = "launcher_sahne";
    /** Launcher bu sayaç değişince ({@code HomeScreenPrefs.signature}) öne gelişinde kendini yeniden kurar. */
    static final String KEY_LAYOUT_RESET_GEN = "layout_reset_gen";

    /** Aracın ortamı: tercih dosyaları, yüklü paketler, ekran. */
    public interface Env {
        SharedPreferences prefs(String file);

        boolean isInstalled(String packageName);

        int screenWidth();

        int screenHeight();

        /**
         * {@link #FILE_CAMERA} anahtarlarinin tek yazari :cam surecidir; gercek ortam dosyaya yazmak yerine
         * degeri :cam'e iletir ve {@code true} doner. Varsayilan {@code false}: dosyaya yazilir.
         */
        default boolean applyCameraSetting(String key, Object value) {
            return false;
        }
    }

    /**
     * {@code SAHNE}: Sahne düzeni kaydı ({@link SahneSlots#decode} çözebilmeli). {@code PACKAGE_MAP}: dosyadaki tüm
     * {@code yuva → paket} çiftleri (anahtar yok; kutucuk uygulamaları). {@code KEY_LIST}: {@code values} içinden
     * virgülle ayrılmış, tekrarsız en çok {@code max} anahtar.
     */
    private enum Kind { BOOL, INT, ENUM, INT_SET, PACKAGE, LAUNCHER_ACTION, TEXT, PLATE, PACKAGE_LIST, INT_LIST, SAHNE, PACKAGE_MAP, KEY_LIST }

    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    private static final Pattern ACTION = Pattern.compile("action:[A-Za-z0-9_:.\\-]{1,90}");
    private static final Pattern IDENT = Pattern.compile("[A-Za-z0-9_.]{0,100}");
    private static final Pattern BANDS = Pattern.compile("-?[0-9]{1,5}(,-?[0-9]{1,5}){0,31}");
    private static final Pattern SLOT_ID = Pattern.compile("[A-Za-z0-9_]{1,64}");

    private static final int MAX_QUICK_SLOTS = 35;
    private static final int MAX_TILE_APPS = 64;
    private static final int MAX_SAHNE_LEN = 8000;
    /** Sürücü profili sayısı ({@code Profiles.COUNT}). */
    private static final int PROFILES = 3;

    private static final class Field {
        final String section;
        final String name;
        final String file;
        final String key;
        final Kind kind;
        final int min;
        final int max;
        final String[] values;
        final int maxLen;
        final boolean screenBound;

        Field(String section, String name, String file, String key, Kind kind, int min, int max, String[] values,
              int maxLen, boolean screenBound) {
            this.section = section;
            this.name = name;
            this.file = file;
            this.key = key;
            this.kind = kind;
            this.min = min;
            this.max = max;
            this.values = values;
            this.maxLen = maxLen;
            this.screenBound = screenBound;
        }

        String path() {
            return section + "." + name;
        }

        boolean launcher() {
            return "home".equals(section) || section.startsWith("profile");
        }
    }

    private static final List<Field> FIELDS = new ArrayList<>();
    private static final Map<String, Boolean> SECTIONS = new LinkedHashMap<>();
    private static final String[] CARD_STYLES = {"DETAIL", "SLIM", "GLASS", "THEME"};
    // ClusterLayoutProfile.suffix() alanı ve varsa açıklığı içerir. Diğer tercihleri yedeğe alma.
    private static final Pattern PROFILE_STYLE = Pattern.compile(
            "(google|yandex)_cluster_nav_card_style_(DEFAULT|MINI_MAP)_([0-9]{1,4}(?:,[0-9]{1,4}){3})?");

    private static Field profileStyle(String key) {
        java.util.regex.Matcher match = PROFILE_STYLE.matcher(key);
        if (!match.matches()) return null;
        if (match.group(3) != null) {
            int[] box = java.util.Arrays.stream(match.group(3).split(",")).mapToInt(Integer::parseInt).toArray();
            if (!com.mapcontrol.util.ClusterMapWindow.isValid(box)) return null;
        }
        return new Field("projection", key, FILE_MAIN, key, Kind.ENUM, 0, 0, CARD_STYLES, 0, false);
    }

    private static List<Field> fieldsFor(Env env) {
        List<Field> fields = new ArrayList<>(FIELDS);
        SharedPreferences main = env.prefs(FILE_MAIN);
        if (main != null) for (String key : main.getAll().keySet()) {
            Field style = profileStyle(key);
            if (style != null) fields.add(style);
        }
        return fields;
    }

    private static void add(Field f) {
        FIELDS.add(f);
        SECTIONS.put(f.section, true);
    }

    private static void bool(String s, String n, String file, String key) {
        add(new Field(s, n, file, key, Kind.BOOL, 0, 0, null, 0, false));
    }

    private static void boolScreen(String s, String n, String file, String key) {
        add(new Field(s, n, file, key, Kind.BOOL, 0, 0, null, 0, true));
    }

    private static void integer(String s, String n, String file, String key, int min, int max) {
        add(new Field(s, n, file, key, Kind.INT, min, max, null, 0, false));
    }

    private static void integerScreen(String s, String n, String file, String key, int min, int max) {
        add(new Field(s, n, file, key, Kind.INT, min, max, null, 0, true));
    }

    private static void oneOf(String s, String n, String file, String key, String... values) {
        add(new Field(s, n, file, key, Kind.ENUM, 0, 0, values, 0, false));
    }

    private static void kind(String s, String n, String file, String key, Kind k, int maxLen) {
        add(new Field(s, n, file, key, k, 0, 0, null, maxLen, false));
    }

    static {
        integer("power", "mode", FILE_MAIN, "powerModeSetting", 0, 2);
        bool("power", "bootAutoStart", FILE_MAIN, "bootAutoStart");
        bool("power", "bootAutoLaunchUi", FILE_MAIN, "bootAutoLaunchUi");
        bool("power", "launcherStartEarliest", FILE_MAIN, "launcherStartEarliest");
        bool("power", "homeKeyMapControl", FILE_MAIN, "homeKeyMapControl");
        integer("power", "radioCommandMode", FILE_MAIN, "radioCommandMode", 0, 2);
        bool("power", "autoCloseOnPowerOff", FILE_MAIN, "autoCloseOnPowerOff");
        bool("power", "autoLocationSaveOnPowerOff", FILE_MAIN, "autoLocationSaveOnPowerOff");

        bool("projection", "mapControlKey", FILE_MAIN, "mapControlKeyEnabled");
        bool("projection", "googleAutoProjection", FILE_MAIN, "google_maps_notification_auto_projection");
        bool("projection", "googleClusterOverlay", FILE_MAIN, "google_maps_cluster_nav_overlay");
        bool("projection", "yandexClusterOverlay", FILE_MAIN, "yandex_cluster_nav_overlay");
        kind("projection", "targetPackage", FILE_MAIN, "targetPackage", Kind.PACKAGE, 255);
        oneOf("projection", "googleClusterCardStyle", FILE_MAIN, "google_cluster_nav_card_style", CARD_STYLES);
        oneOf("projection", "yandexClusterCardStyle", FILE_MAIN, "yandex_cluster_nav_card_style", CARD_STYLES);

        bool("floating", "backButton", FILE_MAIN, "floatingBackButtonEnabled");
        bool("floating", "projectionControls", FILE_MAIN, "floatingProjectionControlsEnabled");
        bool("floating", "quickActions", FILE_MAIN, "floatingQuickActionsEnabled");
        boolScreen("floating", "backPosSaved", FILE_MAIN, "floatingBackPosSaved");
        integerScreen("floating", "backX", FILE_MAIN, "floatingBackPosX", -20000, 20000);
        integerScreen("floating", "backY", FILE_MAIN, "floatingBackPosY", -20000, 20000);
        boolScreen("floating", "projectionPosSaved", FILE_MAIN, "floatingProjectionBarPosSaved");
        integerScreen("floating", "projectionX", FILE_MAIN, "floatingProjectionBarPosX", -20000, 20000);
        integerScreen("floating", "projectionY", FILE_MAIN, "floatingProjectionBarPosY", -20000, 20000);
        boolScreen("floating", "quickPosSaved", FILE_MAIN, "floatingQuickBarPosSaved");
        integerScreen("floating", "quickX", FILE_MAIN, "floatingQuickBarPosX", -20000, 20000);
        integerScreen("floating", "quickY", FILE_MAIN, "floatingQuickBarPosY", -20000, 20000);

        // Kümedeki yol tarifi / varış kartı: konum dp, ölçek yüzde (50–150).
        for (String app : new String[]{"google", "yandex"}) {
            for (String card : new String[]{"maneuver", "eta"}) {
                String base = app + "_cluster_nav_" + card;
                String name = app + Character.toUpperCase(card.charAt(0)) + card.substring(1);
                integerScreen("clusterOverlay", name + "X", FILE_MAIN, base + "_offset_x_dp", -2000, 2000);
                integerScreen("clusterOverlay", name + "Y", FILE_MAIN, base + "_offset_y_dp", -2000, 2000);
                integerScreen("clusterOverlay", name + "Scale", FILE_MAIN, base + "_scale_pct", 50, 150);
            }
        }

        kind("launcher", "swipeUp", FILE_MAIN, "launcher_swipe_up", Kind.LAUNCHER_ACTION, 100);
        kind("launcher", "swipeDown", FILE_MAIN, "launcher_swipe_down", Kind.LAUNCHER_ACTION, 100);
        kind("launcher", "swipeLeft", FILE_MAIN, "launcher_swipe_left", Kind.LAUNCHER_ACTION, 100);
        kind("launcher", "swipeRight", FILE_MAIN, "launcher_swipe_right", Kind.LAUNCHER_ACTION, 100);
        kind("launcher", "quickApps", FILE_MAIN, "launcher_quick_apps", Kind.PACKAGE_LIST, MAX_QUICK_SLOTS * 256);
        bool("launcher", "quickAppsShowAll", FILE_MAIN, "launcher_quick_apps_show_all");
        integer("launcher", "quickAppsVisibleCount", FILE_MAIN, "launcher_quick_apps_visible_count", 0, MAX_QUICK_SLOTS);

        oneOf("welcome", "designId", FILE_MAIN, "welcomeDesignId", "off", "signature", "winter", "hike", "prestige");
        kind("welcome", "customText", FILE_MAIN, "welcomeCustomText", Kind.TEXT, 500);
        kind("welcome", "ttsText", FILE_MAIN, "welcomeTtsText", Kind.TEXT, 1000);
        kind("welcome", "ttsVoice", FILE_MAIN, "welcomeTtsVoice", Kind.TEXT, 100);
        bool("welcome", "autoPlay", FILE_MAIN, "welcomeAudioAutoPlay");

        // AppCompatDelegate: -1 sistemi izle, 1 aydınlık, 2 karanlık.
        add(new Field("look", "nightMode", FILE_MAIN, "nightModeSetting", Kind.INT_SET, 0, 0, new String[]{"-1", "1", "2"}, 0, false));
        oneOf("look", "locale", FILE_LOCALE, "locale_tag", "tr", "en");

        bool("equalizer", "enabled", FILE_MAIN, "equalizerEnabled");
        oneOf("equalizer", "preset", FILE_MAIN, "equalizerPreset", "flat", "bass", "vocal", "treble", "custom");
        integer("equalizer", "gainMb", FILE_MAIN, "equalizerGainMb", 0, 1500);
        kind("equalizer", "bands", FILE_MAIN, "equalizerBands", Kind.INT_LIST, 300);

        bool("camera", "autoInternal", FILE_CAMERA, "autoInternal");
        bool("camera", "autoUsb", FILE_CAMERA, "autoUsb");
        integer("camera", "resIndex", FILE_CAMERA, "resIndex", 0, 2);

        bool("sunroofOverlay", "enabled", FILE_SUNROOF, "sunroof_gesture_overlay_enabled");
        integer("sunroofOverlay", "mode", FILE_SUNROOF, "sunroof_gesture_overlay_mode", 0, 2);
        bool("sunroofOverlay", "controlShade", FILE_SUNROOF, "sunroof_auto_control_shade");

        kind("split", "pkg1", FILE_SPLIT, "split_pkg1", Kind.PACKAGE, 255);
        kind("split", "pkg2", FILE_SPLIT, "split_pkg2", Kind.PACKAGE, 255);
        oneOf("split", "ratio", FILE_SPLIT, "split_ratio", "left_third", "half", "right_third");
        oneOf("split", "axis", FILE_SPLIT, "split_axis", "auto", "side", "stack");

        bool("vehicleModel", "autoDetect", FILE_MAIN, "vehicleModelUseAutoDetection");
        kind("vehicleModel", "package", FILE_MAIN, "vehicleModelMaterialPackage", Kind.PACKAGE, 255);
        kind("vehicleModel", "drawable", FILE_MAIN, "vehicleModelMaterialDrawable", Kind.TEXT, 100);
        kind("vehicleModel", "label", FILE_MAIN, "vehicleModelMaterialLabel", Kind.TEXT, 100);

        bool("dms", "enabled", FILE_MAIN, "dmsFaceRecognitionEnabled");

        // ---- Ana ekran: profilden bağımsız ----
        integer("home", "profile", FILE_PROFILE, "current", 1, PROFILES);
        String[] palette = new String[Profiles.INSTANCE.getPALETTE().length];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = String.valueOf(Profiles.INSTANCE.getPALETTE()[i]);
        }
        for (int p = 1; p <= PROFILES; p++) {
            kind("home", "profile" + p + "Name", FILE_PROFILE, "name_" + p, Kind.TEXT, 16); // ProfileNaming.MAX_NAME
            add(new Field("home", "profile" + p + "Color", FILE_PROFILE, "color_" + p, Kind.INT_SET, 0, 0, palette, 0, false));
        }
        oneOf("home", "carColor", FILE_LAUNCHER, "car_color", "grafit", "siyah", "beyaz", "gumus", "kirmizi", "mavi", "bambu", "beyaz_siyah", "teknoloji_gri", "golge_gri", "kirmizi_siyah", "kuzey_yesili", "kum_gri");
        oneOf("home", "carColorTiggo7", FILE_LAUNCHER, "car_color_tiggo", "grafit", "siyah", "beyaz", "gumus", "kirmizi", "mavi", "beyaz_siyah", "teknoloji_gri", "golge_gri", "kirmizi_siyah");
        oneOf("home", "carColorTiggo8", FILE_LAUNCHER, "car_color_tiggo8", "grafit", "siyah", "beyaz", "gumus", "kirmizi", "mavi", "bambu", "kuzey_yesili", "kum_gri");
        oneOf("home", "carColorJaecoo7", FILE_LAUNCHER, "car_color_jaecoo7", "grafit", "siyah", "beyaz", "gumus", "kirmizi", "mavi");
        bool("home", "tiggo8Model3d", FILE_LAUNCHER, "tiggo8_3d");
        bool("home", "tiggo7Model3d", FILE_LAUNCHER, "tiggo7_3d");
        bool("home", "headlightBeam", FILE_LAUNCHER, "headlight_beam");
        kind("home", "licensePlate", FILE_LAUNCHER, "license_plate_number", Kind.PLATE, 15);
        integer("home", "nightBackground", FILE_LAUNCHER, "night_background", 0, 3);
        // Elle seçilen araç ekranı (0 otomatik, 1 Tiggo 7, 2 Tiggo 8, 3 dikey): başka ekranlı araçta yanlış düzen kurar.
        integerScreen("home", "vehicleScreen", FILE_LAUNCHER, "vehicle_profile", 0, 3);
        bool("home", "carVertical", FILE_LAUNCHER, "car_vertical");
        bool("home", "climateWholeDegree", FILE_LAUNCHER, "climate_whole_degree");
        bool("home", "t7AirButtons", FILE_LAUNCHER, "t7_air_buttons");
        oneOf("home", "mapApp", FILE_NAV, "map_app", "google_maps", "yandex_maps", "yandex_navi");
        add(new Field("home", "sportDials", FILE_SPORT, "dials", Kind.KEY_LIST, 0, 4,
                new String[]{"z100", "g", "inst", "max", "avg", "time", "range", "clock"}, 100, false));
        bool("home", "btAutoConnect", FILE_BT_AUTO, "enabled");

        // ---- Ana ekran: sürücü profili başına (profil 1 eksiz, 2/3 "_p2"/"_p3") ----
        for (int p = 1; p <= PROFILES; p++) {
            String s = "profile" + p;
            String sfx = p == 1 ? "" : "_p" + p;
            oneOf(s, "theme", FILE_LAUNCHER, "theme_mode" + sfx, "auto", "day", "night");
            bool(s, "driveAccent", FILE_LAUNCHER, "drive_mode_theme" + sfx);
            oneOf(s, "cardStyle", FILE_LAUNCHER, "card_style" + sfx, "classic", "glass");
            oneOf(s, "glassGround", FILE_LAUNCHER, "glass_ground" + sfx, "drive", "colorful", "background");
            oneOf(s, "glassLevel", FILE_LAUNCHER, "glass_level" + sfx, "low", "medium", "high");
            bool(s, "sportMode", FILE_LAUNCHER, "sport_mode_experimental" + sfx);
            bool(s, "sportCloseOemDialog", FILE_LAUNCHER, "sport_close_oem_drive_dialog" + sfx);
            bool(s, "sportAmbient", FILE_LAUNCHER, "sport_ambient" + sfx);
            oneOf(s, "bottomBar", FILE_LAUNCHER, "bottom_bar" + sfx, "original", "ours", "hidden");
            bool(s, "bottomBarLegacyFullscreen", FILE_LAUNCHER, "fullscreen" + sfx); // eski "Tam ekran", bottom_bar yoksa okunur
            oneOf(s, "favoriteKey", FILE_LAUNCHER, "favorite_key" + sfx, "off", "yandex_navi", "yandex_maps");
            bool(s, "climateOemPanel", FILE_LAUNCHER, "climate_oem_panel_on_change" + sfx);
            bool(s, "mediaPhonePriority", FILE_LAUNCHER, "media_phone_priority" + sfx);
            bool(s, "callScreen", FILE_LAUNCHER, "phone_call_screen_launcher" + sfx);
            bool(s, "voiceKeyAssistant", FILE_LAUNCHER, "phone_voice_key_assistant" + sfx);
            bool(s, "showAssistant", FILE_LAUNCHER, "phone_show_assistant" + sfx);
            bool(s, "autoDriveLayout", FILE_DRIVE_LAYOUT, "auto_drive_layout" + sfx);
            oneOf(s, "mediaFlipFace", FILE_MEDIA_FLIP + sfx, "face", "media", "phone");
            add(new Field(s, "tileApps", FILE_TILE_APPS + sfx, null, Kind.PACKAGE_MAP, 0, 0, null, 0, false));
            String[][] screens = {{"Tiggo7", ""}, {"Tiggo8", "_t8"}, {"Portrait", "_pt"}};
            for (String[] v : screens) {
                kind(s, "park" + v[0], FILE_SAHNE + sfx + v[1], "sahne_park_v1", Kind.SAHNE, MAX_SAHNE_LEN);
                kind(s, "drive" + v[0], FILE_SAHNE + sfx + v[1], "sahne_drive_v1", Kind.SAHNE, MAX_SAHNE_LEN);
            }
        }
    }

    private AppBackup() {
    }

    // ---- dışa aktarma ---------------------------------------------------

    /** Yazılı tercihleri {@code app} bölümü olarak verir; hiçbiri yoksa yalnızca {@code screen} içerir. */
    public static JSONObject export(Env env) throws JSONException {
        JSONObject app = new JSONObject();
        app.put("screen", new JSONObject().put("w", env.screenWidth()).put("h", env.screenHeight()));
        for (Field f : fieldsFor(env)) {
            SharedPreferences sp = env.prefs(f.file);
            if (!present(sp, f)) {
                continue;
            }
            Object value;
            try {
                value = read(sp, f);
            } catch (ClassCastException e) {
                continue; // beklenmeyen türde yazılmış: yedeğe alma
            }
            // Geri yüklemede reddedilecek bir değer (ör. aralık dışı) tüm yedeği geri yüklenemez yapardı: yedeğe alma.
            if (value == null || validate(f, value) == null) {
                continue;
            }
            JSONObject section = app.optJSONObject(f.section);
            if (section == null) {
                section = new JSONObject();
                app.put(f.section, section);
            }
            section.put(f.name, value);
        }
        return app;
    }

    /** Tercih dosyasında bu alan yazılı mı (kutucuk uygulamalarında: geçerli en az bir yuva var mı). */
    private static boolean present(SharedPreferences sp, Field f) {
        if (sp == null) {
            return false;
        }
        if (f.kind == Kind.PACKAGE_MAP) {
            return readTileApps(sp).length() > 0;
        }
        return sp.contains(f.key);
    }

    /** Dosyadaki geçerli {@code yuva → paket} çiftleri; başka türde ya da biçimde yazılmış olanlar alınmaz. */
    private static JSONObject readTileApps(SharedPreferences sp) {
        JSONObject out = new JSONObject();
        Map<String, ?> all = sp.getAll();
        if (all == null) {
            return out;
        }
        for (Map.Entry<String, ?> e : new java.util.TreeMap<>(all).entrySet()) {
            Object v = e.getValue();
            if (out.length() < MAX_TILE_APPS && SLOT_ID.matcher(e.getKey()).matches() && v instanceof String
                    && ((String) v).length() <= 255 && PACKAGE.matcher((String) v).matches()) {
                try {
                    out.put(e.getKey(), v);
                } catch (JSONException ignored) {
                    // anahtar boş olamaz (SLOT_ID)
                }
            }
        }
        return out;
    }

    private static Object read(SharedPreferences sp, Field f) {
        switch (f.kind) {
            case PACKAGE_MAP:
                return readTileApps(sp);
            case BOOL:
                return sp.getBoolean(f.key, false);
            case INT:
            case INT_SET:
                return sp.getInt(f.key, 0);
            default:
                String s = sp.getString(f.key, null);
                return s == null || s.length() > (f.maxLen > 0 ? f.maxLen : 255) ? null : s;
        }
    }

    /** Yedeğe girebilecek ve araçta yazılı tercih sayısı. 0: araç hiç yapılandırılmamış (fabrika durumu). */
    public static int configuredCount(Env env) {
        int n = 0;
        for (Field f : fieldsFor(env)) {
            if (present(env.prefs(f.file), f)) {
                n++;
            }
        }
        return n;
    }

    // ---- geri yükleme ---------------------------------------------------

    /** Doğrulanmış geri yükleme: {@link #commit} yazar. {@code errors} boş değilse yazılmaz. */
    public static final class Plan {
        public final List<String> errors = new ArrayList<>();
        /** Bu araçta uygulanmayan alanlar ({@code launcher.swipeUp}, {@code launcher.quickApps[3]}, {@code screen}). */
        public final List<String> skipped = new ArrayList<>();
        private final List<Object[]> writes = new ArrayList<>(); // {Field, value}
        private Env env;
        private boolean touchesLauncher;

        public boolean ok() {
            return errors.isEmpty();
        }

        /** Doğrulanan alanları yazar. Tercih dosyası başına tek işlemde. */
        public void commit() {
            if (!errors.isEmpty()) {
                return;
            }
            Map<String, SharedPreferences.Editor> editors = new LinkedHashMap<>();
            for (Object[] w : writes) {
                Field f = (Field) w[0];
                if (FILE_CAMERA.equals(f.file) && env.applyCameraSetting(f.key, w[1])) {
                    continue;
                }
                SharedPreferences.Editor ed = editors.get(f.file);
                if (ed == null) {
                    ed = env.prefs(f.file).edit();
                    editors.put(f.file, ed);
                }
                Object v = w[1];
                if (v instanceof Map) {
                    for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                        ed.putString((String) e.getKey(), (String) e.getValue());
                    }
                } else if (v instanceof Boolean) {
                    ed.putBoolean(f.key, (Boolean) v);
                } else if (v instanceof Integer) {
                    ed.putInt(f.key, (Integer) v);
                } else {
                    ed.putString(f.key, (String) v);
                }
            }
            if (touchesLauncher) {
                // Açık launcher öne gelişinde yeniden kurulsun (düzenler imzaya girmez, sayaç girer).
                SharedPreferences.Editor ed = editors.get(FILE_LAUNCHER);
                if (ed == null) {
                    ed = env.prefs(FILE_LAUNCHER).edit();
                    editors.put(FILE_LAUNCHER, ed);
                }
                ed.putInt(KEY_LAYOUT_RESET_GEN, env.prefs(FILE_LAUNCHER).getInt(KEY_LAYOUT_RESET_GEN, 0) + 1);
            }
            for (SharedPreferences.Editor ed : editors.values()) {
                ed.commit();
            }
        }

        /** Geri yükleme ana ekran (launcher) tercihlerinden en az birini yazacak mı. */
        public boolean touchesLauncher() {
            return touchesLauncher;
        }
    }

    /** {@code app} bölümünü doğrular. Hatalar {@code app.bölüm.alan} biçiminde {@link Plan#errors}'a yazılır. */
    public static Plan plan(JSONObject app, Env env) {
        Plan plan = new Plan();
        plan.env = env;

        boolean sameScreen = false;
        Object screen = app.opt("screen");
        if (app.has("screen")) {
            if (screen instanceof JSONObject) {
                JSONObject s = (JSONObject) screen;
                int w = s.optInt("w", -1);
                int h = s.optInt("h", -1);
                if (w <= 0 || h <= 0 || !(s.opt("w") instanceof Integer) || !(s.opt("h") instanceof Integer)) {
                    plan.errors.add("app.screen");
                } else {
                    sameScreen = (w == env.screenWidth() && h == env.screenHeight())
                            || (w == env.screenHeight() && h == env.screenWidth());
                }
            } else {
                plan.errors.add("app.screen");
            }
        }

        boolean screenSkipped = false;
        List<String> packageSkipped = new ArrayList<>();
        Iterator<String> sections = app.keys();
        while (sections.hasNext()) {
            String sectionName = sections.next();
            if ("screen".equals(sectionName)) {
                continue;
            }
            if (!SECTIONS.containsKey(sectionName)) {
                // Daha yeni bir sürümün bölümü: bu sürüm tanımıyor, geri kalanı yine uygulanır.
                plan.skipped.add(sectionName);
                continue;
            }
            JSONObject section = app.optJSONObject(sectionName);
            if (section == null) {
                plan.errors.add("app." + sectionName);
                continue;
            }
            Iterator<String> names = section.keys();
            while (names.hasNext()) {
                String name = names.next();
                Field f = find(sectionName, name);
                if (f == null) {
                    plan.skipped.add(sectionName + "." + name); // daha yeni bir sürümün alanı
                    continue;
                }
                Object raw = section.opt(name);
                Object value = validate(f, raw);
                if (value == null) {
                    plan.errors.add("app." + f.path());
                    continue;
                }
                if (f.screenBound && !sameScreen) {
                    screenSkipped = true;
                    continue;
                }
                if (f.kind == Kind.PACKAGE) {
                    String pkg = (String) value;
                    if (!pkg.isEmpty() && !env.isInstalled(pkg)) {
                        plan.skipped.add(f.path());
                        packageSkipped.add(f.path());
                        continue;
                    }
                } else if (f.kind == Kind.LAUNCHER_ACTION) {
                    String v = (String) value;
                    if (!v.isEmpty() && !v.startsWith("action:") && !env.isInstalled(v)) {
                        plan.skipped.add(f.path());
                        continue;
                    }
                } else if (f.kind == Kind.PACKAGE_LIST) {
                    value = filterInstalled((String) value, f, env, plan.skipped);
                } else if (f.kind == Kind.PACKAGE_MAP) {
                    value = filterInstalledMap((JSONObject) value, f, env, plan.skipped);
                }
                plan.writes.add(new Object[]{f, value});
                if (f.launcher()) {
                    plan.touchesLauncher = true;
                }
            }
        }
        // Araç modeli bir bütündür: paketi uygulanmadıysa görsel ve etiketi de uygulanmaz.
        if (packageSkipped.contains("vehicleModel.package")) {
            for (int i = plan.writes.size() - 1; i >= 0; i--) {
                Field f = (Field) plan.writes.get(i)[0];
                if ("vehicleModel".equals(f.section) && ("drawable".equals(f.name) || "label".equals(f.name))) {
                    plan.skipped.add(f.path());
                    plan.writes.remove(i);
                }
            }
        }
        if (screenSkipped) {
            plan.skipped.add("screen");
        }
        java.util.Collections.sort(plan.skipped); // JSON anahtar sırasından bağımsız, öngörülebilir çıktı
        return plan;
    }

    private static Field find(String section, String name) {
        for (Field f : FIELDS) {
            if (f.section.equals(section) && f.name.equals(name)) {
                return f;
            }
        }
        return "projection".equals(section) ? profileStyle(name) : null;
    }

    /** Geçerliyse yazılacak değer (Boolean, Integer veya String); değilse null. */
    private static Object validate(Field f, Object raw) {
        switch (f.kind) {
            case BOOL:
                return raw instanceof Boolean ? raw : null;
            case INT:
                if (raw instanceof Integer || raw instanceof Long) {
                    long n = ((Number) raw).longValue();
                    return n >= f.min && n <= f.max ? (Object) (int) n : null;
                }
                return null;
            case INT_SET:
                if (raw instanceof Integer || raw instanceof Long) {
                    String s = String.valueOf(((Number) raw).longValue());
                    for (String ok : f.values) {
                        if (ok.equals(s)) {
                            return Integer.parseInt(s);
                        }
                    }
                }
                return null;
            case ENUM:
                if (raw instanceof String) {
                    for (String ok : f.values) {
                        if (ok.equals(raw)) {
                            return raw;
                        }
                    }
                }
                return null;
            case PACKAGE:
                return raw instanceof String && ((String) raw).length() <= f.maxLen
                        && (((String) raw).isEmpty() || PACKAGE.matcher((String) raw).matches()) ? raw : null;
            case LAUNCHER_ACTION:
                return raw instanceof String && ((String) raw).length() <= f.maxLen
                        && (((String) raw).isEmpty() || ACTION.matcher((String) raw).matches()
                        || PACKAGE.matcher((String) raw).matches()) ? raw : null;
            case PLATE:
                if (!(raw instanceof String) || ((String) raw).length() > f.maxLen) return null;
                return ((String) raw).isEmpty() ? "" : TurkishPlateFormat.normalizeOrNull((String) raw);
            case TEXT:
                return raw instanceof String && ((String) raw).length() <= f.maxLen && cleanText((String) raw)
                        && (!"drawable".equals(f.name) || IDENT.matcher((String) raw).matches())
                        ? raw : null;
            case PACKAGE_LIST:
                return raw instanceof String && ((String) raw).length() <= f.maxLen && validSlots((String) raw) ? raw : null;
            case INT_LIST:
                return raw instanceof String && (((String) raw).isEmpty() || BANDS.matcher((String) raw).matches())
                        && ((String) raw).length() <= f.maxLen ? raw : null;
            case SAHNE:
                // Bilinmeyen pencere türü yuvayı boşaltır (decode), biçim bozuksa null: daha yeni sürümün türü reddedilmez.
                return raw instanceof String && ((String) raw).length() <= f.maxLen && cleanText((String) raw)
                        && SahneSlots.INSTANCE.decode((String) raw) != null ? raw : null;
            case PACKAGE_MAP:
                return raw instanceof JSONObject && validTileApps((JSONObject) raw) ? raw : null;
            case KEY_LIST:
                return raw instanceof String && ((String) raw).length() <= f.maxLen && validKeyList((String) raw, f) ? raw : null;
            default:
                return null;
        }
    }

    /** Satır sonu ve sekme dışında denetim karakteri taşımayan metin. */
    private static boolean cleanText(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 0x20 && c != '\n' && c != '\t') {
                return false;
            }
        }
        return true;
    }

    private static boolean validSlots(String raw) {
        String[] slots = raw.split("\\|", -1);
        if (slots.length > MAX_QUICK_SLOTS) {
            return false;
        }
        for (String s : slots) {
            if (!s.isEmpty() && (s.length() > 255 || !PACKAGE.matcher(s).matches())) {
                return false;
            }
        }
        return true;
    }

    private static boolean validTileApps(JSONObject map) {
        if (map.length() > MAX_TILE_APPS) {
            return false;
        }
        Iterator<String> ids = map.keys();
        while (ids.hasNext()) {
            String id = ids.next();
            Object v = map.opt(id);
            if (!SLOT_ID.matcher(id).matches() || !(v instanceof String) || ((String) v).length() > 255
                    || !PACKAGE.matcher((String) v).matches()) {
                return false;
            }
        }
        return true;
    }

    private static boolean validKeyList(String raw, Field f) {
        String[] keys = raw.split(",", -1);
        if (keys.length > f.max) {
            return false;
        }
        List<String> seen = new ArrayList<>();
        for (String k : keys) {
            if (seen.contains(k) || !java.util.Arrays.asList(f.values).contains(k)) {
                return false;
            }
            seen.add(k);
        }
        return true;
    }

    /** Yüklü olmayan paketin yuvasını atlar ({@code profile1.tileApps.app_2}); kalanlar sıralı bir eşlem olarak döner. */
    private static Map<String, String> filterInstalledMap(JSONObject map, Field f, Env env, List<String> skipped) {
        Map<String, String> out = new java.util.TreeMap<>();
        Iterator<String> ids = map.keys();
        while (ids.hasNext()) {
            String id = ids.next();
            String pkg = map.optString(id);
            if (env.isInstalled(pkg)) {
                out.put(id, pkg);
            } else {
                skipped.add(f.path() + "." + id);
            }
        }
        return out;
    }

    /** Yüklü olmayan paketin yuvasını boşaltır (yuva sırası bozulmaz); atlananları bildirir. */
    private static String filterInstalled(String raw, Field f, Env env, List<String> skipped) {
        String[] slots = raw.split("\\|", -1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < slots.length; i++) {
            String s = slots[i];
            if (!s.isEmpty() && !env.isInstalled(s)) {
                skipped.add(f.path() + "[" + i + "]");
                s = "";
            }
            if (i > 0) {
                out.append('|');
            }
            out.append(s);
        }
        return out.toString();
    }
}

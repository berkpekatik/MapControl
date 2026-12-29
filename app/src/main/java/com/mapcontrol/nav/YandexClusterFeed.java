package com.mapcontrol.nav;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.mapcontrol.launcher.NavManeuver;

import java.util.Calendar;
import java.util.Locale;
import java.util.SimpleTimeZone;

/**
 * Yandex'in gösterge ekranından (yamalı Yandex'teki {@code com.mapcontrol.cluster.ClusterActivity}) gelen rehberlik.
 * Ekran okuma ({@link YandexNavScraper}) yalnızca Yandex ana ekranda görünürken çalışır; Yandex aşağı alınınca
 * kart boşalıyordu. Gösterge oturumunun şablonu ise Yandex arka plandayken de saniyede bir güncellenir; yamalı
 * Yandex onu bu yayınla gönderir. Değerler ham gelir (sayı + birim kodu), burada kartın ve HUD'un beklediği metne
 * ("420 m", "2,1 km", "14:52", "10 dk") çevrilir.
 */
public final class YandexClusterFeed {

    public static final String ACTION = "com.mapcontrol.cluster.action.NAV";

    static final String EXTRA_VERSION = "version";
    static final String EXTRA_MANEUVER_TYPE = "maneuver_type";
    static final String EXTRA_ACTIVE = "active";
    static final String EXTRA_ROUNDABOUT_EXIT = "roundabout_exit";
    static final String EXTRA_STEP_DISTANCE = "step_distance";
    static final String EXTRA_STEP_DISTANCE_UNIT = "step_distance_unit";
    static final String EXTRA_STREET = "street";
    static final String EXTRA_REMAINING_DISTANCE = "remaining_distance";
    static final String EXTRA_REMAINING_DISTANCE_UNIT = "remaining_distance_unit";
    static final String EXTRA_REMAINING_SECONDS = "remaining_seconds";
    static final String EXTRA_ARRIVAL_MILLIS = "arrival_millis";
    static final String EXTRA_ARRIVAL_ZONE_OFFSET = "arrival_zone_offset_seconds";

    /**
     * Yayın yaklaşık saniyede bir gelir; bu süre içinde yenisi gelmezse (gösterge kapandı, Yandex durdu)
     * yayın yok sayılır ve ekran okumaya dönülür.
     */
    static final long FRESH_MS = 5000L;

    // androidx.car.app.model.Distance birim kodları.
    private static final int UNIT_METERS = 1;
    private static final int UNIT_KILOMETERS = 2;
    private static final int UNIT_KILOMETERS_P1 = 3;
    private static final int UNIT_MILES = 4;
    private static final int UNIT_MILES_P1 = 5;
    private static final int UNIT_FEET = 6;
    private static final int UNIT_YARDS = 7;

    /** Mesafe, yön ve alınma zamanı tek yayından gelir. Ok stabilizasyonla sonraki adıma taşınmaz. */
    public static final class Frame {
        public final YandexNavSnapshot snapshot;
        @Nullable final NavManeuver turn;
        final long receivedAt;

        Frame(YandexNavSnapshot snapshot, @Nullable NavManeuver turn, long receivedAt) {
            this.snapshot = snapshot;
            this.turn = turn;
            this.receivedAt = receivedAt;
        }

        long remainingMs(long now) {
            long age = now - receivedAt;
            return age >= 0 && age < FRESH_MS ? FRESH_MS - age : 0L;
        }
    }

    @Nullable private static volatile Frame latest;

    private YandexClusterFeed() {
    }

    @Nullable
    public static Frame fresh(long nowElapsedMs) {
        Frame frame = latest;
        return frame != null && frame.remainingMs(nowElapsedMs) > 0 ? frame : null;
    }

    public static void clear() {
        latest = null;
    }

    // androidx.car.app.navigation.model.Maneuver. Çıkış numarası tek başına kavşak açısını vermez.
    @Nullable
    static NavManeuver turnForType(int type) {
        switch (type) {
            case 3: case 5: case 13: case 25: return NavManeuver.SLIGHT_LEFT;
            case 4: case 6: case 14: case 26: return NavManeuver.SLIGHT_RIGHT;
            case 7: case 15: return NavManeuver.LEFT;
            case 8: case 16: return NavManeuver.RIGHT;
            case 9: case 17: return NavManeuver.HARD_LEFT;
            case 10: case 18: return NavManeuver.HARD_RIGHT;
            case 11: case 19: return NavManeuver.UTURN_LEFT;
            case 12: case 20: return NavManeuver.UTURN_RIGHT;
            case 21: case 23: return NavManeuver.EXIT_LEFT;
            case 22: case 24: return NavManeuver.EXIT_RIGHT;
            case 36: return NavManeuver.STRAIGHT;
            default: return null;
        }
    }

    static Frame frameFromIntent(Intent intent, Locale locale, long now) {
        YandexNavSnapshot snapshot = fromIntent(intent, locale);
        NavManeuver turn = null;
        if (snapshot.guidanceActive && intent.getIntExtra(EXTRA_VERSION, 0) == 1) {
            int type = intent.getIntExtra(EXTRA_MANEUVER_TYPE, 0);
            // UNKNOWN yalnızca cam kartın eksik veri simgesi. Desteklenmeyen bir kod buna çevrilmez.
            turn = type == 0 ? NavManeuver.UNKNOWN : turnForType(type);
        }
        return new Frame(snapshot, turn, now);
    }

    /** Alıcıyı kaydeder; her yayından sonra {@code onUpdate} ana iş parçacığında çağrılır. */
    public static BroadcastReceiver register(Context context, Runnable onUpdate) {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent intent) {
                latest = frameFromIntent(intent, Locale.getDefault(), SystemClock.elapsedRealtime());
                onUpdate.run();
            }
        };
        IntentFilter filter = new IntentFilter(ACTION);
        // Yayını başka bir uygulama (Yandex) gönderir.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        return receiver;
    }

    public static void unregister(Context context, @Nullable BroadcastReceiver receiver) {
        clear();
        if (receiver == null) {
            return;
        }
        try {
            context.unregisterReceiver(receiver);
        } catch (IllegalArgumentException ignored) {
            // zaten kaldırılmış
        }
    }

    static YandexNavSnapshot fromIntent(@Nullable Intent intent, Locale locale) {
        if (intent == null || !intent.getBooleanExtra(EXTRA_ACTIVE, false)) {
            return YandexNavSnapshot.inactive();
        }
        return snapshotOf(
                intIfPresent(intent, EXTRA_ROUNDABOUT_EXIT),
                doubleIfPresent(intent, EXTRA_STEP_DISTANCE),
                intIfPresent(intent, EXTRA_STEP_DISTANCE_UNIT),
                intent.getStringExtra(EXTRA_STREET),
                doubleIfPresent(intent, EXTRA_REMAINING_DISTANCE),
                intIfPresent(intent, EXTRA_REMAINING_DISTANCE_UNIT),
                intent.hasExtra(EXTRA_REMAINING_SECONDS) ? intent.getLongExtra(EXTRA_REMAINING_SECONDS, 0L) : null,
                intent.hasExtra(EXTRA_ARRIVAL_MILLIS) ? intent.getLongExtra(EXTRA_ARRIVAL_MILLIS, 0L) : null,
                intIfPresent(intent, EXTRA_ARRIVAL_ZONE_OFFSET),
                locale);
    }

    /** Ham değerlerden kart anlık durumu (Android'e bağlı değil; JVM'de sınanır). */
    static YandexNavSnapshot snapshotOf(
            @Nullable Integer roundaboutExit,
            @Nullable Double stepDistance,
            @Nullable Integer stepUnit,
            @Nullable String street,
            @Nullable Double remainingDistance,
            @Nullable Integer remainingUnit,
            @Nullable Long remainingSeconds,
            @Nullable Long arrivalMillis,
            @Nullable Integer arrivalZoneOffsetSeconds,
            Locale locale) {
        String maneuverDistance = number(stepDistance, stepUnit, locale);
        String maneuverUnit = maneuverDistance == null ? null : unitLabel(stepUnit);
        String remaining = number(remainingDistance, remainingUnit, locale);
        String etaDistance = remaining == null ? null : remaining + " " + unitLabel(remainingUnit);
        String nextStreet = street == null || street.trim().isEmpty() ? null : street.trim();
        return new YandexNavSnapshot(
                true,
                maneuverDistance,
                maneuverUnit,
                nextStreet,
                etaDistance,
                clock(arrivalMillis, arrivalZoneOffsetSeconds),
                duration(remainingSeconds, locale),
                null,
                null,
                null,
                roundaboutExit != null && roundaboutExit > 0 ? roundaboutExit : null);
    }

    @Nullable
    private static String number(@Nullable Double value, @Nullable Integer unit, Locale locale) {
        if (value == null || unit == null || value.isNaN() || value.isInfinite() || value < 0
                || unitLabel(unit) == null) {
            return null;
        }
        if (unit == UNIT_METERS || unit == UNIT_FEET || unit == UNIT_YARDS) {
            return String.valueOf(Math.round(value));
        }
        boolean oneDecimal = unit == UNIT_KILOMETERS_P1 || unit == UNIT_MILES_P1 || value != Math.rint(value);
        return oneDecimal ? String.format(locale, "%.1f", value) : String.valueOf(Math.round(value));
    }

    @Nullable
    private static String unitLabel(@Nullable Integer unit) {
        if (unit == null) {
            return null;
        }
        switch (unit) {
            case UNIT_METERS:
                return "m";
            case UNIT_KILOMETERS:
            case UNIT_KILOMETERS_P1:
                return "km";
            case UNIT_MILES:
            case UNIT_MILES_P1:
                return "mi";
            case UNIT_FEET:
                return "ft";
            case UNIT_YARDS:
                return "yd";
            default:
                return null;
        }
    }

    /** Varış saati, Yandex'in gönderdiği saat diliminde: "14:52". */
    @Nullable
    private static String clock(@Nullable Long millis, @Nullable Integer zoneOffsetSeconds) {
        if (millis == null || millis <= 0) {
            return null;
        }
        int offsetMs = zoneOffsetSeconds == null ? 0 : zoneOffsetSeconds * 1000;
        Calendar calendar = Calendar.getInstance(new SimpleTimeZone(offsetMs, "nav"), Locale.ROOT);
        calendar.setTimeInMillis(millis);
        return String.format(Locale.ROOT, "%02d:%02d",
                calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE));
    }

    /** Kalan süre, NavParse.parseMinutes'in tanıdığı biçimde: "10 dk", "1 sa 12 dk", "1 h 12 min". */
    @Nullable
    private static String duration(@Nullable Long seconds, Locale locale) {
        if (seconds == null || seconds < 0) {
            return null;
        }
        long minutes = Math.max(seconds > 0 ? 1 : 0, Math.round(seconds / 60.0));
        String lang = locale.getLanguage();
        String h = "tr".equals(lang) ? "sa" : "ru".equals(lang) ? "ч" : "h";
        String m = "tr".equals(lang) ? "dk" : "ru".equals(lang) ? "мин" : "min";
        if (minutes < 60) {
            return minutes + " " + m;
        }
        long rest = minutes % 60;
        return (minutes / 60) + " " + h + (rest == 0 ? "" : " " + rest + " " + m);
    }

    @Nullable
    private static Integer intIfPresent(Intent intent, String key) {
        return intent.hasExtra(key) ? intent.getIntExtra(key, 0) : null;
    }

    @Nullable
    private static Double doubleIfPresent(Intent intent, String key) {
        return intent.hasExtra(key) ? intent.getDoubleExtra(key, 0.0) : null;
    }
}

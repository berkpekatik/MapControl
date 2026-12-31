package com.mapcontrol.util;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Başka bir uygulamanın görev kimliğini sistemin olay günlüğünden ({@code logcat -b events}, READ_LOGS) bulur.
 *
 * <p>Neden: Android 11'de açılış sınırları ({@code setLaunchBounds}) yalnız YENİ görevde uygulanır. Yandex'in harita
 * etkinliği singleTask: uygulama önceden serbest pencerede açıldıysa eski görev eski yerinde öne gelir (7 Kasım aracı:
 * #1000215 ekranın ortasında). Yeni görev zorlanamaz (MULTIPLE_TASK/belge bayrakları singleTask'ta yok sayılır) ve başka
 * uygulamanın görevini kapatmak/boyutlandırmak yetki ister. {@code ActivityManager.moveTaskToFront(id, 0, seçenekler)}
 * ise yalnız normal REORDER_TASKS izni ister ve serbest pencerede seçeneklerdeki sınırları göreve uygular; bunun için
 * görev kimliği gerekir, o da yalnız olay günlüğünde var ({@code getRunningTasks} başka uygulamayı göstermez).
 *
 * <p>Satır biçimi (Android 11): {@code ... I wm_resume_activity: [0,126535323,1071,ru.yandex.yandexmaps/.SplashScreen]}
 * — alanlar kullanıcı, belirteç, görev kimliği, bileşen. {@code wm_new_intent}, {@code wm_create_activity},
 * {@code wm_restart_activity} aynı ilk dört alanı taşır.
 */
public final class SplitTaskFinder {

    /** Görev kimliğini 3. alanda, bileşeni 4. alanda taşıyan olay etiketleri. */
    static final String[] TAGS = {"wm_resume_activity", "wm_new_intent", "wm_create_activity", "wm_restart_activity"};

    private SplitTaskFinder() {
    }

    /** Görev açılışları ve kapanışları. Kapanan Yandex penceresi yeni ölçüleri ancak yeni görevde alır. */
    @NonNull
    public static String[] logcatArgs() {
        String[] args = new String[6 + TAGS.length];
        args[0] = "logcat";
        args[1] = "-b";
        args[2] = "events";
        args[3] = "-d";
        args[4] = "-s";
        System.arraycopy(TAGS, 0, args, 5, TAGS.length);
        args[args.length - 1] = "wm_task_removed";
        return args;
    }

    /**
     * Günlükte [pkg] paketine ait en son olayın görev kimliği; yoksa -1. Satırlar eskiden yeniye sıralıdır.
     */
    public static int lastTaskId(@Nullable String log, @NonNull String pkg) {
        return lastTaskId(log, pkg, false);
    }

    /** Günlükte [pkg]'nin göstergedeki harita etkinliğinin ({@link AppLaunchHelper#clusterActivityFor}) son görev kimliği; yoksa -1. */
    public static int lastClusterTaskId(@Nullable String log, @NonNull String pkg) {
        return AppLaunchHelper.clusterActivityFor(pkg) == null ? -1 : lastTaskId(log, pkg, true);
    }

    private static int lastTaskId(@Nullable String log, @NonNull String pkg, boolean cluster) {
        if (log == null || log.isEmpty() || pkg.isEmpty()) {
            return -1;
        }
        int found = -1;
        for (String line : log.split("\n")) {
            if (cluster && found > 0 && line.contains("wm_task_removed")) {
                int start = line.indexOf('[', line.indexOf("wm_task_removed"));
                if (start >= 0 && line.startsWith("[" + found + ",", start)) found = -1;
                continue;
            }
            int id = taskIdOf(line, pkg, cluster);
            if (id >= 0) {
                found = id;
            }
        }
        return found;
    }

    /** {@link #displayHeader}: satır ekran başlığı değil. */
    static final int NO_DISPLAY = -1;

    /** {@code dumpsys} argümanları: ekran ekran etkinlik yığınları (DUMP izni). */
    @NonNull
    public static String[] activitiesDumpArgs() {
        return new String[]{"dumpsys", "activity", "activities"};
    }

    /**
     * [pkg]'nin ana ekran (0) dışındaki bir ekranda etkinliği var mı ({@code dumpsys activity activities} çıktısından).
     * Gösterge ekranına yansıtılan Google Maps ({@code EmbeddedClusterActivity}) ana ekrandaki haritayla aynı süreçtedir;
     * bölme için süreç düşürülürse gösterge yansıtması da kapanır.
     *
     * <p>Biçim (Android 11): {@code Display #2 (activities from top to bottom):} başlığı, altında
     * {@code * Hist #0: ActivityRecord{1a2b u0 pkg/cls t1866}} satırları. Yalnız {@code Hist} satırları sayılır: dökümün
     * sonundaki genel {@code ResumedActivity:}/{@code mFocusedApp=} satırları son başlığın ekranına ait değildir.
     */
    public static boolean onSecondaryDisplay(@Nullable String dump, @NonNull String pkg) {
        if (dump == null || dump.isEmpty() || pkg.isEmpty()) {
            return false;
        }
        int display = NO_DISPLAY;
        for (String line : dump.split("\n")) {
            int d = displayHeader(line);
            if (d != NO_DISPLAY) {
                display = d;
                continue;
            }
            if (display > 0 && line.contains("Hist #") && line.contains("ActivityRecord{") && line.contains(" " + pkg + "/")) {
                return true;
            }
        }
        return false;
    }

    /** Dökümde ({@link #onSecondaryDisplay} ile aynı biçim) [pkg]'nin göstergedeki harita etkinliğinin görevi; yoksa -1. */
    public static int openClusterTaskId(@Nullable String dump, @NonNull String pkg) {
        String activity = AppLaunchHelper.clusterActivityFor(pkg);
        if (dump == null || activity == null) {
            return -1;
        }
        String record = " " + pkg + "/" + activity + " t";
        for (String line : dump.split("\n")) {
            int at = line.contains("Hist #") ? line.indexOf(record) : -1;
            if (at < 0) {
                continue;
            }
            int start = at + record.length();
            int end = start;
            while (end < line.length() && Character.isDigit(line.charAt(end))) {
                end++;
            }
            if (end > start) {
                try {
                    return Integer.parseInt(line.substring(start, end));
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
        }
        return -1;
    }

    /** {@code Display #N} başlığındaki N; başlık değilse {@link #NO_DISPLAY}. */
    static int displayHeader(@NonNull String line) {
        String t = line.trim();
        if (!t.startsWith("Display #")) {
            return NO_DISPLAY;
        }
        int start = "Display #".length();
        int end = start;
        while (end < t.length() && Character.isDigit(t.charAt(end))) {
            end++;
        }
        if (end == start) {
            return NO_DISPLAY;
        }
        try {
            return Integer.parseInt(t.substring(start, end));
        } catch (NumberFormatException e) {
            return NO_DISPLAY;
        }
    }

    /** Tek satırdan görev kimliği (etiket, paket ve [cluster]: gösterge etkinliği mi uyuyorsa); yoksa -1. */
    private static int taskIdOf(@NonNull String line, @NonNull String pkg, boolean cluster) {
        boolean tagged = false;
        for (String tag : TAGS) {
            if (line.contains(tag + ":") || line.contains(tag + "(")) {
                tagged = true;
                break;
            }
        }
        if (!tagged) {
            return -1;
        }
        int open = line.lastIndexOf('[');
        int close = line.lastIndexOf(']');
        if (open < 0 || close <= open) {
            return -1;
        }
        String[] f = line.substring(open + 1, close).split(",", -1);
        if (f.length < 4) {
            return -1;
        }
        String component = f[3].trim();
        if (!component.startsWith(pkg + "/")) {
            return -1;
        }
        // Gösterge ekranındaki harita görevi aynı pakettedir; seçilirse bölme / tam ekran onu orta ekrana taşır.
        // Paketin kendi gösterge etkinliğiyle eşleşir; başka paketteki aynı adlı sınıf elenmez.
        String clusterActivity = AppLaunchHelper.clusterActivityFor(pkg);
        if (cluster != (clusterActivity != null && component.equals(pkg + "/" + clusterActivity))) {
            return -1;
        }
        try {
            int id = Integer.parseInt(f[2].trim());
            return id > 0 ? id : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}

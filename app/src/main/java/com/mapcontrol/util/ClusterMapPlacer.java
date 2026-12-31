package com.mapcontrol.util;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;

import com.mapcontrol.api.KadranGauge;
import com.mapcontrol.manager.ClusterDisplayManager;
import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;
import com.mapcontrol.nav.GoogleMapsClusterNavOverlay;
import com.mapcontrol.nav.YandexClusterNavOverlay;

import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Göstergedeki haritayı etkin kadranın açıklığına göre yerleştirir ({@link ClusterMapWindow}).
 *
 * <p>Açıklık bilinmiyorsa harita bugüne kadarki gibi tam ekran açılır ve taşınmaz. Yalnız göstergede kendi etkinliği olan haritalarda
 * çalışır: Google Haritalar ve yamalı Yandex Haritalar.
 *
 * <p>Yandex yalnız AÇILIRKEN pencereye alınır. Açıkken penceresinin boyu değişirse eski yüzeyini bırakmadan yenisine bağlanmaya
 * çalışır; kararır ya da orta ekrandaki navigasyonla birlikte çöker ({@code eglCreateWindowSurface}, öykünücü, 30 Aralık 2026).
 * Pencerede açıkken yeniden başlatma komutu da boyu değiştirir (sistem pencere başlığını o an ekler), o yüzden yalnız öne alınır.
 */
public final class ClusterMapPlacer {

    private static final String TAG = "ClusterMap";
    private static final String PREFS = "cluster_map_window";
    /** Açılıştan sonra görevin yerleşmesi için beklenen süre. */
    private static final long SETTLE_MS = 700L;
    /** İkinci yerleştirme: ilki pencere modunu değiştirir ama sınırı tutmayabilir ({@link SplitScreenLauncher} ile aynı). */
    private static final long PLACE_AGAIN_MS = 250L;
    /** Kadran'ın cevabı en çok bu kadar beklenir; gelmezse harita tam ekran açılır. */
    private static final long READ_TIMEOUT_MS = 3000L;

    /** Okuma, açılış ve taşıma sırayla yapılır. */
    private static final ExecutorService IO = worker("cluster-map");
    /** Kadran takılırsa yalnız bu iş parçacığı bekler. */
    private static final ExecutorService READER = worker("cluster-map-read");
    /** Yeni açılış ya da kapatma, bekleyen yerleştirmeyi geçersiz kılar. */
    private static final AtomicInteger session = new AtomicInteger();
    /** Açık alan (9 veya 10). Kapanınca yenileme haritayı taşımaz. */
    private static volatile DisplayArea openArea;
    private static volatile String openPackage;
    private static DisplayArea preparedArea;
    private static volatile ClusterLayoutProfile profile = new ClusterLayoutProfile(DisplayArea.DEFAULT, null);
    /** Tek pencere için geçici seçim. Yandex aynı alanı yeniden açtığında da kullanılabilmeli. */
    private static volatile TemporaryWindow temporary;

    static final class TemporaryWindow {
        final String pkg;
        final String layout;
        final int width, height;
        private final int[] box;

        TemporaryWindow(String pkg, ClusterLayoutProfile profile, int width, int height, int[] box) {
            this.pkg = pkg;
            this.layout = profile.suffix();
            this.width = width;
            this.height = height;
            this.box = box.clone();
        }

        int[] forDisplay(String pkg, ClusterLayoutProfile profile, int width, int height) {
            return this.pkg.equals(pkg) && layout.equals(profile.suffix()) && this.width == width && this.height == height
                    ? box.clone() : null;
        }
    }
    // Yalnız IO içinde kullanılır.
    private static ClusterLayoutProfile preparedProfile;
    private static boolean freeform;
    /** Açılıştan önce göstergede duran harita görevi; yoksa -1. */
    private static int openTask = -1;

    private ClusterMapPlacer() {
    }

    public static ClusterLayoutProfile profile(Context context) {
        ClusterLayoutProfile active = profile;
        return ClusterDisplayManager.availableArea(context, active.area) == active.area
                ? active : new ClusterLayoutProfile(DisplayArea.DEFAULT, null);
    }

    /** Alan seçimi VDBus'a gönderildikten sonra hazırlanmış profili kartlara uygular. */
    public static void activate(Context context, DisplayArea area) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            if (preparedArea == area && ClusterNavigationState.getArea() == area) publish(app);
        });
    }

    private static void publish(Context app) {
        if (profile.suffix().equals(preparedProfile.suffix())) return;
        profile = preparedProfile;
        com.mapcontrol.nav.ThemeNavManager.get(app).onProfileChanged();
        GoogleMapsClusterNavOverlay.getInstance(app).restyle();
        YandexClusterNavOverlay.getInstance(app).restyle();
    }

    /** Hizmet sonradan başlarsa ekrandaki haritanın alanına ve göreve dokunma. */
    public static void warmUp(Context context) {
        final Context app = context.getApplicationContext();
        IO.execute(() -> {
            if (preparedArea == null) read(app, DisplayArea.DEFAULT);
        });
    }

    /** Gösterge açılmaya başlarken: etkin kadranın açıklığını ve haritanın zaten açık olup olmadığını arka planda okur. */
    public static void prepare(Context context, String pkg, DisplayArea area) {
        session.incrementAndGet();
        openArea = null;
        final Context app = context.getApplicationContext();
        IO.execute(() -> {
            openTask = pkg == null ? -1 : SplitScreenLauncher.findClusterTaskId(pkg);
            read(app, area);
            if (temporary != null && (!temporary.pkg.equals(pkg) || !temporary.layout.equals(preparedProfile.suffix())))
                temporary = null;
        });
    }

    /** Göstergeye gönderilen alanın kendi koordinatlarıyla açar. */
    public static void launch(Context context, String pkg, int displayId, int flags, DisplayArea area) {
        final Context app = context.getApplicationContext();
        final int mine = session.incrementAndGet();
        openPackage = pkg;
        openArea = area;
        IO.execute(() -> {
            if (mine != session.get()) {
                return;
            }
            // Açılış sınırını yalnız yeni görev alır; zaten açık olan eski yerinde öne gelir, sonra taşınır.
            boolean open = openTask > 0;
            int[] wanted = wantedBox(app, pkg, displayId, area);
            if (open && AppLaunchHelper.YANDEX_MAPS_PACKAGE.equals(pkg) && AppLaunchHelper.hasOwnClusterScreen(app, pkg)) {
                // Boyut bilgisi vermeden öne al. Önceki pencere elle ayarlanmış olsa da sınırlarını saklamak gerekmez.
                try {
                    app.getSystemService(ActivityManager.class).moveTaskToFront(openTask, 0);
                } catch (RuntimeException e) {
                    Log.w(TAG, "cannot bring Yandex task to front", e);
                }
                return;
            }
            int[] box = open ? null : wanted;
            AppLaunchHelper.launchAppOnDisplay(app, pkg, displayId, flags, toRect(box));
            if (AppLaunchHelper.clusterActivityFor(pkg) == null) {
                return;
            }
            if (!open) {
                save(app, pkg, box);
                return;
            }
            sleep(SETTLE_MS);
            if (mine == session.get()) {
                moveIfNeeded(app, pkg, displayId, wanted);
            }
        });
    }

    /** Gösterge kapandı: harita yerinde bırakılır, sonraki açılış yerini düzeltir. */
    public static void closed(Context context) {
        session.incrementAndGet();
        openArea = null;
        ClusterNavigationState.setArea(DisplayArea.DEFAULT);
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            if (preparedArea == DisplayArea.MINI_MAP) read(app, DisplayArea.DEFAULT);
        });
    }

    /** Kadran değişti: açık haritayı yeni yerine taşır. */
    public static void refresh(Context context, String pkg) {
        final Context app = context.getApplicationContext();
        final int mine = session.get();
        IO.execute(() -> {
            // Aynı açıklığa sahip iki tema arasında da elle ayarlanan pencere taşınmaz.
            temporary = null;
            // Kadran açılış ile launch arasında değişirse hazırlanan alanı tazele.
            DisplayArea area = preparedArea;
            if (area == null) return;
            read(app, area);
            if (mine == session.get() && area == openArea && pkg != null && pkg.equals(openPackage)
                    && AppLaunchHelper.hasOwnClusterScreen(app, pkg)) {
                int displayId = AppLaunchHelper.getClusterDisplayId(app);
                moveIfNeeded(app, pkg, displayId, wantedBox(app, pkg, displayId, area));
            }
        });
    }

    private static void moveIfNeeded(Context app, String pkg, int displayId, int[] wanted) {
        if (!canMoveWhileOpen(pkg)) {
            Log.i(TAG, pkg + " keeps its bounds until a new task starts");
            return;
        }
        if (format(wanted).equals(prefs(app).getString(pkg, null))) return;
        place(app, pkg, displayId, wanted);
    }

    static boolean canMoveWhileOpen(String pkg) {
        return AppLaunchHelper.GOOGLE_MAPS_PACKAGE.equals(pkg);
    }

    /**
     * Yandex haritayı pencerenin yüksekliğine göre ölçekler: kısa pencerede daha geniş alan görünür. Google'ın ölçeği pencereyle
     * değişmez; kısalırsa yalnız ok aşağı kayar ve altındaki sokak adı kadranın altında kalır (öykünücü, 30 Aralık 2026).
     */
    static boolean zoomsOutWhenShorter(String pkg) {
        return AppLaunchHelper.YANDEX_MAPS_PACKAGE.equals(pkg);
    }

    /** "sol,üst,sağ,alt"; tam ekran için boş. */
    static String format(int[] box) {
        return box == null ? "" : Arrays.toString(box).replaceAll("[\\[\\] ]", "");
    }

    public static int[] temporaryBox(String pkg, ClusterLayoutProfile layout, DisplayMetrics m) {
        TemporaryWindow window = temporary;
        return window == null ? null : window.forDisplay(pkg, layout, m.widthPixels, m.heightPixels);
    }

    /** null otomatik yerleşime döner. Taslak açıkken alan, ekran veya tema değiştiyse eski ölçüleri kullanma. */
    public static void applyWindow(Context context, String pkg, ClusterLayoutProfile layout,
                                   int width, int height, int[] box, Consumer<Boolean> result) {
        Context app = context.getApplicationContext();
        int mine = session.get();
        TemporaryWindow next = box == null ? null : new TemporaryWindow(pkg, layout, width, height, box);
        IO.execute(() -> {
            boolean applied = tryApplyWindow(app, pkg, layout, width, height, next, mine);
            app.getMainExecutor().execute(() -> result.accept(applied));
        });
    }

    private static boolean tryApplyWindow(Context app, String pkg, ClusterLayoutProfile layout,
                                          int width, int height, TemporaryWindow next, int mine) {
        if (mine != session.get() || layout.area != openArea || !pkg.equals(openPackage)
                || ClusterDisplayManager.availableArea(app, layout.area) != layout.area
                || !Arrays.equals(layout.opening(), queryOpening(app, layout.area))) return false;
        int displayId = AppLaunchHelper.getClusterDisplayId(app);
        DisplayMetrics m = metrics(app, displayId);
        if (m == null || m.widthPixels != width || m.heightPixels != height || layout.box(pkg, m) == null
                || !pkg.equals(TargetPackageStore.read(app)) || !AppLaunchHelper.hasOwnClusterScreen(app, pkg)
                || !SplitScreenLauncher.ensureFreeform(app) || mine != session.get()) return false;
        TemporaryWindow previous = temporary;
        temporary = next;
        if (!canMoveWhileOpen(pkg)) return true;
        if (place(app, pkg, displayId, next == null ? layout.box(pkg, m) : next.box)) return true;
        temporary = previous;
        return false;
    }

    /** Düzenleyicinin sorgusu etkin alanı değiştirmez, serbest pencereyi açmaz. */
    public static void preview(Context context, DisplayArea requested,
                               Consumer<ClusterLayoutProfile> callback) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            DisplayArea area = ClusterDisplayManager.availableArea(app, requested);
            ClusterLayoutProfile result = new ClusterLayoutProfile(area, queryOpening(app, area));
            app.getMainExecutor().execute(() -> callback.accept(result));
        });
    }

    private static int[] queryOpening(Context app, DisplayArea area) {
        int[] now = null;
        Future<int[]> answer = READER.submit(() -> KadranGauge.opening(app, area));
        try {
            now = answer.get(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (ExecutionException | TimeoutException e) {
            Log.w(TAG, "opening not read: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return now;
    }

    private static void read(Context app, DisplayArea area) {
        int[] now = queryOpening(app, area);
        preparedProfile = new ClusterLayoutProfile(area, now);
        freeform = now != null && SplitScreenLauncher.ensureFreeform(app);
        preparedArea = area;
        if (ClusterNavigationState.getArea() == area) publish(app);
        Log.i(TAG, area + " opening " + Arrays.toString(now) + (now != null && !freeform ? " (no freeform)" : ""));
    }

    private static int[] wantedBox(Context app, String pkg, int displayId, DisplayArea area) {
        DisplayMetrics m = metrics(app, displayId);
        if (area != preparedArea || !freeform || m == null || !AppLaunchHelper.hasOwnClusterScreen(app, pkg)
                || ClusterDisplayManager.availableArea(app, area) != area) {
            return null;
        }
        int[] manual = temporaryBox(pkg, preparedProfile, m);
        if (manual != null) return manual;
        temporary = null;
        return preparedProfile.box(pkg, m);
    }

    private static boolean place(Context app, String pkg, int displayId, int[] box) {
        int taskId = SplitScreenLauncher.findClusterTaskId(pkg);
        DisplayMetrics m = metrics(app, displayId);
        ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null || m == null || taskId <= 0) {
            Log.w(TAG, "no cluster task for " + pkg);
            return false;
        }
        Rect bounds = box != null ? toRect(box) : new Rect(0, 0, m.widthPixels, m.heightPixels);
        int mode = box != null ? SplitScreenLauncher.WINDOWING_MODE_FREEFORM : SplitScreenLauncher.WINDOWING_MODE_FULLSCREEN;
        try {
            am.moveTaskToFront(taskId, 0, SplitScreenLauncher.windowingOptions(bounds, mode, displayId));
            sleep(PLACE_AGAIN_MS);
            am.moveTaskToFront(taskId, 0, SplitScreenLauncher.windowingOptions(bounds, mode, displayId));
            save(app, pkg, box);
            Log.i(TAG, "task " + taskId + " (" + pkg + ") -> " + (box == null ? "full" : bounds.toShortString()));
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "place failed for " + pkg + ": " + e);
            return false;
        }
    }

    /** Harita etkinliği tam göstergeyi kullanır. Kart için ayrılan alandan sistem çubukları düşülmüş olabilir. */
    public static DisplayMetrics metrics(Context app, int displayId) {
        DisplayManager dm = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
        Display display = dm == null || displayId == Display.DEFAULT_DISPLAY ? null : dm.getDisplay(displayId);
        if (display == null) {
            return null;
        }
        DisplayMetrics m = new DisplayMetrics();
        display.getRealMetrics(m);
        return m;
    }

    private static Rect toRect(int[] box) {
        return box == null ? null : new Rect(box[0], box[1], box[2], box[3]);
    }

    /** Yalnız Google'ın son otomatik konumunu hatırla. Elle ayarlanınca otomatik konum da geçersizdir. */
    private static void save(Context app, String pkg, int[] box) {
        if (!canMoveWhileOpen(pkg)) return;
        SharedPreferences.Editor edit = prefs(app).edit();
        if (temporary == null) edit.putString(pkg, format(box));
        else edit.remove(pkg);
        edit.apply();
    }

    private static ExecutorService worker(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    private static SharedPreferences prefs(Context app) {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

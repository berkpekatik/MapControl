package com.mapcontrol.dvr;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.net.Uri;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.Log;

import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;
import com.mapcontrol.service.RecordingService;
import com.mapcontrol.util.AppLaunchHelper;
import com.mapcontrol.util.ClusterNavigationState;
import com.mapcontrol.util.DisplayHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Uygulama genelinde tek kayit sahibi. Uc kaynak ayni {@link CameraRecorder}'i paylasir:
 * <ul>
 *   <li>Elle USB kaydi (Kamera 360 &gt; USB Kayit)</li>
 *   <li>Kontakla USB'ye otomatik kayit (powermode 2 + USB takili)</li>
 *   <li>Arac ici otomatik kayit: {@link #getInternalDir()}, 3 dk klipler, 960x600</li>
 * </ul>
 * Kayit her zaman tek mozaik dosyadir (tek encoder). Tum kaynaklar 3 dk kliplere bolunur ve
 * klipler "_id_N" alir; USB'de de dongusel silme vardir, ancak yalnizca id'li klipler silinir
 * (id'siz eski kayitlara ve diger dosyalara dokunulmaz).
 * Arac ici mod acikken USB kaydi ve USB otomatik kayit kullanilamaz; USB otomatik
 * kayit acikken arac ici mod kullanilamaz. Arac ici modda bos alan her zaman en az
 * {@link #RESERVE_BYTES} kalir. Klipler zaman damgasi + artan "_id_N" ile adlandirilir
 * (son id'den devam eder, yoksa 1); rezerv asilmaya basladiginda en kucuk id'li klipten
 * baslanarak yer acilana kadar silinir. Tarihe gore silme yoktur.
 *
 * Tum durum main thread'de tutulur; dosya tarama/silme {@code dvr-io} thread'indedir.
 */
public final class DvrController {
    private static final String TAG = "DvrController";

    public enum Source { NONE, MANUAL_USB, AUTO_USB, AUTO_INTERNAL }

    /** Arac ici kayit boyutu: tek mozaik dosya (s_), tek encoder. */
    private static final int INTERNAL_WIDTH = 960;
    private static final int INTERNAL_HEIGHT = 600;

    public enum AutoStatus {
        OFF, WAITING_IGNITION, STARTING, RECORDING, SUSPENDED,
        NO_CAMERA, NOT_WRITABLE, LOW_SPACE, NO_USB, USB_FULL, ERROR
    }

    public static final String USB_DIR_NAME = "MapControl";
    public static final String USB_EXPORT_DIR_NAME = "Klipler";
    /** Arac ici kayitta her zaman bos birakilacak alan. */
    public static final long RESERVE_BYTES = 2_000_000_000L;
    public static final long SEGMENT_MS = 3 * 60_000L;
    public static final long MIN_USB_FIT_MINUTES = 10;
    /** Rezervin ustunde kayda baslamak icin gereken en az sure. */
    private static final long MIN_INTERNAL_START_MINUTES = 10;
    /**
     * Kayit surerken rezervin ustunde tutulan tampon: bir klibin (3 dk) + 1 dk boyutu.
     * Sonraki klip acilmadan once bu kadar yer yoksa en kucuk id'li klipler silinir.
     */
    private static final long HEADROOM_MINUTES = SEGMENT_MS / 60_000L + 1;

    public static final String PREFS = "camera360";
    private static final String KEY_AUTO_INTERNAL = "autoInternal";
    private static final String KEY_AUTO_USB = "autoUsb";
    private static final String KEY_RES_INDEX = "resIndex";
    /** USB kayit duzeni: false tek tuval (mozaik), true secili kameralar ayri dosyalarda. */
    private static final String KEY_USB_SEPARATE = "usbSeparate";
    /** Ayri USB kaydinda kameralar: bit i = kamera i (0=On,1=Sag,2=Sol,3=Arka). */
    private static final String KEY_USB_CAM_MASK = "usbCamMask";
    /** Kayit kodlama yolu CPU'ya zorlu (varsayilan GPU yuzey yolu, kurulamazsa zaten CPU'ya duser). */
    private static final String KEY_CPU_RENDER = "cpuRender";
    /** Kamera tamponlari onbellekli ("hizli okuma"); gizli ayar, varsayilan acik. */
    private static final String KEY_ION_CACHED = "ionCached";
    /**
     * Kayit (encoder'lar) acikken true. Surec kayit sirasinda olurse (or. son uygulamalardan
     * kaydirma: bu ROM on plan servisine ragmen sureci oldurur) true kalir; sonraki acilista
     * okunur ve otomatik kayit {@link #UNCLEAN_EXIT_HOLD_MS} ertelenir.
     */
    private static final String KEY_REC_ACTIVE = "recActive";
    /**
     * Kirli cikistan sonra otomatik kayit beklemesi. Qualcomm media.hwcodec cokup yeniden
     * baslarken hemen yeni encoder acmak cokmeyi zincirleme hale getiriyordu (aracta: HAL ikinci
     * kez coktu, ardindan surfaceflinger dongusu ve siyah ekran).
     */
    private static final long UNCLEAN_EXIT_HOLD_MS = 20_000;
    /** Kurulum oncesi kaydin ve kameralarin kapanmasi icin en fazla bekleme. */
    private static final long PREPARE_INSTALL_TIMEOUT_MS = 20_000;
    private static final long CLUSTER_SPLASH_REMOVE_TIMEOUT_MS = 2_000;
    /** USB ayrilirken otomatik kayit ve kameralar bu sure kapali kalir (vold isi bitsin). */
    private static final long VOLUME_STOP_HOLD_MS = 15_000;
    /** Sinyal geldiginde kameralarin kapanmasi icin en fazla bekleme. */
    private static final long VOLUME_STOP_WAIT_MS = 5_000;
    /** Kayit uyarisi (kaydirarak kapatma / guncelleme) bir kez gosterildi. */
    private static final String KEY_KILL_WARNING_SHOWN = "killWarningShown";

    private static final long TICK_MS = 10_000;
    private static final long RETRY_MS = 30_000;
    private static final String HUB_TAG_PROBE = "dvr-auto";

    public interface Listener {
        default void onStarted(Source source, File file) {
        }

        default void onStopped(Source source, File file, long elapsedMs) {
        }

        default void onError(Source source, String message) {
        }

        /** Otomatik mod durumu, ayarlar veya depolama bilgisi degisti. */
        default void onStateChanged() {
        }
    }

    /** Arac ici depolama ozeti (dvr-io thread'inde hesaplanir). */
    public static final class StorageInfo {
        public boolean writable;
        public long freeBytes = -1;
        public long totalBytes = -1;
        public long clipsBytes;
        public int clipCount;
        public long oldestClipMs;
        /** Hesaplandigi andaki kayit modunun dakikalik boyutu. */
        public long bytesPerMinute = internalBytesPerMinute();

        /** Klipler icin kullanilabilecek toplam alan: bos + mevcut klipler - rezerv. */
        public long recordBudgetBytes() {
            if (freeBytes < 0) return 0;
            return Math.max(0, freeBytes + clipsBytes - RESERVE_BYTES);
        }

        public long capacityMinutes() {
            return bytesPerMinute > 0 ? recordBudgetBytes() / bytesPerMinute : 0;
        }
    }

    private static volatile DvrController instance;

    /** Oluşturmadan mevcut örneği döndürür (tanılama: yan etkisiz okuma). */
    public static DvrController peek() {
        return instance;
    }

    public static synchronized DvrController get(Context context) {
        if (instance == null) {
            instance = new DvrController(context.getApplicationContext());
        }
        return instance;
    }

    /**
     * Çöken süreçte açık klibi kapatır. Ana iş parçacığı ölmüş olabileceği için ona iş göndermez,
     * kilit almaz (çökme kilit altında olmuş olabilir) ve denetleyici henüz yoksa oluşturmaz.
     */
    public static void finishRecordingForCrash(long timeoutMs) throws InterruptedException {
        DvrController controller = instance;
        if (controller != null) {
            controller.recorder.finishForCrash(timeoutMs);
        }
    }

    private final Context app;
    private final File internalDir;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> new Thread(r, "dvr-io"));
    /** USB yoklamasi: dvr-io'daki uzun islerin (listeleme/silme) arkasinda beklemesin. */
    private final ExecutorService usbProbe = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dvr-usb");
        t.setDaemon(true);
        return t;
    });
    private final CameraRecorder recorder = new CameraRecorder();
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final boolean cameraSupported = new File("/dev/hab").exists();

    private Source source = Source.NONE;
    private int powerMode = -1;
    private boolean suspended;
    private boolean starting;
    private long retryAfterMs;
    /** Bu zamandan once otomatik kayit baslatilmaz (kirli cikis / acil durdurma sonrasi). */
    private long holdUntilMs;
    private AutoStatus autoStatus = AutoStatus.OFF;
    private String lastError;
    private volatile StorageInfo storage = new StorageInfo();
    private volatile Supplier<Integer> speedSupplier;
    private volatile Supplier<String> gearSupplier;
    private boolean ticking;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            tick();
            main.postDelayed(this, TICK_MS);
        }
    };

    private DvrController(Context app) {
        this.app = app;
        this.internalDir = resolveInternalDir(app);
        this.prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        recorder.setOverlayProvider(this::overlayLines);
        if (isAutoInternalEnabled() && isAutoUsbEnabled()) {
            prefs.edit().putBoolean(KEY_AUTO_USB, false).apply();
        }
        if (cameraSupported) {
            // Kameralar acilmadan once native tarafa iletilir (hub ilk acilista bunu okur).
            HabNative.setIonCached(isCameraFastReadEnabled());
        }
        if (prefs.getBoolean(KEY_REC_ACTIVE, false)) {
            // Onceki surec kayit sirasinda oldu: codec HAL'inin toparlanmasina zaman tani.
            // Bayrak hemen temizlenir; bekleme sirasinda yine olursek kayit acik degildi.
            prefs.edit().putBoolean(KEY_REC_ACTIVE, false).apply();
            holdUntil(UNCLEAN_EXIT_HOLD_MS);
            Log.w(TAG, "onceki kayit temiz kapanmadi; otomatik kayit "
                    + (UNCLEAN_EXIT_HOLD_MS / 1000) + " sn ertelendi");
        }
        if (cameraSupported) {
            installVolumeGuards();
        }
    }

    // ---------- USB ayrilmasi ----------

    /**
     * USB ayrilirken vold, volume'de acik dosyasi olan sureci SIGINT ile kapatir; akislar acikken
     * olmek sistemi cokertebilir. Iki kat onlem: MEDIA_EJECT sinyalden once gelir ve kaydi
     * durdurur (acik dosya kalmaz, sinyal hic gelmez); yine de gelirse yakalanip kameralar kapatilir.
     */
    private void installVolumeGuards() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_MEDIA_EJECT);
        filter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        filter.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        filter.addDataScheme("file");
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                onVolumeLeaving(intent.getData());
            }
        };
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            app.registerReceiver(receiver, filter);
        }
        if (!HabNative.installStopSignalHandler()) {
            Log.w(TAG, "sinyal yakalayici kurulamadi");
            return;
        }
        Thread watcher = new Thread(() -> {
            int signal;
            while ((signal = HabNative.awaitStopSignal()) > 0) {
                stopCamerasForSignal(signal);
            }
        }, "dvr-signal");
        watcher.setDaemon(true);
        watcher.start();
    }

    /** Ana thread. Yalnizca ayrilan volume'e yazan kaydi durdurur. */
    private void onVolumeLeaving(Uri volume) {
        String path = volume != null ? volume.getPath() : null;
        if (path == null || !recorder.isRecording()) return;
        for (File file : recorder.getOutFiles()) {
            if (file.getPath().startsWith(path + "/")) {
                Log.i(TAG, "USB ayriliyor, kayit durduruluyor: " + path);
                holdUntil(VOLUME_STOP_HOLD_MS);
                stopRecording(false);
                return;
            }
        }
    }

    /** dvr-signal thread'i. Kayit kapanisi takilabilir; once kameralar kapatilir. */
    private void stopCamerasForSignal(int signal) {
        Log.w(TAG, "sinyal " + signal + " yakalandi, kameralar kapatiliyor");
        main.post(() -> {
            holdUntil(VOLUME_STOP_HOLD_MS);
            stopRecording(false);
        });
        try {
            boolean stopped = CameraHub.get().suspendForInstall(VOLUME_STOP_WAIT_MS, VOLUME_STOP_HOLD_MS);
            Log.i(TAG, "sinyal sonrasi kameralar: " + (stopped ? "kapali" : "zaman asimi"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Otomatik kaydi en az ms kadar erteler; sure dolunca bir denetim calistirir. */
    private void holdUntil(long ms) {
        holdUntilMs = Math.max(holdUntilMs, SystemClock.elapsedRealtime() + ms);
        main.postDelayed(() -> {
            if (ticking) tick();
        }, ms + 50);
    }

    /**
     * true: "kayit acikken kaydirarak kapatmayin / guncellemeden once durdurun" uyarisi henuz
     * gosterilmedi. UI ilk kez gosterince {@link #markKillWarningShown()} cagirir.
     */
    public boolean shouldShowKillWarning() {
        return !prefs.getBoolean(KEY_KILL_WARNING_SHOWN, false);
    }

    public void markKillWarningShown() {
        prefs.edit().putBoolean(KEY_KILL_WARNING_SHOWN, true).apply();
    }

    private void setRecordingActiveFlag(boolean active) {
        prefs.edit().putBoolean(KEY_REC_ACTIVE, active).apply();
    }

    /** Kamera "hizli okuma" (onbellekli ION tampon) acik mi. */
    public boolean isCameraFastReadEnabled() {
        return prefs.getBoolean(KEY_ION_CACHED, true);
    }

    /**
     * Hizli okumayi acar/kapatir ve kameralari yeni modla yeniden acar. Gizli ayar, varsayilan
     * acik. Akislar acikken surecin olmesiyle gelen sistem cokmesi aracta iki modda da goruldu,
     * bu ayara bagli degil; kurulum icin onlem {@link #prepareForSelfInstall}.
     */
    public void setCameraFastReadEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_ION_CACHED, enabled).apply();
        HabNative.setIonCached(enabled);
        CameraHub.get().restartAll();
    }

    /**
     * Normal uygulama (untrusted_app) SELinux nedeniyle /data/local altina giremez;
     * uygulamaya ait harici dizin ayni /data bolumundedir (FUSE), izin gerektirmez.
     */
    private static File resolveInternalDir(Context app) {
        File ext = app.getExternalFilesDir(null);
        return new File(ext != null ? ext : app.getFilesDir(), "DVR");
    }

    public File getInternalDir() {
        return internalDir;
    }

    /** Servis (veya UI) acilisinda cagrilir; periyodik denetimi baslatir. */
    public void start() {
        main.post(() -> {
            if (ticking) return;
            ticking = true;
            main.post(tickRunnable);
            refreshStorageAsync();
        });
    }

    // ---------- Disaridan gelen olaylar ----------

    /** MapControlService powermode degisince cagirir (herhangi bir thread). */
    public void onPowerMode(int mode) {
        main.post(() -> {
            if (mode == powerMode) return;
            Log.i(TAG, "powermode " + powerMode + " -> " + mode);
            com.mapcontrol.util.DiagJournal.event("arac", "guc modu " + powerMode + " -> " + mode);
            powerMode = mode;
            if (mode != 2) {
                suspended = false;
                retryAfterMs = 0;
            }
            tick();
        });
    }

    public boolean isIgnitionOn() {
        return powerMode == 2;
    }

    public void setOverlaySuppliers(Supplier<Integer> speed, Supplier<String> gear) {
        speedSupplier = speed;
        gearSupplier = gear;
    }

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    // ---------- Ayarlar ----------

    public boolean isAutoInternalEnabled() {
        return prefs.getBoolean(KEY_AUTO_INTERNAL, false);
    }

    public boolean isAutoUsbEnabled() {
        return prefs.getBoolean(KEY_AUTO_USB, false);
    }

    public boolean isCameraSupported() {
        return cameraSupported;
    }

    /** USB otomatik kayit aciksa veya baska kayit suruyorsa acilamaz. */
    public boolean canEnableAutoInternal() {
        return !isAutoUsbEnabled() && !recorder.isBusy();
    }

    public boolean canEnableAutoUsb() {
        return !isAutoInternalEnabled() && !(recorder.isBusy() && source == Source.AUTO_INTERNAL);
    }

    public boolean setAutoInternalEnabled(boolean enabled) {
        if (enabled == isAutoInternalEnabled()) return true;
        if (enabled && !canEnableAutoInternal()) return false;
        prefs.edit().putBoolean(KEY_AUTO_INTERNAL, enabled).apply();
        if (enabled) {
            retryAfterMs = 0;
            suspended = false;
        } else if (source == Source.AUTO_INTERNAL) {
            stopRecording(false);
        }
        tick();
        notifyState();
        return true;
    }

    public boolean setAutoUsbEnabled(boolean enabled) {
        if (enabled == isAutoUsbEnabled()) return true;
        if (enabled && !canEnableAutoUsb()) return false;
        prefs.edit().putBoolean(KEY_AUTO_USB, enabled).apply();
        if (enabled) {
            retryAfterMs = 0;
            suspended = false;
        } else if (source == Source.AUTO_USB) {
            stopRecording(false);
        }
        tick();
        notifyState();
        return true;
    }

    public int getUsbResIndex() {
        return Math.max(0, Math.min(CameraRecorder.RESOLUTIONS.length - 1, prefs.getInt(KEY_RES_INDEX, 0)));
    }

    // ---------- Gelismis kayit ayarlari ----------

    public boolean isUsbSeparate() {
        return prefs.getBoolean(KEY_USB_SEPARATE, false);
    }

    public void setUsbSeparate(boolean separate) {
        prefs.edit().putBoolean(KEY_USB_SEPARATE, separate).apply();
        notifyState();
    }

    /** Ayri kayitta secili kameralar (bit maskesi, en az bir kamera). */
    public int getUsbCamMask() {
        int m = prefs.getInt(KEY_USB_CAM_MASK, ALL_CAM_MASK) & ALL_CAM_MASK;
        return m == 0 ? ALL_CAM_MASK : m;
    }

    /** Bos maske yok sayilir (en az bir kamera kalmali). */
    public void setUsbCamMask(int mask) {
        mask &= ALL_CAM_MASK;
        if (mask == 0) return;
        prefs.edit().putInt(KEY_USB_CAM_MASK, mask).apply();
        notifyState();
    }

    /** USB kaydinin kameralari: null tek tuval; aksi halde kamera sirasiyla secili kameralar. */
    public int[] usbRecordCams() {
        return isUsbSeparate() ? camsOf(getUsbCamMask()) : null;
    }

    /** USB kaydinda es zamanli dosya sayisi (alan hesabi icin). */
    public int usbStreamCount() {
        int[] cams = usbRecordCams();
        return cams != null ? cams.length : 1;
    }

    public static int[] camsOf(int mask) {
        int n = Integer.bitCount(mask & ALL_CAM_MASK);
        int[] out = new int[n];
        int k = 0;
        for (int cam = 0; cam < CameraRecorder.ALL_CAMS.length; cam++) {
            if ((mask & (1 << cam)) != 0) out[k++] = cam;
        }
        return out;
    }

    public boolean isCpuRender() {
        return prefs.getBoolean(KEY_CPU_RENDER, false);
    }

    /** Sonraki kayitta gecerli olur (suren kayit degismez). */
    public void setCpuRender(boolean cpu) {
        prefs.edit().putBoolean(KEY_CPU_RENDER, cpu).apply();
        notifyState();
    }

    public static final int ALL_CAM_MASK = 0xF;

    // ---------- Durum ----------

    public CameraRecorder recorder() {
        return recorder;
    }

    public Source getSource() {
        return recorder.isBusy() ? source : Source.NONE;
    }

    public boolean isRecording() {
        return recorder.isRecording();
    }

    public boolean isRecordingUsb() {
        return recorder.isRecording() && (source == Source.MANUAL_USB || source == Source.AUTO_USB);
    }

    public boolean isRecordingInternal() {
        return recorder.isRecording() && source == Source.AUTO_INTERNAL;
    }

    public boolean isSuspended() {
        return suspended;
    }

    public AutoStatus getAutoStatus() {
        return autoStatus;
    }

    public String getLastError() {
        return lastError;
    }

    public StorageInfo getStorage() {
        return storage;
    }

    /** Yazilmakta olan klip(ler); izleme listesinden ve silmeden haric tutulur. */
    public Set<String> activeBases() {
        Set<String> out = new HashSet<>();
        if (recorder.isBusy()) {
            for (File f : recorder.getOutFiles()) {
                String b = DvrClipStore.baseOf(f);
                if (b != null) out.add(b);
            }
        }
        return out;
    }

    public long autoBytesPerMinute() {
        return internalBytesPerMinute();
    }

    private static long internalBytesPerMinute() {
        return CameraRecorder.bytesPerMinute(INTERNAL_WIDTH, INTERNAL_HEIGHT, false);
    }

    // ---------- Elle kayit ----------

    /** Elle USB kaydi. Arac ici otomatik mod acikken reddedilir. */
    public boolean startManualUsb(File usbRoot, int width, int height) {
        if (isAutoInternalEnabled() || recorder.isBusy() || usbRoot == null) {
            return false;
        }
        startRecorder(Source.MANUAL_USB, new File(usbRoot, USB_DIR_NAME), width, height);
        return true;
    }

    /** {@link #startManualUsbAsync} sonucu. */
    public enum ManualStart { STARTED, UNSUPPORTED, BLOCKED_INTERNAL, BUSY, NO_USB, NOT_WRITABLE, USB_FULL, NO_CAMERA }

    private static final String HUB_TAG_MANUAL = "dvr-manual";

    /**
     * Kamera 360 sekmesi acik olmadan (launcher kisayolu) elle USB kaydi: USB bulunur, yer
     * yoksa en eski klipler silinir (otomatik USB kaydiyla ayni dongu), en az bir kamera
     * canli olunca {@link #startManualUsb} cagrilir. Cozunurluk sekmede secilen kayitli ayardir.
     * done ana thread'de cagrilir.
     */
    public void startManualUsbAsync(java.util.function.Consumer<ManualStart> done) {
        if (!cameraSupported) {
            main.post(() -> done.accept(ManualStart.UNSUPPORTED));
            return;
        }
        if (isAutoInternalEnabled()) {
            main.post(() -> done.accept(ManualStart.BLOCKED_INTERNAL));
            return;
        }
        if (recorder.isBusy() || starting) {
            main.post(() -> done.accept(ManualStart.BUSY));
            return;
        }
        final int[] wh = CameraRecorder.RESOLUTIONS[getUsbResIndex()];
        usbProbe.execute(() -> {
            final File usb = findUsbRoot(app);
            if (usb == null) {
                main.post(() -> done.accept(ManualStart.NO_USB));
                return;
            }
            io.execute(() -> {
                File dir = new File(usb, USB_DIR_NAME);
                if (!DvrClipStore.ensureWritable(dir)) {
                    main.post(() -> done.accept(ManualStart.NOT_WRITABLE));
                    return;
                }
                long need = MIN_USB_FIT_MINUTES * CameraRecorder.bytesPerMinute(wh[0], wh[1], usbStreamCount());
                if (DvrClipStore.freeUpTo(dir, need, null, true) < need) {
                    main.post(() -> done.accept(ManualStart.USB_FULL));
                    return;
                }
                main.post(() -> {
                    CameraHub hub = CameraHub.get();
                    hub.acquire(HUB_TAG_MANUAL, mask -> {
                        ManualStart r;
                        if (mask == 0) {
                            r = ManualStart.NO_CAMERA;
                        } else if (isAutoInternalEnabled()) {
                            r = ManualStart.BLOCKED_INTERNAL;
                        } else {
                            r = startManualUsb(usb, wh[0], wh[1]) ? ManualStart.STARTED : ManualStart.BUSY;
                        }
                        hub.release(HUB_TAG_MANUAL);
                        Log.i(TAG, "elle USB kaydi (kisayol): " + r);
                        done.accept(r);
                    });
                });
            });
        });
    }

    /**
     * Kaydi durdurur. byUser=true ve kayit otomatikse, otomatik kayit bu
     * kontak dongusu boyunca yeniden baslamaz.
     */
    public void stopRecording(boolean byUser) {
        if (!recorder.isRecording()) return;
        if (byUser && (source == Source.AUTO_INTERNAL || source == Source.AUTO_USB)) {
            suspended = true;
        }
        final Source src = source;
        recorder.stop(new RecorderCallbacks(src));
        updateAutoStatus();
        notifyState();
    }

    // ---------- Kurulum oncesi hazirlik ----------

    /**
     * MapControl'in kurulumu sureci oldurmeden once kaydi ve kameralari duzgunce kapatir. Kurulum
     * olmazsa {@link #cancelSelfInstallPrepare} veya autoResumeMs sonunda her sey geri acilir.
     *
     * Bloklar: ana thread'den cagirma.
     *
     * @return kayit ve kameralar sure icinde kapandiysa true
     */
    public boolean prepareForSelfInstall(long autoResumeMs) {
        removeClusterSplashForInstall(autoResumeMs);
        if (!cameraSupported) {
            return true;
        }
        long deadline = SystemClock.elapsedRealtime() + PREPARE_INSTALL_TIMEOUT_MS;
        try {
            // Once kayit (son kareler dosyaya yazilsin), sonra akislar.
            stopRecordingAndWait(autoResumeMs, deadline);
            long left = Math.max(1, deadline - SystemClock.elapsedRealtime());
            boolean stopped = CameraHub.get().suspendForInstall(left, autoResumeMs);
            // Arada baslamis otomatik kayit varsa onu da kapat.
            stopRecordingAndWait(autoResumeMs, deadline);
            boolean ok = stopped && !recorder.isBusy();
            Log.i(TAG, "kurulum hazirligi: " + (ok ? "kameralar kapali" : "zaman asimi"));
            return ok;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** Kurulum basarisiz: kameralari ve otomatik kaydi hemen geri acar. */
    public void cancelSelfInstallPrepare() {
        CameraHub.get().resumeAfterInstall();
        main.removeCallbacks(restoreClusterSplash);
        main.post(restoreClusterSplash);
        main.post(() -> {
            holdUntilMs = 0;
            if (ticking) tick();
        });
    }

    private volatile boolean clusterSplashRemoved;

    private final Runnable restoreClusterSplash = this::restoreClusterSplashNow;

    /** Kurulum olmadıysa çizim geri gelir; göstergede harita açıksa üstünü örtmez. */
    private void restoreClusterSplashNow() {
        DisplayHelper.allowBootSplashAfterInstall();
        if (clusterSplashRemoved) {
            clusterSplashRemoved = false;
            if (!ClusterNavigationState.getLastKnownOpen()) {
                DisplayHelper.showBootSplashOnDisplay(app, AppLaunchHelper.getClusterDisplayId(app));
            }
        }
    }

    /** Göstergede "Harita bekleniyor" çizimi takılı kalmasın: kurulumdan önce kaldırılır. */
    private void removeClusterSplashForInstall(long autoResumeMs) {
        try {
            if (DisplayHelper.removeBootSplashForInstall(CLUSTER_SPLASH_REMOVE_TIMEOUT_MS)) {
                clusterSplashRemoved = true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        main.removeCallbacks(restoreClusterSplash);
        main.postDelayed(restoreClusterSplash, autoResumeMs);
    }

    private void stopRecordingAndWait(long holdMs, long deadline) throws InterruptedException {
        CountDownLatch posted = new CountDownLatch(1);
        main.post(() -> {
            holdUntil(holdMs);
            stopRecording(false);
            posted.countDown();
        });
        posted.await(Math.max(1, deadline - SystemClock.elapsedRealtime()), TimeUnit.MILLISECONDS);
        while (recorder.isBusy() && SystemClock.elapsedRealtime() < deadline) {
            Thread.sleep(100);
        }
    }

    /** Kullanicinin durdurdugu otomatik kaydi bu kontak dongusunde yeniden etkinlestirir. */
    public void resumeAuto() {
        suspended = false;
        retryAfterMs = 0;
        tick();
        notifyState();
    }

    // ---------- Periyodik denetim ----------

    private void tick() {
        boolean ignition = isIgnitionOn();
        boolean busy = recorder.isBusy();
        if (busy) {
            if (source == Source.AUTO_INTERNAL) {
                if (!ignition || !isAutoInternalEnabled()) {
                    stopRecording(false);
                } else {
                    final Set<String> active = activeBases();
                    io.execute(() -> enforceInternalSpace(active));
                }
            } else if (source == Source.AUTO_USB) {
                if (!ignition || !isAutoUsbEnabled()) {
                    stopRecording(false);
                } else {
                    enforceUsbSpace();
                }
            } else if (source == Source.MANUAL_USB) {
                enforceUsbSpace();
            }
        } else if (!starting && ignition && !suspended && cameraSupported
                && SystemClock.elapsedRealtime() >= retryAfterMs
                && SystemClock.elapsedRealtime() >= holdUntilMs) {
            if (isAutoInternalEnabled()) {
                tryStartInternal();
            } else if (isAutoUsbEnabled()) {
                tryStartUsb();
            }
        }
        updateAutoStatus();
    }

    private void updateAutoStatus() {
        AutoStatus prev = autoStatus;
        boolean anyAuto = isAutoInternalEnabled() || isAutoUsbEnabled();
        if (!anyAuto) {
            autoStatus = AutoStatus.OFF;
        } else if (recorder.isRecording() && (source == Source.AUTO_INTERNAL || source == Source.AUTO_USB)) {
            autoStatus = AutoStatus.RECORDING;
        } else if (starting) {
            autoStatus = AutoStatus.STARTING;
        } else if (!cameraSupported) {
            autoStatus = AutoStatus.NO_CAMERA;
        } else if (suspended) {
            autoStatus = AutoStatus.SUSPENDED;
        } else if (!isIgnitionOn()) {
            autoStatus = AutoStatus.WAITING_IGNITION;
        } else if (autoStatus == AutoStatus.RECORDING || autoStatus == AutoStatus.STARTING) {
            autoStatus = AutoStatus.WAITING_IGNITION;
        }
        if (prev != autoStatus) notifyState();
    }

    private void setFailure(AutoStatus status, String message) {
        starting = false;
        autoStatus = status;
        lastError = message;
        retryAfterMs = SystemClock.elapsedRealtime() + RETRY_MS;
        Log.w(TAG, "otomatik kayit baslamadi: " + status + (message != null ? " " + message : ""));
        notifyState();
    }

    private void tryStartInternal() {
        starting = true;
        updateAutoStatus();
        io.execute(() -> {
            boolean writable = DvrClipStore.ensureWritable(internalDir);
            if (!writable) {
                refreshStorage();
                main.post(() -> setFailure(AutoStatus.NOT_WRITABLE, internalDir.getAbsolutePath()));
                return;
            }
            long need = RESERVE_BYTES + MIN_INTERNAL_START_MINUTES * autoBytesPerMinute();
            long free = DvrClipStore.freeUpTo(internalDir, need, null);
            refreshStorage();
            if (free < need) {
                main.post(() -> setFailure(AutoStatus.LOW_SPACE, null));
                return;
            }
            main.post(() -> startWhenCamerasReady(Source.AUTO_INTERNAL, internalDir,
                    INTERNAL_WIDTH, INTERNAL_HEIGHT));
        });
    }

    private void tryStartUsb() {
        File usb = findUsbRoot(app);
        if (usb == null) {
            autoStatus = AutoStatus.NO_USB;
            notifyState();
            return;
        }
        int[] wh = CameraRecorder.RESOLUTIONS[getUsbResIndex()];
        File dir = new File(usb, USB_DIR_NAME);
        starting = true;
        updateAutoStatus();
        io.execute(() -> {
            if (!DvrClipStore.ensureWritable(dir)) {
                main.post(() -> setFailure(AutoStatus.NOT_WRITABLE, dir.getAbsolutePath()));
                return;
            }
            // Yer yoksa once en eski id'li klipler silinir.
            long need = MIN_USB_FIT_MINUTES * CameraRecorder.bytesPerMinute(wh[0], wh[1], usbStreamCount());
            long free = DvrClipStore.freeUpTo(dir, need, null, true);
            if (free < need) {
                main.post(() -> setFailure(AutoStatus.USB_FULL, null));
                return;
            }
            main.post(() -> startWhenCamerasReady(Source.AUTO_USB, dir, wh[0], wh[1]));
        });
    }

    /** Hic kamera canli degilse otomatik kayit baslatilmaz (acilista kameralar gec gelebilir). */
    private void startWhenCamerasReady(Source src, File dir, int w, int h) {
        CameraHub hub = CameraHub.get();
        hub.acquire(HUB_TAG_PROBE, mask -> {
            boolean stillWanted = isIgnitionOn() && !suspended && !recorder.isBusy()
                    && (src == Source.AUTO_INTERNAL ? isAutoInternalEnabled() : isAutoUsbEnabled());
            if (!stillWanted) {
                starting = false;
                hub.release(HUB_TAG_PROBE);
                updateAutoStatus();
                return;
            }
            if (mask == 0) {
                hub.release(HUB_TAG_PROBE);
                setFailure(AutoStatus.NO_CAMERA, null);
                return;
            }
            startRecorder(src, dir, w, h);
            hub.release(HUB_TAG_PROBE);
        });
    }

    /** Her kaynak 3 dk kliplere bolunur ve klipler artan "_id_N" alir. */
    private void startRecorder(Source src, File dir, int w, int h) {
        source = src;
        lastError = null;
        // Arac ici kayit her zaman tek tuval (alan); USB kaydi Gelismis ayarlardaki duzenle.
        int[] cams = src == Source.AUTO_INTERNAL ? null : usbRecordCams();
        boolean cpu = isCpuRender();
        recorder.start(dir, new RecorderCallbacks(src), w, h, cams, SEGMENT_MS, true, cpu);
        Log.i(TAG, "kayit istendi: " + src + " -> " + dir + " " + w + "x" + h + " "
                + (cams == null ? "mozaik" : "ayri " + java.util.Arrays.toString(cams)) + (cpu ? " CPU" : ""));
    }

    /**
     * USB kaydinda (elle/otomatik) bir klip + 1 dk kadar bos alan tutar; gerekirse en eski
     * id'li klipleri siler. Silinecek klip kalmadiysa kaydi durdurur.
     */
    private void enforceUsbSpace() {
        File usb = findUsbRoot(app);
        if (usb == null) {
            return; // MEDIA_EJECT kaydi zaten durdurur
        }
        final File dir = new File(usb, USB_DIR_NAME);
        final long headroom = HEADROOM_MINUTES * recorder.currentBytesPerMinute();
        final Set<String> active = activeBases();
        final Source src = source;
        io.execute(() -> {
            long free = DvrClipStore.freeUpTo(dir, headroom, active, true);
            if (free >= 0 && free < headroom / 2) {
                main.post(() -> {
                    if (source != src || !isRecordingUsb()) return;
                    Log.w(TAG, "USB doldu ve silinecek klip yok, kayit durduruluyor: " + src);
                    stopRecording(false);
                    if (src == Source.AUTO_USB) setFailure(AutoStatus.USB_FULL, null);
                });
            }
        });
    }

    // ---------- dvr-io ----------

    private void enforceInternalSpace(Set<String> active) {
        long headroom = HEADROOM_MINUTES * autoBytesPerMinute();
        long free = DvrClipStore.freeUpTo(internalDir, RESERVE_BYTES + headroom, active);
        refreshStorage(active);
        if (free >= 0 && free < RESERVE_BYTES + headroom / 2) {
            main.post(() -> {
                if (source == Source.AUTO_INTERNAL && recorder.isRecording()) {
                    Log.w(TAG, "rezerv korunamiyor, arac ici kayit durduruluyor");
                    stopRecording(false);
                    setFailure(AutoStatus.LOW_SPACE, null);
                }
            });
        }
    }

    public void refreshStorageAsync() {
        final Set<String> active = activeBases();
        io.execute(() -> refreshStorage(active));
    }

    private void refreshStorage() {
        refreshStorage(Collections.emptySet());
    }

    private void refreshStorage(Set<String> active) {
        StorageInfo info = new StorageInfo();
        if (!internalDir.exists()) internalDir.mkdirs();
        info.writable = internalDir.isDirectory() && internalDir.canWrite();
        File statDir = internalDir.exists() ? internalDir : internalDir.getParentFile();
        info.freeBytes = DvrClipStore.freeBytes(statDir);
        info.totalBytes = DvrClipStore.totalSpaceBytes(statDir);
        List<DvrClipStore.Clip> clips = DvrClipStore.list(internalDir, active);
        info.clipsBytes = DvrClipStore.totalBytes(clips);
        info.clipCount = clips.size();
        info.oldestClipMs = clips.isEmpty() ? 0 : clips.get(clips.size() - 1).timeMs;
        info.bytesPerMinute = autoBytesPerMinute();
        storage = info;
        main.post(this::notifyState);
    }

    // ---------- Klip islemleri (UI) ----------

    public interface ClipsCallback {
        void onClips(List<DvrClipStore.Clip> clips);
    }

    public void loadClips(ClipsCallback cb) {
        loadClips(false, cb);
    }

    /**
     * usb false: arac ici klipler. usb true: USB'deki kayit klasoru (USB/MapControl) ve aktarilan
     * klipler (USB/MapControl/Klipler) birlikte; USB takili degilse liste null doner.
     */
    public void loadClips(boolean usb, ClipsCallback cb) {
        final Set<String> active = activeBases();
        io.execute(() -> {
            List<DvrClipStore.Clip> clips;
            if (usb) {
                File root = findUsbRoot(app);
                clips = root != null ? DvrClipStore.listMerged(usbClipDirs(root), active) : null;
            } else {
                clips = DvrClipStore.list(internalDir, active);
            }
            main.post(() -> cb.onClips(clips));
        });
    }

    /** USB'de kliplerin bulunabilecegi klasorler: once kayit, sonra aktarma klasoru. */
    public static List<File> usbClipDirs(File usbRoot) {
        File dir = new File(usbRoot, USB_DIR_NAME);
        List<File> out = new ArrayList<>();
        out.add(dir);
        out.add(new File(dir, USB_EXPORT_DIR_NAME));
        return out;
    }

    public interface ExportCallback {
        void onProgress(int percent);

        void onDone(File targetDir, String error);
    }

    /** Kliplerin tum dosyalarini USB/MapControl/Klipler altina kopyalar. */
    public void exportClips(List<DvrClipStore.Clip> clips, ExportCallback cb) {
        File usb = findUsbRoot(app);
        if (usb == null) {
            main.post(() -> cb.onDone(null, "USB"));
            return;
        }
        final List<File> files = new ArrayList<>();
        for (DvrClipStore.Clip c : clips) files.addAll(c.files());
        new Thread(() -> {
            File target = new File(new File(usb, USB_DIR_NAME), USB_EXPORT_DIR_NAME);
            String error = null;
            try {
                if (!target.exists() && !target.mkdirs()) {
                    throw new java.io.IOException(target.getAbsolutePath());
                }
                long total = 1;
                for (File f : files) total += f.length();
                long done = 0;
                for (File src : files) {
                    File dst = new File(target, src.getName());
                    File tmp = new File(target, src.getName() + ".part");
                    try (FileChannel in = new FileInputStream(src).getChannel();
                         FileChannel out = new FileOutputStream(tmp).getChannel()) {
                        long size = in.size();
                        long pos = 0;
                        while (pos < size) {
                            pos += in.transferTo(pos, Math.min(8L << 20, size - pos), out);
                            final int pct = (int) ((done + pos) * 100 / total);
                            main.post(() -> cb.onProgress(Math.min(100, pct)));
                        }
                        out.force(true);
                        done += size;
                    }
                    if (dst.exists()) dst.delete();
                    if (!tmp.renameTo(dst)) {
                        throw new java.io.IOException(dst.getAbsolutePath());
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "aktarma hatasi", t);
                error = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
            }
            final String err = error;
            main.post(() -> cb.onDone(target, err));
        }, "dvr-export").start();
    }

    public interface DeleteCallback {
        void onDeleted(int clipCount);
    }

    /** Klipleri siler; yazilmakta olan klip atlanir. */
    public void deleteClips(List<DvrClipStore.Clip> clips, DeleteCallback cb) {
        final List<DvrClipStore.Clip> copy = new ArrayList<>(clips);
        final Set<String> active = activeBases();
        io.execute(() -> {
            int n = 0;
            for (DvrClipStore.Clip c : copy) {
                if (active.contains(c.base)) continue;
                if (DvrClipStore.delete(c) > 0) n++;
            }
            Log.i(TAG, n + " klip kullanici tarafindan silindi");
            refreshStorage(active);
            final int deleted = n;
            main.post(() -> cb.onDeleted(deleted));
        });
    }

    // ---------- Yardimcilar ----------

    /**
     * findUsbRoot'u arka planda calistirir (StorageManager binder cagrisi + dosya sistemi
     * kontrolu ana thread'i tutmasin); sonuc ana thread'de verilir (USB yoksa null).
     */
    public void findUsbRootAsync(java.util.function.Consumer<File> callback) {
        usbProbe.execute(() -> {
            File root = findUsbRoot(app);
            main.post(() -> callback.accept(root));
        });
    }

    public static File findUsbRoot(Context context) {
        try {
            StorageManager sm = (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
            if (sm != null) {
                for (StorageVolume v : sm.getStorageVolumes()) {
                    if (v.isRemovable()) {
                        File d = v.getDirectory();
                        if (d != null && d.exists()) {
                            return d;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            File[] dirs = context.getExternalFilesDirs(null);
            if (dirs != null && dirs.length > 1 && dirs[1] != null) {
                File d = dirs[1];
                for (int i = 0; i < 4 && d != null; i++) {
                    d = d.getParentFile();
                }
                if (d != null && d.exists()) {
                    return d;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private String[] overlayLines() {
        String now = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new java.util.Date());
        int kmh = 0;
        String gear = "";
        Supplier<Integer> sp = speedSupplier;
        Supplier<String> gp = gearSupplier;
        try {
            if (sp != null) {
                Integer v = sp.get();
                if (v != null && v > 0) kmh = v;
            } else {
                kmh = readCarInt(ReadOnlyID.ID_SPEED_GAUGE_DISPLAY, 0, 400);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (gp != null) {
                String g = gp.get();
                if (g != null) gear = g;
            } else {
                int g = readCarInt(ReadOnlyID.ID_GEARBOX_STATE, 0, 20);
                if (g == 1) gear = "P";
                else if (g == 2) gear = "R";
                else if (g == 3) gear = "N";
                else if (g > 3) gear = "D" + (g - 3);
            }
        } catch (Throwable ignored) {
        }
        String line2 = kmh + " KM/SA";
        if (!gear.isEmpty()) {
            line2 += " VITES:" + gear;
        }
        return new String[]{now, line2};
    }

    /** UI yokken (servisten baslayan kayit) hiz/vites dogrudan arac verisinden okunur. */
    private static int readCarInt(int id, int min, int max) {
        CarInfoProxy proxy = CarInfoProxy.getInstance();
        if (!proxy.isServiceConnnected()) return 0;
        int[] v = proxy.getItemValues(VDEventCarInfo.MODULE_READONLY_INFO, id);
        if (v == null || v.length == 0 || v[0] < min || v[0] > max) return 0;
        return v[0];
    }

    private void setRecordingService(boolean start) {
        try {
            Intent i = new Intent(app, RecordingService.class);
            if (start) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    app.startForegroundService(i);
                } else {
                    app.startService(i);
                }
            } else {
                app.stopService(i);
            }
        } catch (Throwable ignored) {
        }
    }

    private void notifyState() {
        for (Listener l : listeners) {
            l.onStateChanged();
        }
    }

    /** Recorder geri cagrilari (main thread); kayit kaynagini tasir. */
    private final class RecorderCallbacks implements CameraRecorder.Listener {
        private final Source src;

        RecorderCallbacks(Source src) {
            this.src = src;
        }

        @Override
        public void onStarted(File file) {
            starting = false;
            setRecordingActiveFlag(true);
            setRecordingService(true);
            // Elle kayit on temizlik yapmaz: yer ilk tick'i beklemeden hemen acilir.
            if (src == Source.MANUAL_USB || src == Source.AUTO_USB) enforceUsbSpace();
            updateAutoStatus();
            for (Listener l : listeners) l.onStarted(src, file);
            notifyState();
        }

        @Override
        public void onStopped(File file, long elapsedMs) {
            if (!recorder.isBusy()) {
                source = Source.NONE;
                setRecordingActiveFlag(false);
            }
            setRecordingService(false);
            updateAutoStatus();
            for (Listener l : listeners) l.onStopped(src, file, elapsedMs);
            refreshStorageAsync();
            notifyState();
            // Mod degisimi gibi durdurmalarda otomatik kayit 10 sn beklemeden surer.
            if (src == Source.AUTO_INTERNAL || src == Source.AUTO_USB) tick();
        }

        @Override
        public void onError(String message) {
            starting = false;
            if (!recorder.isBusy()) {
                source = Source.NONE;
                setRecordingActiveFlag(false);
            }
            setRecordingService(false);
            if (src == Source.AUTO_INTERNAL || src == Source.AUTO_USB) {
                setFailure(AutoStatus.ERROR, message);
            }
            for (Listener l : listeners) l.onError(src, message);
            refreshStorageAsync();
            notifyState();
        }
    }
}

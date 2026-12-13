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

import com.mapcontrol.BuildConfig;
import com.mapcontrol.ProcessRole;
import com.mapcontrol.dvr.DvrController.AutoStatus;
import com.mapcontrol.dvr.DvrController.ExportCallback;
import com.mapcontrol.dvr.DvrController.DeleteCallback;
import com.mapcontrol.dvr.DvrController.ClipsCallback;
import com.mapcontrol.dvr.DvrController.Listener;
import com.mapcontrol.dvr.DvrController.ManualStart;
import com.mapcontrol.dvr.DvrController.Source;
import com.mapcontrol.dvr.DvrController.StorageInfo;
import com.mapcontrol.dvr.ipc.DvrKeys;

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

import static com.mapcontrol.dvr.DvrController.ALL_CAM_MASK;
import static com.mapcontrol.dvr.DvrController.MIN_USB_FIT_MINUTES;
import static com.mapcontrol.dvr.DvrController.PREFS;
import static com.mapcontrol.dvr.DvrController.RESERVE_BYTES;
import static com.mapcontrol.dvr.DvrController.SEGMENT_MS;
import static com.mapcontrol.dvr.DvrController.USB_DIR_NAME;
import static com.mapcontrol.dvr.DvrController.USB_EXPORT_DIR_NAME;
import static com.mapcontrol.dvr.DvrController.camsOf;
import static com.mapcontrol.dvr.DvrController.findUsbRoot;
import static com.mapcontrol.dvr.DvrController.usbClipDirs;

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
 * {@link DvrController#RESERVE_BYTES} kalir. Klipler zaman damgasi + artan "_id_N" ile adlandirilir
 * (son id'den devam eder, yoksa 1); rezerv asilmaya basladiginda en kucuk id'li klipten
 * baslanarak yer acilana kadar silinir. Tarihe gore silme yoktur.
 *
 * Tum durum main thread'de tutulur; dosya tarama/silme {@code dvr-io} thread'indedir.
 */
public final class DvrCore {
    private static final String TAG = "DvrCore";

    /** Arac ici kayit boyutu: tek mozaik dosya (s_), tek encoder. */
    private static final int INTERNAL_WIDTH = 960;
    private static final int INTERNAL_HEIGHT = 600;

    /** Rezervin ustunde kayda baslamak icin gereken en az sure. */
    private static final long MIN_INTERNAL_START_MINUTES = 10;
    /**
     * Kayit surerken rezervin ustunde tutulan tampon: bir klibin (3 dk) + 1 dk boyutu.
     * Sonraki klip acilmadan once bu kadar yer yoksa en kucuk id'li klipler silinir.
     */
    private static final long HEADROOM_MINUTES = SEGMENT_MS / 60_000L + 1;

    private static final String KEY_AUTO_INTERNAL = DvrKeys.AUTO_INTERNAL;
    private static final String KEY_AUTO_USB = DvrKeys.AUTO_USB;
    private static final String KEY_RES_INDEX = DvrKeys.RES_INDEX;
    /** USB kayit duzeni: false tek tuval (mozaik), true secili kameralar ayri dosyalarda. */
    private static final String KEY_USB_SEPARATE = DvrKeys.USB_SEPARATE;
    /** Ayri USB kaydinda kameralar: bit i = kamera i (0=On,1=Sag,2=Sol,3=Arka). */
    private static final String KEY_USB_CAM_MASK = DvrKeys.USB_CAM_MASK;
    /** Kayit isleme yolu: varsayilan CPU; GPU secilirken risk uyarisi gosterilir. Secilen yol kurulamazsa digeri denenir. */
    private static final String KEY_CPU_RENDER = DvrKeys.CPU_RENDER;
    /** USB dongusel silmede bir seferde acilacak alan (dk); 0 = klip klip (eski davranis). */
    private static final String KEY_USB_CLEAN_MINUTES = DvrKeys.USB_CLEAN_MINUTES;
    /** Kayitta duz gorunum: sinyal kamerasindaki "Duz gorunum" ile ayni kismi balik gozu duzeltmesi. */
    private static final String KEY_RECORD_FLAT = DvrKeys.RECORD_FLAT;
    /** Kamera tamponlari onbellekli ("hizli okuma"); varsayilan kapali, acarken risk uyarisi gosterilir. */
    private static final String KEY_ION_CACHED = DvrKeys.ION_CACHED;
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
    /** USB ayrilirken otomatik kayit ve kameralar bu sure kapali kalir (vold isi bitsin). */
    private static final long VOLUME_STOP_HOLD_MS = 15_000;
    /** Sinyal geldiginde kameralarin kapanmasi icin en fazla bekleme. */
    private static final long VOLUME_STOP_WAIT_MS = 5_000;
    /** Kayit uyarisi (kaydirarak kapatma / guncelleme) bir kez gosterildi. */
    private static final String KEY_KILL_WARNING_SHOWN = "killWarningShown";

    private static final long TICK_MS = 10_000;
    private static final long RETRY_MS = 30_000;
    private static final String HUB_TAG_PROBE = "dvr-auto";

    private static volatile DvrCore instance;

    /** Oluşturmadan mevcut örneği döndürür (tanılama: yan etkisiz okuma). */
    public static DvrCore peek() {
        return instance;
    }

    public static synchronized DvrCore get(Context context) {
        if (instance == null) {
            if (ProcessRole.current(context) != ProcessRole.CAM) {
                if (BuildConfig.DEBUG) {
                    throw new IllegalStateException("DvrCore yalniz :cam surecinde");
                }
                Log.w(TAG, "DvrCore :cam disinda olusturuluyor");
            }
            instance = new DvrCore(context.getApplicationContext());
        }
        return instance;
    }

    /**
     * Çöken süreçte açık klibi kapatır. Ana iş parçacığı ölmüş olabileceği için ona iş göndermez,
     * kilit almaz (çökme kilit altında olmuş olabilir) ve denetleyici henüz yoksa oluşturmaz.
     */
    public static void finishRecordingForCrash(long timeoutMs) throws InterruptedException {
        DvrCore controller = instance;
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
    private volatile StorageInfo storage = initialStorage();
    /** Ana surecten itilen son hiz/vites (:cam surecinde arac servisi yok). */
    private volatile boolean overlayPushed;
    private volatile int overlaySpeedKmh;
    private volatile String overlayGear = "";
    private boolean ticking;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            tick();
            main.postDelayed(this, TICK_MS);
        }
    };

    private DvrCore(Context app) {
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
        return prefs.getBoolean(KEY_ION_CACHED, false);
    }

    /**
     * Hizli okumayi acar/kapatir ve kameralari yeni modla yeniden acar. Varsayilan
     * kapali. Akislar acikken surecin olmesiyle gelen sistem cokmesi aracta iki modda da goruldu,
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

    /** Ana surecin gonderdigi hiz/vites; kayit yazisi yalniz bunu kullanir. */
    public void setVehicleOverlay(int speedKmh, String gear) {
        overlaySpeedKmh = speedKmh;
        overlayGear = gear != null ? gear : "";
        overlayPushed = true;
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

    /** :cam sureci ayari yazar (camera360 dosyasinin tek yazari). */
    public void setUsbResIndex(int index) {
        int i = Math.max(0, Math.min(CameraRecorder.RESOLUTIONS.length - 1, index));
        prefs.edit().putInt(KEY_RES_INDEX, i).apply();
        notifyState();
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

    public boolean isCpuRender() {
        return prefs.getBoolean(KEY_CPU_RENDER, true);
    }

    /** Sonraki kayitta gecerli olur (suren kayit degismez). */
    public void setCpuRender(boolean cpu) {
        prefs.edit().putBoolean(KEY_CPU_RENDER, cpu).apply();
        notifyState();
    }

    public boolean isRecordFlat() {
        return prefs.getBoolean(KEY_RECORD_FLAT, false);
    }

    /** Sonraki kayitta gecerli olur; yalnizca GPU kayit yolunda uygulanir. */
    public void setRecordFlat(boolean on) {
        prefs.edit().putBoolean(KEY_RECORD_FLAT, on).apply();
        notifyState();
    }

    /** Kayit kare hizi; tum kayitlar (arac ici ve USB) icin gecerlidir. */
    public int getRecordFps() {
        return CameraRecorder.validFps(prefs.getInt(DvrKeys.RECORD_FPS, CameraRecorder.DEFAULT_FPS));
    }

    /** Sonraki kayitta gecerli olur (suren kayit degismez). */
    public void setRecordFps(int fps) {
        prefs.edit().putInt(DvrKeys.RECORD_FPS, CameraRecorder.validFps(fps)).apply();
        notifyState();
    }

    /** USB dolunca bir seferde acilacak alan, dakika (0 = klip klip). */
    public int getUsbCleanMinutes() {
        return DvrController.validCleanMinutes(prefs.getInt(KEY_USB_CLEAN_MINUTES, 0));
    }

    /** Suren kayitta da bir sonraki denetimde (10 sn) gecerli olur. */
    public void setUsbCleanMinutes(int minutes) {
        prefs.edit().putInt(KEY_USB_CLEAN_MINUTES, minutes).apply();
        notifyState();
    }

    /** Arac ici kayit alani dolunca bir seferde acilacak alan, dakika (0 = klip klip). */
    public int getInternalCleanMinutes() {
        return DvrController.validCleanMinutes(prefs.getInt(DvrKeys.INTERNAL_CLEAN_MINUTES, 0));
    }

    /** Suren kayitta da bir sonraki denetimde (10 sn) gecerli olur. */
    public void setInternalCleanMinutes(int minutes) {
        prefs.edit().putInt(DvrKeys.INTERNAL_CLEAN_MINUTES, minutes).apply();
        notifyState();
    }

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

    /** Ana surece gonderilecek durum goruntusu. */
    public com.mapcontrol.dvr.ipc.DvrSnapshot snapshot() {
        com.mapcontrol.dvr.ipc.DvrSnapshot s = new com.mapcontrol.dvr.ipc.DvrSnapshot();
        s.connected = true;
        s.ignitionOn = isIgnitionOn();
        s.cameraSupported = cameraSupported;
        s.recording = isRecording();
        s.recordingUsb = isRecordingUsb();
        s.recordingInternal = isRecordingInternal();
        s.suspended = suspended;
        s.autoInternal = isAutoInternalEnabled();
        s.autoUsb = isAutoUsbEnabled();
        s.usbSeparate = isUsbSeparate();
        s.cpuRender = isCpuRender();
        s.recordFlat = isRecordFlat();
        s.fastRead = isCameraFastReadEnabled();
        s.killWarningShown = !shouldShowKillWarning();
        s.canEnableAutoInternal = canEnableAutoInternal();
        s.canEnableAutoUsb = canEnableAutoUsb();
        CameraHub hub = CameraHub.get();
        s.installHold = hub.isInstallHold();
        s.recorderBusy = recorder.isBusy();
        s.source = getSource().ordinal();
        s.autoStatus = autoStatus.ordinal();
        s.usbResIndex = getUsbResIndex();
        s.usbCamMask = getUsbCamMask();
        s.usbCleanMinutes = getUsbCleanMinutes();
        s.internalCleanMinutes = getInternalCleanMinutes();
        s.recordFps = getRecordFps();
        s.bigCam = CameraGlEngine.get().getBigCam();
        for (int i = 0; i < s.camStates.length; i++) {
            s.camStates[i] = hub.getState(i);
            try {
                s.camErrors[i] = HabNative.hubError(i);
            } catch (Throwable t) {
                s.camErrors[i] = null;
            }
        }
        s.elapsedMs = recorder.getElapsedMs();
        s.totalBytes = recorder.getTotalBytes();
        s.autoBytesPerMinute = autoBytesPerMinute();
        s.lastError = lastError;
        s.internalDir = internalDir != null ? internalDir.getAbsolutePath() : null;
        File out = recorder.getOutFile();
        s.outFile = out != null ? out.getAbsolutePath() : null;
        List<File> outs = recorder.getOutFiles();
        List<String> outPaths = new ArrayList<>();
        if (outs != null) {
            for (File f : outs) {
                if (f != null) outPaths.add(f.getAbsolutePath());
            }
        }
        s.outFiles = outPaths.toArray(new String[0]);
        s.activeBases = activeBases().toArray(new String[0]);
        StorageInfo st = storage;
        s.storageWritable = st.writable;
        s.storageFree = st.freeBytes;
        s.storageTotal = st.totalBytes;
        s.storageClipsBytes = st.clipsBytes;
        s.storageOldestMs = st.oldestClipMs;
        s.storageBytesPerMinute = st.bytesPerMinute;
        s.storageClipCount = st.clipCount;
        return s;
    }

    public long autoBytesPerMinute() {
        return internalBytesPerMinute();
    }

    private static StorageInfo initialStorage() {
        StorageInfo info = new StorageInfo();
        info.bytesPerMinute = internalBytesPerMinute();
        return info;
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
        main.post(() -> {
            holdUntilMs = 0;
            if (ticking) tick();
        });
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
        recorder.setRecordDewarp(isRecordFlat() ? TurnCamera.FLAT_STRENGTH : 0f);
        recorder.setFps(getRecordFps());
        recorder.start(dir, new RecorderCallbacks(src), w, h, cams, SEGMENT_MS, true, cpu);
        Log.i(TAG, "kayit istendi: " + src + " -> " + dir + " " + w + "x" + h + "@" + getRecordFps() + " "
                + (cams == null ? "mozaik" : "ayri " + java.util.Arrays.toString(cams)) + (cpu ? " CPU" : ""));
    }

    /**
     * USB kaydinda (elle/otomatik) bir klip + 1 dk kadar bos alan tutar. Altina dusunce en eski
     * id'li klipleri, Gelismis ayarlardaki "bir seferde acilacak alan" kadar yer acilana dek siler
     * (0 = yalnizca alt sinira kadar, klip klip). Silinecek klip kalmadiysa kaydi durdurur.
     */
    private void enforceUsbSpace() {
        File usb = findUsbRoot(app);
        if (usb == null) {
            return; // MEDIA_EJECT kaydi zaten durdurur
        }
        final File dir = new File(usb, USB_DIR_NAME);
        final long bpm = recorder.currentBytesPerMinute();
        final long headroom = HEADROOM_MINUTES * bpm;
        final long target = getUsbCleanMinutes() * bpm;
        final Set<String> active = activeBases();
        final Source src = source;
        io.execute(() -> {
            // Alt sinir headroom; altina dusunce secilen alan (en fazla diskin yarisi) acilana kadar silinir.
            long high = target;
            long total = DvrClipStore.totalSpaceBytes(dir);
            if (total > 0) high = Math.min(high, total / 2);
            long free = DvrClipStore.freeRange(dir, headroom, high, active, true);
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

    /**
     * Silmenin duracagi bos alan: rezerv + secilen alan; en fazla kayit alaninin yarisi acilir ki
     * kucuk alanda tek seferde butun klipler gitmesin. Alt sinirin altina inmez.
     */
    static long internalCleanTarget(long low, long freeBytes, long clipsBytes, long cleanBytes) {
        long budget = Math.max(0, freeBytes + clipsBytes - RESERVE_BYTES);
        return Math.max(low, RESERVE_BYTES + Math.min(cleanBytes, budget / 2));
    }

    private void enforceInternalSpace(Set<String> active) {
        long headroom = HEADROOM_MINUTES * autoBytesPerMinute();
        long low = RESERVE_BYTES + headroom;
        long free = DvrClipStore.freeBytes(internalDir);
        if (free >= 0 && free < low) {
            // Klip listesi yalnizca silme gerekince taranir.
            long clips = getInternalCleanMinutes() == 0 ? 0
                    : DvrClipStore.totalBytes(DvrClipStore.list(internalDir, active));
            free = DvrClipStore.freeUpTo(internalDir, internalCleanTarget(low, free, clips,
                    getInternalCleanMinutes() * autoBytesPerMinute()), active);
        }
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

    private String[] overlayLines() {
        String now = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                .format(new java.util.Date());
        int kmh = overlayPushed ? Math.max(0, overlaySpeedKmh) : 0;
        String gear = overlayPushed ? overlayGear : "";
        String line2 = kmh + " KM/SA";
        if (!gear.isEmpty()) {
            line2 += " VITES:" + gear;
        }
        return new String[]{now, line2};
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
            if (src == Source.AUTO_INTERNAL || src == Source.AUTO_USB) {
                setFailure(AutoStatus.ERROR, message);
            }
            for (Listener l : listeners) l.onError(src, message);
            refreshStorageAsync();
            notifyState();
        }
    }
}

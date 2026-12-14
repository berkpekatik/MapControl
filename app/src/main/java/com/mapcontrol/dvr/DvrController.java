package com.mapcontrol.dvr;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;
import android.view.Surface;

import com.mapcontrol.BuildConfig;
import com.mapcontrol.dvr.ipc.CameraClient;
import com.mapcontrol.dvr.ipc.ClipParcel;
import com.mapcontrol.dvr.ipc.DvrClientState;
import com.mapcontrol.dvr.ipc.DvrKeys;
import com.mapcontrol.dvr.ipc.DvrSnapshot;
import com.mapcontrol.dvr.ipc.ICameraService;
import com.mapcontrol.dvr.ipc.IpcThreadGuard;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Ana surecin kamera/kayit cephesi. Gercek is {@code :cam} surecindeki {@link DvrCore}'dadir;
 * bu sinif ayni imzalari korur, ayar/komutlari AIDL ile iletir ve {@link DvrSnapshot} onbellegini
 * okur. Dinleyiciler ana thread'de cagrilir. Senkron (sonuc donen) cagrilar yalnizca arka plan
 * thread'inden yapilmalidir; ana thread'den yalnizca oneway cagrilar vardir.
 */
public final class DvrController {
    private static final String TAG = "DvrController";

    public enum Source { NONE, MANUAL_USB, AUTO_USB, AUTO_INTERNAL }

    public enum AutoStatus {
        OFF, WAITING_IGNITION, STARTING, RECORDING, SUSPENDED,
        NO_CAMERA, NOT_WRITABLE, LOW_SPACE, NO_USB, USB_FULL, ERROR
    }

    /** {@link #startManualUsbAsync} sonucu. */
    public enum ManualStart { STARTED, UNSUPPORTED, BLOCKED_INTERNAL, BUSY, NO_USB, NOT_WRITABLE, USB_FULL, NO_CAMERA }

    public static final String USB_DIR_NAME = "MapControl";
    public static final String USB_EXPORT_DIR_NAME = "Klipler";
    /** Arac ici kayitta her zaman bos birakilacak alan. */
    public static final long RESERVE_BYTES = 2_000_000_000L;
    public static final long SEGMENT_MS = 3 * 60_000L;
    public static final long MIN_USB_FIT_MINUTES = 10;
    public static final String PREFS = "camera360";
    public static final int[] CLEAN_MINUTE_OPTIONS = {0, 10, 20, 30};
    public static final int ALL_CAM_MASK = 0xF;

    /** DvrCore.PREPARE_INSTALL_TIMEOUT_MS (20 sn) + binder payi; ikisi esit tutulmali. */
    private static final long PREPARE_INSTALL_CALL_MS = 20_000 + 2_000;
    private static final long SYNC_CALL_MS = 3000;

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

    /** Arac ici depolama ozeti. */
    public static final class StorageInfo {
        public boolean writable;
        public long freeBytes = -1;
        public long totalBytes = -1;
        public long clipsBytes;
        public int clipCount;
        public long oldestClipMs;
        /** Hesaplandigi andaki kayit modunun dakikalik boyutu. */
        public long bytesPerMinute;

        /** Klipler icin kullanilabilecek toplam alan: bos + mevcut klipler - rezerv. */
        public long recordBudgetBytes() {
            if (freeBytes < 0) return 0;
            return Math.max(0, freeBytes + clipsBytes - RESERVE_BYTES);
        }

        public long capacityMinutes() {
            return bytesPerMinute > 0 ? recordBudgetBytes() / bytesPerMinute : 0;
        }
    }

    public interface ClipsCallback {
        void onClips(List<DvrClipStore.Clip> clips);
    }

    public interface ExportCallback {
        void onProgress(int percent);

        void onDone(File targetDir, String error);
    }

    public interface DeleteCallback {
        void onDeleted(int clipCount);
    }

    /** Ana thread'de cagrilir. */
    public interface ParkPhotoCallback {
        void onResult(boolean ok, String note, long capturedAt);
    }

    private interface RemoteCall {
        void run(ICameraService s) throws RemoteException;
    }

    private interface SyncCall {
        boolean run(ICameraService s) throws RemoteException;
    }

    private static volatile DvrController instance;

    /** Olusturmadan mevcut ornegi dondurur (tanilama: yan etkisiz okuma). */
    public static DvrController peek() {
        return instance;
    }

    public static synchronized DvrController get(Context context) {
        if (instance == null) {
            instance = new DvrController(context.getApplicationContext());
        }
        return instance;
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final CameraClient client;
    private final DvrClientState state;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final List<CameraHub.StateListener> camStateListeners = new CopyOnWriteArrayList<>();
    private volatile CameraGlEngine.FpsListener fpsListener;
    private final boolean cameraSupported = new File("/dev/hab").exists();
    private volatile int[] camStates = new int[4];
    private volatile File internalDirFallback;

    private final AtomicInteger requestIds = new AtomicInteger();
    private final AtomicInteger auxTokens = new AtomicInteger();
    private final Map<Integer, Consumer<ManualStart>> manualCbs = new ConcurrentHashMap<>();
    private final Map<Integer, ClipsCallback> clipCbs = new ConcurrentHashMap<>();
    private final Map<Integer, ExportCallback> exportCbs = new ConcurrentHashMap<>();
    private final Map<Integer, DeleteCallback> deleteCbs = new ConcurrentHashMap<>();
    private final Map<Integer, ParkPhotoCallback> parkCbs = new ConcurrentHashMap<>();
    private final Map<Integer, Runnable> auxReleased = new ConcurrentHashMap<>();

    /** Yeniden baglaninca :cam'a tekrar gonderilen durum. */
    private final Object replayLock = new Object();
    private Surface previewSurface;
    private int previewW;
    private int previewH;
    private Boolean previewEnabled;
    private Surface auxSurface;
    private int auxW;
    private int auxH;
    private int auxCam;
    private float auxDewarp;
    private Integer bigCam;
    private Float dewarp;
    private Integer powerMode;
    private final Set<String> hubTags = new HashSet<>();

    /** Senkron cagrilar icin (Future ile zaman asimi). */
    private final ExecutorService syncPool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "dvr-ipc");
        t.setDaemon(true);
        return t;
    });
    /** USB yoklamasi: StorageManager binder cagrisi ana thread'i tutmasin. */
    private final ExecutorService usbProbe = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "dvr-usb");
        t.setDaemon(true);
        return t;
    });

    private DvrController(Context app) {
        this.app = app;
        this.client = CameraClient.get(app);
        this.state = client.state();
        client.setReplay(this::replayTo);
        client.setEvents(events);
    }

    // ---------- Baglanti ----------

    /** Servis (veya UI) acilisinda cagrilir; :cam'i baslatir ve baglanir. */
    public void start() {
        client.start();
    }

    public boolean isConnected() {
        return state.get().connected && client.isConnected();
    }

    private void call(RemoteCall c) {
        client.run(s -> {
            try {
                c.run(s);
            } catch (RemoteException e) {
                Log.w(TAG, ":cam cagrisi basarisiz", e);
            }
        });
    }

    /**
     * Sonuc donen cagri: arka plan thread'i gerekir; baglanti yoksa timeoutMs boyunca baglanmayi bekler.
     * Hata/zaman asiminda false.
     */
    private boolean sync(String what, long timeoutMs, SyncCall c) {
        IpcThreadGuard.checkNotMain(Looper.myLooper() == Looper.getMainLooper(), BuildConfig.DEBUG);
        client.start();
        long t0 = System.currentTimeMillis();
        final ICameraService svc = client.await(timeoutMs);
        if (svc == null) {
            Log.w(TAG, what + ": :cam baglantisi yok");
            return false;
        }
        long left = Math.max(1, timeoutMs - (System.currentTimeMillis() - t0));
        Callable<Boolean> task = () -> c.run(svc);
        Future<Boolean> f = syncPool.submit(task);
        try {
            return Boolean.TRUE.equals(f.get(left, TimeUnit.MILLISECONDS));
        } catch (Exception e) {
            Log.w(TAG, what + " tamamlanamadi", e);
            f.cancel(true);
            return false;
        }
    }

    /** Baglanti kurulunca (bekleyen cagrilardan once) son durum yeniden gonderilir. */
    private void replayTo(ICameraService s) {
        try {
            synchronized (replayLock) {
                if (powerMode != null) s.setPowerMode(powerMode);
                if (dewarp != null) s.setDewarp(dewarp);
                if (bigCam != null) s.setBigCam(bigCam);
                if (previewEnabled != null) s.setPreviewEnabled(previewEnabled);
                if (previewSurface != null && previewSurface.isValid()) {
                    s.setPreviewSurface(previewSurface, previewW, previewH);
                }
                if (auxSurface != null && auxSurface.isValid()) {
                    s.setAuxOutput(auxSurface, auxW, auxH, auxCam, auxDewarp);
                }
                for (String tag : hubTags) s.acquireHub(tag);
            }
        } catch (RemoteException e) {
            Log.w(TAG, "yeniden gonderim basarisiz", e);
        }
    }

    // ---------- Dinleyiciler ----------

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public void addCameraStateListener(CameraHub.StateListener l) {
        if (l != null && !camStateListeners.contains(l)) camStateListeners.add(l);
    }

    public void removeCameraStateListener(CameraHub.StateListener l) {
        camStateListeners.remove(l);
    }

    public void setFpsListener(CameraGlEngine.FpsListener l) {
        fpsListener = l;
    }

    private void notifyState() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            for (Listener l : listeners) l.onStateChanged();
        } else {
            main.post(() -> {
                for (Listener l : listeners) l.onStateChanged();
            });
        }
    }

    private static Source sourceOf(int ordinal) {
        Source[] v = Source.values();
        return ordinal >= 0 && ordinal < v.length ? v[ordinal] : Source.NONE;
    }

    private static File fileOf(String path) {
        return path != null ? new File(path) : null;
    }

    /** CameraClient'tan ana thread'de gelen olaylar. */
    private final CameraClient.Events events = new CameraClient.Events() {
        @Override
        public void onSnapshot(DvrSnapshot s) {
            if (s.camStates != null && s.camStates.length >= 4) camStates = s.camStates.clone();
            notifyState();
        }

        @Override
        public void onStarted(int source, String file) {
            Source src = sourceOf(source);
            File f = fileOf(file);
            for (Listener l : listeners) l.onStarted(src, f);
        }

        @Override
        public void onStopped(int source, String file, long elapsedMs) {
            Source src = sourceOf(source);
            File f = fileOf(file);
            for (Listener l : listeners) l.onStopped(src, f, elapsedMs);
        }

        @Override
        public void onError(int source, String message) {
            Source src = sourceOf(source);
            for (Listener l : listeners) l.onError(src, message);
        }

        @Override
        public void onCameraState(int cam, int st) {
            int[] a = camStates;
            if (cam >= 0 && cam < a.length) a[cam] = st;
            for (CameraHub.StateListener l : camStateListeners) l.onCameraState(cam, st);
        }

        @Override
        public void onFps(int cam, int fps) {
            CameraGlEngine.FpsListener l = fpsListener;
            if (l != null) l.onFps(cam, fps);
        }

        @Override
        public void onAuxReleased(int token) {
            Runnable r = auxReleased.remove(token);
            if (r != null) r.run();
        }

        @Override
        public void onClips(int requestId, List<ClipParcel> clips) {
            ClipsCallback cb = clipCbs.remove(requestId);
            if (cb == null) return;
            List<DvrClipStore.Clip> out = null;
            if (clips != null) {
                out = new ArrayList<>(clips.size());
                for (ClipParcel p : clips) {
                    File[] cams = new File[p.camFiles != null ? p.camFiles.length : 0];
                    for (int i = 0; i < cams.length; i++) cams[i] = fileOf(p.camFiles[i]);
                    out.add(DvrClipStore.Clip.rebuild(p.base, p.timeMs, p.id, p.bytes, cams, fileOf(p.mosaic)));
                }
            }
            cb.onClips(out);
        }

        @Override
        public void onExportProgress(int requestId, int percent) {
            ExportCallback cb = exportCbs.get(requestId);
            if (cb != null) cb.onProgress(percent);
        }

        @Override
        public void onExportDone(int requestId, String targetDir, String error) {
            ExportCallback cb = exportCbs.remove(requestId);
            if (cb != null) cb.onDone(fileOf(targetDir), error);
        }

        @Override
        public void onDeleted(int requestId, int clipCount) {
            DeleteCallback cb = deleteCbs.remove(requestId);
            if (cb != null) cb.onDeleted(clipCount);
        }

        @Override
        public void onManualStart(int requestId, int result) {
            Consumer<ManualStart> cb = manualCbs.remove(requestId);
            if (cb == null) return;
            ManualStart[] v = ManualStart.values();
            cb.accept(result >= 0 && result < v.length ? v[result] : ManualStart.NO_CAMERA);
        }

        @Override
        public void onParkPhoto(int requestId, boolean ok, String note, long capturedAt) {
            ParkPhotoCallback cb = parkCbs.remove(requestId);
            if (cb != null) cb.onResult(ok, note, capturedAt);
        }

        @Override
        public void onDisconnected() {
            // :cam oldu: yanit beklenen istekleri bosa dusur, aux yuzeyi zaten serbest.
            for (Integer id : new ArrayList<>(manualCbs.keySet())) {
                Consumer<ManualStart> cb = manualCbs.remove(id);
                if (cb != null) cb.accept(ManualStart.NO_CAMERA);
            }
            for (Integer id : new ArrayList<>(clipCbs.keySet())) {
                ClipsCallback cb = clipCbs.remove(id);
                if (cb != null) cb.onClips(null);
            }
            for (Integer id : new ArrayList<>(exportCbs.keySet())) {
                ExportCallback cb = exportCbs.remove(id);
                if (cb != null) cb.onDone(null, "cam");
            }
            for (Integer id : new ArrayList<>(deleteCbs.keySet())) {
                DeleteCallback cb = deleteCbs.remove(id);
                if (cb != null) cb.onDeleted(0);
            }
            for (Integer id : new ArrayList<>(parkCbs.keySet())) {
                ParkPhotoCallback cb = parkCbs.remove(id);
                if (cb != null) cb.onResult(false, "disconnected", 0);
            }
            for (Integer id : new ArrayList<>(auxReleased.keySet())) {
                Runnable r = auxReleased.remove(id);
                if (r != null) r.run();
            }
            int[] a = new int[4];
            for (int i = 0; i < a.length; i++) a[i] = CameraHub.STATE_CONNECTING;
            camStates = a;
            for (int cam = 0; cam < a.length; cam++) {
                for (CameraHub.StateListener l : camStateListeners) l.onCameraState(cam, a[cam]);
            }
            notifyState();
        }
    };

    // ---------- Disaridan gelen olaylar ----------

    /** MapControlService powermode degisince cagirir (herhangi bir thread). */
    public void onPowerMode(int mode) {
        synchronized (replayLock) {
            powerMode = mode;
        }
        call(s -> s.setPowerMode(mode));
    }

    public boolean isIgnitionOn() {
        return state.get().ignitionOn;
    }

    /** Ana surecin gonderdigi hiz/vites (kayit yazisi icin). */
    public void setVehicleOverlay(int speedKmh, String gear) {
        call(s -> s.setVehicleOverlay(speedKmh, gear));
    }

    // ---------- Ayarlar ----------

    public boolean shouldShowKillWarning() {
        return !state.get().killWarningShown;
    }

    public void markKillWarningShown() {
        state.get().killWarningShown = true;
        call(ICameraService::markKillWarningShown);
    }

    public boolean isCameraFastReadEnabled() {
        return state.get().fastRead;
    }

    public void setCameraFastReadEnabled(boolean enabled) {
        setBoolSetting(DvrKeys.ION_CACHED, enabled);
    }

    /** Arac ici kayit klasoru; :cam baglanmadan once de bilinir (ayni yol). */
    public File getInternalDir() {
        String d = state.get().internalDir;
        if (d != null) return new File(d);
        File f = internalDirFallback;
        if (f == null) {
            File ext = app.getExternalFilesDir(null);
            f = new File(ext != null ? ext : app.getFilesDir(), "DVR");
            internalDirFallback = f;
        }
        return f;
    }

    public boolean isAutoInternalEnabled() {
        return state.get().autoInternal;
    }

    public boolean isAutoUsbEnabled() {
        return state.get().autoUsb;
    }

    public boolean isInstallHold() {
        return state.get().installHold;
    }

    /** Kamera icin son hub hatasi (null = yok); anlik goruntuden. */
    public String getCameraError(int cam) {
        String[] e = state.get().camErrors;
        return e != null && cam >= 0 && cam < e.length ? e[cam] : null;
    }

    public boolean isCameraSupported() {
        return cameraSupported;
    }

    public boolean canEnableAutoInternal() {
        return state.get().canEnableAutoInternal;
    }

    public boolean canEnableAutoUsb() {
        return state.get().canEnableAutoUsb;
    }

    /** Senkron :cam cagrisi; yalnizca arka plan thread'inden. */
    public boolean setAutoInternalEnabled(boolean enabled) {
        boolean ok = sync("setAutoInternalEnabled", SYNC_CALL_MS, s -> s.setAutoInternalEnabled(enabled));
        if (ok) {
            state.setBool(DvrKeys.AUTO_INTERNAL, enabled);
            notifyState();
        }
        return ok;
    }

    /** Senkron :cam cagrisi; yalnizca arka plan thread'inden. */
    public boolean setAutoUsbEnabled(boolean enabled) {
        boolean ok = sync("setAutoUsbEnabled", SYNC_CALL_MS, s -> s.setAutoUsbEnabled(enabled));
        if (ok) {
            state.setBool(DvrKeys.AUTO_USB, enabled);
            notifyState();
        }
        return ok;
    }

    public int getUsbResIndex() {
        return state.get().usbResIndex;
    }

    public void setUsbResIndex(int index) {
        setIntSetting(DvrKeys.RES_INDEX, index);
    }

    public boolean isUsbSeparate() {
        return state.get().usbSeparate;
    }

    public void setUsbSeparate(boolean separate) {
        setBoolSetting(DvrKeys.USB_SEPARATE, separate);
    }

    public int getUsbCamMask() {
        int m = state.get().usbCamMask & ALL_CAM_MASK;
        return m == 0 ? ALL_CAM_MASK : m;
    }

    /** Bos maske yok sayilir (en az bir kamera kalmali). */
    public void setUsbCamMask(int mask) {
        mask &= ALL_CAM_MASK;
        if (mask == 0) return;
        setIntSetting(DvrKeys.USB_CAM_MASK, mask);
    }

    /** USB kaydinin kameralari: null tek tuval; aksi halde kamera sirasiyla secili kameralar. */
    public int[] usbRecordCams() {
        return isUsbSeparate() ? camsOf(getUsbCamMask()) : null;
    }

    /** USB kaydinda es zamanli dosya sayisi (alan hesabi icin). */
    public int usbStreamCount() {
        return streamCount(isUsbSeparate(), getUsbCamMask());
    }

    static int streamCount(boolean separate, int camMask) {
        return separate ? camsOf(camMask).length : 1;
    }

    public static int[] camsOf(int mask) {
        int n = Integer.bitCount(mask & ALL_CAM_MASK);
        int[] out = new int[n];
        int k = 0;
        for (int cam = 0; cam < 4; cam++) {
            if ((mask & (1 << cam)) != 0) out[k++] = cam;
        }
        return out;
    }

    public boolean isCpuRender() {
        return state.get().cpuRender;
    }

    public void setCpuRender(boolean cpu) {
        setBoolSetting(DvrKeys.CPU_RENDER, cpu);
    }

    public boolean isRecordFlat() {
        return state.get().recordFlat;
    }

    public void setRecordFlat(boolean on) {
        setBoolSetting(DvrKeys.RECORD_FLAT, on);
    }

    /** USB dolunca bir seferde acilacak alan, dakika (0 = klip klip). */
    public int getRecordFps() {
        return state.get().recordFps;
    }

    /** Sonraki kayitta gecerli olur. */
    public void setRecordFps(int fps) {
        setIntSetting(DvrKeys.RECORD_FPS, fps);
    }

    public int getUsbCleanMinutes() {
        return validCleanMinutes(state.get().usbCleanMinutes);
    }

    public int getInternalCleanMinutes() {
        return validCleanMinutes(state.get().internalCleanMinutes);
    }

    public void setInternalCleanMinutes(int minutes) {
        setIntSetting(DvrKeys.INTERNAL_CLEAN_MINUTES, minutes);
    }

    /** Listede olmayan deger klip klip silmeye (0) doner. */
    static int validCleanMinutes(int v) {
        for (int o : CLEAN_MINUTE_OPTIONS) {
            if (o == v) return v;
        }
        return 0;
    }

    public void setUsbCleanMinutes(int minutes) {
        setIntSetting(DvrKeys.USB_CLEAN_MINUTES, minutes);
    }

    /** Ayar yazar (DvrKeys anahtari): onbellek hemen, :cam oneway guncellenir. */
    public void setBoolSetting(String key, boolean v) {
        state.setBool(key, v);
        call(s -> s.setBoolSetting(key, v));
        notifyState();
    }

    public void setIntSetting(String key, int v) {
        state.setInt(key, v);
        call(s -> s.setIntSetting(key, v));
        notifyState();
    }

    // ---------- Durum ----------

    public Source getSource() {
        return sourceOf(state.get().source);
    }

    public boolean isRecording() {
        return state.get().recording;
    }

    public boolean isRecordingUsb() {
        return state.get().recordingUsb;
    }

    public boolean isRecordingInternal() {
        return state.get().recordingInternal;
    }

    public boolean isSuspended() {
        return state.get().suspended;
    }

    public AutoStatus getAutoStatus() {
        int o = state.get().autoStatus;
        AutoStatus[] v = AutoStatus.values();
        return o >= 0 && o < v.length ? v[o] : AutoStatus.OFF;
    }

    public String getLastError() {
        return state.get().lastError;
    }

    public StorageInfo getStorage() {
        DvrSnapshot s = state.get();
        StorageInfo info = new StorageInfo();
        info.writable = s.storageWritable;
        info.freeBytes = s.storageFree;
        info.totalBytes = s.storageTotal;
        info.clipsBytes = s.storageClipsBytes;
        info.clipCount = s.storageClipCount;
        info.oldestClipMs = s.storageOldestMs;
        info.bytesPerMinute = s.storageBytesPerMinute;
        return info;
    }

    /** Yazilmakta olan klip(ler); izleme listesinden ve silmeden haric tutulur. */
    public Set<String> activeBases() {
        String[] a = state.get().activeBases;
        Set<String> out = new HashSet<>();
        if (a != null) Collections.addAll(out, a);
        return out;
    }

    public long autoBytesPerMinute() {
        return state.get().autoBytesPerMinute;
    }

    public boolean isRecorderBusy() {
        return state.get().recorderBusy;
    }

    public long getElapsedMs() {
        return state.get().elapsedMs;
    }

    public long getTotalBytes() {
        return state.get().totalBytes;
    }

    public File getOutFile() {
        return fileOf(state.get().outFile);
    }

    /** Yazilmakta olan dosyalar (hic yoksa bos liste). */
    public List<File> getOutFiles() {
        String[] a = state.get().outFiles;
        List<File> out = new ArrayList<>();
        if (a != null) {
            for (String p : a) {
                if (p != null) out.add(new File(p));
            }
        }
        return out;
    }

    // ---------- Elle kayit ----------

    /** Senkron :cam cagrisi; yalnizca arka plan thread'inden. Arac ici otomatik mod acikken reddedilir. */
    public boolean startManualUsb(File usbRoot, int width, int height) {
        if (usbRoot == null) return false;
        final String root = usbRoot.getAbsolutePath();
        return sync("startManualUsb", SYNC_CALL_MS, s -> s.startManualUsb(root, width, height));
    }

    /**
     * Kamera 360 sekmesi acik olmadan (launcher kisayolu) elle USB kaydi. done ana thread'de cagrilir.
     */
    public void startManualUsbAsync(Consumer<ManualStart> done) {
        if (!cameraSupported) {
            main.post(() -> done.accept(ManualStart.UNSUPPORTED));
            return;
        }
        final int id = requestIds.incrementAndGet();
        manualCbs.put(id, done);
        call(s -> s.startManualUsbAsync(id));
    }

    /**
     * Kaydi durdurur. byUser=true ve kayit otomatikse, otomatik kayit bu
     * kontak dongusu boyunca yeniden baslamaz.
     */
    public void stopRecording(boolean byUser) {
        call(s -> s.stopRecording(byUser));
    }

    /** Kullanicinin durdurdugu otomatik kaydi bu kontak dongusunde yeniden etkinlestirir. */
    public void resumeAuto() {
        call(ICameraService::resumeAuto);
    }

    // ---------- Kurulum oncesi hazirlik ----------

    /**
     * MapControl'in kurulumu sureci oldurmeden once kaydi ve kameralari duzgunce kapatir.
     * Bloklar: yalnizca arka plan thread'inden cagir.
     *
     * @return kayit ve kameralar sure icinde kapandiysa true
     */
    public boolean prepareForSelfInstall(long autoResumeMs) {
        // Gosterge cizimi ana surecin penceresidir: :cam degil, burada kaldirilir.
        removeClusterSplashForInstall(autoResumeMs);
        return sync("prepareForSelfInstall", PREPARE_INSTALL_CALL_MS, s -> s.prepareForSelfInstall(autoResumeMs));
    }

    /** Kurulum basarisiz: kameralari ve otomatik kaydi hemen geri acar. */
    public void cancelSelfInstallPrepare() {
        main.removeCallbacks(restoreClusterSplash);
        main.post(restoreClusterSplash);
        call(ICameraService::cancelSelfInstallPrepare);
    }

    private static final long CLUSTER_SPLASH_REMOVE_TIMEOUT_MS = 2_000;
    private volatile boolean clusterSplashRemoved;
    private final Runnable restoreClusterSplash = this::restoreClusterSplashNow;

    /** Kurulum olmadıysa çizim geri gelir; göstergede harita açıksa üstünü örtmez. */
    private void restoreClusterSplashNow() {
        com.mapcontrol.util.DisplayHelper.allowBootSplashAfterInstall();
        if (clusterSplashRemoved) {
            clusterSplashRemoved = false;
            if (!com.mapcontrol.util.ClusterNavigationState.getLastKnownOpen()) {
                com.mapcontrol.util.DisplayHelper.showBootSplashOnDisplay(app,
                        com.mapcontrol.util.AppLaunchHelper.getClusterDisplayId(app));
            }
        }
    }

    /** Göstergede "Harita bekleniyor" çizimi takılı kalmasın: kurulumdan önce kaldırılır. */
    private void removeClusterSplashForInstall(long autoResumeMs) {
        try {
            if (com.mapcontrol.util.DisplayHelper.removeBootSplashForInstall(CLUSTER_SPLASH_REMOVE_TIMEOUT_MS)) {
                clusterSplashRemoved = true;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        main.removeCallbacks(restoreClusterSplash);
        main.postDelayed(restoreClusterSplash, autoResumeMs);
    }

    public void refreshStorageAsync() {
        call(ICameraService::refreshStorage);
    }

    // ---------- Klip islemleri (UI) ----------

    public void loadClips(ClipsCallback cb) {
        loadClips(false, cb);
    }

    /**
     * usb false: arac ici klipler. usb true: USB'deki kayit klasoru ve aktarilan klipler birlikte;
     * USB takili degilse liste null doner. cb ana thread'de cagrilir.
     */
    public void loadClips(boolean usb, ClipsCallback cb) {
        final int id = requestIds.incrementAndGet();
        clipCbs.put(id, cb);
        call(s -> s.loadClips(id, usb));
    }

    /** USB'de kliplerin bulunabilecegi klasorler: once kayit, sonra aktarma klasoru. */
    public static List<File> usbClipDirs(File usbRoot) {
        File dir = new File(usbRoot, USB_DIR_NAME);
        List<File> out = new ArrayList<>();
        out.add(dir);
        out.add(new File(dir, USB_EXPORT_DIR_NAME));
        return out;
    }

    private static String[] basesOf(List<DvrClipStore.Clip> clips) {
        String[] bases = new String[clips.size()];
        for (int i = 0; i < bases.length; i++) bases[i] = clips.get(i).base;
        return bases;
    }

    /** Kliplerin tum dosyalarini USB/MapControl/Klipler altina kopyalar (:cam'da). */
    public void exportClips(List<DvrClipStore.Clip> clips, ExportCallback cb) {
        final int id = requestIds.incrementAndGet();
        exportCbs.put(id, cb);
        final String[] bases = basesOf(clips);
        call(s -> s.exportClips(id, bases));
    }

    /** Klipleri siler; yazilmakta olan klip atlanir. */
    public void deleteClips(List<DvrClipStore.Clip> clips, DeleteCallback cb) {
        final int id = requestIds.incrementAndGet();
        deleteCbs.put(id, cb);
        final String[] bases = basesOf(clips);
        // USB klibi: dosyalari arac ici klasorun disinda.
        String internal = getInternalDir().getAbsolutePath() + File.separator;
        boolean usb = false;
        for (DvrClipStore.Clip c : clips) {
            File p = c.primary();
            if (p != null && !p.getAbsolutePath().startsWith(internal)) {
                usb = true;
                break;
            }
        }
        final boolean fromUsb = usb;
        call(s -> s.deleteClips(id, bases, fromUsb));
    }

    // ---------- Yardimcilar ----------

    /**
     * findUsbRoot'u arka planda calistirir (StorageManager binder cagrisi + dosya sistemi
     * kontrolu ana thread'i tutmasin); sonuc ana thread'de verilir (USB yoksa null).
     */
    public void findUsbRootAsync(Consumer<File> callback) {
        usbProbe.execute(() -> {
            File root = findUsbRoot(app);
            main.post(() -> callback.accept(root));
        });
    }

    public static File findUsbRoot(Context context) {
        try {
            android.os.storage.StorageManager sm = (android.os.storage.StorageManager)
                    context.getSystemService(Context.STORAGE_SERVICE);
            if (sm != null) {
                for (android.os.storage.StorageVolume v : sm.getStorageVolumes()) {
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

    // ---------- Onizleme / yardimci cikis / hub ----------

    public void setPreviewSurface(Surface surface, int w, int h) {
        synchronized (replayLock) {
            previewSurface = surface;
            previewW = w;
            previewH = h;
        }
        call(s -> s.setPreviewSurface(surface, w, h));
    }

    public void clearPreviewSurface() {
        synchronized (replayLock) {
            previewSurface = null;
        }
        call(ICameraService::clearPreviewSurface);
    }

    public void setPreviewEnabled(boolean on) {
        synchronized (replayLock) {
            previewEnabled = on;
        }
        call(s -> s.setPreviewEnabled(on));
    }

    public int getBigCam() {
        return state.get().bigCam;
    }

    public void setBigCam(int cam) {
        synchronized (replayLock) {
            bigCam = cam;
        }
        state.get().bigCam = cam;
        call(s -> s.setBigCam(cam));
    }

    public void setDewarp(float v) {
        synchronized (replayLock) {
            dewarp = v;
        }
        call(s -> s.setDewarp(v));
    }

    /** Yardimci cikis yuzeyi; dondurulen token {@link #clearAuxOutput} ile kullanilir. */
    public int setAuxOutput(Surface surface, int w, int h, int cam, float dewarpStrength) {
        int token = auxTokens.incrementAndGet();
        synchronized (replayLock) {
            auxSurface = surface;
            auxW = w;
            auxH = h;
            auxCam = cam;
            auxDewarp = dewarpStrength;
        }
        call(s -> s.setAuxOutput(surface, w, h, cam, dewarpStrength));
        return token;
    }

    /** onReleased: :cam yuzeyi biraktiktan sonra ana thread'de (baglanti yoksa hemen). */
    public void clearAuxOutput(int token, Runnable onReleased) {
        synchronized (replayLock) {
            auxSurface = null;
        }
        if (onReleased != null) auxReleased.put(token, onReleased);
        call(s -> s.clearAuxOutput(token));
        if (onReleased != null && !client.isConnected()) {
            // Baglanti yok: :cam'da yuzey yok; hemen birakilmis say.
            Runnable r = auxReleased.remove(token);
            if (r != null) main.post(r);
        }
    }

    public void acquireHub(String tag) {
        if (tag == null) return;
        synchronized (replayLock) {
            hubTags.add(tag);
        }
        call(s -> s.acquireHub(tag));
    }

    public void releaseHub(String tag) {
        if (tag == null) return;
        synchronized (replayLock) {
            hubTags.remove(tag);
        }
        call(s -> s.releaseHub(tag));
    }

    public int getCameraState(int cam) {
        int[] a = camStates;
        return cam >= 0 && cam < a.length ? a[cam] : CameraHub.STATE_CONNECTING;
    }

    /** Park fotografi cek; cb ana thread'de cagrilir. */
    public void captureParkPhoto(String tripId, ParkPhotoCallback cb) {
        final int id = requestIds.incrementAndGet();
        if (cb != null) parkCbs.put(id, cb);
        call(s -> s.captureParkPhoto(id, tripId));
    }
}

package com.mapcontrol.dvr;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;
import android.view.Surface;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.mapcontrol.R;
import com.mapcontrol.dvr.ipc.CameraClients;
import com.mapcontrol.dvr.ipc.ClipParcel;
import com.mapcontrol.dvr.ipc.DvrKeys;
import com.mapcontrol.dvr.ipc.ICameraCallback;
import com.mapcontrol.dvr.ipc.ICameraService;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * :cam surecinde calisan kamera servisi. Ana surec {@link ICameraService} uzerinden
 * DvrController / CameraGlEngine / CameraHub'a erisir. Binder cagrilari binder
 * thread'lerinde calisir; uzun isler mevcut dvr-io ve ayri bir is thread'inde yapilir.
 */
public class CameraProcessService extends Service {
    private static final String TAG = "CameraProcessService";
    private static final String CHANNEL_ID = "camera360_recording";
    private static final int NOTIF_ID = 3601;

    private final CameraClients clients = new CameraClients();
    private final Object cbLock = new Object();
    private volatile ICameraCallback callback;
    private IBinder.DeathRecipient deathRecipient;
    private IBinder callbackBinder;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cam-ipc");
        t.setDaemon(true);
        return t;
    });

    private DvrCore controller;
    private boolean foreground;

    private final DvrController.Listener controllerListener = new DvrController.Listener() {
        @Override
        public void onStarted(DvrController.Source source, File file) {
            ICameraCallback cb = callback;
            if (cb != null) {
                try {
                    cb.onStarted(source.ordinal(), file != null ? file.getAbsolutePath() : null);
                } catch (RemoteException | RuntimeException e) {
                    Log.w(TAG, "onStarted iletilemedi", e);
                }
            }
            afterStateChange();
        }

        @Override
        public void onStopped(DvrController.Source source, File file, long elapsedMs) {
            ICameraCallback cb = callback;
            if (cb != null) {
                try {
                    cb.onStopped(source.ordinal(), file != null ? file.getAbsolutePath() : null, elapsedMs);
                } catch (RemoteException | RuntimeException e) {
                    Log.w(TAG, "onStopped iletilemedi", e);
                }
            }
            afterStateChange();
        }

        @Override
        public void onError(DvrController.Source source, String message) {
            ICameraCallback cb = callback;
            if (cb != null) {
                try {
                    cb.onError(source.ordinal(), message);
                } catch (RemoteException | RuntimeException e) {
                    Log.w(TAG, "onError iletilemedi", e);
                }
            }
            afterStateChange();
        }

        @Override
        public void onStateChanged() {
            afterStateChange();
        }
    };

    private final CameraHub.StateListener hubListener = (cam, state) -> {
        ICameraCallback cb = callback;
        if (cb != null) {
            try {
                cb.onCameraState(cam, state);
            } catch (RemoteException | RuntimeException e) {
                Log.w(TAG, "onCameraState iletilemedi", e);
            }
        }
        sendSnapshot();
    };

    private final CameraGlEngine.FpsListener fpsListener = (cam, fps) -> {
        ICameraCallback cb = callback;
        if (cb == null) return;
        try {
            cb.onFps(cam, fps);
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "onFps iletilemedi", e);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        controller = DvrCore.get(this);
        controller.addListener(controllerListener);
        CameraHub.get().addStateListener(hubListener);
        CameraGlEngine.get().setFpsListener(fpsListener);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        controller.start();
        updateForeground();
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        controller.removeListener(controllerListener);
        CameraHub.get().removeStateListener(hubListener);
        CameraGlEngine.get().setFpsListener(null);
        work.shutdown();
        super.onDestroy();
    }

    // ---------- Durum ----------

    private void afterStateChange() {
        updateForeground();
        sendSnapshot();
    }

    private void sendSnapshot() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(this::sendSnapshot);
            return;
        }
        ICameraCallback cb = callback;
        if (cb == null) return;
        try {
            cb.onSnapshot(controller.snapshot());
        } catch (RemoteException | RuntimeException e) {
            Log.w(TAG, "onSnapshot iletilemedi", e);
        }
    }

    private void updateForeground() {
        try {
            boolean need = controller.isRecording() || controller.isAutoInternalEnabled()
                    || controller.isAutoUsbEnabled();
            if (need && !foreground) {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                            "Kamera 360 Kayit", NotificationManager.IMPORTANCE_LOW);
                    nm.createNotificationChannel(ch);
                }
                Notification notif = new NotificationCompat.Builder(this, CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_mdi_camera)
                        .setContentTitle(getString(R.string.camera360_notif_title))
                        .setContentText(getString(R.string.camera360_notif_text))
                        .setOngoing(true)
                        .build();
                startForeground(NOTIF_ID, notif);
                foreground = true;
            } else if (!need && foreground) {
                stopForeground(true);
                foreground = false;
            }
        } catch (Throwable t) {
            Log.w(TAG, "on plan servisi guncellenemedi", t);
        }
    }

    // ---------- Istemci olumu ----------

    private void applyCleanup(CameraClients.Cleanup c) {
        try {
            if (c.clearPreview) CameraGlEngine.get().clearPreviewSurface();
            if (c.clearAux) CameraGlEngine.get().clearAuxOutput();
            for (String tag : c.releaseTags) CameraHub.get().release(tag);
        } catch (RuntimeException e) {
            Log.w(TAG, "istemci temizligi basarisiz", e);
        }
    }

    private void onCallbackDied(IBinder dead) {
        synchronized (cbLock) {
            if (callbackBinder != dead) return;
            callback = null;
            callbackBinder = null;
            deathRecipient = null;
        }
        Log.w(TAG, "istemci oldu; kaynaklar birakiliyor");
        final CameraClients.Cleanup cleanup = clients.onClientDied();
        main.post(() -> applyCleanup(cleanup));
    }

    // ---------- Klip yardimcilari ----------

    private List<DvrClipStore.Clip> resolveClips(String[] bases, boolean usb) {
        Set<String> want = new HashSet<>(Arrays.asList(bases != null ? bases : new String[0]));
        List<DvrClipStore.Clip> out = new ArrayList<>();
        if (want.isEmpty()) return out;
        Set<String> active = controller.activeBases();
        List<DvrClipStore.Clip> all = new ArrayList<>(DvrClipStore.list(controller.getInternalDir(), active));
        File root = DvrController.findUsbRoot(this);
        if (root != null) {
            all.addAll(DvrClipStore.listMerged(DvrController.usbClipDirs(root), active));
        }
        Set<String> seen = new HashSet<>();
        for (DvrClipStore.Clip c : all) {
            if (want.contains(c.base) && seen.add(c.base)) out.add(c);
        }
        return out;
    }

    private static ClipParcel toParcel(DvrClipStore.Clip c) {
        ClipParcel p = new ClipParcel();
        p.base = c.base;
        p.timeMs = c.timeMs;
        p.id = c.id;
        p.bytes = c.bytes;
        p.camFiles = new String[c.camFiles.length];
        for (int i = 0; i < c.camFiles.length; i++) {
            p.camFiles[i] = c.camFiles[i] != null ? c.camFiles[i].getAbsolutePath() : null;
        }
        p.mosaic = c.mosaic != null ? c.mosaic.getAbsolutePath() : null;
        return p;
    }

    // ---------- Binder ----------

    /** Senkron cagri ana thread'de calisir (DvrController durumu ana thread'e aittir); en fazla 3 sn beklenir. */
    private boolean onMainBool(String what, Callable<Boolean> c) {
        FutureTask<Boolean> t = new FutureTask<>(c);
        main.post(t);
        try {
            return Boolean.TRUE.equals(t.get(3000, TimeUnit.MILLISECONDS));
        } catch (Exception e) {
            Log.w(TAG, what + " tamamlanamadi", e);
            t.cancel(false);
            return false;
        }
    }

    private final ICameraService.Stub binder = new ICameraService.Stub() {
        @Override
        public void registerCallback(ICameraCallback cb) {
            if (cb == null) return;
            synchronized (cbLock) {
                if (callbackBinder != null && deathRecipient != null) {
                    try {
                        callbackBinder.unlinkToDeath(deathRecipient, 0);
                    } catch (RuntimeException ignored) {
                    }
                }
                final IBinder b = cb.asBinder();
                IBinder.DeathRecipient dr = () -> onCallbackDied(b);
                try {
                    b.linkToDeath(dr, 0);
                } catch (RemoteException e) {
                    Log.w(TAG, "istemci zaten olu", e);
                    return;
                }
                callback = cb;
                callbackBinder = b;
                deathRecipient = dr;
            }
            sendSnapshot();
        }

        @Override
        public void setPreviewSurface(Surface s, int w, int h) {
            main.post(() -> {
                clients.onPreviewSet();
                CameraGlEngine.get().setPreviewSurface(s, w, h);
            });
        }

        @Override
        public void clearPreviewSurface() {
            main.post(() -> {
                clients.onPreviewCleared();
                CameraGlEngine.get().clearPreviewSurface();
            });
        }

        @Override
        public void setPreviewEnabled(boolean on) {
            main.post(() -> CameraGlEngine.get().setPreviewEnabled(on));
        }

        @Override
        public void setBigCam(int cam) {
            main.post(() -> {
                CameraGlEngine.get().setBigCam(cam);
                sendSnapshot();
            });
        }

        @Override
        public void setDewarp(float v) {
            main.post(() -> CameraGlEngine.get().setDewarp(v));
        }

        @Override
        public void setAuxOutput(Surface s, int w, int h, int cam, float dewarp) {
            main.post(() -> {
                clients.onAuxSet();
                CameraGlEngine.get().setAuxOutput(s, w, h, cam, dewarp);
            });
        }

        @Override
        public void clearAuxOutput(int token) {
            main.post(() -> {
                clients.onAuxCleared();
                CameraGlEngine.get().clearAuxOutput(() -> {
                    ICameraCallback cb = callback;
                    if (cb == null) return;
                    try {
                        cb.onAuxReleased(token);
                    } catch (RemoteException | RuntimeException e) {
                        Log.w(TAG, "onAuxReleased iletilemedi", e);
                    }
                });
            });
        }

        @Override
        public void acquireHub(String tag) {
            main.post(() -> {
                clients.onAcquire(tag);
                CameraHub.get().acquire(tag, null);
            });
        }

        @Override
        public void releaseHub(String tag) {
            main.post(() -> {
                clients.onRelease(tag);
                CameraHub.get().release(tag);
            });
        }

        @Override
        public void setPowerMode(int mode) {
            main.post(() -> controller.onPowerMode(mode));
        }

        @Override
        public void setVehicleOverlay(int speedKmh, String gear) {
            main.post(() -> controller.setVehicleOverlay(speedKmh, gear));
        }

        @Override
        public void setBoolSetting(String key, boolean v) {
            if (key == null) return;
            main.post(() -> {
                switch (key) {
                    case DvrKeys.USB_SEPARATE:
                        controller.setUsbSeparate(v);
                        break;
                    case DvrKeys.CPU_RENDER:
                        controller.setCpuRender(v);
                        break;
                    case DvrKeys.RECORD_FLAT:
                        controller.setRecordFlat(v);
                        break;
                    case DvrKeys.ION_CACHED:
                        controller.setCameraFastReadEnabled(v);
                        break;
                    case DvrKeys.AUTO_INTERNAL:
                        controller.setAutoInternalEnabled(v);
                        break;
                    case DvrKeys.AUTO_USB:
                        controller.setAutoUsbEnabled(v);
                        break;
                    default:
                        Log.w(TAG, "bilinmeyen bool ayar: " + key);
                }
            });
        }

        @Override
        public void setIntSetting(String key, int v) {
            if (key == null) return;
            main.post(() -> {
                switch (key) {
                    case DvrKeys.RES_INDEX:
                        controller.setUsbResIndex(v);
                        break;
                    case DvrKeys.USB_CAM_MASK:
                        controller.setUsbCamMask(v);
                        break;
                    case DvrKeys.USB_CLEAN_MINUTES:
                        controller.setUsbCleanMinutes(v);
                        break;
                    case DvrKeys.INTERNAL_CLEAN_MINUTES:
                        controller.setInternalCleanMinutes(v);
                        break;
                    case DvrKeys.RECORD_FPS:
                        controller.setRecordFps(v);
                        break;
                    default:
                        Log.w(TAG, "bilinmeyen int ayar: " + key);
                }
            });
        }

        @Override
        public void stopRecording(boolean byUser) {
            main.post(() -> controller.stopRecording(byUser));
        }

        @Override
        public void resumeAuto() {
            main.post(() -> controller.resumeAuto());
        }

        @Override
        public void startManualUsbAsync(int requestId) {
            main.post(() -> controller.startManualUsbAsync(result -> {
                ICameraCallback cb = callback;
                if (cb == null) return;
                try {
                    cb.onManualStart(requestId, result.ordinal());
                } catch (RemoteException | RuntimeException e) {
                    Log.w(TAG, "onManualStart iletilemedi", e);
                }
            }));
        }

        @Override
        public void markKillWarningShown() {
            main.post(() -> {
                controller.markKillWarningShown();
                sendSnapshot();
            });
        }

        @Override
        public void refreshStorage() {
            main.post(() -> controller.refreshStorageAsync());
        }

        @Override
        public void loadClips(int requestId, boolean usb) {
            main.post(() -> controller.loadClips(usb, clips -> {
                ICameraCallback cb = callback;
                if (cb == null) return;
                List<ClipParcel> list = null;
                if (clips != null) {
                    list = new ArrayList<>(clips.size());
                    for (DvrClipStore.Clip c : clips) list.add(toParcel(c));
                }
                try {
                    cb.onClips(requestId, list);
                } catch (RemoteException | RuntimeException e) {
                    Log.w(TAG, "onClips iletilemedi", e);
                }
            }));
        }

        @Override
        public void exportClips(int requestId, String[] bases) {
            work.execute(() -> {
                List<DvrClipStore.Clip> clips = resolveClips(bases, false);
                main.post(() -> controller.exportClips(clips, new DvrController.ExportCallback() {
                    @Override
                    public void onProgress(int percent) {
                        ICameraCallback cb = callback;
                        if (cb == null) return;
                        try {
                            cb.onExportProgress(requestId, percent);
                        } catch (RemoteException | RuntimeException e) {
                            Log.w(TAG, "onExportProgress iletilemedi", e);
                        }
                    }

                    @Override
                    public void onDone(File targetDir, String error) {
                        ICameraCallback cb = callback;
                        if (cb == null) return;
                        try {
                            cb.onExportDone(requestId,
                                    targetDir != null ? targetDir.getAbsolutePath() : null, error);
                        } catch (RemoteException | RuntimeException e) {
                            Log.w(TAG, "onExportDone iletilemedi", e);
                        }
                    }
                }));
            });
        }

        @Override
        public void deleteClips(int requestId, String[] bases, boolean usb) {
            work.execute(() -> {
                List<DvrClipStore.Clip> clips = resolveClips(bases, usb);
                main.post(() -> controller.deleteClips(clips, n -> {
                    ICameraCallback cb = callback;
                    if (cb == null) return;
                    try {
                        cb.onDeleted(requestId, n);
                    } catch (RemoteException | RuntimeException e) {
                        Log.w(TAG, "onDeleted iletilemedi", e);
                    }
                }));
            });
        }

        @Override
        public void captureParkPhoto(int requestId, String tripId) {
            // Yakalama saniyeler surer: :cam ana thread'inde degil, cam-ipc is thread'inde.
            work.execute(() -> {
                android.os.PowerManager.WakeLock wake = null;
                boolean ok = false;
                String result;
                try {
                    android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
                    if (pm != null) {
                        wake = pm.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "mapcontrol:cam-parkphoto");
                        wake.acquire(ParkPhoto.WAKE_MS);
                    }
                    File out = new File(getCacheDir(), "parkphoto-capture.jpg");
                    String note = ParkPhoto.captureJpegToFile(CameraProcessService.this, out);
                    ok = note == null;
                    result = ok ? out.getAbsolutePath() : note;
                } catch (Throwable t) {
                    Log.w(TAG, "park fotografi yakalanamadi", t);
                    result = "alınamadı: " + t;
                } finally {
                    if (wake != null && wake.isHeld()) wake.release();
                }
                ICameraCallback cb = callback;
                if (cb == null) return;
                try {
                    cb.onParkPhoto(requestId, ok, result, System.currentTimeMillis());
                } catch (RemoteException | RuntimeException e) {
                    Log.w(TAG, "onParkPhoto iletilemedi", e);
                }
            });
        }

        @Override
        public void cancelSelfInstallPrepare() {
            main.post(() -> controller.cancelSelfInstallPrepare());
        }

        @Override
        public boolean setAutoInternalEnabled(boolean on) {
            return onMainBool("setAutoInternalEnabled", () -> controller.setAutoInternalEnabled(on));
        }

        @Override
        public boolean setAutoUsbEnabled(boolean on) {
            return onMainBool("setAutoUsbEnabled", () -> controller.setAutoUsbEnabled(on));
        }

        @Override
        public boolean startManualUsb(String usbRoot, int w, int h) {
            if (usbRoot == null) return false;
            return onMainBool("startManualUsb", () -> controller.startManualUsb(new File(usbRoot), w, h));
        }

        @Override
        public boolean prepareForSelfInstall(long autoResumeMs) {
            // Bloklar: ana thread'de calistirilmaz.
            return controller.prepareForSelfInstall(autoResumeMs);
        }
    };
}

package com.mapcontrol.dvr.ipc;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;

import com.mapcontrol.dvr.CameraProcessService;

import java.util.List;
import java.util.function.Consumer;

/**
 * Ana surecin :cam kamera servisine baglantisi (tekil). Baglanir, geri cagri kaydeder, servis
 * olurse onbellegi "baglanti yok" yapip 1 sn sonra yeniden baglanir. Geri cagrilar binder
 * thread'lerinde gelir; {@link Events} ana thread'de cagrilir.
 */
public final class CameraClient {
    private static final String TAG = "CameraClient";
    private static final long REBIND_MS = 1000;

    /** Ana thread'de cagrilan olaylar. */
    public interface Events {
        void onSnapshot(DvrSnapshot s);

        void onStarted(int source, String file);

        void onStopped(int source, String file, long elapsedMs);

        void onError(int source, String message);

        void onCameraState(int cam, int state);

        void onFps(int cam, int fps);

        void onAuxReleased(int token);

        void onClips(int requestId, List<ClipParcel> clips);

        void onExportProgress(int requestId, int percent);

        void onExportDone(int requestId, String targetDir, String error);

        void onDeleted(int requestId, int clipCount);

        void onManualStart(int requestId, int result);

        void onParkPhoto(int requestId, boolean ok, String note, long capturedAt);

        /** Baglanti koptu (state zaten "baglanti yok" yapildi). */
        void onDisconnected();
    }

    private static volatile CameraClient instance;

    public static CameraClient get(Context context) {
        CameraClient c = instance;
        if (c == null) {
            synchronized (CameraClient.class) {
                c = instance;
                if (c == null) {
                    c = new CameraClient(context.getApplicationContext());
                    instance = c;
                }
            }
        }
        return c;
    }

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final DvrClientState state = new DvrClientState();
    private final PendingCalls pending = new PendingCalls();
    private final Object lock = new Object();

    private volatile Events events;
    /** Her baglantida, bekleyen cagrilardan once calisir (yuzey, hub etiketi vb. yeniden gonderilir). */
    private volatile Consumer<ICameraService> replay;

    private boolean started;
    private boolean bound;
    private ICameraService service;
    private IBinder serviceBinder;
    private IBinder.DeathRecipient death;

    private final ICameraCallback.Stub callbackStub = new ICameraCallback.Stub() {
        @Override
        public void onSnapshot(DvrSnapshot s) {
            if (s == null) return;
            state.apply(s);
            post(e -> e.onSnapshot(s));
        }

        @Override
        public void onStarted(int source, String file) {
            post(e -> e.onStarted(source, file));
        }

        @Override
        public void onStopped(int source, String file, long elapsedMs) {
            post(e -> e.onStopped(source, file, elapsedMs));
        }

        @Override
        public void onError(int source, String message) {
            post(e -> e.onError(source, message));
        }

        @Override
        public void onCameraState(int cam, int st) {
            post(e -> e.onCameraState(cam, st));
        }

        @Override
        public void onFps(int cam, int fps) {
            post(e -> e.onFps(cam, fps));
        }

        @Override
        public void onAuxReleased(int token) {
            post(e -> e.onAuxReleased(token));
        }

        @Override
        public void onClips(int requestId, List<ClipParcel> clips) {
            post(e -> e.onClips(requestId, clips));
        }

        @Override
        public void onExportProgress(int requestId, int percent) {
            post(e -> e.onExportProgress(requestId, percent));
        }

        @Override
        public void onExportDone(int requestId, String targetDir, String error) {
            post(e -> e.onExportDone(requestId, targetDir, error));
        }

        @Override
        public void onDeleted(int requestId, int clipCount) {
            post(e -> e.onDeleted(requestId, clipCount));
        }

        @Override
        public void onManualStart(int requestId, int result) {
            post(e -> e.onManualStart(requestId, result));
        }

        @Override
        public void onParkPhoto(int requestId, boolean ok, String note, long capturedAt) {
            post(e -> e.onParkPhoto(requestId, ok, note, capturedAt));
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            ICameraService svc = ICameraService.Stub.asInterface(binder);
            IBinder.DeathRecipient dr = () -> main.post(() -> handleLost(binder));
            try {
                binder.linkToDeath(dr, 0);
            } catch (RemoteException e) {
                Log.w(TAG, "servis zaten olu", e);
                handleLost(null);
                return;
            }
            synchronized (lock) {
                serviceBinder = binder;
                death = dr;
            }
            try {
                svc.registerCallback(callbackStub);
                Consumer<ICameraService> r = replay;
                if (r != null) {
                    try {
                        r.accept(svc);
                    } catch (RuntimeException e) {
                        Log.w(TAG, "yeniden gonderim basarisiz", e);
                    }
                }
            } catch (RemoteException | RuntimeException e) {
                Log.w(TAG, "kayit basarisiz", e);
                handleLost(binder);
                return;
            }
            pending.onConnected(svc);
            synchronized (lock) {
                service = svc;
                lock.notifyAll();
            }
            Log.i(TAG, ":cam servisine baglandi");
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            handleLost(null);
        }

        @Override
        public void onBindingDied(ComponentName name) {
            handleLost(null);
        }

        @Override
        public void onNullBinding(ComponentName name) {
            handleLost(null);
        }
    };

    private CameraClient(Context app) {
        this.app = app;
    }

    public DvrClientState state() {
        return state;
    }

    public void setEvents(Events e) {
        events = e;
    }

    public void setReplay(Consumer<ICameraService> r) {
        replay = r;
    }

    /** Bagliysa hemen, degilse baglaninca sirayla calisir. */
    public void run(Consumer<ICameraService> call) {
        pending.run(call);
    }

    public boolean isConnected() {
        synchronized (lock) {
            return service != null;
        }
    }

    /**
     * Baglanti kurulana kadar en fazla timeoutMs bekler (arka plan thread'i). Baglanti yoksa null.
     */
    public ICameraService await(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (lock) {
            while (service == null) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) return null;
                try {
                    lock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
            return service;
        }
    }

    /** Servisi baslatir ve baglanir (tekrar cagrilabilir). */
    public void start() {
        main.post(() -> {
            if (!started) {
                started = true;
                Intent i = new Intent(app, CameraProcessService.class);
                try {
                    app.startService(i);
                } catch (RuntimeException e) {
                    Log.w(TAG, ":cam servisi baslatilamadi", e);
                }
            }
            bindIfNeeded();
        });
    }

    private void bindIfNeeded() {
        if (bound) return;
        try {
            bound = app.bindService(new Intent(app, CameraProcessService.class), connection,
                    Context.BIND_AUTO_CREATE);
        } catch (RuntimeException e) {
            Log.w(TAG, "baglanilamadi", e);
            bound = false;
        }
        if (!bound) main.postDelayed(this::bindIfNeeded, REBIND_MS);
    }

    /** Ana thread. binder null ise ServiceConnection koptu bildirimi. */
    private void handleLost(IBinder binder) {
        synchronized (lock) {
            if (binder != null && serviceBinder != binder) return; // eski baglanti
            if (serviceBinder != null && death != null) {
                try {
                    serviceBinder.unlinkToDeath(death, 0);
                } catch (RuntimeException ignored) {
                }
            }
            serviceBinder = null;
            death = null;
            service = null;
        }
        pending.onDisconnected();
        state.apply(DvrSnapshot.disconnected());
        Log.w(TAG, ":cam baglantisi koptu; yeniden baglanilacak");
        Events e = events;
        if (e != null) e.onDisconnected();
        // Yeniden baglan: once eskiyi birak.
        if (bound) {
            try {
                app.unbindService(connection);
            } catch (RuntimeException ignored) {
            }
            bound = false;
        }
        main.removeCallbacks(rebind);
        main.postDelayed(rebind, REBIND_MS);
    }

    private final Runnable rebind = this::bindIfNeeded;

    private void post(Consumer<Events> c) {
        main.post(() -> {
            Events e = events;
            if (e != null) c.accept(e);
        });
    }
}

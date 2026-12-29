package com.mapcontrol.vehicle;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.mapcontrol.vehicle.DriveAutomationPolicy.Decision;
import com.mapcontrol.vehicle.DriveAutomationProfiles.Profile;

import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Sürüş Otomasyonu motoru: servis ömrüne bağlı, kontak açıkken (powermode 2) saniyede bir hızı ve
 * aracın modunu {@link DriveAutomationPolicy}'ye verir, kararı uygular. Policy yalnız zamanlayıcı
 * iş parçacığında kullanılır.
 */
public final class DriveAutomationEngine implements VehicleMetricsRepository.Listener {

    public interface Listener {
        void onDriveAutomationStatus(Status status);
    }

    public static final class Status {
        public final boolean enabled;
        public final boolean ignitionOn;
        public final boolean connected;
        public final boolean paused;
        public final boolean rejected;
        public final int speedKmh;
        public final int currentMode;
        public final int activeBand;
        public final int pendingMode;
        public final int pendingSecondsLeft;
        public final String lastAction;
        public final long lastActionTimeMs;

        Status(boolean enabled, boolean ignitionOn, boolean connected, boolean paused, boolean rejected,
               int speedKmh, int currentMode, int activeBand, int pendingMode, int pendingSecondsLeft,
               String lastAction, long lastActionTimeMs) {
            this.enabled = enabled;
            this.ignitionOn = ignitionOn;
            this.connected = connected;
            this.paused = paused;
            this.rejected = rejected;
            this.speedKmh = speedKmh;
            this.currentMode = currentMode;
            this.activeBand = activeBand;
            this.pendingMode = pendingMode;
            this.pendingSecondsLeft = pendingSecondsLeft;
            this.lastAction = lastAction;
            this.lastActionTimeMs = lastActionTimeMs;
        }
    }

    private static final String TAG = "DriveAutoEngine";
    private static final String ACTION_LOG = "com.mapcontrol.LOG_MESSAGE";
    private static final String EXTRA_LOG_MESSAGE = "log_message";
    private static final int POWER_ON = 2;
    private static final long TICK_MS = 1000;

    private static volatile DriveAutomationEngine instance;

    private final Context appContext;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener =
            (p, key) -> {
                // Pencere kapatma anahtarı motoru ilgilendirmez: sürüşte değişince kurallar baştan kurulmasın.
                if (!DriveAutomationStore.KEY_CLOSE_OEM_DIALOG.equals(key)) configDirty = true;
            };

    private ScheduledExecutorService scheduler;
    private boolean started;

    private volatile int speedKmh = -1;
    private volatile int powerMode = -1;
    private volatile boolean configDirty = true;
    private volatile Status status;

    // Yalnız zamanlayıcı iş parçacığı:
    private DriveAutomationPolicy policy;
    private boolean enabled;
    private boolean ignitionOn;
    private int lastMode = DriveAutomationPolicy.UNKNOWN;
    private String lastAction;
    private long lastActionTimeMs;

    private DriveAutomationEngine(Context context) {
        this.appContext = context.getApplicationContext();
        this.status = new Status(false, false, false, false, false, -1,
                DriveAutomationPolicy.UNKNOWN, -1, DriveAutomationPolicy.UNKNOWN, 0, null, 0);
    }

    public static DriveAutomationEngine getInstance(Context context) {
        if (instance == null) {
            synchronized (DriveAutomationEngine.class) {
                if (instance == null) instance = new DriveAutomationEngine(context);
            }
        }
        return instance;
    }

    public synchronized void start() {
        if (started) return;
        started = true;
        configDirty = true;
        DriveAutomationStore.registerListener(appContext, prefsListener);
        VehicleMetricsRepository.getInstance(appContext).addListener(this);
        scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.scheduleWithFixedDelay(this::tickSafely, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
        Log.i(TAG, "başladı");
    }

    public synchronized void stop() {
        if (!started) return;
        started = false;
        DriveAutomationStore.unregisterListener(appContext, prefsListener);
        VehicleMetricsRepository.getInstance(appContext).removeListener(this);
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        DriveModeNoticeOverlay.getInstance(appContext).hide();
    }

    public void addListener(Listener l) {
        listeners.add(l);
        Status s = status;
        main.post(() -> l.onDriveAutomationStatus(s));
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public Status getStatus() {
        return status;
    }

    /** Orta ekran kartı ya da sekme: bekleyen geçişi iptal et. */
    public void cancelPending() {
        DriveModeNoticeOverlay.getInstance(appContext).hide();
        ScheduledExecutorService s = scheduler;
        if (s == null) return;
        s.execute(() -> {
            if (policy != null) {
                policy.onUserCancel();
                log("Geçiş kullanıcı tarafından iptal edildi");
                publish();
            }
        });
    }

    @Override
    public void onMetricsUpdated(VehicleMetricsSnapshot snapshot) {
        if (snapshot == null) return;
        powerMode = snapshot.powerMode;
        boolean anySpeed = VehicleMetricsSnapshot.isValid(snapshot.displaySpeed)
                || VehicleMetricsSnapshot.isValid(snapshot.actualSpeed);
        speedKmh = snapshot.connected && anySpeed ? snapshot.preferredSpeed() : -1;
    }

    private void tickSafely() {
        try {
            tick();
        } catch (Throwable t) {
            Log.e(TAG, "tick hatası", t);
        }
    }

    private void tick() {
        if (configDirty || policy == null) {
            configDirty = false;
            boolean wasEnabled = enabled;
            enabled = DriveAutomationStore.isEnabled(appContext);
            Profile profile = DriveAutomationStore.getActiveProfile(appContext);
            boolean midDrive = policy != null && ignitionOn;
            policy = new DriveAutomationPolicy(profile.rules, DriveAutomationStore.getCountdownSec(appContext));
            // Sürüşte ayar değişti: hemen yazma (araç her yazmada kendi mod ekranını açar),
            // o anki modu esas al; yeni kurallar bir sonraki eşik geçişinde işler.
            if (midDrive) policy.adoptCurrentMode();
            DriveModeNoticeOverlay.getInstance(appContext).hide();
            if (enabled != wasEnabled) log(enabled ? "açıldı, profil: " + profile.name : "kapatıldı");
        }

        boolean on = powerMode == POWER_ON;
        if (on != ignitionOn) {
            ignitionOn = on;
            policy.reset();
            DriveModeNoticeOverlay.getInstance(appContext).hide();
            if (enabled) log(on ? "kontak açık, otomasyon devrede" : "kontak kapalı");
        }
        if (!enabled || !ignitionOn) {
            lastMode = DriveAutomationPolicy.UNKNOWN;
            publish();
            return;
        }

        long now = SystemClock.elapsedRealtime();
        int speed = speedKmh;
        int mode = DriveModeIo.read(appContext);
        lastMode = mode;
        Decision d = policy.onTick(now, speed, mode);
        DriveModeNoticeOverlay overlay = DriveModeNoticeOverlay.getInstance(appContext);
        switch (d.kind) {
            case START_COUNTDOWN:
                log("geri sayım " + (policy.pendingIsDown() ? "↓ " : "↑ ")
                        + DriveModeNoticeOverlay.modeName(d.mode) + " (" + speed + " km/s)");
                break;
            case CANCEL_COUNTDOWN:
                overlay.hide();
                log("geri sayım iptal (" + speed + " km/s)");
                break;
            case APPLY:
                overlay.hide();
                if (DriveModeIo.write(d.mode)) {
                    policy.onApplied(d.mode, now);
                    lastAction = DriveModeNoticeOverlay.modeName(mode) + " → " + DriveModeNoticeOverlay.modeName(d.mode);
                    lastActionTimeMs = System.currentTimeMillis();
                    log(lastAction + " (" + speed + " km/s)");
                } else {
                    log("mod yazılamadı (CarInfoProxy bağlı değil): " + DriveModeNoticeOverlay.modeName(d.mode));
                }
                break;
            case PAUSED_MANUAL:
                overlay.hide();
                log("elle değiştirildi (" + DriveModeNoticeOverlay.modeName(mode) + "), bu sürüş için duraklatıldı");
                break;
            case REJECTED:
                overlay.hide();
                log("araç " + DriveModeNoticeOverlay.modeName(d.mode) + " modunu kabul etmedi");
                break;
            case NONE:
            default:
                break;
        }
        int pendingMode = policy.pendingMode();
        // Kart her tick'te policy'nin durumunu izler: İptal ile aynı anda gelen bir gösterim kartı asılı bırakmasın.
        if (pendingMode != DriveAutomationPolicy.UNKNOWN) {
            overlay.showCountdown(pendingMode, secondsLeft(now), policy.pendingIsDown(), this::cancelPending);
        } else {
            overlay.hide();
        }
        publish();
    }

    private int secondsLeft(long now) {
        long left = policy.pendingDeadlineMs() - now;
        return left <= 0 ? 0 : (int) ((left + 999) / 1000);
    }

    private void publish() {
        long now = SystemClock.elapsedRealtime();
        int pending = policy != null ? policy.pendingMode() : DriveAutomationPolicy.UNKNOWN;
        Status s = new Status(enabled, ignitionOn, lastMode != DriveAutomationPolicy.UNKNOWN,
                policy != null && policy.isPaused(), policy != null && policy.isRejected(),
                speedKmh, lastMode, policy != null ? policy.activeBand() : -1,
                pending, pending != DriveAutomationPolicy.UNKNOWN ? secondsLeft(now) : 0,
                lastAction, lastActionTimeMs);
        status = s;
        if (listeners.isEmpty()) return;
        main.post(() -> {
            for (Listener l : listeners) l.onDriveAutomationStatus(s);
        });
    }

    private void log(String message) {
        Log.i(TAG, message);
        Intent intent = new Intent(ACTION_LOG);
        intent.setPackage(appContext.getPackageName());
        intent.putExtra(EXTRA_LOG_MESSAGE, "[" + TAG + "] " + message);
        appContext.sendBroadcast(intent);
    }
}

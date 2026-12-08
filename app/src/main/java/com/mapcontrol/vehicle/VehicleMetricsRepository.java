package com.mapcontrol.vehicle;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.desaysv.ivi.extra.project.carinfo.CarSettingID;
import com.desaysv.ivi.extra.project.carinfo.NewEnergyID;
import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy;
import com.desaysv.ivi.extra.project.carinfo.proxy.Constants;
import com.desaysv.ivi.extra.project.carinfo.proxy.IServiceConnectListener;
import com.desaysv.ivi.vdb.IVDBusNotify;
import com.desaysv.ivi.vdb.client.VDBus;
import com.desaysv.ivi.vdb.event.VDEvent;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

/**
 * CarInfoProxy + VDBus üzerinden araç metriklerini paylaşımlı olarak sunar.
 * {@link com.mapcontrol.ui.builder.VehicleInfoTabBuilder} ve launcher dashboard aynı kaynağı kullanır.
 */
public final class VehicleMetricsRepository {

    public interface Listener {
        void onMetricsUpdated(VehicleMetricsSnapshot snapshot);
    }

    private static final int MODULE_READONLY = VDEventCarInfo.MODULE_READONLY_INFO;
    private static final int MODULE_SETTING = VDEventCarInfo.MODULE_CAR_SETTING;
    private static final int MODULE_NEW_ENERGY = VDEventCarInfo.MODULE_NEW_ENERGY;

    private static volatile VehicleMetricsRepository sInstance;

    public static VehicleMetricsRepository getInstance(Context context) {
        if (sInstance == null) {
            synchronized (VehicleMetricsRepository.class) {
                if (sInstance == null) {
                    sInstance = new VehicleMetricsRepository(context.getApplicationContext());
                }
            }
        }
        return sInstance;
    }

    static final int[] SUBSCRIBED_READONLY_IDS = {
            ReadOnlyID.ID_GRAND_TOTAL_KM,
            ReadOnlyID.ID_TRIP,
            ReadOnlyID.ID_GRAND_TOTAL_KM_AFTER_CLEAR,
            ReadOnlyID.ID_GRAND_TOTAL_KM_AFTER_RUNNING,
            ReadOnlyID.ID_FUEL_PERCENT,
            ReadOnlyID.ID_ENDURANCE_KM,
            ReadOnlyID.ID_TOTAL_RANGE,
            ReadOnlyID.ID_SUM_FUEL,
            ReadOnlyID.ID_LOW_FUEL_WARNING,
            ReadOnlyID.ID_AVG_FUEL_CONS,
            ReadOnlyID.ID_AVERAGE_FUEL_CONS_AFTER_RUNNING,
            ReadOnlyID.ID_ENGINE_RPM,
            ReadOnlyID.ID_WATER_TEMPERATURE,
            ReadOnlyID.ID_IBS_VOLTAGE,
            ReadOnlyID.ID_BATTERY_LEVEL,
            ReadOnlyID.ID_CAR_SPEED,
            ReadOnlyID.ID_SPEED_GAUGE_DISPLAY,
            ReadOnlyID.ID_GEARBOX_STATE,
            ReadOnlyID.ID_SYSTEM_POWER_MODE,
            ReadOnlyID.ID_AVG_SPEED,
            // Kapı / bagaj (OEM: 1=açık, 0=kapalı)
            ReadOnlyID.ID_DRIVE_DOOR_STATE,
            ReadOnlyID.ID_PASSENGER_DOOR_STATE,
            ReadOnlyID.ID_LFFT_BEHIND_DOOR_STATE,
            ReadOnlyID.ID_RIGHT_BEHIND_DOOR_STATE,
            ReadOnlyID.ID_TRUNK_STATE,
            // Araç Far & Işık Sensörü (RLS)
            ReadOnlyID.ID_LIGHT_DETECTED_IHU,
            ReadOnlyID.ID_PARKING_LAMP_STATE,
            ReadOnlyID.ID_HIGH_BEAM_STS,
            ReadOnlyID.ID_RAINFALL,
            ReadOnlyID.ID_RAIN_DETECTED,
            ReadOnlyID.ID_RAIN_FALL,
    };

    /** Cam tavan, perde & aydınlatma — MODULE_CAR_SETTING. */
    static final int[] SUBSCRIBED_SETTING_IDS = {
            CarSettingID.ID_CAR_SPF_OPERATE,
            CarSettingID.ID_CAR_SPF_POSI,
            CarSettingID.ID_CAR_SUNSHADE,
            // ID_CAR_HEAD_LAMP (91) bilerek yok: far YÜKSEKLİĞİ/ayar kademesi (0..3), far açık/kapalı değil.
            CarSettingID.ID_CAR_AIPM_BRIGHTNESS,
            CarSettingID.ID_CAR_METER_BACKLIGHT_LEVEL,
    };

    /** Sürüş modu — MODULE_NEW_ENERGY. */
    static final int[] SUBSCRIBED_NEW_ENERGY_IDS = {
            NewEnergyID.ID_DRIVE_MODE,
    };

    /** Yalnızca açık (1) görünürken periyodik doğrulanan kapı/bagaj ID'leri (kapalıyken 0 yük). */
    static final int[] BODY_OPEN_VERIFY_IDS = {
            ReadOnlyID.ID_DRIVE_DOOR_STATE,
            ReadOnlyID.ID_PASSENGER_DOOR_STATE,
            ReadOnlyID.ID_LFFT_BEHIND_DOOR_STATE,
            ReadOnlyID.ID_RIGHT_BEHIND_DOOR_STATE,
            ReadOnlyID.ID_TRUNK_STATE,
    };

    private static final long OPEN_BODY_VERIFY_MS = 3_000L;

    private final Context appContext;
    private final Consumer<String> eventLogger;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = newDaemonSingleThread();
    private final Set<Listener> listeners = new CopyOnWriteArraySet<>();
    private final VehicleMetricsCache cache = new VehicleMetricsCache();

    private volatile boolean callbacksRegistered;
    private volatile boolean connectListenerRegistered;
    private volatile boolean started;
    private volatile boolean monitoring;

    /**
     * DesaySV VDConnector, servis bağlıyken yapılan subscribeCustomizedEvent çağrılarını mLocalCallbackList'e
     * kaydetmediği için servis kopup yeniden bağlandığında abonelikler düşer; burada yeniden abone olunur.
     */
    private final IServiceConnectListener serviceConnectListener = state -> {
        if (state == 0) {
            callbacksRegistered = false;
        } else if (state == 1 && started) {
            callbacksRegistered = false;
            ioExecutor.execute(() -> {
                if (!started) {
                    return;
                }
                try {
                    registerCallbacksIfNeeded();
                    loadSnapshotFromBus();
                } catch (Throwable ignored) {
                }
                notifyListeners();
                scheduleOpenBodyVerifyIfNeeded();
            });
        }
    };

    private final Runnable openBodyVerifyTask = new Runnable() {
        @Override
        public void run() {
            if (!started || !cache.hasOpenBodyPart()) {
                return;
            }
            ioExecutor.execute(() -> {
                if (!started) {
                    return;
                }
                boolean changed = verifyOpenBodyPartsFromBus();
                if (changed) {
                    notifyListeners();
                }
                scheduleOpenBodyVerifyIfNeeded();
            });
        }
    };

    private final IVDBusNotify.Stub carInfoNotifyStub = new IVDBusNotify.Stub() {
        @Override
        public void onVDBusNotify(VDEvent event) {
            if (event == null || event.getPayload() == null) {
                return;
            }
            int module = event.getId();
            if (module != MODULE_READONLY
                    && module != MODULE_SETTING
                    && module != MODULE_NEW_ENERGY) {
                return;
            }
            int itemId = event.getPayload().getInt(Constants.CMD_ID, -1);
            int[] values = event.getPayload().getIntArray(Constants.VALUE);
            if (values == null || values.length == 0) {
                return;
            }
            if (module == MODULE_READONLY && itemId == ReadOnlyID.ID_SYSTEM_POWER_MODE) {
                // Kontak kapanışı bildirimle ~100 ms'de görülür (2 sn'lik döngü 0,3–1,8 sn geç kalıyordu);
                // kapanışta internete kalan süre ~2 sn olduğu için yolculuk kaydı hemen haberdar edilir.
                com.mapcontrol.trip.TripRecorder.get(appContext)
                        .onPowerSample(values[0], android.os.SystemClock.elapsedRealtime());
            }
            int previousDriveMode = cache.getCombined(MODULE_NEW_ENERGY, NewEnergyID.ID_DRIVE_MODE);
            if (module == MODULE_READONLY && itemId == ReadOnlyID.ID_LIGHT_DETECTED_IHU && values.length > 0) {
                VehicleLightSensorManager.getInstance(appContext).onVdbusLightSignal(values[0]);
            }
            if (module == MODULE_READONLY && itemId == ReadOnlyID.ID_PARKING_LAMP_STATE && values.length > 0) {
                VehicleLightSensorManager.getInstance(appContext).onParkingLampSignal(values[0]);
            }
            if (cache.update(module, itemId, values)) {
                if (module == MODULE_NEW_ENERGY && itemId == NewEnergyID.ID_DRIVE_MODE) {
                    int currentDriveMode = cache.getCombined(module, itemId);
                    String previousLabel = previousDriveMode == VehicleMetricsCache.INVALID
                            ? "unknown" : describeDriveMode(previousDriveMode);
                    String currentLabel = describeDriveMode(currentDriveMode);
                    String message = "Drive mode signal: MODULE_NEW_ENERGY("
                            + MODULE_NEW_ENERGY + "), ID_DRIVE_MODE("
                            + NewEnergyID.ID_DRIVE_MODE + "), previous="
                            + previousLabel + " (" + previousDriveMode + "), new="
                            + currentLabel + " (" + currentDriveMode + "), raw="
                            + Arrays.toString(values);
                    mainHandler.post(() -> eventLogger.accept(message));
                }
                notifyListeners();
                if (module == MODULE_READONLY && isBodyOpenVerifyId(itemId)) {
                    scheduleOpenBodyVerifyIfNeeded();
                }
            }
        }
    };

    /** Hiç kapatılmayan ortak örnek için: arka plan (daemon) iş parçacığı, boştayken 30 sn sonra kendiliğinden biter. */
    private static ExecutorService newDaemonSingleThread() {
        java.util.concurrent.ThreadPoolExecutor ex = new java.util.concurrent.ThreadPoolExecutor(
                1, 1, 30L, java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(),
                r -> {
                    Thread t = new Thread(r, "metrics-io");
                    t.setDaemon(true);
                    return t;
                });
        ex.allowCoreThreadTimeOut(true);
        return ex;
    }

    public VehicleMetricsRepository(Context context) {
        this(context, message -> { });
    }

    public VehicleMetricsRepository(Context context, Consumer<String> eventLogger) {
        this.appContext = context.getApplicationContext();
        this.eventLogger = Objects.requireNonNull(eventLogger, "eventLogger");
    }

    public void addListener(Listener listener) {
        if (listener == null) {
            return;
        }
        listeners.add(listener);
        if (!started) {
            start();
        } else {
            mainHandler.post(() -> listener.onMetricsUpdated(currentSnapshot()));
        }
    }

    public void removeListener(Listener listener) {
        if (listener == null) {
            return;
        }
        listeners.remove(listener);
        if (listeners.isEmpty() && !monitoring) {
            stop();
        }
    }

    public void startMonitoring() {
        monitoring = true;
        if (!started) {
            start();
        }
    }

    public void stopMonitoring() {
        monitoring = false;
        if (listeners.isEmpty()) {
            stop();
        }
    }

    public void refresh() {
        if (!started) {
            return;
        }
        ioExecutor.execute(() -> {
            if (!started) {
                return;
            }
            try {
                if (!isCarInfoConnected()) {
                    ensureCarInfoReady();
                }
                registerCallbacksIfNeeded();
                loadSnapshotFromBus();
            } catch (Throwable ignored) {
            }
            notifyListeners();
            scheduleOpenBodyVerifyIfNeeded();
        });
    }

    public void release() {
        listeners.clear();
        stop();
        ioExecutor.shutdownNow();
    }

    public VehicleMetricsSnapshot currentSnapshot() {
        return VehicleMetricsSnapshot.from(cache, isCarInfoConnected());
    }

    public VehicleMetricsSnapshot getSnapshot() {
        return currentSnapshot();
    }

    public int getCombined(int readOnlyId) {
        return cache.getCombined(readOnlyId);
    }

    public boolean isConnected() {
        return isCarInfoConnected();
    }

    private void start() {
        if (started) {
            return;
        }
        started = true;
        ioExecutor.execute(() -> {
            try {
                ensureCarInfoReady();
                registerConnectListenerIfNeeded();
                registerCallbacksIfNeeded();
                loadSnapshotFromBus();
            } catch (Throwable ignored) {
                cache.clear();
            }
            notifyListeners();
            scheduleOpenBodyVerifyIfNeeded();
        });
    }

    private void stop() {
        started = false;
        mainHandler.removeCallbacks(openBodyVerifyTask);
        unregisterConnectListener();
        unregisterCallbacks();
    }

    private void notifyListeners() {
        if (listeners.isEmpty()) {
            return;
        }
        VehicleMetricsSnapshot snapshot = currentSnapshot();
        mainHandler.post(() -> {
            for (Listener listener : listeners) {
                listener.onMetricsUpdated(snapshot);
            }
        });
    }

    private void ensureCarInfoReady() {
        VDBus.getDefault().init(appContext);
        CarInfoProxy proxy = CarInfoProxy.getInstance();
        if (!proxy.isServiceConnnected()) {
            proxy.init(appContext);
        }
        for (int i = 0; i < 8 && !proxy.isServiceConnnected(); i++) {
            try {
                Thread.sleep(400);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
            }
            proxy.init(appContext);
        }
    }

    private boolean isCarInfoConnected() {
        return CarInfoProxy.getInstance().isServiceConnnected();
    }

    private String describeDriveMode(int mode) {
        String label = DriveModeStyle.shortLabel(mode);
        return label != null ? label : "unknown";
    }

    private void registerConnectListenerIfNeeded() {
        if (connectListenerRegistered) {
            return;
        }
        try {
            CarInfoProxy.getInstance().regServiceConnectListener(serviceConnectListener);
            connectListenerRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterConnectListener() {
        if (!connectListenerRegistered) {
            return;
        }
        try {
            CarInfoProxy.getInstance().unRegServiceConnectListener(serviceConnectListener);
        } catch (Throwable ignored) {
        }
        connectListenerRegistered = false;
    }

    static boolean isBodyOpenVerifyId(int itemId) {
        for (int id : BODY_OPEN_VERIFY_IDS) {
            if (id == itemId) {
                return true;
            }
        }
        return false;
    }

    private void scheduleOpenBodyVerifyIfNeeded() {
        mainHandler.removeCallbacks(openBodyVerifyTask);
        if (started && cache.hasOpenBodyPart()) {
            mainHandler.postDelayed(openBodyVerifyTask, OPEN_BODY_VERIFY_MS);
        }
    }

    /** Açık görünen kapı/bagaj kapanış sinyali VDBus'ta düşerse 3 sn içinde otobüsten doğrular. */
    private boolean verifyOpenBodyPartsFromBus() {
        if (!isCarInfoConnected()) {
            callbacksRegistered = false;
            return false;
        }
        registerCallbacksIfNeeded();
        boolean changed = false;
        CarInfoProxy proxy = CarInfoProxy.getInstance();
        for (int id : BODY_OPEN_VERIFY_IDS) {
            try {
                int[] values = proxy.getItemValues(MODULE_READONLY, id);
                if (values != null && values.length > 0 && cache.update(MODULE_READONLY, id, values)) {
                    changed = true;
                }
            } catch (Throwable ignored) {
            }
        }
        return changed;
    }

    private void registerCallbacksIfNeeded() {
        if (callbacksRegistered || !isCarInfoConnected()) {
            return;
        }
        CarInfoProxy proxy = CarInfoProxy.getInstance();
        proxy.regCallBack(MODULE_READONLY, carInfoNotifyStub, SUBSCRIBED_READONLY_IDS);
        proxy.regCallBack(MODULE_SETTING, carInfoNotifyStub, SUBSCRIBED_SETTING_IDS);
        proxy.regCallBack(MODULE_NEW_ENERGY, carInfoNotifyStub, SUBSCRIBED_NEW_ENERGY_IDS);
        callbacksRegistered = true;
    }

    private void unregisterCallbacks() {
        if (!callbacksRegistered) {
            return;
        }
        try {
            CarInfoProxy proxy = CarInfoProxy.getInstance();
            proxy.unRegCallBack(MODULE_READONLY, carInfoNotifyStub);
            proxy.unRegCallBack(MODULE_SETTING, carInfoNotifyStub);
            proxy.unRegCallBack(MODULE_NEW_ENERGY, carInfoNotifyStub);
        } catch (Throwable ignored) {
        }
        callbacksRegistered = false;
    }

    private void loadSnapshotFromBus() {
        if (!isCarInfoConnected()) {
            cache.clear();
            return;
        }
        CarInfoProxy proxy = CarInfoProxy.getInstance();
        for (int id : SUBSCRIBED_READONLY_IDS) {
            int[] values = proxy.getItemValues(MODULE_READONLY, id);
            if (values != null && values.length > 0) {
                cache.put(MODULE_READONLY, id, values);
                if (id == ReadOnlyID.ID_LIGHT_DETECTED_IHU) {
                    VehicleLightSensorManager.getInstance(appContext).onVdbusLightSignal(values[0]);
                }
                if (id == ReadOnlyID.ID_PARKING_LAMP_STATE) {
                    VehicleLightSensorManager.getInstance(appContext).onParkingLampSignal(values[0]);
                }
            }
        }
        for (int id : SUBSCRIBED_SETTING_IDS) {
            int[] values = proxy.getItemValues(MODULE_SETTING, id);
            if (values != null && values.length > 0) {
                cache.put(MODULE_SETTING, id, values);
            }
        }
        for (int id : SUBSCRIBED_NEW_ENERGY_IDS) {
            int[] values = proxy.getItemValues(MODULE_NEW_ENERGY, id);
            if (values != null && values.length > 0) {
                cache.put(MODULE_NEW_ENERGY, id, values);
            }
        }
    }
}

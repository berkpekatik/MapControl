package com.mapcontrol.util;

import android.content.Context;
import android.content.Intent;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Yansıtma/cluster açık durumu: {@link com.mapcontrol.service.MapControlService} ile
 * {@link com.mapcontrol.ui.activity.MainActivity} (tuş toggle için {@code isNavigationOpen}) senkronu.
 */
public final class ClusterNavigationState {

    public static final String ACTION_NAVIGATION_CLUSTER_STATE =
            "com.mapcontrol.action.NAVIGATION_CLUSTER_STATE";
    public static final String EXTRA_IS_OPEN = "navigationClusterOpen";

    private static final AtomicBoolean LAST_KNOWN_OPEN = new AtomicBoolean(false);

    /** Süreç içi; yalnız durum gerçekten değişince, değiştiren iş parçacığında çağrılır. */
    public interface Listener {
        void onOpenChanged(boolean isOpen);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private ClusterNavigationState() {
    }

    public static void addListener(Listener listener) {
        LISTENERS.addIfAbsent(listener);
    }

    public static void removeListener(Listener listener) {
        LISTENERS.remove(listener);
    }

    public static void setLastKnownOpen(boolean isOpen) {
        if (LAST_KNOWN_OPEN.getAndSet(isOpen) != isOpen) {
            for (Listener listener : LISTENERS) {
                listener.onOpenChanged(isOpen);
            }
        }
    }

    public static boolean getLastKnownOpen() {
        return LAST_KNOWN_OPEN.get();
    }

    /** Servis üzerinden aç/kapa sonrası: son bilinen durum + paket içi yayın. */
    public static void publishFromService(Context context, boolean isOpen) {
        setLastKnownOpen(isOpen);
        Intent br = new Intent(ACTION_NAVIGATION_CLUSTER_STATE);
        br.setPackage(context.getApplicationContext().getPackageName());
        br.putExtra(EXTRA_IS_OPEN, isOpen);
        context.getApplicationContext().sendBroadcast(br);
    }
}

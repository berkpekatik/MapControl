package com.mapcontrol.dvr.ipc;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** Baglanti yokken gelen :cam cagrilarini sirayla bekletir, baglaninca bosaltir. */
public final class PendingCalls {
    /** Uzun kopuklukta kuyruk sinirsiz buyumesin diye ust sinir; dolunca en eski dusurulur. */
    static final int MAX_QUEUE = 64;

    private final Object lock = new Object();
    private final ArrayDeque<Consumer<ICameraService>> queue = new ArrayDeque<>();
    private ICameraService service;
    private boolean connected;

    public void run(Consumer<ICameraService> call) {
        ICameraService s;
        synchronized (lock) {
            if (!connected) {
                if (queue.size() >= MAX_QUEUE) queue.pollFirst();
                queue.addLast(call);
                return;
            }
            s = service;
        }
        invoke(call, s);
    }

    public void onConnected(ICameraService s) {
        synchronized (lock) {
            service = s;
            // Bosaltma kilit altinda: bu sirada gelen run() sira bozmasin.
            Consumer<ICameraService> c;
            while ((c = queue.pollFirst()) != null) invoke(c, s);
            connected = true;
        }
    }

    public void onDisconnected() {
        synchronized (lock) {
            connected = false;
            service = null;
        }
    }

    private static void invoke(Consumer<ICameraService> call, ICameraService s) {
        try {
            call.accept(s);
        } catch (RuntimeException ignored) {
            // Sarilmis RemoteException vb. kuyrugu bozmasin.
        }
    }
}

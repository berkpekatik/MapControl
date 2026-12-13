package com.mapcontrol.dvr.ipc;

/** Senkron :cam cagrilarinin ana is parcacigindan yapilmasini debug'ta yakalar. */
public final class IpcThreadGuard {
    private IpcThreadGuard() {}

    public static void checkNotMain(boolean isMainThread, boolean debug) {
        if (debug && isMainThread) {
            throw new IllegalStateException("senkron :cam çağrısı ana iş parçacığında");
        }
    }
}

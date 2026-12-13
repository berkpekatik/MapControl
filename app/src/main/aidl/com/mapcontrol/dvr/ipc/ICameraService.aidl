package com.mapcontrol.dvr.ipc;

import android.view.Surface;
import com.mapcontrol.dvr.ipc.ICameraCallback;

interface ICameraService {
    oneway void registerCallback(ICameraCallback cb);
    oneway void setPreviewSurface(in Surface s, int w, int h);
    oneway void clearPreviewSurface();
    oneway void setPreviewEnabled(boolean on);
    oneway void setBigCam(int cam);
    oneway void setDewarp(float v);
    oneway void setAuxOutput(in Surface s, int w, int h, int cam, float dewarp);
    oneway void clearAuxOutput(int token);
    oneway void acquireHub(String tag);
    oneway void releaseHub(String tag);
    oneway void setPowerMode(int mode);
    oneway void setVehicleOverlay(int speedKmh, String gear);
    oneway void setBoolSetting(String key, boolean v);
    oneway void setIntSetting(String key, int v);
    oneway void stopRecording(boolean byUser);
    oneway void resumeAuto();
    oneway void startManualUsbAsync(int requestId);
    oneway void markKillWarningShown();
    oneway void refreshStorage();
    oneway void loadClips(int requestId, boolean usb);
    oneway void exportClips(int requestId, in String[] bases);
    oneway void deleteClips(int requestId, in String[] bases, boolean usb);
    oneway void captureParkPhoto(int requestId, String tripId);
    oneway void cancelSelfInstallPrepare();

    boolean setAutoInternalEnabled(boolean on);
    boolean setAutoUsbEnabled(boolean on);
    boolean startManualUsb(String usbRoot, int w, int h);
    boolean prepareForSelfInstall(long autoResumeMs);
}

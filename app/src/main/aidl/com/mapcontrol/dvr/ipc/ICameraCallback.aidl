package com.mapcontrol.dvr.ipc;

import com.mapcontrol.dvr.ipc.DvrSnapshot;
import com.mapcontrol.dvr.ipc.ClipParcel;

oneway interface ICameraCallback {
    void onSnapshot(in DvrSnapshot s);
    void onStarted(int source, String file);
    void onStopped(int source, String file, long elapsedMs);
    void onError(int source, String message);
    void onCameraState(int cam, int state);
    void onFps(int cam, int fps);
    void onAuxReleased(int token);
    void onClips(int requestId, in List<ClipParcel> clips);
    void onExportProgress(int requestId, int percent);
    void onExportDone(int requestId, String targetDir, String error);
    void onDeleted(int requestId, int clipCount);
    void onManualStart(int requestId, int result);
    void onParkPhoto(int requestId, boolean ok, String note, long capturedAt);
}

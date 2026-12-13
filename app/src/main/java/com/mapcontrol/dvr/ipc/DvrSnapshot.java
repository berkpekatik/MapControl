package com.mapcontrol.dvr.ipc;

import android.os.Parcel;
import android.os.Parcelable;

import com.mapcontrol.dvr.CameraHub;

public final class DvrSnapshot implements Parcelable {
    public boolean connected;
    public boolean cameraSupported;
    public boolean recording;
    public boolean recordingUsb;
    public boolean recordingInternal;
    public boolean suspended;
    public boolean autoInternal;
    public boolean autoUsb;
    public boolean usbSeparate;
    /** Baglanti gelene kadar varsayilan (DvrCore.isCpuRender) gorunsun. */
    public boolean cpuRender = true;
    public boolean recordFlat;
    public boolean fastRead;
    public boolean killWarningShown;
    public boolean canEnableAutoInternal;
    public boolean canEnableAutoUsb;
    public boolean installHold;
    public boolean recorderBusy;
    public int source;
    public int autoStatus;
    public int usbResIndex;
    public int usbCamMask;
    public int usbCleanMinutes;
    public int internalCleanMinutes;
    public int recordFps = com.mapcontrol.dvr.CameraRecorder.DEFAULT_FPS;
    public int bigCam;
    public int[] camStates = new int[4];
    public long elapsedMs;
    public long totalBytes;
    public long autoBytesPerMinute;
    public String lastError;
    public String internalDir;
    public String outFile;
    public String[] outFiles = new String[0];
    public String[] activeBases = new String[0];
    public boolean storageWritable;
    public long storageFree;
    public long storageTotal;
    public long storageClipsBytes;
    public long storageOldestMs;
    public long storageBytesPerMinute;
    public int storageClipCount;
    public boolean ignitionOn;
    /** Kamera basina son hub hatasi (null = yok); uzunluk 4. */
    public String[] camErrors = new String[4];

    public DvrSnapshot() {}

    /** Baglanti yokken kullanilan baslangic goruntusu. */
    public static DvrSnapshot disconnected() {
        DvrSnapshot s = new DvrSnapshot();
        s.connected = false;
        for (int i = 0; i < s.camStates.length; i++) s.camStates[i] = CameraHub.STATE_CONNECTING;
        return s;
    }


    private DvrSnapshot(Parcel in) {
        connected = in.readInt() != 0;
        cameraSupported = in.readInt() != 0;
        recording = in.readInt() != 0;
        recordingUsb = in.readInt() != 0;
        recordingInternal = in.readInt() != 0;
        suspended = in.readInt() != 0;
        autoInternal = in.readInt() != 0;
        autoUsb = in.readInt() != 0;
        usbSeparate = in.readInt() != 0;
        cpuRender = in.readInt() != 0;
        recordFlat = in.readInt() != 0;
        fastRead = in.readInt() != 0;
        killWarningShown = in.readInt() != 0;
        canEnableAutoInternal = in.readInt() != 0;
        canEnableAutoUsb = in.readInt() != 0;
        installHold = in.readInt() != 0;
        recorderBusy = in.readInt() != 0;
        source = in.readInt();
        autoStatus = in.readInt();
        usbResIndex = in.readInt();
        usbCamMask = in.readInt();
        usbCleanMinutes = in.readInt();
        internalCleanMinutes = in.readInt();
        recordFps = in.readInt();
        bigCam = in.readInt();
        camStates = in.createIntArray();
        elapsedMs = in.readLong();
        totalBytes = in.readLong();
        autoBytesPerMinute = in.readLong();
        lastError = in.readString();
        internalDir = in.readString();
        outFile = in.readString();
        outFiles = in.createStringArray();
        if (outFiles == null) outFiles = new String[0];
        activeBases = in.createStringArray();
        if (activeBases == null) activeBases = new String[0];
        storageWritable = in.readInt() != 0;
        storageFree = in.readLong();
        storageTotal = in.readLong();
        storageClipsBytes = in.readLong();
        storageOldestMs = in.readLong();
        storageBytesPerMinute = in.readLong();
        storageClipCount = in.readInt();
        ignitionOn = in.readInt() != 0;
        camErrors = in.createStringArray();
        if (camErrors == null || camErrors.length != 4) camErrors = new String[4];
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeInt(connected ? 1 : 0);
        dest.writeInt(cameraSupported ? 1 : 0);
        dest.writeInt(recording ? 1 : 0);
        dest.writeInt(recordingUsb ? 1 : 0);
        dest.writeInt(recordingInternal ? 1 : 0);
        dest.writeInt(suspended ? 1 : 0);
        dest.writeInt(autoInternal ? 1 : 0);
        dest.writeInt(autoUsb ? 1 : 0);
        dest.writeInt(usbSeparate ? 1 : 0);
        dest.writeInt(cpuRender ? 1 : 0);
        dest.writeInt(recordFlat ? 1 : 0);
        dest.writeInt(fastRead ? 1 : 0);
        dest.writeInt(killWarningShown ? 1 : 0);
        dest.writeInt(canEnableAutoInternal ? 1 : 0);
        dest.writeInt(canEnableAutoUsb ? 1 : 0);
        dest.writeInt(installHold ? 1 : 0);
        dest.writeInt(recorderBusy ? 1 : 0);
        dest.writeInt(source);
        dest.writeInt(autoStatus);
        dest.writeInt(usbResIndex);
        dest.writeInt(usbCamMask);
        dest.writeInt(usbCleanMinutes);
        dest.writeInt(internalCleanMinutes);
        dest.writeInt(recordFps);
        dest.writeInt(bigCam);
        dest.writeIntArray(camStates);
        dest.writeLong(elapsedMs);
        dest.writeLong(totalBytes);
        dest.writeLong(autoBytesPerMinute);
        dest.writeString(lastError);
        dest.writeString(internalDir);
        dest.writeString(outFile);
        dest.writeStringArray(outFiles);
        dest.writeStringArray(activeBases);
        dest.writeInt(storageWritable ? 1 : 0);
        dest.writeLong(storageFree);
        dest.writeLong(storageTotal);
        dest.writeLong(storageClipsBytes);
        dest.writeLong(storageOldestMs);
        dest.writeLong(storageBytesPerMinute);
        dest.writeInt(storageClipCount);
        dest.writeInt(ignitionOn ? 1 : 0);
        dest.writeStringArray(camErrors != null ? camErrors : new String[4]);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final Creator<DvrSnapshot> CREATOR = new Creator<DvrSnapshot>() {
        @Override
        public DvrSnapshot createFromParcel(Parcel in) {
            return new DvrSnapshot(in);
        }

        @Override
        public DvrSnapshot[] newArray(int size) {
            return new DvrSnapshot[size];
        }
    };
}

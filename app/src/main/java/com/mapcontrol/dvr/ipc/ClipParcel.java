package com.mapcontrol.dvr.ipc;

import android.os.Parcel;
import android.os.Parcelable;

public final class ClipParcel implements Parcelable {
    public String base;
    public long timeMs;
    public long id;
    public long bytes;
    public String[] camFiles = new String[0];
    public String mosaic;

    public ClipParcel() {}


    private ClipParcel(Parcel in) {
        base = in.readString();
        timeMs = in.readLong();
        id = in.readLong();
        bytes = in.readLong();
        camFiles = in.createStringArray();
        if (camFiles == null) camFiles = new String[0];
        mosaic = in.readString();
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(base);
        dest.writeLong(timeMs);
        dest.writeLong(id);
        dest.writeLong(bytes);
        dest.writeStringArray(camFiles);
        dest.writeString(mosaic);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final Creator<ClipParcel> CREATOR = new Creator<ClipParcel>() {
        @Override
        public ClipParcel createFromParcel(Parcel in) {
            return new ClipParcel(in);
        }

        @Override
        public ClipParcel[] newArray(int size) {
            return new ClipParcel[size];
        }
    };
}

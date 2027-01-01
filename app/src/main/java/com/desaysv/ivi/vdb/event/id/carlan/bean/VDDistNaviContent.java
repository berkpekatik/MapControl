package com.desaysv.ivi.vdb.event.id.carlan.bean;

import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import com.desaysv.ivi.vdb.event.VDEvent;
import com.desaysv.ivi.vdb.event.base.VDKey;

/**
 * Göstergedeki yol tarifi kartının seçimi ({@code NAVIGATION_DIST_NAVI_CONTENT}): 0 sayılı kart, 1 yazılı kart.
 * Parcel düzeni tek tamsayıdır; CarLan sınıfı adıyla okur, bu yüzden paket ve sınıf adı değişmemeli.
 */
public class VDDistNaviContent implements Parcelable {
    public static final Parcelable.Creator<VDDistNaviContent> CREATOR = new Parcelable.Creator<VDDistNaviContent>() {
        @Override
        public VDDistNaviContent createFromParcel(Parcel parcel) {
            return new VDDistNaviContent(parcel);
        }

        @Override
        public VDDistNaviContent[] newArray(int size) {
            return new VDDistNaviContent[size];
        }
    };

    private int DistNaviContent;

    public VDDistNaviContent() {
    }

    protected VDDistNaviContent(Parcel parcel) {
        this.DistNaviContent = parcel.readInt();
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel parcel, int flags) {
        parcel.writeInt(this.DistNaviContent);
    }

    public int getDistNaviContent() {
        return this.DistNaviContent;
    }

    public void setDistNaviContent(int value) {
        this.DistNaviContent = value;
    }

    @Override
    public String toString() {
        return "VDDistNaviContent{DistNaviContent=" + this.DistNaviContent + '}';
    }

    public static Bundle createPayload(VDDistNaviContent value) {
        Bundle bundle = new Bundle();
        bundle.setClassLoader(VDDistNaviContent.class.getClassLoader());
        bundle.putParcelable(VDKey.DATA, value);
        return bundle;
    }

    public static VDEvent createEvent(int id, VDDistNaviContent value) {
        return new VDEvent(id, createPayload(value));
    }
}

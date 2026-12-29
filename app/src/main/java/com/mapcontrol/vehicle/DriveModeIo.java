package com.mapcontrol.vehicle;

import android.content.Context;
import android.os.Bundle;

import com.desaysv.ivi.extra.project.carinfo.NewEnergyID;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy;
import com.desaysv.ivi.extra.project.carinfo.proxy.Constants;
import com.desaysv.ivi.vdb.client.VDBus;
import com.desaysv.ivi.vdb.event.VDEvent;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;

/** Sürüş modu okuma/yazma (NEW_ENERGY / ID_DRIVE_MODE = 4). */
public final class DriveModeIo {

    private DriveModeIo() {
    }

    /**
     * Araçtaki mevcut modu okur (ana iş parçacığında çağırma; VDBus getOnce bloklar).
     * Çözüm {@code WidgetDriveModeSource} ile aynı. Okunamazsa {@link DriveAutomationPolicy#UNKNOWN}.
     */
    public static int read(Context context) {
        try {
            VDBus bus = VDBus.getDefault();
            bus.init(context.getApplicationContext());
            Bundle payload = new Bundle();
            payload.putInt(Constants.CMD_ID, NewEnergyID.ID_DRIVE_MODE);
            VDEvent reply = bus.getOnce(new VDEvent(VDEventCarInfo.MODULE_NEW_ENERGY, payload));
            Bundle result = reply != null ? reply.getPayload() : null;
            int[] values = result != null ? result.getIntArray(Constants.VALUE) : null;
            if (reply == null || reply.getId() != VDEventCarInfo.MODULE_NEW_ENERGY || result == null
                    || result.getInt(Constants.CMD_ID, NewEnergyID.ID_DRIVE_MODE) != NewEnergyID.ID_DRIVE_MODE
                    || values == null || values.length == 0) {
                return DriveAutomationPolicy.UNKNOWN;
            }
            int mode = values[0];
            if (values.length > 1) {
                mode = 0;
                for (int value : values) mode = (mode << 8) | (value & 0xFF);
            }
            return mode;
        } catch (RuntimeException unavailable) {
            return DriveAutomationPolicy.UNKNOWN;
        }
    }

    /** @return CarInfoProxy bağlı değilse ya da gönderim patlarsa false. */
    public static boolean write(int mode) {
        try {
            CarInfoProxy carInfo = CarInfoProxy.getInstance();
            if (!carInfo.isServiceConnnected()) return false;
            carInfo.sendItemValue(VDEventCarInfo.MODULE_NEW_ENERGY, NewEnergyID.ID_DRIVE_MODE, mode);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}

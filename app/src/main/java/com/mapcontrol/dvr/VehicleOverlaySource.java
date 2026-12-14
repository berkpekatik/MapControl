package com.mapcontrol.dvr;

import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;
import com.mapcontrol.vehicle.VehicleMetricsFormatter;

/**
 * Ana surecte hiz/vites okur; :cam araç veriyoluna sahip degil, bu degerler ona itilir.
 * Hicbir zaman exception firlatmaz.
 */
public final class VehicleOverlaySource {
    private VehicleOverlaySource() {
    }

    public static int speedKmh() {
        try {
            int v = readCarInt(ReadOnlyID.ID_SPEED_GAUGE_DISPLAY, 0, 400);
            if (v <= 0) v = readCarInt(ReadOnlyID.ID_CAR_SPEED, 0, 400);
            return Math.max(v, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static String gear() {
        try {
            String g = VehicleMetricsFormatter.gearLabel(readCarInt(ReadOnlyID.ID_GEARBOX_STATE, 0, 20));
            return g != null ? g : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static int readCarInt(int id, int min, int max) {
        CarInfoProxy proxy = CarInfoProxy.getInstance();
        if (!proxy.isServiceConnnected()) return 0;
        int[] v = proxy.getItemValues(VDEventCarInfo.MODULE_READONLY_INFO, id);
        if (v == null || v.length == 0 || v[0] < min || v[0] > max) return 0;
        return v[0];
    }
}

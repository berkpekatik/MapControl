package com.mapcontrol.dvr;

import android.content.Context;

import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID;
import com.mapcontrol.vehicle.VehicleMetricsFormatter;
import com.mapcontrol.vehicle.VehicleMetricsRepository;
import com.mapcontrol.vehicle.VehicleMetricsSnapshot;

/**
 * Ana surecte hiz/vites okur; :cam araç veriyoluna sahip degil, bu degerler ona itilir.
 * Kaynak {@link VehicleMetricsRepository} onbellegidir (VDBus geri cagrilariyla dolar, cok baytli
 * degerleri birlestirir). CarInfoProxy.getItemValues'in ilk elemani dogrudan okunmaz: o yol
 * cevap yoksa {0} doner ve cok baytli hizda ust bayti verir, kayit yazisi 0 KM/SA'da kaliyordu.
 * Hicbir zaman exception firlatmaz.
 */
public final class VehicleOverlaySource {
    private static final int MAX_KMH = 400;

    private VehicleOverlaySource() {
    }

    public static int speedKmh(Context context) {
        try {
            VehicleMetricsRepository repo = repo(context);
            return speedFrom(repo.getCombined(ReadOnlyID.ID_SPEED_GAUGE_DISPLAY),
                    repo.getCombined(ReadOnlyID.ID_CAR_SPEED));
        } catch (Throwable t) {
            return 0;
        }
    }

    public static String gear(Context context) {
        try {
            int g = repo(context).getCombined(ReadOnlyID.ID_GEARBOX_STATE);
            if (!VehicleMetricsSnapshot.isValid(g)) return "";
            String label = VehicleMetricsFormatter.gearLabel(g);
            return label != null ? label : "";
        } catch (Throwable t) {
            return "";
        }
    }

    /** Gosterge hizi gecerli ve > 0 ise o, degilse eski hiz sinyali; ikisi de yoksa 0. */
    static int speedFrom(int gauge, int legacy) {
        if (valid(gauge) && gauge > 0) return gauge;
        if (valid(legacy) && legacy > 0) return legacy;
        return 0;
    }

    private static boolean valid(int v) {
        return VehicleMetricsSnapshot.isValid(v) && v >= 0 && v <= MAX_KMH;
    }

    private static VehicleMetricsRepository repo(Context context) {
        VehicleMetricsRepository repo = VehicleMetricsRepository.getInstance(context);
        // TripRecorder zaten izlemeye alir; servis ondan once kayit baslatirsa da onbellek dolsun.
        repo.startMonitoring();
        return repo;
    }
}

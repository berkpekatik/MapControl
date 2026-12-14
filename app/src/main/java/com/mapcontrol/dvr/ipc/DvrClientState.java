package com.mapcontrol.dvr.ipc;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Ana surecte :cam durumunun onbellegi. Yerel ayar degisiklikleri aninda gorunur;
 * sunucu goruntusu teyit edince yerel deger birakilir, sonra sunucu degeri esastir.
 */
public final class DvrClientState {
    /** Teyit edilmeyen yerel degeri bu kadar sonraki goruntuden sonra birak (reddedilen ayar takilmasin). */
    private static final int MAX_STALE = 2;

    private final Object lock = new Object();
    private DvrSnapshot current = DvrSnapshot.disconnected();
    /** anahtar -> {deger, teyitsiz goruntu sayisi} */
    private final Map<String, int[]> pending = new HashMap<>();

    public void apply(DvrSnapshot s) {
        synchronized (lock) {
            Iterator<Map.Entry<String, int[]>> it = pending.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, int[]> e = it.next();
                int[] p = e.getValue();
                if (read(s, e.getKey()) == p[0]) {
                    it.remove(); // teyit edildi
                } else if (++p[1] >= MAX_STALE) {
                    it.remove(); // reddedildi, sunucu degeri kalsin
                } else {
                    write(s, e.getKey(), p[0]);
                }
            }
            current = s;
        }
    }

    public DvrSnapshot get() {
        synchronized (lock) {
            return current;
        }
    }

    public void setBool(String key, boolean v) {
        setInt0(key, v ? 1 : 0);
    }

    public void setInt(String key, int v) {
        setInt0(key, v);
    }

    private void setInt0(String key, int v) {
        synchronized (lock) {
            write(current, key, v); // bilinmeyen anahtar burada firlatir
            pending.put(key, new int[] {v, 0});
        }
    }

    private static int read(DvrSnapshot s, String key) {
        switch (key) {
            case DvrKeys.AUTO_INTERNAL: return s.autoInternal ? 1 : 0;
            case DvrKeys.AUTO_USB: return s.autoUsb ? 1 : 0;
            case DvrKeys.USB_SEPARATE: return s.usbSeparate ? 1 : 0;
            case DvrKeys.CPU_RENDER: return s.cpuRender ? 1 : 0;
            case DvrKeys.RECORD_FLAT: return s.recordFlat ? 1 : 0;
            case DvrKeys.ION_CACHED: return s.fastRead ? 1 : 0;
            case DvrKeys.RES_INDEX: return s.usbResIndex;
            case DvrKeys.USB_CAM_MASK: return s.usbCamMask;
            case DvrKeys.USB_CLEAN_MINUTES: return s.usbCleanMinutes;
            case DvrKeys.INTERNAL_CLEAN_MINUTES: return s.internalCleanMinutes;
            case DvrKeys.RECORD_FPS: return s.recordFps;
            default: throw new IllegalArgumentException("bilinmeyen anahtar: " + key);
        }
    }

    private static void write(DvrSnapshot s, String key, int v) {
        switch (key) {
            case DvrKeys.AUTO_INTERNAL: s.autoInternal = v != 0; break;
            case DvrKeys.AUTO_USB: s.autoUsb = v != 0; break;
            case DvrKeys.USB_SEPARATE: s.usbSeparate = v != 0; break;
            case DvrKeys.CPU_RENDER: s.cpuRender = v != 0; break;
            case DvrKeys.RECORD_FLAT: s.recordFlat = v != 0; break;
            case DvrKeys.ION_CACHED: s.fastRead = v != 0; break;
            case DvrKeys.RES_INDEX: s.usbResIndex = v; break;
            case DvrKeys.USB_CAM_MASK: s.usbCamMask = v; break;
            case DvrKeys.USB_CLEAN_MINUTES: s.usbCleanMinutes = v; break;
            case DvrKeys.INTERNAL_CLEAN_MINUTES: s.internalCleanMinutes = v; break;
            case DvrKeys.RECORD_FPS: s.recordFps = v; break;
            default: throw new IllegalArgumentException("bilinmeyen anahtar: " + key);
        }
    }
}

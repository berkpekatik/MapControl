package com.mapcontrol.manager;

import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;

/** Tuş bırakılana kadar ekrana komut gönderilmez. İkinci ses yalnız Kadran etkinse çalar. */
final class MapKeyGesture {
    static final long SECOND_TONE_MS = 1000;
    private boolean held;
    private boolean second;

    boolean start() {
        if (held) return false;
        held = true;
        return true;
    }

    boolean secondTone(boolean enabled) {
        if (!held || second || !enabled) return false;
        second = true;
        return true;
    }

    boolean release() {
        boolean alternate = second;
        held = second = false;
        return alternate;
    }

    /** null = kapat. Paket devre dışıysa seçim ve son kullanılan alan dikkate alınmaz. */
    static DisplayArea resolve(boolean enabled, boolean alternate, boolean open, DisplayArea current,
                               int preference, int last) {
        if (open && (!enabled || !alternate)) return null;
        if (!enabled) return DisplayArea.DEFAULT;
        int preferred = preference == 0 ? last : preference;
        boolean mini = open ? current == DisplayArea.MINI_MAP : preferred == DisplayArea.MINI_MAP.value;
        return mini != alternate ? DisplayArea.MINI_MAP : DisplayArea.DEFAULT;
    }
}

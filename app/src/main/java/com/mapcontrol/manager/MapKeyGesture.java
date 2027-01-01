package com.mapcontrol.manager;

import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;

/** Tuş bırakılana kadar ekrana komut gönderilmez. İkinci ses yalnız Kadran etkinse çalar. */
final class MapKeyGesture {
    enum Release { NONE, ONE_TONE, TWO_TONES }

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

    /** Aynı uzun basış için yalnız ilk bırakma komut üretir. */
    Release release() {
        if (!held) return Release.NONE;
        Release result = second ? Release.TWO_TONES : Release.ONE_TONE;
        held = second = false;
        return result;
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

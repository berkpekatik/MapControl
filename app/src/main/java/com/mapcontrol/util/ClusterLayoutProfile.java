package com.mapcontrol.util;

import android.util.DisplayMetrics;

import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea;

/** Normal kartlar alan ve açıklığa göre saklanır. Kadran teması seçimi tüm görünümlerde ortaktır. */
public final class ClusterLayoutProfile {
    public final DisplayArea area;
    private final int[] opening;
    private final String id;

    public ClusterLayoutProfile(DisplayArea area, int[] opening) {
        this.area = area;
        this.opening = ClusterMapWindow.isValid(opening) ? opening.clone() : null;
        id = area.name() + "_" + ClusterMapPlacer.format(this.opening);
    }

    public int[] opening() {
        return opening == null ? null : opening.clone();
    }

    public String suffix() {
        return "_" + id;
    }

    public int[] box(String pkg, DisplayMetrics m) {
        return ClusterMapWindow.boxFor(opening, m.widthPixels, m.heightPixels,
                Math.round(SplitScreenLauncher.CAPTION_HEIGHT_DP * m.density),
                ClusterMapPlacer.zoomsOutWhenShorter(pkg));
    }
}

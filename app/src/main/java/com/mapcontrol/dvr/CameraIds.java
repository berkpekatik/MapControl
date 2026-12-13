package com.mapcontrol.dvr;

/** Kamera id'leri; native yuklemeden okunabilsin diye HabNative'den ayri. */
public final class CameraIds {
    /** Canli kameralar (id sirasi kamera indeksiyle ayni: On, Sag, Sol, Arka). */
    public static final int[] CAMERA_IDS = {5, 4, 8, 9};
    public static final int CAM_COUNT = 4;
    /** Onizleme izgarasi sirasi (sol ust, sag ust, sol alt, sag alt = kamera indeksleri). */
    public static final int[] GRID_ORDER = {0, 3, 2, 1};

    private CameraIds() {}
}

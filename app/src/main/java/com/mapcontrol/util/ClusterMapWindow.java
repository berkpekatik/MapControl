package com.mapcontrol.util;

/**
 * Göstergedeki haritanın pencere hesabı.
 *
 * <p>Kadran, haritayı ekranın bir parçasından (açıklık) gösterir. Harita tam ekran çizilirse araç oku kadranın altında kalabilir.
 * Pencere, açıklığın ortası pencerenin ortasına gelecek en geniş alandır ve açıklığın alt kenarında biter: ok, haritanın her zamanki
 * yerinde (ortada, aşağıda) kalır ve açıklıktan görünür. Harita açıklık kadar küçültülmez.
 *
 * <p>Açıklık {@code [sol, üst, sağ, alt]}, 1920x720 ölçüsündedir. Sonuç gösterge ekranının pikselidir; {@code null} = tam ekran.
 */
public final class ClusterMapWindow {

    static final int REF_WIDTH = 1920;
    static final int REF_HEIGHT = 720;
    /** Kısa pencerede başlık ile açıklık arasındaki pay (kadranın kenarı yumuşak geçişlidir). */
    private static final int CAPTION_GAP = 4;

    private ClusterMapWindow() {
    }

    public static boolean isValid(int[] opening) {
        return opening != null && opening.length == 4
                && opening[0] >= 0 && opening[0] < opening[2] && opening[2] <= REF_WIDTH
                && opening[1] >= 0 && opening[1] < opening[3] && opening[3] <= REF_HEIGHT;
    }

    /**
     * @param captionPx serbest pencerenin üstünde çizilen başlığın yüksekliği; açıklık bunun altında başlamıyorsa başlık görünür,
     *                  o yüzden tam ekran kalınır.
     * @param shorter   pencere ekranın üstünden değil açıklığın hemen üstünden başlar; başlığı kadranın altında kalır.
     */
    public static int[] boxFor(int[] opening, int width, int height, int captionPx, boolean shorter) {
        if (!isValid(opening) || width <= 0 || height <= 0) {
            return null;
        }
        // Kadran ekranı doldurur; oran farklıysa açıklığın ekrandaki yeri bilinmez.
        if (Math.abs((float) width / height - (float) REF_WIDTH / REF_HEIGHT) > 0.02f) {
            return null;
        }
        float scale = (float) width / REF_WIDTH;
        if (opening[1] * scale < captionPx) {
            return null;
        }
        int middle = opening[0] + opening[2];
        int left = Math.round(Math.max(0, middle - REF_WIDTH) * scale);
        int right = Math.round(Math.min(REF_WIDTH, middle) * scale);
        int bottom = Math.round(opening[3] * scale);
        if (left == 0 && right == width && bottom == height) {
            return null;
        }
        int top = shorter ? Math.max(0, Math.round((opening[1] - CAPTION_GAP) * scale) - captionPx) : 0;
        return new int[]{left, top, right, bottom};
    }

    public enum Handle { MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

    /** Dokunmanın başladığı pencere ve toplam hareket gösterge pikselidir. Köşe sürüklenirken karşı köşe sabit kalır. */
    public static int[] adjust(int[] start, int width, int height, int minSize, Handle grip, int dx, int dy) {
        int l = start[0], t = start[1], r = start[2], b = start[3];
        if (grip == Handle.MOVE) {
            dx = Math.max(-l, Math.min(dx, width - r));
            dy = Math.max(-t, Math.min(dy, height - b));
            return new int[]{l + dx, t + dy, r + dx, b + dy};
        }
        int minW = Math.min(minSize, r - l);
        int minH = Math.min(minSize, b - t);
        if (grip == Handle.TOP_LEFT || grip == Handle.BOTTOM_LEFT) {
            l = Math.max(0, Math.min(l + dx, r - minW));
        } else {
            r = Math.min(width, Math.max(r + dx, l + minW));
        }
        if (grip == Handle.TOP_LEFT || grip == Handle.TOP_RIGHT) {
            t = Math.max(0, Math.min(t + dy, b - minH));
        } else {
            b = Math.min(height, Math.max(b + dy, t + minH));
        }
        return new int[]{l, t, r, b};
    }
}

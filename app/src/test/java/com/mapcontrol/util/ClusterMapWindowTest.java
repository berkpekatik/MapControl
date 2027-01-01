package com.mapcontrol.util;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mapcontrol.util.ClusterMapWindow.Handle;
import org.junit.Test;

public class ClusterMapWindowTest {

    private static final int[] ROSSO = {246, 192, 1028, 602};
    private static final int CAPTION = 42;

    private static int[] box(int... opening) {
        return ClusterMapWindow.boxFor(opening, 1920, 720, CAPTION, false);
    }

    private static int[] shortBox(int... opening) {
        return ClusterMapWindow.boxFor(opening, 1920, 720, CAPTION, true);
    }

    @Test
    public void centresTheMapOnTheOpeningAndEndsAtItsBottom() {
        assertArrayEquals(new int[]{0, 0, 1274, 602}, box(ROSSO));
        assertArrayEquals(new int[]{0, 0, 1918, 448}, box(552, 92, 1366, 448));
    }

    @Test
    public void eachCornerLeavesItsOppositeCornerFixed() {
        int[] start = {300, 100, 1100, 600};
        assertArrayEquals(new int[]{350, 140, 1100, 600},
                ClusterMapWindow.adjust(start, 1920, 720, 220, Handle.TOP_LEFT, 50, 40));
        assertArrayEquals(new int[]{300, 140, 1150, 600},
                ClusterMapWindow.adjust(start, 1920, 720, 220, Handle.TOP_RIGHT, 50, 40));
        assertArrayEquals(new int[]{350, 100, 1100, 640},
                ClusterMapWindow.adjust(start, 1920, 720, 220, Handle.BOTTOM_LEFT, 50, 40));
        assertArrayEquals(new int[]{300, 100, 1150, 640},
                ClusterMapWindow.adjust(start, 1920, 720, 220, Handle.BOTTOM_RIGHT, 50, 40));
        assertArrayEquals(new int[]{300, 100, 1100, 600}, start);
    }

    @Test
    public void windowCanMoveAcrossTheWholeScreenWithoutChangingSize() {
        int[] start = {300, 100, 1100, 600};
        assertArrayEquals(new int[]{0, 0, 800, 500},
                ClusterMapWindow.adjust(start, 1920, 720, 220, Handle.MOVE, -3000, -200));
        assertArrayEquals(new int[]{1120, 220, 1920, 720},
                ClusterMapWindow.adjust(start, 1920, 720, 220, Handle.MOVE, 3000, 200));
        int[] fullWidth = box(622, 179, 1298, 574);
        assertArrayEquals(new int[]{0, 100, 1920, 674},
                ClusterMapWindow.adjust(fullWidth, 1920, 720, 220, Handle.MOVE, 100, 100));
    }

    @Test
    public void noInversionOrOffscreenCornersAtDifferentResolutions() {
        for (int scale : new int[]{1, 2, 4}) {
            int width = 960 * scale, height = 360 * scale;
            int[] start = {50 * scale, 25 * scale, 800 * scale, 330 * scale};
            for (Handle handle : Handle.values()) {
                for (int dx : new int[]{-10000, 0, 10000}) {
                    for (int dy : new int[]{-10000, 0, 10000}) {
                        int[] b = ClusterMapWindow.adjust(start, width, height, 110 * scale, handle, dx, dy);
                        assertTrue(b[0] >= 0 && b[1] >= 0 && b[2] <= width && b[3] <= height);
                        assertTrue(b[2] - b[0] >= 110 * scale && b[3] - b[1] >= 110 * scale);
                    }
                }
            }
        }
    }

    /** Kısa pencere açıklığın hemen üstünde başlar, başlığı kadranın altında kalır; genişliği ve altı değişmez. */
    @Test
    public void shortBoxStartsJustAboveTheOpening() {
        assertArrayEquals(new int[]{0, 146, 1274, 602}, shortBox(ROSSO));
        assertArrayEquals(new int[]{0, 46, 1918, 448}, shortBox(552, 92, 1366, 448));
        assertArrayEquals(new int[]{0, 73, 637, 301}, ClusterMapWindow.boxFor(ROSSO, 960, 360, 21, true));
        assertArrayEquals("yer yoksa üstten başlar", new int[]{0, 0, 1274, 602}, shortBox(246, 44, 1028, 602));
    }

    @Test
    public void shortBoxStaysFullScreenWhereTheTallOneDoes() {
        assertNull(shortBox(246, 41, 1028, 602));
        assertNull(shortBox(400, 100, 1520, 720));
        assertNull(shortBox(1028, 192, 246, 602));
    }

    @Test
    public void openingOnTheRightKeepsTheRightEdge() {
        assertArrayEquals(new int[]{1180, 0, 1920, 600}, box(1200, 200, 1900, 600));
    }

    @Test
    public void scalesToTheRealClusterSize() {
        assertArrayEquals(new int[]{0, 0, 637, 301}, ClusterMapWindow.boxFor(ROSSO, 960, 360, 21, false));
        assertArrayEquals(new int[]{0, 0, 2548, 1204}, ClusterMapWindow.boxFor(ROSSO, 3840, 1440, 84, false));
    }

    @Test
    public void otherAspectRatioStaysFullScreen() {
        assertNull(ClusterMapWindow.boxFor(ROSSO, 1920, 1080, CAPTION, false));
        assertNull(ClusterMapWindow.boxFor(ROSSO, 720, 1920, CAPTION, false));
        assertNull(ClusterMapWindow.boxFor(ROSSO, 0, 0, CAPTION, false));
    }

    /** Pencere başlığı açıklıktan görünecekse pencere kullanılmaz. */
    @Test
    public void openingUnderTheCaptionStaysFullScreen() {
        assertNull(box(246, 41, 1028, 602));
        assertArrayEquals(new int[]{0, 0, 1274, 602}, box(246, 42, 1028, 602));
        // 960x360 ekranda 42 px'lik başlık referansta 84 eder.
        assertNull(ClusterMapWindow.boxFor(new int[]{246, 80, 1028, 602}, 960, 360, CAPTION, false));
    }

    @Test
    public void wholeScreenOpeningStaysFullScreen() {
        assertNull(box(0, 0, 1920, 720));
        assertNull(box(400, 100, 1520, 720));
    }

    @Test
    public void unknownOrBrokenOpeningStaysFullScreen() {
        assertNull(ClusterMapWindow.boxFor(null, 1920, 720, CAPTION, false));
        assertNull(box());
        assertNull(box(246, 192, 1028));
        assertNull(box(1028, 192, 246, 602));
        assertNull(box(246, 602, 1028, 192));
        assertNull(box(-1, 192, 1028, 602));
        assertNull(box(246, 192, 1921, 602));
        assertNull(box(246, 192, 1028, 721));
        assertFalse(ClusterMapWindow.isValid(null));
        assertTrue(ClusterMapWindow.isValid(ROSSO));
    }
}

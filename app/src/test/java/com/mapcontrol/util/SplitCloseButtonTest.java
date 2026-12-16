package com.mapcontrol.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SplitCloseButtonTest {

    @Test
    public void unsavedPositionUsesDefaultClampedToArea() {
        assertEquals(500, SplitCloseButton.axisPosition(SplitCloseButton.NO_POSITION, 500, 0, 1440, 400));
        assertEquals(1040, SplitCloseButton.axisPosition(SplitCloseButton.NO_POSITION, 1300, 0, 1440, 400));
        assertEquals(0, SplitCloseButton.axisPosition(SplitCloseButton.NO_POSITION, -20, 0, 1440, 400));
    }

    @Test
    public void savedFractionMapsToMovableRange() {
        assertEquals(0, SplitCloseButton.axisPosition(0f, 500, 0, 1440, 400));
        assertEquals(1040, SplitCloseButton.axisPosition(1f, 500, 0, 1440, 400));
        assertEquals(520, SplitCloseButton.axisPosition(0.5f, 500, 0, 1440, 400));
    }

    @Test
    public void staysOutOfSystemBars() {
        // 1920 boy, üstte 24 px durum çubuğu, altta 56 px gezinme çubuğu; düğme 112 px.
        assertEquals(1864 - 112, SplitCloseButton.axisPosition(SplitCloseButton.NO_POSITION, 1900, 24, 1864, 112));
        assertEquals(1864 - 112, SplitCloseButton.axisPosition(1f, 0, 24, 1864, 112));
        assertEquals(24, SplitCloseButton.axisPosition(0f, 0, 24, 1864, 112));
        assertEquals(24, SplitCloseButton.axisPosition(SplitCloseButton.NO_POSITION, 0, 24, 1864, 112));
    }

    @Test
    public void fractionRoundTripsAndClamps() {
        assertEquals(0.5f, SplitCloseButton.fraction(520, 0, 1440, 400), 0.0001f);
        assertEquals(0f, SplitCloseButton.fraction(-50, 0, 1440, 400), 0f);
        assertEquals(1f, SplitCloseButton.fraction(5000, 0, 1440, 400), 0f);
        assertEquals(0f, SplitCloseButton.fraction(10, 0, 300, 400), 0f);
        int y = SplitCloseButton.axisPosition(0.3f, 0, 24, 1864, 112);
        assertEquals(0.3f, SplitCloseButton.fraction(y, 24, 1864, 112), 0.001f);
    }
}

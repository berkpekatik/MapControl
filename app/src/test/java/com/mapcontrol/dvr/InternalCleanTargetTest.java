package com.mapcontrol.dvr;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class InternalCleanTargetTest {
    private static final long GB = 1_000_000_000L;
    private static final long RESERVE = DvrController.RESERVE_BYTES;
    private static final long LOW = RESERVE + GB / 4;

    @Test
    public void clipByClip_stopsAtLowLimit() {
        assertEquals(LOW, DvrCore.internalCleanTarget(LOW, RESERVE, 10 * GB, 0));
    }

    @Test
    public void opensSelectedSpaceAboveReserve() {
        assertEquals(RESERVE + GB, DvrCore.internalCleanTarget(LOW, RESERVE, 10 * GB, GB));
    }

    @Test
    public void neverOpensMoreThanHalfTheBudget() {
        assertEquals(RESERVE + GB / 2, DvrCore.internalCleanTarget(LOW, RESERVE, GB, 2 * GB));
    }

    @Test
    public void smallSelectionOrBudget_keepsLowLimit() {
        assertEquals(LOW, DvrCore.internalCleanTarget(LOW, RESERVE, 10 * GB, GB / 10));
        assertEquals(LOW, DvrCore.internalCleanTarget(LOW, RESERVE / 2, 0, GB));
    }

    @Test
    public void unknownMinutesFallBackToClipByClip() {
        assertEquals(0, DvrController.validCleanMinutes(7));
        assertEquals(30, DvrController.validCleanMinutes(30));
    }
}

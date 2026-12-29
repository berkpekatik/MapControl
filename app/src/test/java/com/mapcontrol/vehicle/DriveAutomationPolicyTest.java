package com.mapcontrol.vehicle;

import com.mapcontrol.vehicle.DriveAutomationPolicy.Decision;
import com.mapcontrol.vehicle.DriveAutomationPolicy.Kind;

import org.junit.Test;

import static com.mapcontrol.vehicle.DriveAutomationPolicy.UNKNOWN;
import static com.mapcontrol.vehicle.DriveAutomationProfilesTest.rules;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DriveAutomationPolicyTest {

    private static final int ECO = 0, NORMAL = 1, SPORT = 2, MUD = 4, KEEP = DriveAutomationProfiles.MODE_KEEP;

    /** 0→Eco, 60→Normal, 100→Sport; araç kontakta zaten hedef modda (yazma gerekmez). */
    private static DriveAutomationPolicy started(int countdownSec, int speed, int carMode) {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, ECO, 60, NORMAL, 100, SPORT), countdownSec);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, speed, carMode));
        return p;
    }

    private static void assertKind(Kind kind, Decision d) {
        assertEquals(kind, d.kind);
    }

    private static void assertApply(int mode, Decision d) {
        assertEquals(Kind.APPLY, d.kind);
        assertEquals(mode, d.mode);
    }

    /** Eco'dan Normal'e geri sayımlı geçişi 4000 ms'de yazar. */
    private static DriveAutomationPolicy normalAt4000() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 65, ECO));
        assertApply(NORMAL, p.onTick(4000, 65, ECO));
        p.onApplied(NORMAL, 4000);
        return p;
    }

    @Test
    public void ignitionAppliesFirstRule() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, ECO, 60, NORMAL), 3);
        p.reset();
        assertApply(ECO, p.onTick(0, 0, NORMAL));
    }

    @Test
    public void upwardStartsCountdownThenApplies() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        Decision d = p.onTick(1000, 65, ECO);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(NORMAL, d.mode);
        assertEquals(4000, d.deadlineMs);
        assertEquals(NORMAL, p.pendingMode());
        assertKind(Kind.NONE, p.onTick(3999, 65, ECO));
        assertApply(NORMAL, p.onTick(4000, 65, ECO));
    }

    @Test
    public void countdownCancelsWhenSpeedDrops() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 65, ECO));
        assertKind(Kind.CANCEL_COUNTDOWN, p.onTick(2000, 58, ECO));
        assertEquals(UNKNOWN, p.pendingMode());
    }

    @Test
    public void zeroCountdownAppliesDirectlyAfterTwoSeconds() {
        DriveAutomationPolicy p = started(0, 0, ECO);
        assertKind(Kind.NONE, p.onTick(1000, 65, ECO));
        assertKind(Kind.NONE, p.onTick(2999, 65, ECO));
        assertApply(NORMAL, p.onTick(3000, 65, ECO));
    }

    @Test
    public void downwardWaitsForMarginAndHold() {
        DriveAutomationPolicy p = started(0, 70, NORMAL);
        assertEquals(1, p.activeBand());
        assertKind(Kind.NONE, p.onTick(1000, 56, NORMAL));
        assertKind(Kind.NONE, p.onTick(2000, 54, NORMAL));
        assertKind(Kind.NONE, p.onTick(6999, 54, NORMAL));
        assertApply(ECO, p.onTick(7000, 54, NORMAL));
    }

    @Test
    public void downwardHoldRestartsWhenSpeedRecovers() {
        DriveAutomationPolicy p = started(0, 70, NORMAL);
        assertKind(Kind.NONE, p.onTick(1000, 54, NORMAL));
        assertKind(Kind.NONE, p.onTick(3000, 57, NORMAL));
        assertKind(Kind.NONE, p.onTick(4000, 54, NORMAL));
        assertKind(Kind.NONE, p.onTick(8999, 54, NORMAL));
        assertApply(ECO, p.onTick(9000, 54, NORMAL));
    }

    @Test
    public void minGapDelaysNextChange() {
        DriveAutomationPolicy p = normalAt4000();
        assertKind(Kind.NONE, p.onTick(14000, 105, NORMAL));
        Decision d = p.onTick(19000, 105, NORMAL);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(SPORT, d.mode);
    }

    @Test
    public void jumpOverTwoBandsTargetsHighest() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        Decision d = p.onTick(1000, 110, ECO);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(SPORT, d.mode);
    }

    @Test
    public void sameModeBandChangeIsSilent() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, ECO, 60, ECO), 3);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, 0, ECO));
        assertKind(Kind.NONE, p.onTick(1000, 65, ECO));
        assertEquals(1, p.activeBand());
        assertKind(Kind.NONE, p.onTick(5000, 65, ECO));
    }

    @Test
    public void userCancelSuppressesUntilBandLeft() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 65, ECO));
        p.onUserCancel();
        assertEquals(UNKNOWN, p.pendingMode());
        assertKind(Kind.NONE, p.onTick(2000, 70, ECO));
        assertKind(Kind.NONE, p.onTick(9000, 70, ECO));
        assertKind(Kind.NONE, p.onTick(10000, 50, ECO));
        assertKind(Kind.START_COUNTDOWN, p.onTick(11000, 65, ECO));
    }

    @Test
    public void manualChangePausesUntilReset() {
        DriveAutomationPolicy p = normalAt4000();
        assertKind(Kind.PAUSED_MANUAL, p.onTick(8000, 80, SPORT));
        assertTrue(p.isPaused());
        assertKind(Kind.NONE, p.onTick(50000, 10, SPORT));
        p.reset();
        assertFalse(p.isPaused());
        assertApply(ECO, p.onTick(60000, 0, SPORT));
    }

    @Test
    public void manualChangeBeforeAnyWritePauses() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        assertKind(Kind.PAUSED_MANUAL, p.onTick(1000, 30, SPORT));
    }

    @Test
    public void terrainModeIsLeftAlone() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, ECO, 60, NORMAL), 3);
        p.reset();
        assertKind(Kind.PAUSED_MANUAL, p.onTick(0, 30, MUD));
        assertKind(Kind.NONE, p.onTick(1000, 80, MUD));
    }

    @Test
    public void rejectedWriteRetriesOnceThenGivesUp() {
        DriveAutomationPolicy p = normalAt4000();
        assertApply(NORMAL, p.onTick(7000, 70, ECO));
        p.onApplied(NORMAL, 7000);
        assertKind(Kind.REJECTED, p.onTick(10000, 70, ECO));
        assertFalse(p.isPaused());
        assertTrue(p.isRejected());
        assertKind(Kind.NONE, p.onTick(30000, 70, ECO));
    }

    @Test
    public void invalidReadingsDoNothingAndCancelPending() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 65, ECO));
        assertKind(Kind.CANCEL_COUNTDOWN, p.onTick(2000, -1, ECO));
        assertKind(Kind.NONE, p.onTick(3000, 65, UNKNOWN));
    }

    @Test
    public void readbackGraceDoesNotCountAsManual() {
        DriveAutomationPolicy p = normalAt4000();
        assertKind(Kind.NONE, p.onTick(5000, 70, ECO));
        assertFalse(p.isPaused());
    }

    @Test
    public void customReturnSpeedHoldsModeUntilBelowIt() {
        java.util.List<DriveAutomationProfiles.Rule> r = rules(0, ECO);
        r.add(new DriveAutomationProfiles.Rule(60, NORMAL, 15));
        DriveAutomationPolicy p = new DriveAutomationPolicy(r, 0);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, 70, NORMAL));
        assertKind(Kind.NONE, p.onTick(1000, 50, NORMAL));
        assertKind(Kind.NONE, p.onTick(20000, 46, NORMAL));
        assertKind(Kind.NONE, p.onTick(21000, 44, NORMAL));
        assertApply(ECO, p.onTick(26000, 44, NORMAL));
    }

    @Test
    public void fallingThroughTwoReturnsGoesToLowestBand() {
        DriveAutomationPolicy p = started(0, 120, SPORT);
        assertKind(Kind.NONE, p.onTick(1000, 30, SPORT));
        assertApply(ECO, p.onTick(6000, 30, SPORT));
    }

    @Test
    public void keepBandWritesNothingAndAllowsManualChanges() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, KEEP, 50, ECO, 60, NORMAL), 3);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, 20, SPORT));
        assertKind(Kind.NONE, p.onTick(1000, 30, NORMAL));
        assertKind(Kind.NONE, p.onTick(5000, 30, SPORT));
        assertFalse(p.isPaused());
    }

    @Test
    public void enteringRuleBandFromKeepSwitches() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, KEEP, 50, ECO, 60, NORMAL), 3);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, 20, SPORT));
        Decision d = p.onTick(1000, 55, SPORT);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(ECO, d.mode);
    }

    @Test
    public void risingIntoKeepBandIsSilentAndAllowsManualChanges() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, ECO, 60, KEEP), 0);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, 30, ECO));
        assertKind(Kind.NONE, p.onTick(1000, 80, ECO));
        assertEquals(1, p.activeBand());
        assertKind(Kind.NONE, p.onTick(2000, 80, SPORT));
        assertFalse(p.isPaused());
        assertKind(Kind.NONE, p.onTick(20000, 40, SPORT));
        assertApply(ECO, p.onTick(25000, 40, SPORT));
    }

    @Test
    public void countdownCancelsWhenSpeedRisesIntoKeep() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, ECO, 60, NORMAL, 80, KEEP), 3);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, 30, ECO));
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 65, ECO));
        assertKind(Kind.CANCEL_COUNTDOWN, p.onTick(2000, 85, ECO));
        assertKind(Kind.NONE, p.onTick(9000, 85, ECO));
    }

    @Test
    public void adoptingCurrentModeWritesNothingUntilNextCrossing() {
        DriveAutomationPolicy p = new DriveAutomationPolicy(rules(0, ECO, 60, NORMAL), 0);
        p.adoptCurrentMode();
        assertKind(Kind.NONE, p.onTick(0, 30, NORMAL));
        assertKind(Kind.NONE, p.onTick(5000, 30, NORMAL));
        assertKind(Kind.NONE, p.onTick(6000, 70, NORMAL));
        assertKind(Kind.NONE, p.onTick(7000, 30, NORMAL));
        assertApply(ECO, p.onTick(12000, 30, NORMAL));
        DriveAutomationPolicy q = new DriveAutomationPolicy(rules(0, ECO), 3);
        q.adoptCurrentMode();
        assertKind(Kind.NONE, q.onTick(0, 30, NORMAL));
        assertKind(Kind.PAUSED_MANUAL, q.onTick(1000, 30, SPORT));
    }

    @Test
    public void noReturnKeepsModeWhenSpeedFalls() {
        java.util.List<DriveAutomationProfiles.Rule> r = rules(0, ECO);
        r.add(new DriveAutomationProfiles.Rule(60, NORMAL).withReturnKmh(0));
        DriveAutomationPolicy p = new DriveAutomationPolicy(r, 3);
        p.reset();
        assertKind(Kind.NONE, p.onTick(0, 0, ECO));
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 65, ECO));
        assertApply(NORMAL, p.onTick(4000, 65, ECO));
        p.onApplied(NORMAL, 4000);
        assertKind(Kind.NONE, p.onTick(5000, 65, NORMAL));
        assertKind(Kind.NONE, p.onTick(30000, 10, NORMAL));
        assertKind(Kind.NONE, p.onTick(60000, 0, NORMAL));
        assertEquals(1, p.activeBand());
    }

    @Test
    public void downwardWithCountdownShowsCardThenApplies() {
        DriveAutomationPolicy p = started(3, 70, NORMAL);
        Decision d = p.onTick(1000, 50, NORMAL);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(ECO, d.mode);
        assertEquals(4000, d.deadlineMs);
        assertTrue(p.pendingIsDown());
        assertKind(Kind.NONE, p.onTick(3999, 50, NORMAL));
        assertApply(ECO, p.onTick(4000, 50, NORMAL));
    }

    @Test
    public void downwardCountdownCancelsWhenSpeedRecovers() {
        DriveAutomationPolicy p = started(3, 70, NORMAL);
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 50, NORMAL));
        assertKind(Kind.CANCEL_COUNTDOWN, p.onTick(2000, 57, NORMAL));
        assertEquals(UNKNOWN, p.pendingMode());
    }

    @Test
    public void downwardCancelSuppressesUntilThresholdRegained() {
        DriveAutomationPolicy p = started(3, 70, NORMAL);
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 50, NORMAL));
        p.onUserCancel();
        assertKind(Kind.NONE, p.onTick(9000, 50, NORMAL));
        assertKind(Kind.NONE, p.onTick(10000, 65, NORMAL));
        assertKind(Kind.START_COUNTDOWN, p.onTick(11000, 50, NORMAL));
    }

    @Test
    public void downwardCountdownRetargetsWhenFallingFurther() {
        DriveAutomationPolicy p = started(3, 120, SPORT);
        Decision d = p.onTick(1000, 80, SPORT);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(NORMAL, d.mode);
        d = p.onTick(2000, 30, SPORT);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(ECO, d.mode);
    }

    @Test
    public void downwardCountdownWaitsForMinGap() {
        DriveAutomationPolicy p = normalAt4000();
        assertKind(Kind.NONE, p.onTick(6000, 50, NORMAL));
        Decision d = p.onTick(19000, 50, NORMAL);
        assertEquals(Kind.START_COUNTDOWN, d.kind);
        assertEquals(ECO, d.mode);
    }

    @Test
    public void upwardCountdownIsNotDown() {
        DriveAutomationPolicy p = started(3, 0, ECO);
        assertKind(Kind.START_COUNTDOWN, p.onTick(1000, 65, ECO));
        assertFalse(p.pendingIsDown());
    }
}

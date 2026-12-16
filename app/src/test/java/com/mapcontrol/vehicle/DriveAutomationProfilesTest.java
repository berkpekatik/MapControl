package com.mapcontrol.vehicle;

import com.mapcontrol.vehicle.DriveAutomationProfiles.Profile;
import com.mapcontrol.vehicle.DriveAutomationProfiles.Rule;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.mapcontrol.vehicle.DriveAutomationProfiles.MODE_ECO;
import static com.mapcontrol.vehicle.DriveAutomationProfiles.MODE_NORMAL;
import static com.mapcontrol.vehicle.DriveAutomationProfiles.MODE_SPORT;
import static com.mapcontrol.vehicle.DriveAutomationProfiles.bandFor;
import static com.mapcontrol.vehicle.DriveAutomationProfiles.fromJson;
import static com.mapcontrol.vehicle.DriveAutomationProfiles.toJson;
import static com.mapcontrol.vehicle.DriveAutomationProfiles.validate;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DriveAutomationProfilesTest {

    static List<Rule> rules(int... pairs) {
        List<Rule> out = new ArrayList<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) out.add(new Rule(pairs[i], pairs[i + 1]));
        return out;
    }

    @Test
    public void defaultProfileIsCityRoad() {
        Profile p = DriveAutomationProfiles.defaultProfile();
        assertEquals("default", p.id);
        assertEquals("Şehir/Yol", p.name);
        assertEquals(2, p.rules.size());
        assertEquals(0, p.rules.get(0).fromKmh);
        assertEquals(MODE_ECO, p.rules.get(0).mode);
        assertEquals(60, p.rules.get(1).fromKmh);
        assertEquals(MODE_NORMAL, p.rules.get(1).mode);
    }

    @Test
    public void validateRejectsGapsAndBadModes() {
        assertNull(validate(rules(0, 0, 60, 1, 100, 2)));
        assertEquals("empty", validate(new ArrayList<>()));
        assertEquals("empty", validate(null));
        assertEquals("first_not_zero", validate(rules(10, 0)));
        assertEquals("not_increasing", validate(rules(0, 0, 60, 1, 60, 2)));
        assertEquals("not_increasing", validate(rules(0, 0, 60, 1, 50, 2)));
        assertEquals("bad_mode", validate(rules(0, 0, 60, 3)));
        assertEquals("too_many", validate(rules(0, 0, 10, 1, 20, 2, 30, 0, 40, 1, 50, 2, 60, 0)));
    }

    @Test
    public void modeClassification() {
        assertTrue(DriveAutomationProfiles.isRuleMode(MODE_SPORT));
        assertFalse(DriveAutomationProfiles.isRuleMode(3));
        for (int m : new int[]{3, 4, 5, 7}) assertTrue(DriveAutomationProfiles.isTerrainMode(m));
        for (int m : new int[]{0, 1, 2, 6, -1}) assertFalse(DriveAutomationProfiles.isTerrainMode(m));
    }

    @Test
    public void jsonRoundTrip() {
        List<Profile> in = Arrays.asList(
                new Profile("a", "Şehir", rules(0, 0, 60, 1)),
                new Profile("b", "Otoyol", rules(0, 1, 100, 2)));
        List<Profile> out = fromJson(toJson(in));
        assertEquals(2, out.size());
        assertEquals("b", out.get(1).id);
        assertEquals("Otoyol", out.get(1).name);
        assertEquals(100, out.get(1).rules.get(1).fromKmh);
        assertEquals(MODE_SPORT, out.get(1).rules.get(1).mode);
    }

    @Test
    public void corruptJsonFallsBackToDefault() {
        assertEquals("default", fromJson("{nope").get(0).id);
        assertEquals("default", fromJson("").get(0).id);
        assertEquals("default", fromJson(null).get(0).id);
        assertEquals("default", fromJson("[{\"id\":\"x\",\"name\":\"x\",\"rules\":[]}]").get(0).id);
    }

    @Test
    public void invalidProfileSkippedValidKept() {
        String json = "[{\"id\":\"x\",\"name\":\"x\",\"rules\":[{\"from\":5,\"mode\":0}]},"
                + "{\"id\":\"y\",\"name\":\"y\",\"rules\":[{\"from\":0,\"mode\":2}]}]";
        List<Profile> out = fromJson(json);
        assertEquals(1, out.size());
        assertEquals("y", out.get(0).id);
    }

    @Test
    public void bandForPicksLastRuleAtOrBelowSpeed() {
        List<Rule> r = rules(0, 0, 60, 1, 100, 2);
        assertEquals(0, bandFor(r, 0));
        assertEquals(0, bandFor(r, 59));
        assertEquals(1, bandFor(r, 60));
        assertEquals(2, bandFor(r, 140));
    }
    @Test
    public void stepThresholdMovesByFiveWithinNeighbours() {
        List<Rule> r = rules(0, 0, 60, 1, 100, 2);
        assertEquals(65, DriveAutomationProfiles.stepThreshold(r, 1, +1));
        assertEquals(55, DriveAutomationProfiles.stepThreshold(r, 1, -1));
        assertEquals(105, DriveAutomationProfiles.stepThreshold(r, 2, +1));
    }

    @Test
    public void stepThresholdStopsFiveFromNeighbours() {
        assertEquals(90, DriveAutomationProfiles.stepThreshold(rules(0, 0, 90, 1, 95, 2), 1, +1));
        assertEquals(5, DriveAutomationProfiles.stepThreshold(rules(0, 0, 5, 1), 1, -1));
        assertEquals(250, DriveAutomationProfiles.stepThreshold(rules(0, 0, 250, 1), 1, +1));
    }

    @Test
    public void firstThresholdIsLocked() {
        assertEquals(0, DriveAutomationProfiles.stepThreshold(rules(0, 0, 60, 1), 0, +1));
    }

    @Test
    public void nextRuleModeCycles() {
        assertEquals(MODE_NORMAL, DriveAutomationProfiles.nextRuleMode(MODE_ECO));
        assertEquals(MODE_SPORT, DriveAutomationProfiles.nextRuleMode(MODE_NORMAL));
        assertEquals(DriveAutomationProfiles.MODE_KEEP, DriveAutomationProfiles.nextRuleMode(MODE_SPORT));
        assertEquals(MODE_ECO, DriveAutomationProfiles.nextRuleMode(DriveAutomationProfiles.MODE_KEEP));
    }

    @Test
    public void newRuleGoesFortyAboveLast() {
        Rule r = DriveAutomationProfiles.newRuleAfter(rules(0, 0, 60, 1));
        assertEquals(100, r.fromKmh);
        assertEquals(MODE_SPORT, r.mode);
    }

    @Test
    public void bandScaleCoversLastThresholdPlusForty() {
        assertEquals(160, DriveAutomationProfiles.bandScaleMax(rules(0, 0, 60, 1)));
        assertEquals(180, DriveAutomationProfiles.bandScaleMax(rules(0, 0, 60, 1, 140, 2)));
    }

    @Test
    public void defaultReturnIsFiveBelowThreshold() {
        assertEquals(55, DriveAutomationProfiles.returnKmh(rules(0, 0, 60, 1), 1));
        assertEquals(5, new Rule(60, 1).returnGapKmh);
    }

    @Test
    public void returnIsClampedBetweenPreviousThresholdAndOwnThreshold() {
        List<Rule> r = rules(0, 0, 60, 1);
        r.add(new Rule(100, 2, 50));
        assertEquals(65, DriveAutomationProfiles.returnKmh(r, 2));
        List<Rule> tight = rules(0, 0, 5, 1);
        assertEquals(5, DriveAutomationProfiles.returnKmh(tight, 1));
    }

    @Test
    public void stepReturnMovesByFiveWithinRange() {
        List<Rule> r = rules(0, 0, 60, 1, 100, 2);
        assertEquals(50, DriveAutomationProfiles.stepReturn(r, 1, -1));
        assertEquals(60, DriveAutomationProfiles.stepReturn(r, 1, +1));
        List<Rule> atTop = rules(0, 0, 60, 1);
        atTop.set(1, new Rule(60, 1, 0));
        assertEquals(60, DriveAutomationProfiles.stepReturn(atTop, 1, +1));
        assertEquals(0, DriveAutomationProfiles.stepReturn(rules(0, 0, 10, 1), 1, -1));
    }

    @Test
    public void ruleCopiesKeepReturnGap() {
        Rule r = new Rule(60, 1, 15);
        assertEquals(15, r.withFrom(70).returnGapKmh);
        assertEquals(70, r.withFrom(70).fromKmh);
        assertEquals(15, r.withMode(2).returnGapKmh);
        assertEquals(2, r.withMode(2).mode);
        assertEquals(20, r.withReturnKmh(40).returnGapKmh);
    }

    @Test
    public void jsonKeepsReturnGapAndDefaultsWhenMissing() {
        List<Rule> in = rules(0, 0);
        in.add(new Rule(60, 1, 15));
        List<Profile> out = fromJson(toJson(Arrays.asList(new Profile("a", "a", in))));
        assertEquals(15, out.get(0).rules.get(1).returnGapKmh);
        String old = "[{\"id\":\"o\",\"name\":\"o\",\"rules\":[{\"from\":0,\"mode\":0},{\"from\":60,\"mode\":1}]}]";
        assertEquals(5, fromJson(old).get(0).rules.get(1).returnGapKmh);
    }

    @Test
    public void keepModeIsAValidRuleMode() {
        int keep = DriveAutomationProfiles.MODE_KEEP;
        assertTrue(DriveAutomationProfiles.isRuleMode(keep));
        assertFalse(DriveAutomationProfiles.isTerrainMode(keep));
        assertNull(validate(rules(0, keep, 50, 0, 60, keep)));
        assertEquals(keep, fromJson(toJson(Arrays.asList(new Profile("k", "k", rules(0, keep, 50, 0)))))
                .get(0).rules.get(0).mode);
    }

    @Test
    public void stepReturnBelowMinimumMeansNoReturn() {
        List<Rule> r = rules(0, 0, 10, 1);
        assertEquals(5, DriveAutomationProfiles.returnKmh(r, 1));
        assertEquals(0, DriveAutomationProfiles.stepReturn(r, 1, -1));
        r.set(1, r.get(1).withReturnKmh(0));
        assertFalse(DriveAutomationProfiles.hasReturn(r, 1));
        assertEquals(0, DriveAutomationProfiles.returnKmh(r, 1));
        assertEquals(0, DriveAutomationProfiles.stepReturn(r, 1, -1));
        assertEquals(5, DriveAutomationProfiles.stepReturn(r, 1, +1));
        assertTrue(DriveAutomationProfiles.hasReturn(rules(0, 0, 60, 1), 1));
    }

    @Test
    public void noReturnSurvivesThresholdMoveAndJson() {
        Rule none = new Rule(60, 1).withReturnKmh(0);
        List<Rule> r = rules(0, 0);
        r.add(none.withFrom(70));
        assertFalse(DriveAutomationProfiles.hasReturn(r, 1));
        List<Profile> out = fromJson(toJson(Arrays.asList(new Profile("n", "n", r))));
        assertFalse(DriveAutomationProfiles.hasReturn(out.get(0).rules, 1));
    }

    @Test
    public void noticePositionMapsToGravityAndClamps() {
        int top = android.view.Gravity.TOP, bottom = android.view.Gravity.BOTTOM;
        int left = android.view.Gravity.START, center = android.view.Gravity.CENTER_HORIZONTAL,
                right = android.view.Gravity.END;
        assertEquals(top | left, DriveAutomationProfiles.noticeGravity(0));
        assertEquals(top | center, DriveAutomationProfiles.noticeGravity(1));
        assertEquals(top | right, DriveAutomationProfiles.noticeGravity(2));
        assertEquals(bottom | left, DriveAutomationProfiles.noticeGravity(3));
        assertEquals(bottom | center, DriveAutomationProfiles.noticeGravity(4));
        assertEquals(bottom | right, DriveAutomationProfiles.noticeGravity(5));
        int middle = android.view.Gravity.CENTER_VERTICAL;
        assertEquals(middle | left, DriveAutomationProfiles.noticeGravity(6));
        assertEquals(middle | center, DriveAutomationProfiles.noticeGravity(7));
        assertEquals(middle | right, DriveAutomationProfiles.noticeGravity(8));
        assertEquals(top | right, DriveAutomationProfiles.noticeGravity(9));
        assertEquals(top | right, DriveAutomationProfiles.noticeGravity(-3));
    }

    @Test
    public void noticeMarginsKeepFiftyFromTopAndBottomEdges() {
        for (int pos : new int[]{0, 1, 2, 3, 4, 5}) assertEquals(50, DriveAutomationProfiles.noticeVerticalMarginDp(pos));
        for (int pos : new int[]{6, 7, 8}) assertEquals(0, DriveAutomationProfiles.noticeVerticalMarginDp(pos));
        assertEquals(24, DriveAutomationProfiles.noticeHorizontalMarginDp(0));
        assertEquals(0, DriveAutomationProfiles.noticeHorizontalMarginDp(1));
        assertEquals(0, DriveAutomationProfiles.noticeHorizontalMarginDp(7));
        assertEquals(24, DriveAutomationProfiles.noticeHorizontalMarginDp(8));
    }
}

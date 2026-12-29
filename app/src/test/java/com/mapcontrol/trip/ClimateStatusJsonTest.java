package com.mapcontrol.trip;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.mapcontrol.vehicle.ClimateAutomationEngine;
import com.mapcontrol.vehicle.ClimateAutomationEngine.RuleRunState;
import com.mapcontrol.vehicle.ClimateAutomationEngine.RuleStatus;

import org.json.JSONObject;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class ClimateStatusJsonTest {

    private static ClimateAutomationEngine.Status status(Double temp, Map<String, RuleStatus> rules) {
        return new ClimateAutomationEngine.Status(true, true, true, temp, "", rules);
    }

    @Test
    public void statesAreLowercaseAndCountdownOnlyWhenRunningOrWaitingForStart() throws Exception {
        Map<String, RuleStatus> rules = new HashMap<>();
        rules.put("driver_heat", new RuleStatus(RuleRunState.ACTIVE, 8, 480_000L));
        rules.put("steer_heat", new RuleStatus(RuleRunState.WAITING_START_DELAY, 2, 90_000L));
        rules.put("windshield", new RuleStatus(RuleRunState.COOLDOWN_SKIPPED, 0));
        rules.put("passenger_heat", new RuleStatus(RuleRunState.ACTIVE, 0, 0L)); // süresiz
        rules.put("climate", new RuleStatus(RuleRunState.ACTIVE, 0, 0L)); // gizli kural
        JSONObject json = ClimateStatusJson.toJson(status(7.46, rules));

        assertTrue(json.getBoolean("connected"));
        assertTrue(json.getBoolean("enabled"));
        assertEquals(7.5, json.getDouble("outsideTempC"), 0.0001);
        JSONObject r = json.getJSONObject("rules");
        assertEquals(9, r.length());
        assertTrue(r.has("rear_left_heat"));
        assertTrue(r.has("rear_right_heat"));
        assertFalse(r.has("climate"));
        assertEquals("active", r.getJSONObject("driver_heat").getString("state"));
        assertEquals(480_000L, r.getJSONObject("driver_heat").getLong("remainingMs"));
        assertEquals("waiting_start_delay", r.getJSONObject("steer_heat").getString("state"));
        assertEquals(90_000L, r.getJSONObject("steer_heat").getLong("remainingMs"));
        assertEquals("cooldown_skipped", r.getJSONObject("windshield").getString("state"));
        assertFalse(r.getJSONObject("windshield").has("remainingMs"));
        assertFalse(r.getJSONObject("passenger_heat").has("remainingMs"));
        assertEquals("disabled", r.getJSONObject("rear_defrost").getString("state")); // durumu yoksa kapalı
    }

    @Test
    public void unknownTemperatureIsOmitted() throws Exception {
        assertFalse(ClimateStatusJson.toJson(status(null, new HashMap<>())).has("outsideTempC"));
        assertFalse(ClimateStatusJson.toJson(status(Double.NaN, new HashMap<>())).has("outsideTempC"));
    }
}

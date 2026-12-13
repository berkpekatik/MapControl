package com.mapcontrol.trip;

import com.mapcontrol.vehicle.ClimateAutomationEngine;
import com.mapcontrol.vehicle.ClimateAutomationStore;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Telefona giden konfor otomasyonu canlı durumu ({@code GET /climate/status}).
 *
 * <pre>
 * {"connected":true,"powerOn":true,"enabled":true,"outsideTempC":7.5,
 *  "rules":{"driver_heat":{"state":"active","remainingMs":480000}, ...}}
 * </pre>
 *
 * {@code outsideTempC} termometre henüz okunmadıysa yazılmaz. {@code state}, araç ekranındaki rozetlerle aynı:
 * {@code disabled, waiting_vehicle, waiting_engine, activating, waiting_temp, waiting_start_delay, active,
 * completed_timeout, cooldown_skipped, manual_override, unsupported}. {@code remainingMs} yalnız geri sayımda
 * (aktif ve süreli, ya da açılma gecikmesi bekleniyor) yazılır. Arayüzde gizli kural verilmez.
 */
public final class ClimateStatusJson {

    private ClimateStatusJson() {
    }

    public static JSONObject toJson(ClimateAutomationEngine.Status status) throws JSONException {
        JSONObject rules = new JSONObject();
        for (String id : ClimateAutomationStore.ALL_IDS) {
            if (ClimateAutomationStore.isHidden(id)) {
                continue;
            }
            ClimateAutomationEngine.RuleStatus rs = status.ruleStatuses.get(id);
            ClimateAutomationEngine.RuleRunState state =
                    rs == null ? ClimateAutomationEngine.RuleRunState.DISABLED : rs.state;
            JSONObject r = new JSONObject().put("state", state.name().toLowerCase(Locale.ROOT));
            if (rs != null && rs.remainingMs > 0
                    && (state == ClimateAutomationEngine.RuleRunState.ACTIVE
                    || state == ClimateAutomationEngine.RuleRunState.WAITING_START_DELAY)) {
                r.put("remainingMs", rs.remainingMs);
            }
            rules.put(id, r);
        }
        JSONObject out = new JSONObject()
                .put("connected", status.connected)
                .put("powerOn", status.powerOn)
                .put("enabled", status.masterEnabled);
        Double t = status.outsideTempC;
        if (t != null && !t.isNaN() && !t.isInfinite()) {
            out.put("outsideTempC", Math.round(t * 10.0) / 10.0);
        }
        return out.put("rules", rules);
    }
}

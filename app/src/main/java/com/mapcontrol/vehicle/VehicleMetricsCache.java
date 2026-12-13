package com.mapcontrol.vehicle;

import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;

import java.util.HashMap;
import java.util.Map;

/**
 * Ham VDBus / CarInfoProxy değerlerini birleştirip saklar.
 * Anahtar: {@code module + itemId} — ReadOnly ve CarSetting ID çakışmalarını önler.
 */
public final class VehicleMetricsCache {

    static final int INVALID = Integer.MIN_VALUE;
    static final int MODULE_READONLY = VDEventCarInfo.MODULE_READONLY_INFO;
    static final int MODULE_SETTING = VDEventCarInfo.MODULE_CAR_SETTING;
    static final int MODULE_NEW_ENERGY = VDEventCarInfo.MODULE_NEW_ENERGY;

    private final Map<String, Integer> data = new HashMap<>();

    synchronized boolean update(int module, int itemId, int[] rawValues) {
        int combined = combineRaw(rawValues);
        String k = key(module, itemId);
        Integer previous = data.get(k);
        if (previous != null && previous == combined) {
            return false;
        }
        data.put(k, combined);
        return true;
    }

    synchronized void put(int module, int itemId, int[] rawValues) {
        data.put(key(module, itemId), combineRaw(rawValues));
    }

    /** ReadOnly modülü için kısayol. */
    synchronized int getCombined(int itemId) {
        return getCombined(MODULE_READONLY, itemId);
    }

    synchronized int getCombined(int module, int itemId) {
        Integer v = data.get(key(module, itemId));
        return v != null ? v : INVALID;
    }

    /** En az bir kapı veya bagaj önbellekte açık (1) görünüyorsa true. */
    synchronized boolean hasOpenBodyPart() {
        return getCombined(ReadOnlyID.ID_DRIVE_DOOR_STATE) == 1
                || getCombined(ReadOnlyID.ID_PASSENGER_DOOR_STATE) == 1
                || getCombined(ReadOnlyID.ID_LFFT_BEHIND_DOOR_STATE) == 1
                || getCombined(ReadOnlyID.ID_RIGHT_BEHIND_DOOR_STATE) == 1
                || getCombined(ReadOnlyID.ID_TRUNK_STATE) == 1;
    }

    synchronized void clear() {
        data.clear();
    }

    /** CarAyar ile aynı: çok baytlı ham diziyi tek sayıya birleştir. */
    static int combineRaw(int[] rawValues) {
        if (rawValues == null || rawValues.length == 0) {
            return INVALID;
        }
        if (rawValues.length == 1) {
            return rawValues[0];
        }
        int combined = 0;
        for (int value : rawValues) {
            combined = (combined << 8) | (value & 0xFF);
        }
        return combined;
    }

    private static String key(int module, int itemId) {
        return "m" + module + "_id_" + itemId;
    }
}

package com.mapcontrol.vehicle;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class GearLabelTest {

    @Test
    public void mapsRawGearboxStateSameAsVehicleInfo() {
        assertEquals("", VehicleMetricsFormatter.gearLabel(VehicleMetricsCache.INVALID));
        assertEquals("", VehicleMetricsFormatter.gearLabel(0));
        assertEquals("P", VehicleMetricsFormatter.gearLabel(1));
        assertEquals("R", VehicleMetricsFormatter.gearLabel(2));
        assertEquals("N", VehicleMetricsFormatter.gearLabel(3));
        assertEquals("D", VehicleMetricsFormatter.gearLabel(4));
        assertEquals("D1", VehicleMetricsFormatter.gearLabel(5));
        assertEquals("D2", VehicleMetricsFormatter.gearLabel(6));
    }
}

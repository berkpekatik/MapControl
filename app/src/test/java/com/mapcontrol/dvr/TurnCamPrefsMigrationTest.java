package com.mapcontrol.dvr;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class TurnCamPrefsMigrationTest {

    @Test
    public void pickYalnizTurnCamAnahtarlariniAlir() {
        Map<String, Object> in = new HashMap<>();
        in.put("turnCamCluster", true);
        in.put("turnCamEdge", 12);
        in.put("turnCamPosY", 40);
        in.put("turnCamSize", 80);
        in.put("turnCamFlat", false);
        in.put("resIndex", 1);
        in.put("autoUsb", true);

        Map<String, Object> out = TurnCamPrefsMigration.pick(in);

        assertNotSame(in, out);
        assertEquals(5, out.size());
        assertEquals(true, out.get("turnCamCluster"));
        assertEquals(12, out.get("turnCamEdge"));
        assertEquals(40, out.get("turnCamPosY"));
        assertEquals(80, out.get("turnCamSize"));
        assertEquals(false, out.get("turnCamFlat"));
    }

    @Test
    public void pickBosGirdiBosCikti() {
        assertTrue(TurnCamPrefsMigration.pick(new HashMap<String, Object>()).isEmpty());
    }
}

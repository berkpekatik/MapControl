package com.mapcontrol.nav;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.mapcontrol.launcher.NavParse;

import org.junit.Test;

import java.util.Locale;

public class YandexClusterFeedTest {

    private static final Locale TR = new Locale("tr", "TR");

    /** Emülatörde gösterge şablonundan okunan değerler (Yandex arka plandayken). */
    @Test
    public void meters_kilometers_arrival_and_minutes() {
        // 2026-12-17 00:16:36 GMT+03:00 → 1797455796000
        YandexNavSnapshot s = YandexClusterFeed.snapshotOf(
                null, 420.0, 1, "Ankara Ave", 2.1, 2, 596L, 1797455796000L, 10800, TR);
        assertTrue(s.guidanceActive);
        assertEquals("420 m", s.formatManeuverLine());
        assertEquals("Ankara Ave", s.nextStreet);
        assertEquals("2,1 km", s.etaDistance);
        assertEquals("00:16", s.etaArrival);
        assertEquals("10 dk", s.etaTime);
        assertNull(s.exitNumber);
    }

    @Test
    public void hud_parsers_read_the_formatted_text() {
        YandexNavSnapshot s = YandexClusterFeed.snapshotOf(
                3, 1.1, 2, "Ankara Ave", 12.0, 2, 4320L, null, null, TR);
        assertEquals(1100, NavParse.INSTANCE.parseDistanceOnly(s.formatManeuverLine()).getMeters());
        assertEquals(12000, NavParse.INSTANCE.findDistance(s.etaDistance).getMeters());
        assertEquals("1 sa 12 dk", s.etaTime);
        assertEquals(Integer.valueOf(72), NavParse.INSTANCE.parseMinutes(s.etaTime));
        assertEquals(Integer.valueOf(3), s.exitNumber);
    }

    @Test
    public void english_units_and_whole_hours() {
        YandexNavSnapshot s = YandexClusterFeed.snapshotOf(
                0, 0.4, 5, null, 3.0, 4, 7200L, null, null, Locale.US);
        assertEquals("0.4 mi", s.formatManeuverLine());
        assertEquals("3 mi", s.etaDistance);
        assertEquals("2 h", s.etaTime);
        assertNull(s.nextStreet);
        assertNull(s.exitNumber);
    }

    @Test
    public void missing_or_unknown_values_stay_empty() {
        YandexNavSnapshot s = YandexClusterFeed.snapshotOf(
                null, 5.0, 99, "  ", null, null, 20L, null, null, TR);
        assertNull(s.formatManeuverLine());
        assertNull(s.nextStreet);
        assertNull(s.etaDistance);
        assertEquals("1 dk", s.etaTime);
    }
}

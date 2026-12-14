package com.mapcontrol.vehicle;

import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class VehicleMetricsCacheTest {

    @Test
    public void hasOpenBodyPart_tracksDoorsAndTrunkState() {
        VehicleMetricsCache cache = new VehicleMetricsCache();
        assertFalse(cache.hasOpenBodyPart());

        assertTrue(cache.update(VehicleMetricsCache.MODULE_READONLY, ReadOnlyID.ID_PASSENGER_DOOR_STATE, new int[]{1}));
        assertTrue(cache.hasOpenBodyPart());
        // Duplicate update with same value does not re-trigger listeners
        assertFalse(cache.update(VehicleMetricsCache.MODULE_READONLY, ReadOnlyID.ID_PASSENGER_DOOR_STATE, new int[]{1}));

        // Closing passenger door clears open state immediately
        assertTrue(cache.update(VehicleMetricsCache.MODULE_READONLY, ReadOnlyID.ID_PASSENGER_DOOR_STATE, new int[]{0}));
        assertFalse(cache.hasOpenBodyPart());

        // Trunk open also activates verification
        assertTrue(cache.update(VehicleMetricsCache.MODULE_READONLY, ReadOnlyID.ID_TRUNK_STATE, new int[]{1}));
        assertTrue(cache.hasOpenBodyPart());
        cache.clear();
        assertFalse(cache.hasOpenBodyPart());
        assertEquals(VehicleMetricsCache.INVALID, cache.getCombined(ReadOnlyID.ID_TRUNK_STATE));
    }

    @Test
    public void bodyOpenVerifyIds_matchAllFourDoorsAndTrunkOnly() {
        assertTrue(VehicleMetricsRepository.isBodyOpenVerifyId(ReadOnlyID.ID_DRIVE_DOOR_STATE));
        assertTrue(VehicleMetricsRepository.isBodyOpenVerifyId(ReadOnlyID.ID_PASSENGER_DOOR_STATE));
        assertTrue(VehicleMetricsRepository.isBodyOpenVerifyId(ReadOnlyID.ID_LFFT_BEHIND_DOOR_STATE));
        assertTrue(VehicleMetricsRepository.isBodyOpenVerifyId(ReadOnlyID.ID_RIGHT_BEHIND_DOOR_STATE));
        assertTrue(VehicleMetricsRepository.isBodyOpenVerifyId(ReadOnlyID.ID_TRUNK_STATE));

        assertFalse(VehicleMetricsRepository.isBodyOpenVerifyId(ReadOnlyID.ID_CAR_SPEED));
        assertFalse(VehicleMetricsRepository.isBodyOpenVerifyId(ReadOnlyID.ID_ENGINE_RPM));
    }

    @Test
    public void concurrentAccess_isThreadSafe() throws InterruptedException {
        VehicleMetricsCache cache = new VehicleMetricsCache();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(4);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        for (int t = 0; t < 4; t++) {
            final int worker = t;
            pool.execute(() -> {
                try {
                    start.await();
                    for (int i = 0; i < 500; i++) {
                        int val = (i + worker) % 2;
                        cache.update(VehicleMetricsCache.MODULE_READONLY, ReadOnlyID.ID_PASSENGER_DOOR_STATE, new int[]{val});
                        cache.put(VehicleMetricsCache.MODULE_READONLY, ReadOnlyID.ID_CAR_SPEED, new int[]{i});
                        cache.getCombined(ReadOnlyID.ID_PASSENGER_DOOR_STATE);
                        cache.hasOpenBodyPart();
                    }
                } catch (Throwable err) {
                    failure.compareAndSet(null, err);
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));
        pool.shutdownNow();
        assertNull(failure.get());
    }
}

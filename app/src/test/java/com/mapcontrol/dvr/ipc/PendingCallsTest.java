package com.mapcontrol.dvr.ipc;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class PendingCallsTest {

    @Test
    public void queuesUntilConnected_thenFifo_thenImmediate_thenQueuesAgain() {
        PendingCalls p = new PendingCalls();
        List<String> log = new ArrayList<>();
        p.run(s -> log.add("a"));
        p.run(s -> log.add("b"));
        assertEquals(0, log.size());
        p.onConnected(null);
        assertEquals(Arrays.asList("a", "b"), log);
        p.run(s -> log.add("c"));
        assertEquals(Arrays.asList("a", "b", "c"), log);
        p.onDisconnected();
        p.run(s -> log.add("d"));
        assertEquals(3, log.size());
        p.onConnected(null);
        assertEquals(Arrays.asList("a", "b", "c", "d"), log);
    }

    @Test
    public void throwingCallDoesNotBreakQueue() {
        PendingCalls p = new PendingCalls();
        List<String> log = new ArrayList<>();
        p.run(s -> { throw new RuntimeException("x"); });
        p.run(s -> log.add("b"));
        p.onConnected(null);
        assertEquals(Arrays.asList("b"), log);
        p.run(s -> { throw new IllegalStateException("y"); });
        p.run(s -> log.add("c"));
        assertEquals(Arrays.asList("b", "c"), log);
    }

    @Test
    public void queueCappedDropsOldest() {
        PendingCalls p = new PendingCalls();
        List<Integer> log = new ArrayList<>();
        for (int i = 0; i < 70; i++) {
            final int n = i;
            p.run(s -> log.add(n));
        }
        p.onConnected(null);
        assertEquals(64, log.size());
        assertEquals(Integer.valueOf(6), log.get(0));
        assertEquals(Integer.valueOf(69), log.get(63));
    }
}

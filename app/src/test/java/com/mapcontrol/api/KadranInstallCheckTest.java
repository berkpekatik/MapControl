package com.mapcontrol.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class KadranInstallCheckTest {
    private static final String LOADER = "com.mapcontrol.kzbyukleyici";
    private static final Set<String> OURS = Collections.singleton("aa");

    @Test
    public void acceptsANewerLoaderSignedWithOurKey() {
        assertNull(KadranInstallCheck.reject(LOADER, 327, OURS, 326, OURS));
    }

    @Test
    public void rejectsAnyOtherPackage() {
        assertEquals("package", KadranInstallCheck.reject("com.example.app", 327, OURS, 326, OURS));
        assertEquals("package", KadranInstallCheck.reject("com.mapcontrol", 327, OURS, 326, OURS));
        assertEquals("package", KadranInstallCheck.reject(null, 327, OURS, 326, OURS));
    }

    @Test
    public void rejectsAnotherOrMissingSignature() {
        assertEquals("signature", KadranInstallCheck.reject(LOADER, 327, Collections.singleton("bb"), 326, OURS));
        assertEquals("signature", KadranInstallCheck.reject(LOADER, 327, new HashSet<>(Arrays.asList("aa", "bb")), 326, OURS));
        assertEquals("signature", KadranInstallCheck.reject(LOADER, 327, Collections.emptySet(), 326, Collections.emptySet()));
    }

    @Test
    public void rejectsTheSameOrAnOlderVersion() {
        assertEquals("version", KadranInstallCheck.reject(LOADER, 326, OURS, 326, OURS));
        assertEquals("version", KadranInstallCheck.reject(LOADER, 325, OURS, 326, OURS));
    }

    @Test
    public void usesTheLoaderWindowOnlyForAPermittedLoaderThatHasOne() {
        assertTrue(KadranInstallCheck.useLoaderWindow(LOADER, true, true));
        assertFalse(KadranInstallCheck.useLoaderWindow(LOADER, false, true));
        assertFalse(KadranInstallCheck.useLoaderWindow(LOADER, true, false));
        assertFalse(KadranInstallCheck.useLoaderWindow("com.example.app", true, true));
        assertFalse(KadranInstallCheck.useLoaderWindow("com.mapcontrol", true, true));
        assertFalse(KadranInstallCheck.useLoaderWindow(null, true, true));
    }
}

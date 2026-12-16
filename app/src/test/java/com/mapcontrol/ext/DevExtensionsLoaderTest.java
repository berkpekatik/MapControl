package com.mapcontrol.ext;

import static org.junit.Assert.assertNull;

import org.junit.Test;

public class DevExtensionsLoaderTest {
    @Test
    public void load_missingClass_returnsNull() {
        assertNull(DevExtensionsLoader.load("com.mapcontrol.ext.Nope"));
    }

    @Test
    public void load_classNotImplementing_returnsNull() {
        assertNull(DevExtensionsLoader.load("java.lang.Object"));
    }
}

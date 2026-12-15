package com.mapcontrol.manager;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ClusterDisplayManagerTest {

    private static final String MAPS = "com.google.android.apps.maps";

    private static final String YANDEX = "ru.yandex.yandexmaps";

    @Test
    public void emptyOrOwnClusterIsLeftAlone() {
        assertFalse(ClusterDisplayManager.shouldEvictFromCluster(null, MAPS, true));
        assertFalse(ClusterDisplayManager.shouldEvictFromCluster("", MAPS, true));
        assertFalse(ClusterDisplayManager.shouldEvictFromCluster("com.mapcontrol", MAPS, true));
    }

    /** Gösterge kapat/aç: kapatma haritayı cluster'da bırakır, açılış onu ana ekrana taşıyıp HOME'a göndermemeli. */
    @Test
    public void targetWithClusterScreenAlreadyOnClusterStays() {
        assertFalse(ClusterDisplayManager.shouldEvictFromCluster(MAPS, MAPS, true));
        assertFalse(ClusterDisplayManager.shouldEvictFromCluster(MAPS, " " + MAPS + " ", true));
        assertFalse(ClusterDisplayManager.shouldEvictFromCluster(YANDEX, YANDEX, true));
    }

    @Test
    public void otherAppsOnClusterAreEvicted() {
        assertTrue(ClusterDisplayManager.shouldEvictFromCluster("ru.yandex.yandexnavi", MAPS, true));
        assertTrue(ClusterDisplayManager.shouldEvictFromCluster(MAPS, "ru.yandex.yandexnavi", false));
        assertTrue(ClusterDisplayManager.shouldEvictFromCluster("ru.yandex.yandexnavi", "ru.yandex.yandexnavi", false));
        // Gösterge etkinliği olmayan (patch'siz) Yandex eskisi gibi ele alınır.
        assertTrue(ClusterDisplayManager.shouldEvictFromCluster(YANDEX, YANDEX, false));
        assertTrue(ClusterDisplayManager.shouldEvictFromCluster(MAPS, null, false));
    }
}

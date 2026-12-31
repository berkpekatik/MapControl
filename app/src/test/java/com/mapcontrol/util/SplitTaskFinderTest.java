package com.mapcontrol.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class SplitTaskFinderTest {

    private static final String YX = "ru.yandex.yandexmaps";

    @Test
    public void picksLatestTaskOfPackage() {
        String log = "11-07 11:10:09.091   503   784 I wm_resume_activity: [0,126535323,1071,ru.yandex.yandexmaps/.SplashScreen]\n"
                + "11-07 11:10:10.000   503   784 I wm_resume_activity: [0,5555,1080,com.mapcontrol/com.mapcontrol.ui.activity.MainActivity]\n"
                + "11-07 11:10:28.036   503   635 I wm_new_intent: [0,99,1000215,ru.yandex.yandexmaps/.app.MapActivity,android.intent.action.MAIN,NULL,NULL,270663680]\n"
                + "11-07 11:10:29.036   503   635 I wm_resume_activity: [0,1,1081,com.other/.Main]\n";
        assertEquals(1000215, SplitTaskFinder.lastTaskId(log, YX));
        assertEquals(1080, SplitTaskFinder.lastTaskId(log, "com.mapcontrol"));
    }

    @Test
    public void ignoresOtherTagsAndPrefixPackages() {
        String log = "I wm_set_resumed_activity: [0,ru.yandex.yandexmaps/.SplashScreen,minimalResumeActivityLocked]\n"
                + "I wm_task_to_front: [0,1071]\n"
                + "I wm_resume_activity: [0,1,77,ru.yandex.yandexmapsx/.Main]\n";
        assertEquals(-1, SplitTaskFinder.lastTaskId(log, YX));
    }

    @Test
    public void skipsClusterSurfaceTaskOfSamePackage() {
        String cluster = AppLaunchHelper.GOOGLE_MAPS_CLUSTER_ACTIVITY;
        String pkg = AppLaunchHelper.GOOGLE_MAPS_PACKAGE;
        String log = "I wm_new_intent: [0,1,1881," + pkg + "/.MainActivity,a,b,c,0]\n"
                + "I wm_resume_activity: [0,2,1866," + pkg + "/" + cluster + "]\n";
        assertEquals(1881, SplitTaskFinder.lastTaskId(log, pkg));
        assertEquals(-1, SplitTaskFinder.lastTaskId("I wm_resume_activity: [0,2,1866," + pkg + "/" + cluster + "]\n", pkg));
    }

    @Test
    public void skipsYandexClusterSurfaceTask() {
        String cluster = "I wm_resume_activity: [0,2,1866," + YX + "/" + AppLaunchHelper.YANDEX_MAPS_CLUSTER_ACTIVITY + "]\n";
        String log = "I wm_new_intent: [0,1,1881," + YX + "/.app.MapActivity,a,b,c,0]\n" + cluster;
        assertEquals(1881, SplitTaskFinder.lastTaskId(log, YX));
        assertEquals(-1, SplitTaskFinder.lastTaskId(cluster, YX));
    }

    /** Gösterge haritasını taşımak için: ana ekrandaki harita görevi değil, göstergedeki. */
    @Test
    public void findsTheClusterTaskOnly() {
        String google = AppLaunchHelper.GOOGLE_MAPS_PACKAGE;
        String log = "I wm_create_activity: [0,2,1866," + google + "/" + AppLaunchHelper.GOOGLE_MAPS_CLUSTER_ACTIVITY + ",NULL,NULL,NULL,268435456]\n"
                + "I wm_new_intent: [0,1,1881," + google + "/.MainActivity,a,b,c,0]\n"
                + "I wm_resume_activity: [0,3,1900," + YX + "/" + AppLaunchHelper.YANDEX_MAPS_CLUSTER_ACTIVITY + "]\n";
        assertEquals(1866, SplitTaskFinder.lastClusterTaskId(log, google));
        assertEquals(1900, SplitTaskFinder.lastClusterTaskId(log, YX));
        assertEquals(1881, SplitTaskFinder.lastTaskId(log, google));
        assertEquals(-1, SplitTaskFinder.lastClusterTaskId(log, "ru.yandex.yandexnavi"));
        assertEquals(-1, SplitTaskFinder.lastClusterTaskId("", google));
        assertEquals(-1, SplitTaskFinder.lastClusterTaskId(null, google));
    }

    @Test
    public void removedClusterTaskDoesNotSwallowTheNextLaunch() {
        String open = "I wm_create_activity: [0,3,21," + YX + "/" + AppLaunchHelper.YANDEX_MAPS_CLUSTER_ACTIVITY + "]\n";
        String removed = "I wm_task_removed: [21,removeTask]\n";
        assertTrue(Arrays.asList(SplitTaskFinder.logcatArgs()).contains("wm_task_removed"));
        assertEquals(21, SplitTaskFinder.lastClusterTaskId(open + "I wm_task_removed: [210,removeTask]\n", YX));
        assertEquals(-1, SplitTaskFinder.lastClusterTaskId(open + removed, YX));
        assertEquals(22, SplitTaskFinder.lastClusterTaskId(open + removed + open.replace(",21,", ",22,"), YX));
    }

    @Test
    public void findsTheOpenClusterTaskInTheDump() {
        String google = AppLaunchHelper.GOOGLE_MAPS_PACKAGE;
        String dump = "Display #4 (activities from top to bottom):\n"
                + "      * Task{8c1 #57 visible=true type=standard mode=freeform translucent=false A=10131:x U=0 StackId=57 sz=1}\n"
                + "        * Hist #0: ActivityRecord{9ff83d7 u0 " + google + "/" + AppLaunchHelper.GOOGLE_MAPS_CLUSTER_ACTIVITY + " t57}\n"
                + "Display #0 (activities from top to bottom):\n"
                + "        * Hist #0: ActivityRecord{11aa u0 " + google + "/com.google.android.maps.MapsActivity t41}\n";
        assertEquals(57, SplitTaskFinder.openClusterTaskId(dump, google));
        assertEquals(-1, SplitTaskFinder.openClusterTaskId(dump, YX));
        assertEquals(-1, SplitTaskFinder.openClusterTaskId(dump, "com.mapcontrol"));
        assertEquals(-1, SplitTaskFinder.openClusterTaskId("Permission Denial: can't dump", google));
        assertEquals(-1, SplitTaskFinder.openClusterTaskId(null, google));
    }

    /** Gösterge filtresi pakete bağlı: başka pakette aynı adlı sınıf (ör. ileride bizim cluster etkinliğimiz) elenmez. */
    @Test
    public void clusterActivityNameInOtherPackageIsNotSkipped() {
        String own = "com.mapcontrol";
        String line = "I wm_resume_activity: [0,2,1866," + own + "/" + AppLaunchHelper.YANDEX_MAPS_CLUSTER_ACTIVITY + "]\n";
        assertEquals(1866, SplitTaskFinder.lastTaskId(line, own));
        String other = "com.example.maps";
        String g = "I wm_resume_activity: [0,2,1867," + other + "/" + AppLaunchHelper.GOOGLE_MAPS_CLUSTER_ACTIVITY + "]\n";
        assertEquals(1867, SplitTaskFinder.lastTaskId(g, other));
    }

    @Test
    public void malformedAndEmpty() {
        assertEquals(-1, SplitTaskFinder.lastTaskId(null, YX));
        assertEquals(-1, SplitTaskFinder.lastTaskId("", YX));
        assertEquals(-1, SplitTaskFinder.lastTaskId("I wm_resume_activity: [0,1]\n", YX));
        assertEquals(-1, SplitTaskFinder.lastTaskId("I wm_resume_activity: [0,1,abc,ru.yandex.yandexmaps/.A]\n", YX));
        assertEquals(-1, SplitTaskFinder.lastTaskId("I wm_resume_activity: [0,1,-1,ru.yandex.yandexmaps/.A]\n", YX));
    }

    @Test
    public void briefFormatParses() {
        assertEquals(42, SplitTaskFinder.lastTaskId("I/wm_create_activity( 503): [0,9,42,ru.yandex.yandexmaps/.SplashScreen,a,b,c,0]", YX));
    }

    @Test
    public void logcatArgsReadEventsBufferOnlyWithTags() {
        String[] a = SplitTaskFinder.logcatArgs();
        assertEquals("logcat", a[0]);
        assertTrue(Arrays.asList(a).contains("events"));
        assertTrue(Arrays.asList(a).contains("wm_new_intent"));
        assertTrue(Arrays.asList(a).contains("-d"));
    }

    private static final String GM = AppLaunchHelper.GOOGLE_MAPS_PACKAGE;

    /** Android 11 {@code dumpsys activity activities} kesiti: harita hem ana ekranda hem göstergede. */
    private static final String DUMP_CLUSTER = "ACTIVITY MANAGER ACTIVITIES (dumpsys activity activities)\n"
            + "Display #0 (activities from top to bottom):\n"
            + "  * Task{1 #1881 visible=true type=standard A=10095:" + GM + " U=0 mode=freeform}\n"
            + "    * Hist #0: ActivityRecord{aa1 u0 " + GM + "/com.google.android.maps.MapsActivity t1881}\n"
            + "Display #2 (activities from top to bottom):\n"
            + "  * Task{2 #1866 visible=true type=standard A=10095:" + GM + " U=0 mode=fullscreen}\n"
            + "    * Hist #0: ActivityRecord{bb2 u0 " + GM + "/" + AppLaunchHelper.GOOGLE_MAPS_CLUSTER_ACTIVITY + " t1866}\n";

    @Test
    public void detectsPackageOnClusterDisplay() {
        assertTrue(SplitTaskFinder.onSecondaryDisplay(DUMP_CLUSTER, GM));
    }

    @Test
    public void mainDisplayOnlyIsNotSecondary() {
        String dump = "Display #0 (activities from top to bottom):\n"
                + "    * Hist #0: ActivityRecord{aa1 u0 " + GM + "/com.google.android.maps.MapsActivity t1881}\n"
                + "Display #2 (activities from top to bottom):\n"
                + "    * Hist #0: ActivityRecord{cc3 u0 ru.yandex.yandexmaps/.app.MapActivity t1900}\n";
        assertFalse(SplitTaskFinder.onSecondaryDisplay(dump, GM));
        assertTrue(SplitTaskFinder.onSecondaryDisplay(dump, YX));
    }

    @Test
    public void secondaryDisplayIgnoresPrefixPackagesAndEmptyInput() {
        String dump = "Display #2 (activities from top to bottom):\n"
                + "    * Hist #0: ActivityRecord{cc3 u0 ru.yandex.yandexmapsx/.Main t5}\n";
        assertFalse(SplitTaskFinder.onSecondaryDisplay(dump, YX));
        assertFalse(SplitTaskFinder.onSecondaryDisplay(null, YX));
        assertFalse(SplitTaskFinder.onSecondaryDisplay("", YX));
        // Başlıktan önceki kayıtlar (ekranı bilinmeyen) sayılmaz.
        assertFalse(SplitTaskFinder.onSecondaryDisplay("* Hist #0: ActivityRecord{1 u0 " + YX + "/.Main t1}\n", YX));
    }

    @Test
    public void globalFocusLinesAfterLastDisplayAreNotCounted() {
        // Dökümün sonundaki genel odak satırları son başlığın ekranına ait değildir (öykünücü dökümü, 8 Aralık).
        String dump = "Display #2 (activities from top to bottom):\n"
                + "    * Hist #0: ActivityRecord{1 u0 com.other/.Main t3}\n"
                + "  ResumedActivity: ActivityRecord{2 u0 " + YX + "/.Main t4}\n"
                + "  mFocusedApp=ActivityRecord{2 u0 " + YX + "/.Main t4}\n";
        assertFalse(SplitTaskFinder.onSecondaryDisplay(dump, YX));
    }

    @Test
    public void parsesDisplayHeader() {
        assertEquals(2, SplitTaskFinder.displayHeader("Display #2 (activities from top to bottom):"));
        assertEquals(0, SplitTaskFinder.displayHeader("  Display #0 (activities from top to bottom):"));
        assertEquals(SplitTaskFinder.NO_DISPLAY, SplitTaskFinder.displayHeader("Display #x"));
        assertEquals(SplitTaskFinder.NO_DISPLAY, SplitTaskFinder.displayHeader("  * Task{1 #1881}"));
    }
}

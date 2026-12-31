package com.mapcontrol.manager;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import com.desaysv.ivi.vdb.client.VDBus;
import com.desaysv.ivi.vdb.event.VDEvent;
import com.desaysv.ivi.vdb.event.id.carlan.VDEventCarLan;
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDNaviDisplayArea;
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDNaviDisplayCluster;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import com.mapcontrol.util.AppLaunchHelper;
import com.mapcontrol.util.ClusterMapPlacer;
import com.mapcontrol.util.ClusterNavigationState;
import com.mapcontrol.util.TargetPackageStore;
import com.mapcontrol.api.KadranInstallCheck;
import com.mapcontrol.util.DisplayHelper;
import com.mapcontrol.util.LauncherModeManager;
import com.mapcontrol.launcher.HomeKey;

public class ClusterDisplayManager {
    public enum DisplayArea {
        DEFAULT(10), MINI_MAP(9);

        final int value;

        DisplayArea(int value) {
            this.value = value;
        }
    }

    public interface ClusterCallback {
        void onNavigationStateChanged(boolean isOpen);
        String getTargetPackage();
        void log(String message);
    }

    private final Context context;
    private final ClusterCallback callback;
    private final Handler handler;
    /** dumpsys gibi ağır okumaları ana thread'den çıkarmak için. */
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cluster-io");
        t.setDaemon(true);
        return t;
    });
    /** Tuş, sekme ve servis farklı yöneticiler kullanır. Her komut göstergenin önceki açılışını iptal eder. */
    private static final AtomicInteger openSessionId = new AtomicInteger(0);

    public ClusterDisplayManager(Context context, ClusterCallback callback) {
        this.context = context;
        this.callback = callback;
        this.handler = new Handler(Looper.getMainLooper());
    }

    public void openClusterDisplay() {
        openClusterDisplay(DisplayArea.DEFAULT);
    }

    public static DisplayArea availableArea(Context context, DisplayArea requested) {
        return requested == DisplayArea.MINI_MAP && KadranInstallCheck.isLoaderActive(context)
                ? DisplayArea.MINI_MAP : DisplayArea.DEFAULT;
    }

    public void openClusterDisplay(DisplayArea requested) {
        DisplayArea area = availableArea(context, requested);
        final int session = openSessionId.incrementAndGet();
        try {
            int targetDisplay = AppLaunchHelper.getClusterDisplayId(context);
            if (targetDisplay != 0) {
                DisplayHelper.hideBootSplash();
                DisplayHelper.showPreparingMessageOnDisplay(context, targetDisplay);
                Runnable timeoutRunnable = () -> {
                    if (session != openSessionId.get()) {
                        return;
                    }
                    callback.log("⚠️ İşlem zaman aşımına uğradı, mesaj gizleniyor.");
                    DisplayHelper.hidePreparingMessage();
                };
                handler.postDelayed(timeoutRunnable, 7000);
            }

            ClusterMapPlacer.prepare(context, callback.getTargetPackage(), area);
            // dumpsys okuması ağır; io thread'de oku, sonucu ana thread'de işle (UI jank olmasın).
            io.execute(() -> {
                String appOnDisplay2 = getAppOnDisplay2();
                handler.post(() -> continueOpenClusterDisplay(session, appOnDisplay2, area));
            });
        } catch (Exception e) {
            callback.log("Açma hatası: " + e.getMessage());
        }
    }

    private void continueOpenClusterDisplay(int session, String appOnDisplay2, DisplayArea requested) {
        if (session != openSessionId.get()) {
            return;
        }
        try {
            String target = callback.getTargetPackage();
            boolean targetHasClusterScreen = target != null && AppLaunchHelper.hasOwnClusterScreen(context, target.trim());
            if (!shouldEvictFromCluster(appOnDisplay2, target, targetHasClusterScreen)) {
                if (appOnDisplay2 != null && !appOnDisplay2.isEmpty()) {
                    callback.log("Display 2'deki uygulama yerinde bırakıldı: " + appOnDisplay2);
                }
            } else {
                callback.log("Display 2'de açık uygulama bulundu: " + appOnDisplay2 + " - Display 0'a taşınıyor ve kapatılıyor");
                try {
                    if (appOnDisplay2 == null || appOnDisplay2.equals("com.mapcontrol")) {
                        callback.log("com.mapcontrol paketi taşınmayacak: " + appOnDisplay2);
                    } else {
                        PackageManager pm = context.getPackageManager();
                        Intent li = pm.getLaunchIntentForPackage(appOnDisplay2);
                        if (li == null) {
                            callback.log("Uygulama intent bulunamadı: " + appOnDisplay2);
                        } else {
                            AppLaunchHelper.moveAppToDefaultDisplay(context, appOnDisplay2);
                            callback.log("Uygulama default display'e taşındı (arka planda): " + appOnDisplay2);
                        }
                    }
                } catch (Exception e) {
                    callback.log("moveAppToDefaultDisplay hatası: " + e.getMessage());
                }
                goHome();
            }

            VDNaviDisplayCluster payloadwakeUp = new VDNaviDisplayCluster();
            payloadwakeUp.setNaviFrontDeskStatus("true");
            payloadwakeUp.setDisplayCluster("true");
            payloadwakeUp.setPerspective(0);
            payloadwakeUp.setPerspectiveResult("false");
            payloadwakeUp.setRequestDisplayNaviArea("true");
            VDEvent eventwakeUp = VDNaviDisplayCluster.createEvent(VDEventCarLan.NAVIGATION_DISPLAY_TO_CLUSTER, payloadwakeUp);
            VDBus.getDefault().set(eventwakeUp);

            handler.postDelayed(() -> {
                if (session != openSessionId.get()) {
                    return;
                }
                // Hazırlık sırasında Kadran kaldırılmış ya da devre dışı bırakılmış olabilir.
                DisplayArea area = availableArea(context, requested);
                if (area != requested) ClusterMapPlacer.prepare(context, callback.getTargetPackage(), area);
                VDNaviDisplayArea payloadDA = new VDNaviDisplayArea();
                payloadDA.setNaviDisplayArea(area.value);
                payloadDA.setNaviDisplayAreaResult("true");
                VDEvent eventDA = VDNaviDisplayArea.createEvent(VDEventCarLan.NAVIGATION_DISPLAY_AREA, payloadDA);
                VDBus.getDefault().set(eventDA);

                VDNaviDisplayCluster payload = new VDNaviDisplayCluster();
                payload.setNaviFrontDeskStatus("true");
                payload.setDisplayCluster("true");
                payload.setPerspective(0);
                payload.setPerspectiveResult("false");
                payload.setRequestDisplayNaviArea("false");
                VDEvent event = VDNaviDisplayCluster.createEvent(VDEventCarLan.NAVIGATION_DISPLAY_TO_CLUSTER, payload);
                VDBus.getDefault().set(event);

                ClusterNavigationState.setArea(area);
                TargetPackageStore.prefs(context).edit().putInt(ClusterNavigationState.KEY_LAST_AREA, area.value).apply();
                ClusterMapPlacer.activate(context, area);
                callback.onNavigationStateChanged(true);
                com.mapcontrol.nav.ThemeNavManager.onProjectionOpened();
                callback.log("Navigasyon paneli açıldı (NaviDisplayArea=" + area.value + ")");

                String targetPackage = callback.getTargetPackage();
                if (targetPackage != null && !targetPackage.trim().isEmpty()) {
                    handler.postDelayed(() -> {
                        if (session != openSessionId.get()) {
                            return;
                        }
                        callback.log("Seçilen uygulama cluster'da başlatılıyor: " + targetPackage);
                        try {
                            String tp = targetPackage != null ? targetPackage.trim() : "";
                            if (tp.isEmpty()) {
                                callback.log("Uygulama seçilmedi");
                            } else {
                                Intent li = context.getPackageManager().getLaunchIntentForPackage(tp);
                                if (li == null) {
                                    callback.log("Launch intent bulunamadı: " + targetPackage);
                                } else {
                                    int clusterId = AppLaunchHelper.getClusterDisplayId(context);
                                    ClusterMapPlacer.launch(context, tp, clusterId, Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                                            area);
                                    callback.log("Intent cluster'da başlatıldı (displayId=" + clusterId + ")");
                                }
                            }
                        } catch (Exception e) {
                            callback.log("launchSelectedAppOnCluster hata: " + e.getMessage());
                        }
                        handler.postDelayed(() -> {
                            DisplayHelper.hidePreparingMessage();
                            // Açılış arasında başka bir yol splash'i geri koyduysa uygulamanın üstünde kalmasın.
                            if (session == openSessionId.get()) {
                                DisplayHelper.hideBootSplash();
                            }
                        }, 1000);
                    }, 600);
                }
            }, 1000);
        } catch (Exception e) {
            callback.log("Açma hatası: " + e.getMessage());
        }
    }

    /**
     * Cluster'da (display 2) ön planda üçüncü taraf uygulama yoksa boot splash basar.
     * "Ana Ekrana Al" sonrası boş cluster için {@link DisplayHelper#showBootSplashOnDisplay} ile aynı yol.
     */
    public void showBootSplashOnClusterIfNoForegroundApp() {
        // dumpsys okuması ağır; io thread'de oku, UI işini ana thread'e geri gönder.
        io.execute(() -> {
            String appOnDisplay2 = getAppOnDisplay2();
            if (appOnDisplay2 != null && !appOnDisplay2.isEmpty()) {
                return;
            }
            handler.post(() -> {
                int clusterId = AppLaunchHelper.getClusterDisplayId(context);
                if (clusterId != 0) {
                    DisplayHelper.showBootSplashOnDisplay(context, clusterId, true);
                }
            });
        });
    }

    public void closeClusterDisplay(boolean sendBackground) {
        openSessionId.incrementAndGet();
        ClusterMapPlacer.closed(context);
        try {
            VDNaviDisplayArea payloadDA = new VDNaviDisplayArea();
            payloadDA.setNaviDisplayArea(0);
            payloadDA.setNaviDisplayAreaResult("false");
            VDEvent eventDA = VDNaviDisplayArea.createEvent(VDEventCarLan.NAVIGATION_DISPLAY_AREA, payloadDA);
            VDBus.getDefault().set(eventDA);

            VDNaviDisplayCluster payload = new VDNaviDisplayCluster();
            payload.setNaviFrontDeskStatus("false");
            payload.setDisplayCluster("false");
            payload.setPerspective(0);
            payload.setPerspectiveResult("false");
            payload.setRequestDisplayNaviArea("false");
            VDEvent event = VDNaviDisplayCluster.createEvent(VDEventCarLan.NAVIGATION_DISPLAY_TO_CLUSTER, payload);
            VDBus.getDefault().set(event);
            // Önce durum kapalıya çekilir: splash yansıtma açıkken gösterilmez.
            callback.onNavigationStateChanged(false);
            DisplayHelper.showBootSplashOnDisplay(context, AppLaunchHelper.getClusterDisplayId(context));
            callback.log("Navigasyon paneli kapatıldı");

            String targetPackage = callback.getTargetPackage();
            if (targetPackage != null && AppLaunchHelper.hasOwnClusterScreen(context, targetPackage.trim())) {
                // Haritanın göstergede ayrı etkinliği var; ana ekrana taşıma gerekmez.
                callback.log("Gösterge etkinliği olan hedef: yalnızca VDBus kapatıldı, ana ekrana taşıma atlandı");
            } else if (targetPackage != null && !targetPackage.trim().isEmpty()) {
                try {
                    if (targetPackage.equals("com.mapcontrol")) {
                        callback.log("com.mapcontrol paketi taşınmayacak: " + targetPackage);
                    } else {
                        PackageManager pm = context.getPackageManager();
                        Intent li = pm.getLaunchIntentForPackage(targetPackage);
                        if (li == null) {
                            callback.log("Uygulama intent bulunamadı: " + targetPackage);
                        } else {
                            AppLaunchHelper.moveAppToDefaultDisplay(context, targetPackage);
                            callback.log("Uygulama default display'e taşındı (arka planda): " + targetPackage);
                        }
                    }
                } catch (Exception e) {
                    callback.log("moveAppToDefaultDisplay hatası: " + e.getMessage());
                }
                if (sendBackground) {
                    handler.postDelayed(() -> moveAppToBackground(targetPackage), 500);
                }
            }
        } catch (Exception e) {
            callback.log("Kapatma hatası: " + e.getMessage());
        }
    }

    /**
     * Cluster açılırken display 2'deki uygulama ana ekrana taşınıp HOME'a mı gönderilir. Bizimse ya da yoksa hayır. Hedefin ayrı
     * gösterge etkinliği varsa ve cluster'da zaten o paket görünüyorsa da hayır: kapatma onu bilerek cluster'da bırakır
     * ({@link #closeClusterDisplay}) ve açılış gösterge etkinliğini yeniden öne alır. Taşımak ana ekranda haritayı açıp HOME ile
     * kullanıcıyı ana ekrandan atıyordu.
     */
    static boolean shouldEvictFromCluster(String appOnDisplay2, String targetPackage, boolean targetHasClusterScreen) {
        if (appOnDisplay2 == null || appOnDisplay2.isEmpty() || "com.mapcontrol".equals(appOnDisplay2)) {
            return false;
        }
        String target = targetPackage != null ? targetPackage.trim() : "";
        return !(targetHasClusterScreen && target.equals(appOnDisplay2));
    }

    /**
     * Ana ekrana dönüş: launcher modu açıksa bizim ana ekranımız, değilse sistem HOME'u. Sistem HOME'u araçta OEM launcher'ıdır;
     * launcher modunda kullanıcıyı oraya atmak bizim ana ekranımızdan çıkarıyordu.
     */
    private void goHome() {
        if (LauncherModeManager.isEnabled(context)) {
            HomeKey.openLauncher(context);
            return;
        }
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        homeIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(homeIntent);
    }

    private void moveAppToBackground(String packageName) {
        try {
            goHome();
            callback.log("Uygulama arka plana gönderildi: " + packageName);
        } catch (Exception e) {
            callback.log("moveAppToBackground hatası: " + e.getMessage());
        }
    }

    private String getAppOnDisplay2() {
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                List<ActivityManager.RunningAppProcessInfo> processes = am.getRunningAppProcesses();
                if (processes != null) {
                    for (ActivityManager.RunningAppProcessInfo processInfo : processes) {
                        if (processInfo.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                                && processInfo.pkgList != null && processInfo.pkgList.length > 0) {
                            String packageName = processInfo.pkgList[0];
                            if (!"com.mapcontrol".equals(packageName) && !isSystemOrPrivApp(packageName)) {
                                return packageName;
                            }
                        }
                    }
                }
            }

            // sh -c olmadan exec komutu tokenize eder; '|' ve grep dumpsys'e argüman gidip filtre uygulanmaz,
            // tüm döküm (yüzlerce KB) okunur ve display 2'de olmayan son paket seçilebilirdi. Süreç de kapatılmazdı.
            Process process = Runtime.getRuntime().exec(new String[]{
                    "sh", "-c", "dumpsys activity activities | grep -A 5 'displayId=2'"});
            String lastPackage = null;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int startIndex = line.indexOf("com.");
                    if (startIndex == -1) {
                        continue;
                    }
                    int endIndex = line.indexOf("/", startIndex);
                    if (endIndex == -1) {
                        endIndex = line.indexOf(" ", startIndex);
                    }
                    if (endIndex == -1) {
                        endIndex = line.length();
                    }
                    String packageName = line.substring(startIndex, endIndex).trim();
                    if (!"com.mapcontrol".equals(packageName) && !isSystemOrPrivApp(packageName)) {
                        lastPackage = packageName;
                    }
                }
            } finally {
                process.destroy();
            }
            if (lastPackage != null) {
                callback.log("Display 2'de uygulama bulundu: " + lastPackage);
            }
            return lastPackage;
        } catch (Exception e) {
            callback.log("getAppOnDisplay2 hatası: " + e.getMessage());
            return null;
        }
    }

    private boolean isSystemOrPrivApp(String packageName) {
        try {
            if (packageName == null || packageName.isEmpty()) {
                return true;
            }
            if ("com.mapcontrol".equals(packageName)) {
                return false;
            }
            PackageManager pm = context.getPackageManager();
            ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
            boolean isSystemApp = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean isUpdatedSystemApp = (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            if (isSystemApp || isUpdatedSystemApp) {
                return true;
            }
            String sourceDir = appInfo.sourceDir;
            String publicSourceDir = appInfo.publicSourceDir;
            if (sourceDir != null && (sourceDir.contains("/system/priv-app/") || sourceDir.contains("/system/app/"))) {
                return true;
            }
            if (publicSourceDir != null && (publicSourceDir.contains("/system/priv-app/") || publicSourceDir.contains("/system/app/"))) {
                return true;
            }
            return false;
        } catch (Exception ignored) {
            return true;
        }
    }
}

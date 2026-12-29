package com.mapcontrol.vehicle;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Aracın sürüş modu penceresini kapatır ("Sürüş Otomasyonu" sekmesindeki anahtar, {@link DriveAutomationStore#isCloseOemDialog}).
 * OEM'de açılmasını engelleyen bir ayar yok (2026-12-18 APK'lar incelendi), bu yüzden açılınca kapatılır.
 *
 * <p>Pencere her araçta başka uygulamadan gelir; görünüm kimliğinden tanınır ({@link #TARGETS}), kapatma düğmesine tıklanır
 * (yalnız bu pencere kapanır):
 * <ul>
 *   <li>Tiggo 7 (T19C/T1E24): SystemUI mod değişince {@code com.desaysv.vehiclesetting} {@code CommonService}'i başlatır,
 *       o {@code DriveModeDialog}'u {@code addView} ile ekler (SYSTEM_DIALOG, video {@code id/view_video}, geri {@code id/btn_back}).
 *       Düğme yoksa ya da tıklama tutmazsa SystemUI'nin kapatma yayını gönderilir (bütün OEM pencerelerini kapatır).</li>
 *   <li>Jaecoo (T1EJ, {@code common/jeacoo} dökümü; araçta denenmedi): {@code com.desaysv.setting} {@code SpiRequestMgr}
 *       {@code DriveModeSwitchDialog}'u açar (Dialog, tür 2102, liste {@code id/rv_drive_mode}, kapat {@code id/btn_close};
 *       5 sn sonra kendi kapanır). Bu pencere kapatma yayınını dinlemez: yedek yok.</li>
 * </ul>
 */
public final class DriveModeWindowDismisser {

    private static final String TAG = "DriveModeWindow";
    /** SystemUI'nin kendi gönderdiği yayınla aynı (bkz. {@code HomeLauncherActivity.OEM_DIALOG_CLOSE}). */
    static final String ACTION_DIALOG_CLOSE = "com.desaysv.systemui.ACTION_DIALOG_CLOSE";
    static final int DIALOG_CLOSE_FLAGS = 0x00000020 | 0x01000000 | 0x10000000;

    /** Bir aracın sürüş modu penceresi: sahibi paket, pencereyi tanıtan görünüm, kapatma düğmesi. */
    static final class Target {
        final String pkg;
        final String markerId;
        final String closeId;
        /** Düğme tutmazsa kapatma yayını gönderilsin mi (pencere yayını dinliyorsa). */
        final boolean broadcastFallback;

        Target(String pkg, String marker, String close, boolean broadcastFallback) {
            this.pkg = pkg;
            this.markerId = pkg + ":id/" + marker;
            this.closeId = pkg + ":id/" + close;
            this.broadcastFallback = broadcastFallback;
        }
    }

    static final Target[] TARGETS = {
            new Target("com.desaysv.vehiclesetting", "view_video", "btn_back", true),
            new Target("com.desaysv.setting", "rv_drive_mode", "btn_close", false),
    };

    private DriveModeWindowDismisser() {
    }

    /** Pencere listesine bakmaya değer olay mı: hedef paketlerden birinin pencere olayı ya da pencere listesi değişimi. */
    static boolean isCandidate(int eventType, CharSequence pkg) {
        if (eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) return true;
        return eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && targetFor(pkg) != null;
    }

    static Target targetFor(CharSequence pkg) {
        if (pkg == null) return null;
        for (Target t : TARGETS) {
            if (t.pkg.contentEquals(pkg)) return t;
        }
        return null;
    }

    /** Erişilebilirlik hizmetinden (ana iş parçacığı), her olayda. */
    public static void onAccessibilityEvent(AccessibilityService service, AccessibilityEvent event) {
        if (service == null || event == null) return;
        if (!isCandidate(event.getEventType(), event.getPackageName())) return;
        if (!DriveAutomationStore.isCloseOemDialog(service)) return;
        List<AccessibilityWindowInfo> windows;
        try {
            windows = service.getWindows();
        } catch (RuntimeException e) {
            return;
        }
        for (AccessibilityWindowInfo w : windows) {
            // Uygulama pencereleri (ayarlar ekranının kendisi) atlanır.
            if (w.getType() == AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null) continue;
            Target t = targetFor(root.getPackageName());
            if (t == null || root.findAccessibilityNodeInfosByViewId(t.markerId).isEmpty()) continue;
            close(service, root, t);
            return;
        }
    }

    private static void close(AccessibilityService service, AccessibilityNodeInfo root, Target t) {
        List<AccessibilityNodeInfo> buttons = root.findAccessibilityNodeInfosByViewId(t.closeId);
        boolean clicked = !buttons.isEmpty() && buttons.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK);
        String button = buttons.isEmpty() ? "yok" : clicked ? "tıklandı" : "tutmadı";
        if (clicked || !t.broadcastFallback) {
            Log.i(TAG, t.pkg + " sürüş modu penceresi: kapatma düğmesi " + button);
            return;
        }
        try {
            service.sendBroadcast(new Intent(ACTION_DIALOG_CLOSE).addFlags(DIALOG_CLOSE_FLAGS));
            Log.i(TAG, t.pkg + " sürüş modu penceresi: kapatma düğmesi " + button + ", kapatma yayını gönderildi");
        } catch (RuntimeException e) {
            Log.w(TAG, "kapatma yayını gönderilemedi: " + e.getClass().getSimpleName());
        }
    }
}

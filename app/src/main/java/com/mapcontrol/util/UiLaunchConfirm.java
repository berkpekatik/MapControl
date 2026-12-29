package com.mapcontrol.util;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/**
 * Açılışta istenen ekranın (MainActivity ya da ana ekran) gerçekten öne geldiğini onaylar.
 *
 * Eskiden ekran bir an öne gelince (onResume) açılış bitmiş sayılıyordu; hemen ardından aracın
 * kendi uygulaması (OEM ana ekranı, medya/navigasyon geri yüklemesi, CarPlay) üste çıkarsa ekran
 * arkada kalıyordu. Artık açılış, ekran {@link #STABLE_MS} boyunca önde kalınca ya da kullanıcı
 * ona dokununca/ondan kendisi ayrılınca onaylanır. Onaydan önce başka bir görev üste çıkarsa
 * {@link com.mapcontrol.service.MapControlService} kalan haklarla yeniden dener; bu en fazla
 * {@link #MAX_COVERED} kez olur (aracın sürekli öne çıkan bir ekranıyla sonsuz çekişme olmasın).
 *
 * Yalnızca ana (servisle aynı) süreçte çalışır; etkinlik kancaları ana iş parçacığından çağrılır,
 * servis {@link #isForeground()}/{@link #coveredTooOften()}/{@link #reset()} ile kendi zamanlayıcısından okur.
 */
public final class UiLaunchConfirm {

    public static final long STABLE_MS = 5000L;
    public static final int MAX_COVERED = 3;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static Runnable pendingConfirm;
    private static volatile boolean foreground;
    private static volatile int covered;

    private UiLaunchConfirm() {
    }

    /** Hedef ekran öne geldi. Açılış isteği yoksa (elle açıldı) hemen onaylanır. */
    public static void onResumed(Activity activity) {
        foreground = true;
        cancelTimer();
        Context app = activity.getApplicationContext();
        if (!BootSession.isUiPending(app)) {
            BootSession.markUiLaunched(app);
            return;
        }
        pendingConfirm = () -> {
            pendingConfirm = null;
            confirm(app, "stabil");
        };
        MAIN.postDelayed(pendingConfirm, STABLE_MS);
    }

    /**
     * Hedef ekran arka plana düştü. Onay bekleniyorken düştüyse: kendi görevimizde üste bir şey
     * açıldıysa (izin/rol penceresi) onaylanır, başka bir görev üste çıktıysa "örtüldü" sayılır.
     */
    public static void onPaused(Activity activity) {
        foreground = false;
        if (pendingConfirm == null) {
            return;
        }
        cancelTimer();
        Context app = activity.getApplicationContext();
        ComponentName self = activity.getComponentName();
        // Önce kendi pencereleri (ör. rol isteği) görev tepesine otursun diye bir sonraki turda bakılır.
        MAIN.post(() -> {
            if (foreground) {
                return;
            }
            if (ownTaskHasOtherTop(app, self)) {
                confirm(app, "gorev ici pencere");
            } else {
                covered++;
                DiagJournal.event("acilis", "ekran onaydan once ortuldu (" + covered + "/" + MAX_COVERED + ")");
            }
        });
    }

    /** Kullanıcı ekrana dokundu ya da ekrandan kendisi ayrıldı (home, başka uygulama açtı): açılış tamam. */
    public static void onUserAction(Activity activity) {
        if (pendingConfirm == null) {
            return;
        }
        cancelTimer();
        confirm(activity.getApplicationContext(), "kullanici");
    }

    /** Hedef ekranlardan biri şu an önde (onay bekliyor olabilir): servis yeniden başlatmamalı. */
    public static boolean isForeground() {
        return foreground;
    }

    /** Ekran onaydan önce çok kez örtüldü: bu açılışta artık zorlanmaz. */
    public static boolean coveredTooOften() {
        return covered >= MAX_COVERED;
    }

    /** Yeni güç döngüsü / açılış: örtülme sayacı sıfırlanır. */
    public static void reset() {
        covered = 0;
    }

    private static void confirm(Context app, String why) {
        DiagJournal.event("acilis", "ekran onaylandi: " + why);
        BootSession.markUiLaunched(app);
    }

    private static void cancelTimer() {
        if (pendingConfirm != null) {
            MAIN.removeCallbacks(pendingConfirm);
            pendingConfirm = null;
        }
    }

    /** Hedef etkinliğin görevinde tepede başka bir etkinlik var mı (izin/rol penceresi gibi). */
    private static boolean ownTaskHasOtherTop(Context app, ComponentName self) {
        try {
            ActivityManager am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) {
                return false;
            }
            List<ActivityManager.AppTask> tasks = am.getAppTasks();
            for (ActivityManager.AppTask task : tasks) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info == null || !info.isRunning) {
                    continue;
                }
                ComponentName top = info.topActivity;
                ComponentName base = info.baseActivity;
                if (top == null || base == null) {
                    continue;
                }
                // Hedef etkinlik görevde ama tepede değil: üstünde kendi açtığı bir pencere var.
                if (self.equals(base) && !self.equals(top)) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }
}

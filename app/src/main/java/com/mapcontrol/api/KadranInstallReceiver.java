package com.mapcontrol.api;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

import com.mapcontrol.util.ApkSessionInstaller;
import com.mapcontrol.util.DiagJournal;
import com.mapcontrol.util.InstallerConfirmClicker;

/** Kadran güncellemesinin kurulum sonucu. Yalnızca MapControl'ın kendi PendingIntent'i ulaşır (dışa kapalı). */
public final class KadranInstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        DiagJournal.event("kurulum", "kadran guncellemesi: durum=" + status
                + " mesaj=" + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        Context app = context.getApplicationContext();
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = ApkSessionInstaller.readConfirmIntent(intent.getExtras());
            if (confirm == null) {
                KadranInstallActivity.onResult(PackageInstaller.STATUS_FAILURE);
                return;
            }
            KadranInstallActivity.onUserActionNeeded();
            InstallerConfirmClicker.arm(app);
            start(app, confirm);
            return;
        }
        KadranInstallActivity.onResult(status);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            start(app, app.getPackageManager().getLaunchIntentForPackage(KadranInstallCheck.LOADER));
        }
    }

    private static void start(Context app, Intent intent) {
        try {
            app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            DiagJournal.event("kurulum", "kadran guncellemesi: pencere acilamadi " + e);
        }
    }
}

package com.mapcontrol.api;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.mapcontrol.util.ApkSessionInstaller;
import com.mapcontrol.util.DiagJournal;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;

/**
 * Kadran uygulamasının güncellemesini onun yerine kurar: bilinmeyen kaynak izni MapControl'da zaten var, Kadran'da yok.
 * Kadran {@code startActivityForResult} ile çağırır, APK'yı content adresi olarak verir. Manifestteki imza izni ve
 * {@link KadranInstallCheck} başka uygulamanın ya da başka APK'nın bu yolu kullanmasını engeller.
 *
 * Kurulum sonucu {@link KadranInstallReceiver}'a gelir: Kadran güncellenirken sistem onun görevini, dolayısıyla bu ekranı da kapatır.
 */
public final class KadranInstallActivity extends Activity {
    /** Kadran'a dönen {@link PackageInstaller} durum kodu. */
    static final String EXTRA_STATUS = "status";

    private static final long MAX_APK = 60_000_000L;
    private static final long SILENT_TIMEOUT_MS = 180_000L;
    /** Onay penceresi kapanınca sonucun gelmesi için tanınan süre. */
    private static final long CLOSED_WINDOW_MS = 2_500L;

    /** Yalnızca ana iş parçacığından okunur ve yazılır. */
    private static KadranInstallActivity current;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> finishWith(PackageInstaller.STATUS_FAILURE);
    private TextView notice;
    private Button cancel;
    private int sessionId = -1;
    private boolean waitingForUser;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        Uri apk = getIntent().getData();
        // Yeniden oluşturulan ekran kurulumu ikinci kez başlatmaz.
        if (state != null || current != null || apk == null || !"content".equals(apk.getScheme())
                || !KadranInstallCheck.LOADER.equals(getCallingPackage())) {
            finish();
            return;
        }
        current = this;
        setFinishOnTouchOutside(false);
        buildView();
        handler.postDelayed(timeout, SILENT_TIMEOUT_MS);
        new Thread(() -> install(apk), "kadran-install").start();
    }

    private void buildView() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad, pad, pad);
        notice = new TextView(this);
        notice.setTextSize(20);
        notice.setText("MapControl Kadran güncelleniyor. Kurulum bitince yeniden açılacak.");
        layout.addView(notice);
        ProgressBar progress = new ProgressBar(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = pad;
        layout.addView(progress, params);
        cancel = new Button(this);
        cancel.setText("Vazgeç");
        cancel.setVisibility(View.GONE);
        cancel.setOnClickListener(v -> cancelInstall());
        layout.addView(cancel);
        setContentView(layout);
    }

    private void install(Uri uri) {
        File apk = new File(getCacheDir(), "kadran-guncelleme.apk");
        int id = -1;
        try {
            copy(uri, apk);
            String reason = check(apk);
            if (reason != null) {
                DiagJournal.event("kurulum", "kadran guncellemesi reddedildi: " + reason);
                finishLater(PackageInstaller.STATUS_FAILURE_INVALID);
                return;
            }
            Context app = getApplicationContext();
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent result = PendingIntent.getBroadcast(app, 0, new Intent(app, KadranInstallReceiver.class), flags);
            id = ApkSessionInstaller.commit(app, apk, result.getIntentSender());
            int session = id;
            handler.post(() -> sessionId = session);
        } catch (Exception e) {
            DiagJournal.event("kurulum", "kadran guncellemesi baslatilamadi: " + e);
            finishLater(PackageInstaller.STATUS_FAILURE);
        } finally {
            // Oturum kendi kopyasını tutar.
            apk.delete();
        }
    }

    /**
     * Kararsız (unstable) sağlayıcı bağlantısı şart: kararlı bağlantı açık kalırsa Kadran güncellenirken sistem onunla birlikte
     * MapControl'ı da öldürür (açık kameralar dahil).
     */
    private void copy(Uri uri, File target) throws Exception {
        ContentProviderClient client = getContentResolver().acquireUnstableContentProviderClient(uri);
        if (client == null) throw new IOException("Kadran dosyası açılamadı");
        try (ParcelFileDescriptor source = client.openFile(uri, "r")) {
            if (source == null) throw new IOException("Kadran dosyası açılamadı");
            try (InputStream in = new FileInputStream(source.getFileDescriptor());
                 OutputStream out = new FileOutputStream(target)) {
                byte[] buffer = new byte[65536];
                long total = 0;
                for (int n; (n = in.read(buffer)) != -1;) {
                    total += n;
                    if (total > MAX_APK) throw new IOException("Kadran dosyası çok büyük");
                    out.write(buffer, 0, n);
                }
            }
        } finally {
            client.close();
        }
    }

    private String check(File apk) throws Exception {
        PackageManager pm = getPackageManager();
        PackageInfo archive = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (archive == null || signers(archive).isEmpty()) {
            // Bazı sürümler arşiv için yeni imza alanını boş bırakıyor.
            archive = pm.getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNATURES);
        }
        if (archive == null) return "unreadable";
        return KadranInstallCheck.reject(archive.packageName, archive.getLongVersionCode(), signers(archive),
                pm.getPackageInfo(KadranInstallCheck.LOADER, 0).getLongVersionCode(),
                signers(pm.getPackageInfo(getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES)));
    }

    @SuppressWarnings("deprecation")
    private static Set<String> signers(PackageInfo info) throws Exception {
        Signature[] list = info.signingInfo != null ? info.signingInfo.getApkContentsSigners() : info.signatures;
        Set<String> out = new HashSet<>();
        if (list == null) return out;
        for (Signature signature : list) {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())) {
                hex.append(String.format("%02x", b));
            }
            out.add(hex.toString());
        }
        return out;
    }

    /** Sistem onay istedi: pencere açılırken kullanıcıya vazgeçme yolu bırakılır. */
    static void onUserActionNeeded() {
        KadranInstallActivity activity = current;
        if (activity == null) return;
        activity.handler.removeCallbacks(activity.timeout);
        activity.waitingForUser = true;
        activity.notice.setText("Kurulum onayı bekleniyor. Açılan pencerede INSTALL düğmesine dokunun.");
        activity.cancel.setVisibility(View.VISIBLE);
    }

    static void onResult(int status) {
        if (current != null) current.finishWith(status);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!waitingForUser) return;
        handler.postDelayed(() -> {
            if (waitingForUser && sessionId != -1
                    && getPackageManager().getPackageInstaller().getSessionInfo(sessionId) == null) {
                finishWith(PackageInstaller.STATUS_FAILURE_ABORTED);
            }
        }, CLOSED_WINDOW_MS);
    }

    @Override public void onBackPressed() {
        if (waitingForUser) cancelInstall();
    }

    private void cancelInstall() {
        try {
            getPackageManager().getPackageInstaller().abandonSession(sessionId);
        } catch (Exception ignored) {
            // Oturum bu arada kapanmış olabilir.
        }
        finishWith(PackageInstaller.STATUS_FAILURE_ABORTED);
    }

    private void finishLater(int status) {
        handler.post(() -> finishWith(status));
    }

    private void finishWith(int status) {
        if (isFinishing() || isDestroyed()) return;
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_STATUS, status));
        finish();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacks(timeout);
        if (current == this) current = null;
        super.onDestroy();
    }
}

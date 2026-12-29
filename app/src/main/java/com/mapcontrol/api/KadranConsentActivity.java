package com.mapcontrol.api;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.mapcontrol.trip.TripRecorder;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Only a signed companion can request a new, restricted grant. The car JWT stays here. */
public final class KadranConsentActivity extends Activity {
    private static final String LOADER = KadranInstallCheck.LOADER;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setResult(RESULT_CANCELED);
        if (!LOADER.equals(getCallingPackage()) ||
            getPackageManager().checkSignatures(LOADER, getPackageName()) != PackageManager.SIGNATURE_MATCH) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        String vin = TripRecorder.get(this).vinOrEmpty();
        if (!vin.matches("[A-HJ-NPR-Z0-9]{17}") || CloudToken.bearer(this, vin) == null) {
            finish();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getWindow().setHideOverlayWindows(true);
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(24 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad, pad, pad);
        TextView notice = new TextView(this);
        notice.setTextSize(20);
        notice.setText("MapControl Kadran, …" + vin.substring(13) +
                " ile biten aracınız için temaları görüntüleyip indirebilsin mi?");
        layout.addView(notice);
        TextView feedback = new TextView(this);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setTextSize(16);
        feedback.setVisibility(View.GONE);
        Button approve = approvalButton(this, () -> {
            feedback.setText("Başka bir pencere dokunmayı engelliyor. Yüzen pencereleri kapatıp tekrar deneyin. "
                    + "Vazgeç ile dönüp kullanıcı adı ve parolanızla da giriş yapabilirsiniz.");
            feedback.setVisibility(View.VISIBLE);
        });
        approve.setOnClickListener(v -> {
            approve.setEnabled(false);
            approve.setText("Bağlanıyor…");
            feedback.setVisibility(View.GONE);
            new Thread(() -> {
                String result = request(vin);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (result != null) setResult(RESULT_OK, new Intent().putExtra("session", result));
                    finish();
                });
            }, "kadran-session").start();
        });
        layout.addView(approve);
        Button cancel = new Button(this);
        cancel.setText("Vazgeç");
        cancel.setOnClickListener(v -> finish());
        layout.addView(cancel);
        layout.addView(feedback);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(layout);
        setContentView(scroll);
    }

    static Button approvalButton(Context context, Runnable onBlocked) {
        Button button = new Button(context) {
            @Override public boolean onFilterTouchEventForSecurity(MotionEvent event) {
                boolean allowed = super.onFilterTouchEventForSecurity(event);
                if (!allowed && event.getActionMasked() == MotionEvent.ACTION_DOWN) onBlocked.run();
                return allowed;
            }
        };
        button.setText("İzin ver");
        button.setFilterTouchesWhenObscured(true);
        return button;
    }

    private String request(String vin) {
        HttpURLConnection conn = null;
        try {
            String jwt = CloudToken.bearer(this, vin);
            if (jwt == null) return null;
            conn = (HttpURLConnection) new URL(CloudApi.API_ROOT + "/api/cars/" + vin + "/kzb-session").openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setUseCaches(false);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Authorization", "Bearer " + jwt);
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[1024];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (out.size() + n > 8192) return null;
                    out.write(buffer, 0, n);
                }
                return out.toString("UTF-8");
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}

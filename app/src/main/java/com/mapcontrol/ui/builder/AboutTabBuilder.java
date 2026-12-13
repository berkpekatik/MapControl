package com.mapcontrol.ui.builder;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.pm.PackageInfoCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import com.mapcontrol.R;
import com.mapcontrol.ui.theme.UiStyles;
import com.mapcontrol.util.GithubContributors;
import com.mapcontrol.util.PermissionProbeDialog;

/**
 * "Hakkında" sekmesi (Ayarlar'ın hemen altında): sürüm + son güncelleme, teknik ayrıntılar (izinler, sunucu
 * duyurusu/değişiklik günlüğü) ve GitHub katkıcıları. Eskiden Ayarlar'daki "Teknik ayrıntıları göster" altındaydı.
 */
public class AboutTabBuilder {
    public interface Callback {
        void log(String message);
        String getCarToken();
    }

    private static final String CACHE_PREFS = "about_cache";
    private static final String KEY_CONTRIBUTORS_JSON = "contributorsJson";
    private static final String KEY_CONTRIBUTORS_AT = "contributorsFetchedAt";

    private final Context context;
    private final Callback callback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SharedPreferences cache;
    private ScrollView scrollView;
    private LinearLayout content;
    private LinearLayout contributorsCard;
    private volatile boolean contributorsFetching;
    private volatile long lastAttemptMs;

    public AboutTabBuilder(Context context, Callback callback) {
        this.context = context;
        this.callback = callback;
        this.cache = context.getApplicationContext().getSharedPreferences(CACHE_PREFS, Context.MODE_PRIVATE);
        build();
    }

    public ScrollView build() {
        scrollView = new ScrollView(context);
        scrollView.setBackgroundColor(Color.TRANSPARENT);
        scrollView.setFillViewport(true);

        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        int margin = UiStyles.dimenPx(context, R.dimen.oem_card_margin);
        outer.setPadding(margin, margin, margin, margin);

        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int inner = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
        content.setPadding(inner, inner, inner, inner);
        outer.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        scrollView.addView(outer, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        createAppInfoSection(createCard());
        contributorsCard = createCard();
        createContributorsSection(contributorsCard);
        createPermissionsSection(createCard());
        return scrollView;
    }

    public ScrollView getScrollView() {
        return scrollView;
    }

    /** Sekme her açıldığında: önbellek 24 saatten eskiyse listeyi arka planda yeniler. */
    public void onTabVisible() {
        refreshContributorsIfStale();
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int padding = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
        card.setPadding(padding, padding, padding, padding);
        UiStyles.setGlassCardBackground(card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyles.dimenPx(context, R.dimen.spacing_medium);
        content.addView(card, lp);
        return card;
    }

    private String formatLastUpdate(long lastUpdateTimeMs) {
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, locale);
        return context.getString(R.string.about_last_update, fmt.format(new Date(lastUpdateTimeMs)));
    }

    private void createPermissionsSection(LinearLayout parentContainer) {
        TextView sectionTitle = new TextView(context);
        sectionTitle.setText(R.string.settings_permissions_title);
        UiStyles.setTextSize(sectionTitle, R.dimen.text_size_medium);
        sectionTitle.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(sectionTitle, android.graphics.Typeface.BOLD);
        sectionTitle.setPadding(0, 0, 0, 8);
        parentContainer.addView(sectionTitle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView sectionDesc = new TextView(context);
        sectionDesc.setText(R.string.settings_permissions_desc);
        UiStyles.setTextSize(sectionDesc, R.dimen.text_size_small);
        sectionDesc.setTextColor(UiStyles.color(context, R.color.textHint));
        sectionDesc.setPadding(0, 0, 0, 8);
        parentContainer.addView(sectionDesc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final Button toggle = new Button(context);
        toggle.setText(R.string.settings_permissions_show);
        UiStyles.styleOemButton(toggle, UiStyles.color(context, R.color.accentHighlight));
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        toggleLp.setMargins(16, 0, 16, 8);
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                PermissionProbeDialog.show(context);
            }
        });
        parentContainer.addView(toggle, toggleLp);
    }


    private void createAppInfoSection(LinearLayout parentContainer) {
        TextView appInfoTitle = new TextView(context);
        appInfoTitle.setText(R.string.about_app_section_title);
        UiStyles.setTextSize(appInfoTitle, R.dimen.text_size_medium);
        appInfoTitle.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(appInfoTitle, android.graphics.Typeface.BOLD);
        appInfoTitle.setPadding(16, 24, 16, 8);
        parentContainer.addView(appInfoTitle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView versionTitle = new TextView(context);
        versionTitle.setText(R.string.settings_version_title);
        UiStyles.setTextSize(versionTitle, R.dimen.text_size_normal);
        versionTitle.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(versionTitle, android.graphics.Typeface.BOLD);
        versionTitle.setPadding(16, 16, 16, 8);
        parentContainer.addView(versionTitle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView versionText = new TextView(context);
        TextView lastUpdateText = new TextView(context);
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            versionText.setText(context.getString(R.string.about_version_current,
                    info.versionName, PackageInfoCompat.getLongVersionCode(info)));
            lastUpdateText.setText(formatLastUpdate(info.lastUpdateTime));
        } catch (PackageManager.NameNotFoundException e) {
            versionText.setText(R.string.settings_version_current_unknown);
            lastUpdateText.setText(R.string.about_last_update_unknown);
        }
        UiStyles.setTextSize(versionText, R.dimen.text_size_small);
        versionText.setTextColor(UiStyles.color(context, R.color.textHint));
        versionText.setPadding(16, 0, 16, 8);
        parentContainer.addView(versionText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        UiStyles.setTextSize(lastUpdateText, R.dimen.text_size_small);
        lastUpdateText.setTextColor(UiStyles.color(context, R.color.textHint));
        lastUpdateText.setPadding(16, 0, 16, 16);
        parentContainer.addView(lastUpdateText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView latestVersionText = new TextView(context);
        latestVersionText.setId(View.generateViewId());
        latestVersionText.setText(R.string.settings_version_latest_loading);
        UiStyles.setTextSize(latestVersionText, R.dimen.text_size_small);
        latestVersionText.setTextColor(UiStyles.color(context, R.color.textHint));
        latestVersionText.setPadding(16, 0, 16, 16);
        parentContainer.addView(latestVersionText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView freeInstallTitle = new TextView(context);
        freeInstallTitle.setText(R.string.settings_install_title);
        UiStyles.setTextSize(freeInstallTitle, R.dimen.text_size_normal);
        freeInstallTitle.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(freeInstallTitle, android.graphics.Typeface.BOLD);
        freeInstallTitle.setPadding(16, 16, 16, 8);
        parentContainer.addView(freeInstallTitle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView freeInstallText = new TextView(context);
        freeInstallText.setText(R.string.settings_install_body);
        UiStyles.setTextSize(freeInstallText, R.dimen.text_size_small);
        freeInstallText.setTextColor(UiStyles.color(context, R.color.textHint));
        freeInstallText.setPadding(16, 0, 16, 16);
        parentContainer.addView(freeInstallText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView changelogTitle = new TextView(context);
        changelogTitle.setText(R.string.settings_changelog_title);
        UiStyles.setTextSize(changelogTitle, R.dimen.text_size_normal);
        changelogTitle.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(changelogTitle, android.graphics.Typeface.BOLD);
        changelogTitle.setPadding(16, 16, 16, 8);
        parentContainer.addView(changelogTitle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView changelogText = new TextView(context);
        changelogText.setId(View.generateViewId());
        changelogText.setText(R.string.common_loading);
        UiStyles.setTextSize(changelogText, R.dimen.text_size_small);
        changelogText.setTextColor(UiStyles.color(context, R.color.textHint));
        changelogText.setPadding(16, 0, 16, 16);
        changelogText.setLineSpacing(4, 1.0f);
        parentContainer.addView(changelogText, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        fetchAnnouncement(latestVersionText, changelogText);
    }

    private void fetchAnnouncement(TextView latestVersionView, TextView changelogView) {
        new Thread(() -> {
            try {
                String currentVersion = "1.0.0";
                try {
                    currentVersion = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
                } catch (PackageManager.NameNotFoundException ignored) {
                }

                String token = callback.getCarToken();
                URL url = new URL("https://api.vnoisy.dev/api/announcement/get");
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);

                if (token != null && !token.isEmpty()) {
                    connection.setRequestProperty("Authorization", "Bearer " + token);
                }

                int responseCode = connection.getResponseCode();
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    java.io.BufferedReader reader = new java.io.BufferedReader(
                            new java.io.InputStreamReader(connection.getInputStream()));
                    StringBuilder response = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }
                    reader.close();

                    String responseStr = response.toString().trim();
                    if (responseStr.startsWith("[")) {
                        JSONArray announcements = new JSONArray(responseStr);
                        StringBuilder changelogBuilder = new StringBuilder();
                        String latestVersionFromApi = currentVersion;

                        for (int i = 0; i < announcements.length(); i++) {
                            JSONObject announcement = announcements.getJSONObject(i);
                            String version = announcement.optString("version", "");
                            String title = announcement.optString("title", "");
                            String message = announcement.optString("message", "");

                            if (!version.isEmpty() && compareVersions(version, latestVersionFromApi) > 0) {
                                latestVersionFromApi = version;
                            }

                            if (!title.isEmpty() || !message.isEmpty()) {
                                if (changelogBuilder.length() > 0) {
                                    changelogBuilder.append("\n\n");
                                }
                                if (!version.isEmpty()) {
                                    changelogBuilder.append(context.getString(R.string.settings_changelog_version_prefix)).append(version);
                                    if (!title.isEmpty()) {
                                        changelogBuilder.append(" - ");
                                    } else {
                                        changelogBuilder.append("\n");
                                    }
                                }
                                if (!title.isEmpty()) {
                                    changelogBuilder.append(title).append("\n");
                                }
                                if (!message.isEmpty()) {
                                    changelogBuilder.append(message);
                                }
                            }
                        }

                        final String finalLatestVersion = latestVersionFromApi;
                        final String finalChangelog = changelogBuilder.length() > 0
                                ? changelogBuilder.toString() : context.getString(R.string.settings_changelog_not_found);

                        handler.post(() -> {
                            latestVersionView.setText(context.getString(R.string.settings_version_latest, finalLatestVersion));
                            changelogView.setText(finalChangelog);
                        });
                    } else {
                        JSONObject json = new JSONObject(responseStr);
                        String latestVersion = json.optString("version", currentVersion);
                        String changelog = json.optString("changelog", json.optString("message",
                                context.getString(R.string.settings_changelog_not_found)));

                        handler.post(() -> {
                            latestVersionView.setText(context.getString(R.string.settings_version_latest, latestVersion));
                            CharSequence parsed = parseMarkdown(changelog);
                            changelogView.setText(parsed != null ? parsed : changelog);
                        });
                    }
                } else {
                    handler.post(() -> {
                        latestVersionView.setText(R.string.settings_version_latest_failed);
                        changelogView.setText(context.getString(R.string.settings_changelog_load_failed, responseCode));
                    });
                }
                connection.disconnect();
            } catch (Exception e) {
                handler.post(() -> {
                    latestVersionView.setText(R.string.settings_version_latest_error);
                    changelogView.setText(context.getString(R.string.settings_changelog_load_error, e.getMessage()));
                });
                callback.log("fetchAnnouncement hatası: " + e.getMessage());
            }
        }).start();
    }

    private int compareVersions(String v1, String v2) {
        try {
            String[] parts1 = v1.split("\\.");
            String[] parts2 = v2.split("\\.");
            int maxLength = Math.max(parts1.length, parts2.length);
            for (int i = 0; i < maxLength; i++) {
                int num1 = (i < parts1.length) ? Integer.parseInt(parts1[i]) : 0;
                int num2 = (i < parts2.length) ? Integer.parseInt(parts2[i]) : 0;
                if (num1 > num2) return 1;
                if (num1 < num2) return -1;
            }
            return 0;
        } catch (Exception e) {
            return v1.compareTo(v2);
        }
    }

    private android.text.SpannableString parseMarkdown(String markdownText) {
        return com.mapcontrol.util.MarkdownUtil.parse(markdownText);
    }

    // --- GitHub katkıcıları ---------------------------------------------------------------------

    private void createContributorsSection(LinearLayout card) {
        card.removeAllViews();
        TextView title = new TextView(context);
        title.setText(R.string.about_contributors_title);
        UiStyles.setTextSize(title, R.dimen.text_size_medium);
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setFontStyle(title, android.graphics.Typeface.BOLD);
        title.setPadding(16, 8, 16, 8);
        card.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        List<GithubContributors.Contributor> list =
                GithubContributors.parse(cache.getString(KEY_CONTRIBUTORS_JSON, null));
        if (list == null) {
            addContributorsLine(card, context.getString(contributorsFetching
                    ? R.string.common_loading : R.string.about_contributors_offline), false);
        } else if (list.isEmpty()) {
            addContributorsLine(card, context.getString(R.string.about_contributors_empty), false);
        } else {
            for (GithubContributors.Contributor c : list) {
                addContributorsLine(card, context.getString(R.string.about_contributor_row,
                        c.getLogin(), c.getContributions()), true);
            }
        }
        if (!contributorsFetching) {
            Button refresh = new Button(context);
            refresh.setText(R.string.about_contributors_refresh);
            UiStyles.styleOemButton(refresh, UiStyles.color(context, R.color.buttonSecondaryMuted));
            refresh.setOnClickListener(v -> fetchContributors());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(16, 8, 16, 8);
            card.addView(refresh, lp);
        }
    }

    private void addContributorsLine(LinearLayout card, String text, boolean primary) {
        TextView row = new TextView(context);
        row.setText(text);
        UiStyles.setTextSize(row, R.dimen.text_size_normal);
        row.setTextColor(UiStyles.color(context, primary ? R.color.textPrimary : R.color.textHint));
        row.setPadding(16, 6, 16, 6);
        card.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void refreshContributorsIfStale() {
        long now = System.currentTimeMillis();
        long at = cache.getLong(KEY_CONTRIBUTORS_AT, 0L);
        boolean hasData = GithubContributors.parse(cache.getString(KEY_CONTRIBUTORS_JSON, null)) != null;
        if (hasData && GithubContributors.isFresh(at, now)) {
            return;
        }
        // Çevrimdışı araçta her sekme açılışında istek atmamamak için başarısız denemeden sonra 10 dk bekle.
        if (lastAttemptMs == 0L || now < lastAttemptMs || now - lastAttemptMs > 10 * 60 * 1000L) {
            fetchContributors();
        }
    }

    private void fetchContributors() {
        if (contributorsFetching) return;
        contributorsFetching = true;
        lastAttemptMs = System.currentTimeMillis();
        createContributorsSection(contributorsCard);
        new Thread(() -> {
            String body = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(GithubContributors.CONTRIBUTORS_URL).openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "MapControl-App");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    try (BufferedReader r = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        StringBuilder sb = new StringBuilder();
                        char[] buf = new char[4096];
                        int n;
                        while ((n = r.read(buf)) > 0 && sb.length() < 512 * 1024) {
                            sb.append(buf, 0, n);
                        }
                        body = sb.toString();
                    }
                }
            } catch (Exception e) {
                callback.log("Katkıcılar alınamadı: " + e.getMessage());
            } finally {
                if (conn != null) conn.disconnect();
            }
            // Yalnızca geçerli bir dizi önbelleğe yazılır: hata/oran sınırı yanıtı eski listeyi ezmez.
            if (GithubContributors.parse(body) != null) {
                cache.edit()
                        .putString(KEY_CONTRIBUTORS_JSON, body)
                        .putLong(KEY_CONTRIBUTORS_AT, System.currentTimeMillis())
                        .apply();
            }
            handler.post(() -> {
                contributorsFetching = false;
                createContributorsSection(contributorsCard);
            });
        }, "about-contributors").start();
    }
}

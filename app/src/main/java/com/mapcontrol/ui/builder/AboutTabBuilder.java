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
 * "Hakkında" sekmesi: üstte uygulama kartı (sürüm, son güncelleme, güncellik durumu), altında yenilikler
 * (yalnız ilgili sürüm; tüm notlar ayrı pencerede), GitHub katkıcıları ve izin kontrolü. Genişte iki sütun.
 */
public class AboutTabBuilder {
    public interface Callback {
        void log(String message);
        String getCarToken();
        /** Uygulamalar sekmesine geç (güncelleme orada). */
        void openAppsTab();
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

        float d = context.getResources().getDisplayMetrics().density;
        int margin = UiStyles.dimenPx(context, R.dimen.oem_card_margin);
        int gap = UiStyles.dimenPx(context, R.dimen.spacing_medium);

        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(margin, margin, margin, margin);
        scrollView.addView(content, new ScrollView.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        buildHeroCard(addCard(content));

        // Geniş ekranda iki sütun (solda notlar, sağda katkıcılar + izinler), dikeyde alt alta.
        LinearLayout left;
        LinearLayout right;
        if (isWideLayout()) {
            LinearLayout columns = new LinearLayout(context);
            columns.setOrientation(LinearLayout.HORIZONTAL);
            left = new LinearLayout(context);
            left.setOrientation(LinearLayout.VERTICAL);
            right = new LinearLayout(context);
            right.setOrientation(LinearLayout.VERTICAL);
            columns.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 3f));
            LinearLayout.LayoutParams rightLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f);
            rightLp.setMarginStart(gap);
            columns.addView(right, rightLp);
            content.addView(columns, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        } else {
            left = content;
            right = content;
        }

        buildNotesCard(addCard(left));
        contributorsCard = addCard(right);
        createContributorsSection(contributorsCard);
        buildPermissionsCard(addCard(right));

        fetchAnnouncement();
        return scrollView;
    }

    public ScrollView getScrollView() {
        return scrollView;
    }

    /** Sekme her açıldığında: önbellek 24 saatten eskiyse listeyi arka planda yeniler. */
    public void onTabVisible() {
        refreshContributorsIfStale();
    }

    /** İçerik ~900dp'den genişse iki sütun. Yatayda sol şerit ekranın ~%30'u, dikeyde menü altta. */
    private boolean isWideLayout() {
        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
        boolean landscape = dm.widthPixels > dm.heightPixels;
        float contentDp = dm.widthPixels * (landscape ? 0.7f : 0.94f) / dm.density;
        return contentDp >= 900f;
    }

    private LinearLayout addCard(LinearLayout parent) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int padding = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
        card.setPadding(padding, padding, padding, padding);
        UiStyles.setGlassCardBackground(card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiStyles.dimenPx(context, R.dimen.spacing_medium);
        parent.addView(card, lp);
        return card;
    }

    private TextView text(CharSequence value, int sizeRes, int colorRes, boolean bold) {
        TextView t = new TextView(context);
        t.setText(value);
        UiStyles.setTextSize(t, sizeRes);
        t.setTextColor(UiStyles.color(context, colorRes));
        UiStyles.setFontStyle(t, bold ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        return t;
    }

    private static LinearLayout.LayoutParams wrapLp(int topMarginPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMarginPx;
        return lp;
    }

    private String formatLastUpdate(long lastUpdateTimeMs) {
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT, locale);
        return context.getString(R.string.about_last_update, fmt.format(new Date(lastUpdateTimeMs)));
    }

    // --- Üst kart: ikon, ad, sürüm, güncellik durumu --------------------------------------------

    private TextView statusChip;
    private Button updateButton;
    private TextView notesVersion;
    private TextView notesBody;
    private Button allNotesButton;
    private CharSequence allNotes;
    private String currentVersionName = "";

    private void buildHeroCard(LinearLayout card) {
        float d = context.getResources().getDisplayMetrics().density;
        PackageManager pm = context.getPackageManager();
        String label = context.getString(R.string.app_name);
        long lastUpdate = 0L;
        long versionCode = 0L;
        android.graphics.drawable.Drawable icon = null;
        try {
            PackageInfo info = pm.getPackageInfo(context.getPackageName(), 0);
            currentVersionName = info.versionName != null ? info.versionName : "";
            versionCode = PackageInfoCompat.getLongVersionCode(info);
            lastUpdate = info.lastUpdateTime;
            icon = pm.getApplicationIcon(context.getPackageName());
            CharSequence l = pm.getApplicationLabel(info.applicationInfo);
            if (l != null) label = l.toString();
        } catch (Exception ignored) {
        }

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        android.widget.ImageView iconView = new android.widget.ImageView(context);
        if (icon != null) iconView.setImageDrawable(icon);
        int iconPx = Math.round(72 * d);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        iconLp.setMarginEnd(Math.round(20 * d));
        row.addView(iconView, iconLp);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout nameRow = new LinearLayout(context);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        nameRow.addView(text(label, R.dimen.text_size_large, R.color.textPrimary, true));
        TextView version = text(currentVersionName.isEmpty()
                        ? context.getString(R.string.settings_version_current_unknown)
                        : context.getString(R.string.about_version_short, currentVersionName, versionCode),
                R.dimen.text_size_normal, R.color.textSecondaryCool, false);
        LinearLayout.LayoutParams versionLp = wrapLp(0);
        versionLp.setMarginStart(Math.round(12 * d));
        nameRow.addView(version, versionLp);
        info.addView(nameRow);

        info.addView(text(lastUpdate > 0 ? formatLastUpdate(lastUpdate)
                        : context.getString(R.string.about_last_update_unknown),
                R.dimen.text_size_small, R.color.textHint, false), wrapLp(Math.round(6 * d)));
        info.addView(text(context.getString(R.string.settings_install_body),
                R.dimen.text_size_small, R.color.textHint, false), wrapLp(Math.round(2 * d)));
        row.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout status = new LinearLayout(context);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        statusChip = text("", R.dimen.text_size_normal, R.color.textMuted, true);
        int chipH = Math.round(14 * d);
        int chipV = Math.round(6 * d);
        statusChip.setPadding(chipH, chipV, chipH, chipV);
        status.addView(statusChip);
        updateButton = new Button(context);
        updateButton.setText(R.string.about_update_button);
        UiStyles.styleOemButton(updateButton, UiStyles.color(context, R.color.buttonCta));
        updateButton.setVisibility(View.GONE);
        updateButton.setOnClickListener(v -> callback.openAppsTab());
        LinearLayout.LayoutParams updateLp = wrapLp(Math.round(10 * d));
        updateLp.gravity = android.view.Gravity.END;
        status.addView(updateButton, updateLp);
        LinearLayout.LayoutParams statusLp = wrapLp(0);
        statusLp.setMarginStart(Math.round(16 * d));
        row.addView(status, statusLp);

        card.addView(row);
        setStatus(R.string.about_status_checking, R.color.textMuted, false);
    }

    private void setStatus(CharSequence label, int colorRes, boolean showUpdate) {
        if (statusChip == null) return;
        int color = UiStyles.color(context, colorRes);
        statusChip.setText(label);
        statusChip.setTextColor(color);
        UiStyles.applySolidRoundedBackgroundDp(statusChip,
                androidx.core.graphics.ColorUtils.setAlphaComponent(color, 0x26), 999f);
        updateButton.setVisibility(showUpdate ? View.VISIBLE : View.GONE);
    }

    private void setStatus(int labelRes, int colorRes, boolean showUpdate) {
        setStatus(context.getString(labelRes), colorRes, showUpdate);
    }

    // --- Yenilikler -----------------------------------------------------------------------------

    private void buildNotesCard(LinearLayout card) {
        float d = context.getResources().getDisplayMetrics().density;
        card.addView(text(context.getString(R.string.about_whats_new), R.dimen.text_size_medium, R.color.textPrimary, true));
        notesVersion = text("", R.dimen.text_size_small, R.color.statusInfo, true);
        notesVersion.setVisibility(View.GONE);
        card.addView(notesVersion, wrapLp(Math.round(4 * d)));
        notesBody = text(context.getString(R.string.common_loading), R.dimen.text_size_small, R.color.textPrimary, false);
        notesBody.setLineSpacing(4 * d, 1.0f);
        card.addView(notesBody, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        ((LinearLayout.LayoutParams) notesBody.getLayoutParams()).topMargin = Math.round(10 * d);

        allNotesButton = new Button(context);
        allNotesButton.setAllCaps(false);
        allNotesButton.setText(R.string.about_all_notes);
        UiStyles.styleOemButton(allNotesButton, UiStyles.color(context, R.color.buttonSecondaryMuted));
        allNotesButton.setTextColor(UiStyles.color(context, R.color.textPrimary));
        allNotesButton.setVisibility(View.GONE);
        allNotesButton.setOnClickListener(v -> showAllNotes());
        card.addView(allNotesButton, wrapLp(Math.round(14 * d)));
    }

    private void showAllNotes() {
        if (allNotes == null) return;
        float d = context.getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(context);
        TextView tv = text(allNotes, R.dimen.text_size_small, R.color.textPrimary, false);
        tv.setLineSpacing(4 * d, 1.0f);
        int pad = Math.round(24 * d);
        tv.setPadding(pad, Math.round(8 * d), pad, pad);
        sv.addView(tv);
        new android.app.AlertDialog.Builder(context)
                .setTitle(R.string.about_all_notes)
                .setView(sv)
                .setPositiveButton(R.string.apps_perm_close, null)
                .show();
    }

    /** Duyuru başlığı: başlık varsa o, yoksa sürüm. */
    private static String noteHeading(String version, String title) {
        if (!title.isEmpty()) return title;
        return version;
    }

    private void fetchAnnouncement() {
        final String currentVersion = currentVersionName.isEmpty() ? "1.0.0" : currentVersionName;
        new Thread(() -> {
            try {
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
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    handler.post(() -> onAnnouncementFailed(
                            context.getString(R.string.settings_changelog_load_failed, responseCode)));
                    connection.disconnect();
                    return;
                }
                StringBuilder response = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        connection.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) response.append(line).append('\n');
                }
                connection.disconnect();

                String responseStr = response.toString().trim();
                String latest = currentVersion;
                String headVersion = "";
                CharSequence headBody;
                CharSequence all = null;
                if (responseStr.startsWith("[")) {
                    JSONArray announcements = new JSONArray(responseStr);
                    android.text.SpannableStringBuilder allBuilder = new android.text.SpannableStringBuilder();
                    int currentIndex = -1;
                    int newestIndex = -1;
                    String newest = "";
                    for (int i = 0; i < announcements.length(); i++) {
                        JSONObject a = announcements.getJSONObject(i);
                        String version = a.optString("version", "");
                        String title = a.optString("title", "").trim();
                        String message = a.optString("message", "").trim();
                        if (!version.isEmpty() && compareVersions(version, latest) > 0) latest = version;
                        if (title.isEmpty() && message.isEmpty()) continue;
                        if (version.equals(currentVersion)) currentIndex = i;
                        if (newestIndex < 0 || compareVersions(version, newest) > 0) {
                            newest = version;
                            newestIndex = i;
                        }
                        if (allBuilder.length() > 0) allBuilder.append("\n\n");
                        int startBold = allBuilder.length();
                        allBuilder.append(noteHeading(version, title));
                        allBuilder.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                                startBold, allBuilder.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        if (!message.isEmpty()) allBuilder.append("\n").append(message);
                    }
                    // Yüklü sürümün notu varsa o, yoksa en yeni sürümünki öne çıkar.
                    int headIndex = currentIndex >= 0 ? currentIndex : newestIndex;
                    if (headIndex >= 0) {
                        JSONObject h = announcements.getJSONObject(headIndex);
                        headVersion = noteHeading(h.optString("version", ""), h.optString("title", "").trim());
                        headBody = h.optString("message", "").trim();
                    } else {
                        headBody = context.getString(R.string.settings_changelog_not_found);
                    }
                    if (announcements.length() > 1 && allBuilder.length() > 0) all = allBuilder;
                } else {
                    JSONObject json = new JSONObject(responseStr);
                    latest = json.optString("version", currentVersion);
                    String changelog = json.optString("changelog", json.optString("message",
                            context.getString(R.string.settings_changelog_not_found)));
                    CharSequence parsed = parseMarkdown(changelog);
                    headBody = parsed != null ? parsed : changelog;
                }

                final String finalLatest = latest;
                final String finalHeadVersion = headVersion;
                final CharSequence finalHeadBody = headBody;
                final CharSequence finalAll = all;
                handler.post(() -> {
                    if (compareVersions(finalLatest, currentVersion) > 0) {
                        setStatus(context.getString(R.string.about_status_update, finalLatest),
                                R.color.statusInfo, true);
                    } else {
                        setStatus(R.string.about_status_up_to_date, R.color.statusSuccess, false);
                    }
                    if (notesVersion != null) {
                        notesVersion.setText(finalHeadVersion);
                        notesVersion.setVisibility(finalHeadVersion.isEmpty() ? View.GONE : View.VISIBLE);
                    }
                    if (notesBody != null) notesBody.setText(finalHeadBody);
                    allNotes = finalAll;
                    if (allNotesButton != null) {
                        allNotesButton.setVisibility(finalAll != null ? View.VISIBLE : View.GONE);
                    }
                });
            } catch (Exception e) {
                handler.post(() -> onAnnouncementFailed(
                        context.getString(R.string.settings_changelog_load_error, e.getMessage())));
                callback.log("fetchAnnouncement hatası: " + e.getMessage());
            }
        }, "about-announcement").start();
    }

    private void onAnnouncementFailed(String detail) {
        setStatus(R.string.about_status_failed, R.color.textMuted, false);
        if (notesBody != null) {
            notesBody.setText(detail);
            notesBody.setTextColor(UiStyles.color(context, R.color.textHint));
        }
    }

    // --- İzinler ---------------------------------------------------------------------------------

    private void buildPermissionsCard(LinearLayout card) {
        float d = context.getResources().getDisplayMetrics().density;
        card.addView(text(context.getString(R.string.settings_permissions_title),
                R.dimen.text_size_medium, R.color.textPrimary, true));
        card.addView(text(context.getString(R.string.settings_permissions_desc),
                R.dimen.text_size_small, R.color.textHint, false), wrapLp(Math.round(6 * d)));
        Button show = new Button(context);
        show.setAllCaps(false);
        show.setText(R.string.settings_permissions_show);
        UiStyles.styleOemButton(show, UiStyles.color(context, R.color.buttonCta));
        show.setOnClickListener(v -> PermissionProbeDialog.show(context));
        card.addView(show, wrapLp(Math.round(14 * d)));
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
        float d = context.getResources().getDisplayMetrics().density;

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        header.addView(text(context.getString(R.string.about_contributors_title),
                R.dimen.text_size_medium, R.color.textPrimary, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!contributorsFetching) {
            Button refresh = new Button(context);
            int fg = UiStyles.color(context, R.color.textPrimary);
            refresh.setBackgroundColor(Color.TRANSPARENT);
            refresh.setPadding(12, 12, 12, 12);
            refresh.setMinWidth(0);
            refresh.setMinimumWidth(0);
            UiStyles.setButtonIconOnlyTinted(refresh, R.drawable.ic_mdi_refresh, fg,
                    context.getString(R.string.about_contributors_refresh));
            refresh.setOnClickListener(v -> fetchContributors());
            header.addView(refresh);
        }
        card.addView(header);

        List<GithubContributors.Contributor> list =
                GithubContributors.parse(cache.getString(KEY_CONTRIBUTORS_JSON, null));
        if (list == null) {
            card.addView(text(context.getString(contributorsFetching
                            ? R.string.common_loading : R.string.about_contributors_offline),
                    R.dimen.text_size_small, R.color.textHint, false), wrapLp(Math.round(6 * d)));
        } else if (list.isEmpty()) {
            card.addView(text(context.getString(R.string.about_contributors_empty),
                    R.dimen.text_size_small, R.color.textHint, false), wrapLp(Math.round(6 * d)));
        } else {
            for (GithubContributors.Contributor c : list) {
                addContributorRow(card, c.getLogin(), c.getContributions());
            }
        }
    }

    /** Baş harfli yuvarlak rozet + ad + katkı sayısı (avatar indirmez: araç çoğu zaman çevrimdışı). */
    private void addContributorRow(LinearLayout card, String login, int contributions) {
        float d = context.getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);

        TextView badge = new TextView(context);
        String initial = login == null || login.isEmpty() ? "?" : login.substring(0, 1).toUpperCase(Locale.ROOT);
        badge.setText(initial);
        badge.setGravity(android.view.Gravity.CENTER);
        badge.setTextColor(Color.WHITE);
        UiStyles.setTextSize(badge, R.dimen.text_size_normal);
        UiStyles.setFontStyle(badge, android.graphics.Typeface.BOLD);
        UiStyles.applySolidRoundedBackgroundDp(badge, badgeColor(login), 999f);
        int size = Math.round(40 * d);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(size, size);
        badgeLp.setMarginEnd(Math.round(14 * d));
        row.addView(badge, badgeLp);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        info.addView(text(login, R.dimen.text_size_normal, R.color.textPrimary, false));
        info.addView(text(context.getResources().getQuantityString(R.plurals.about_contributions, contributions, contributions),
                R.dimen.text_size_small, R.color.textHint, false));
        row.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(12 * d);
        card.addView(row, lp);
    }

    /** Aynı ad hep aynı renk. */
    private int badgeColor(String login) {
        int[] palette = {R.color.accent, R.color.buttonSuccess, R.color.buttonGold, R.color.buttonDanger, R.color.buttonCta};
        int h = login != null ? login.hashCode() : 0;
        return UiStyles.color(context, palette[Math.floorMod(h, palette.length)]);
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

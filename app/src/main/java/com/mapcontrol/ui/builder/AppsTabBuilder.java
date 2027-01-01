package com.mapcontrol.ui.builder;
import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.AppCompatImageView;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;

import com.mapcontrol.util.ApkSessionInstaller;
import com.mapcontrol.util.AppPermissionManager;
import com.mapcontrol.util.SilentDexInstaller;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.mapcontrol.R;
import com.mapcontrol.api.CloudApi;
import com.mapcontrol.api.KadranInstallCheck;
import com.mapcontrol.ui.theme.UiStyles;
import com.mapcontrol.util.Ipv4Http;
import com.mapcontrol.util.NetworkWifiHelper;

public class AppsTabBuilder {

    private static final String SERVER_LIST_URL = CloudApi.API_ROOT + "/api/catalog";
    /** Üyelerin önerdiği public liste (hesapsız, aynı biçim). */
    private static final String PUBLIC_LIST_URL = CloudApi.API_ROOT + "/api/public/apks";
    /** Kurulum sonuc vermezse kameralar bu sure sonunda geri acilir (onay ekrani icin genis). */
    private static final long SELF_INSTALL_AUTO_RESUME_MS = 120_000L;
    private static final long SERVER_RETRY_INITIAL_MS = 2_000L;
    private static final long SERVER_RETRY_MAX_MS = 15_000L;
    public interface AppsCallback {
        boolean isSystemOrPrivApp(ApplicationInfo appInfo);

        boolean isSystemOrPrivApp(String packageName);

        void log(String message);
    }

    /** The assistant shares the store's catalogue, cache, companion checks and installer.
     * Only one install is started at a time. No tab views are built for the catalogue here. */
    public interface SetupListener {
        void onCatalog(List<String> packages);
        void onCatalogError();
        void onTransfer(String packageName, CharSequence status, boolean busy, boolean installed);
    }

    private SetupListener setupListener;
    private String setupSessionPackage;
    private int setupSessionQueue;

    public void setSetupListener(SetupListener listener) {
        setupListener = listener;
        if (listener == null) {
            serverLoadGeneration++;
            cancelServerAutoRetry();
        }
    }

    public String setupAppName(String pkg) {
        CatalogApp app = catalogApps.get(pkg);
        return app == null || app.displayName.isEmpty() ? pkg : app.displayName;
    }

    public void installForSetup(String pkg) {
        CatalogApp app = catalogApps.get(pkg);
        if (app == null || setupListener == null || hasActiveTransfer()
                || context.getPackageName().equals(pkg) || isPackageInstalled(pkg)) return;
        requestInstallChecked(pkg, setupAppName(pkg), app.downloadUrl, readyCachedApk(pkg));
    }

    public void onSetupSessionResult(boolean success) {
        if (setupSessionPackage == null) return;
        String pkg = setupSessionPackage;
        setupSessionPackage = null;
        boolean installed = success && isPackageInstalled(pkg);
        if (!installed) abandonInstallQueue(setupSessionQueue);
        finishSetupTransfer(pkg, installed);
        if (installed && setupSessionQueue != 0) advanceInstallQueue(setupSessionQueue);
    }

    private void finishSetupTransfer(String pkg, boolean installed) {
        if (setupListener == null || pkg == null) return;
        downloadProgress.remove(pkg);
        setupListener.onTransfer(pkg, "", false, installed);
    }

    private final Context context;
    private final Activity activity;
    private final AppsCallback callback;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout tabContent;
    private LinearLayout appsListContainer;
    private boolean isLocalMode = false; // false = Sunucu, true = Yerel
    /**
     * Sunucu modunda hangi liste: false = bizim katalog ({@code /api/catalog}), true = public liste
     * ({@code /api/public/apks}). İkisi de hesapsızdır (telefon eşleşmesi gerekmez) ve yanıt biçimi aynıdır.
     */
    private boolean publicListMode = false;

    private static final int VIEW_STORE = 0;
    private static final int VIEW_COMMUNITY = 1;
    private static final int VIEW_INSTALLED = 2;
    private static final int[] VIEW_LABELS = {
            R.string.apps_tab_store, R.string.apps_tab_community, R.string.apps_tab_installed};
    private static final int[] VIEW_ICONS = {
            R.drawable.ic_mdi_package_variant, R.drawable.ic_mdi_web, R.drawable.ic_mdi_cellphone};
    private final Button[] viewTabs = new Button[3];
    /** Açık "İndirilen Dosyalar" diyaloğu; yenilemeden önce kapatılır (üst üste binmeyi önler). */
    private AlertDialog downloadedFilesDialog;

    private boolean tabVisible;
    private boolean watchingRemovals;
    /** Kaldırma uzun sürebilir (Kadran önce aracı temizler): liste, paket gerçekten silinince yenilenir. */
    private final BroadcastReceiver packageRemoved = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            if (isLocalMode) loadLocalApps(); else loadAppsFromServer();
        }
    };
    private boolean serverLoadNeedsRetry;
    private long serverRetryDelayMs = SERVER_RETRY_INITIAL_MS;
    private int serverLoadGeneration;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean networkCallbackRegistered;

    /** Sunucu listesi yeniden çizilse de indirme yüzdesi ve kurulum yazısı kaybolmasın. */
    private final Map<String, DownloadProgress> downloadProgress = new HashMap<>();
    private final Map<String, AppRow> appRows = new HashMap<>();
    private JSONArray lastServerList;
    private JSONArray lastServerGroups;
    private final Map<String, CatalogApp> catalogApps = new LinkedHashMap<>();
    private final Map<String, CatalogGroup> catalogGroups = new LinkedHashMap<>();
    private final ArrayDeque<InstallJob> installQueue = new ArrayDeque<>();
    private int installQueueGeneration;
    private boolean serverListBound;
    private int downloadGenerationSeq;

    private static final class DownloadProgress {
        static final int DOWNLOADING = 1;
        static final int INSTALLING = 2;
        static final int FAILED = 3;

        int generation;
        int phase;
        int percent = -1;
        long bytes;
        String displayName;
        String downloadUrl;
    }

    private static final class AppRow {
        final Button button;
        final TextView status;
        final String displayName;

        AppRow(Button button, TextView status, String displayName) {
            this.button = button;
            this.status = status;
            this.displayName = displayName;
        }
    }

    private static final class CatalogGroup {
        final String title;
        final String warning;

        CatalogGroup(String title, String warning) {
            this.title = title != null ? title : "";
            this.warning = warning != null ? warning : "";
        }
    }

    private static final class CatalogApp {
        final String packageName;
        final String displayName;
        final String downloadUrl;
        final String groupId;
        final List<String> requires;

        CatalogApp(String packageName, String displayName, String downloadUrl,
                   String groupId, List<String> requires) {
            this.packageName = packageName;
            this.displayName = displayName;
            this.downloadUrl = downloadUrl;
            this.groupId = groupId;
            this.requires = requires;
        }

        static CatalogApp from(JSONObject appObj) {
            String groupId = appObj.optString("group", "").trim();
            List<String> requires = new ArrayList<>();
            JSONArray array = appObj.optJSONArray("requires");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    String req = array.optString(i, "").trim();
                    if (!req.isEmpty()) requires.add(req);
                }
            }
            return new CatalogApp(
                    appObj.optString("packageName", "").trim(),
                    appObj.optString("displayName", ""),
                    appObj.optString("downloadUrl", ""),
                    groupId,
                    requires);
        }
    }

    private static final class InstallJob {
        final String packageName;
        final String displayName;
        final String downloadUrl;
        final File readyFile;

        InstallJob(String packageName, String displayName, String downloadUrl, File readyFile) {
            this.packageName = packageName;
            this.displayName = displayName;
            this.downloadUrl = downloadUrl;
            this.readyFile = readyFile;
        }
    }

    private final Runnable serverRetryRunnable = () -> {
        if (!isLocalMode && serverLoadNeedsRetry) {
            loadAppsFromServerInternal(false);
        }
    };

    public AppsTabBuilder(Context context, AppsCallback callback) {
        this.context = context;
        this.activity = (context instanceof Activity) ? (Activity) context : null;
        this.callback = callback;
        build();
    }

    public LinearLayout build() {
        appRows.clear();
        serverListBound = false;
        tabContent = new LinearLayout(context);
        tabContent.setOrientation(LinearLayout.VERTICAL);
        int margin = UiStyles.dimenPx(context, R.dimen.oem_card_margin);
        tabContent.setPadding(margin, margin, margin, margin);
        tabContent.setBackgroundColor(UiStyles.color(context, R.color.transparent));

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int inner = UiStyles.dimenPx(context, R.dimen.oem_card_inner_padding);
        card.setPadding(inner, inner, inner, inner);
        UiStyles.setGlassCardBackground(card);

        LinearLayout.LayoutParams headerParams = new LinearLayout.LayoutParams(-1, -2);
        headerParams.bottomMargin = UiStyles.dimenPx(context, R.dimen.spacing_medium);
        card.addView(buildPageHeader(context), headerParams);

        ScrollView appsListScrollView = new ScrollView(context);
        appsListScrollView.setBackgroundColor(UiStyles.color(context, R.color.transparent));
        appsListScrollView.setPadding(0, 0, 0, 0);

        appsListContainer = new LinearLayout(context);
        appsListContainer.setOrientation(LinearLayout.VERTICAL);
        appsListScrollView.addView(appsListContainer);

        LinearLayout.LayoutParams appsListParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 1f);
        card.addView(appsListScrollView, appsListParams);

        tabContent.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 1f));

        if (!isLocalMode && lastServerList != null) {
            displayAppsList(lastServerList);
        }

        return tabContent;
    }

    public LinearLayout getTabContent() {
        return tabContent;
    }

    /** Solda Mağaza / Topluluk / Kurulu sekmeleri, sağda yenile, indirilenler ve silme işleri. */
    private LinearLayout buildPageHeader(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);

        LinearLayout track = new LinearLayout(ctx);
        track.setOrientation(LinearLayout.HORIZONTAL);
        int trackPad = Math.round(4 * d);
        track.setPadding(trackPad, trackPad, trackPad, trackPad);
        UiStyles.applySolidRoundedBackgroundDp(track, UiStyles.color(ctx, R.color.segmentTrackFill), 14f);
        for (int i = 0; i < VIEW_LABELS.length; i++) {
            final int view = i;
            Button tab = new Button(ctx);
            tab.setAllCaps(false);
            tab.setText(VIEW_LABELS[i]);
            UiStyles.setTextSize(tab, R.dimen.text_size_normal);
            tab.setMinWidth(0);
            tab.setMinimumWidth(0);
            tab.setMinHeight(Math.round(48 * d));
            tab.setMinimumHeight(Math.round(48 * d));
            tab.setStateListAnimator(null);
            tab.setPadding(Math.round(18 * d), 0, Math.round(18 * d), 0);
            tab.setOnClickListener(v -> selectView(view));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(trackPad);
            track.addView(tab, lp);
            viewTabs[i] = tab;
        }
        header.addView(track, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        updateViewTabs();

        header.addView(new android.view.View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));

        Button btnRefresh = headerIconButton(ctx, R.drawable.ic_mdi_refresh, R.string.apps_cd_refresh_list);
        btnRefresh.setOnClickListener(v -> {
            if (isLocalMode) {
                loadLocalApps();
            } else {
                loadAppsFromServer();
            }
        });
        header.addView(btnRefresh);

        // İndirilenler ve silme işleri her zaman görünür (menüde gizli kalmasın). Geniş ekranda aynı satırda,
        // dar ekranda (dikey) altta ikinci satırda sağa yaslı.
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.END);
        int primary = UiStyles.color(ctx, R.color.textPrimary);
        int destructive = UiStyles.color(ctx, R.color.textDestructive);
        actions.addView(pageActionButton(ctx, R.string.apps_cd_downloads, R.drawable.ic_mdi_folder, primary,
                v -> showDownloadedFiles()));
        actions.addView(pageActionButton(ctx, R.string.apps_delete_ops, R.drawable.ic_mdi_delete, destructive,
                v -> performReset()));
        actions.addView(pageActionButton(ctx, R.string.apps_delete_self, R.drawable.ic_mdi_delete, destructive,
                v -> confirmDeleteSelf()));

        float contentDp = estimatedContentWidthPx() / d;
        if (contentDp >= SINGLE_ROW_HEADER_DP) {
            header.addView(actions);
            return header;
        }
        LinearLayout column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(header, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams actionsLp = new LinearLayout.LayoutParams(-1, -2);
        actionsLp.topMargin = Math.round(4 * d);
        column.addView(actions, actionsLp);
        return column;
    }

    /** Sekmeler + yenile + üç işlem düğmesi bu genişliğe (dp) sığıyorsa tek satır. */
    private static final float SINGLE_ROW_HEADER_DP = 1150f;

    private static Button pageActionButton(Context ctx, int label, int icon, int color,
                                           android.view.View.OnClickListener onClick) {
        Button b = new Button(ctx);
        b.setAllCaps(false);
        b.setText(label);
        UiStyles.setTextSize(b, R.dimen.text_size_normal);
        b.setTextColor(color);
        b.setBackgroundColor(UiStyles.color(ctx, R.color.transparent));
        b.setPadding(16, 12, 16, 12);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        UiStyles.setButtonStartIconTinted(b, icon, color, UiStyles.dimenPx(ctx, R.dimen.spacing_small));
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(4);
        b.setLayoutParams(lp);
        return b;
    }

    private static Button headerIconButton(Context ctx, int iconRes, int contentDescription) {
        Button b = new Button(ctx);
        int fg = UiStyles.color(ctx, R.color.textPrimary);
        b.setTextColor(fg);
        b.setBackgroundColor(UiStyles.color(ctx, R.color.transparent));
        b.setPadding(12, 12, 12, 12);
        UiStyles.setTextSize(b, R.dimen.text_size_large);
        UiStyles.setButtonIconOnlyTinted(b, iconRes, fg, ctx.getString(contentDescription));
        return b;
    }

    private int currentView() {
        if (isLocalMode) return VIEW_INSTALLED;
        return publicListMode ? VIEW_COMMUNITY : VIEW_STORE;
    }

    private void selectView(int view) {
        if (view == currentView()) return;
        isLocalMode = view == VIEW_INSTALLED;
        if (!isLocalMode) {
            boolean wantPublic = view == VIEW_COMMUNITY;
            if (wantPublic != publicListMode) {
                publicListMode = wantPublic;
                // Önbellekteki liste diğer kaynaktan; yeniden çizimde gösterilmesin.
                lastServerList = null;
                lastServerGroups = null;
            }
        }
        updateViewTabs();
        if (isLocalMode) {
            cancelServerAutoRetry();
            loadLocalApps();
        } else {
            loadAppsFromServer();
        }
    }

    private void updateViewTabs() {
        int selected = currentView();
        int gap = UiStyles.dimenPx(context, R.dimen.spacing_small);
        for (int i = 0; i < viewTabs.length; i++) {
            Button tab = viewTabs[i];
            if (tab == null) continue;
            boolean on = i == selected;
            if (on) {
                UiStyles.applySolidRoundedBackgroundDp(tab, UiStyles.color(context, R.color.segmentThumbFill), 10f);
            } else {
                tab.setBackgroundColor(UiStyles.color(context, R.color.transparent));
            }
            int fg = UiStyles.color(context, on ? R.color.textPrimary : R.color.textMuted);
            tab.setTextColor(fg);
            UiStyles.setFontStyle(tab, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            UiStyles.setButtonStartIconTinted(tab, VIEW_ICONS[i], fg, gap);
        }
    }

    private void confirmDeleteSelf() {
        new AlertDialog.Builder(context)
                .setTitle(R.string.apps_delete_self)
                .setMessage(R.string.apps_dialog_reset_confirm_self)
                .setPositiveButton(R.string.dialog_delete, (d, which) -> deleteSelfApp())
                .setNegativeButton(R.string.wifi_cancel, null)
                .show();
    }

    // ============================================================
    //  Kart ızgarası (yatay, dikey ve birleşik ekranlarda aynı kart)
    // ============================================================

    /** Kart başına en az bu kadar dp: 1920x720'de 3 (adlar kesilmesin), dikey ekranda 2 sütun civarı. */
    private static final float MIN_CARD_WIDTH_DP = 400f;
    private static final int MAX_COLUMNS = 4;

    private int gridColumns() {
        float density = context.getResources().getDisplayMetrics().density;
        int widthPx = appsListContainer != null ? appsListContainer.getWidth() : 0;
        if (widthPx <= 0) {
            widthPx = estimatedContentWidthPx();
        }
        int cols = (int) (widthPx / density / MIN_CARD_WIDTH_DP);
        return Math.max(1, Math.min(MAX_COLUMNS, cols));
    }

    /** Henüz ölçülmemişken içerik genişliği: yatayda sol şerit ekranın ~%30'u, dikeyde menü altta (tam genişlik). */
    private int estimatedContentWidthPx() {
        android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
        boolean landscape = dm.widthPixels > dm.heightPixels;
        return Math.round(dm.widthPixels * (landscape ? 0.7f : 0.94f));
    }

    /** Kartları satırlara dizer; satırdaki kartlar aynı yükseklikte olur. */
    private final class CardGrid {
        private final LinearLayout parent;
        private final int columns;
        private final int gap;
        private LinearLayout row;
        private int count;

        CardGrid(LinearLayout parent) {
            this.parent = parent;
            this.columns = gridColumns();
            this.gap = UiStyles.dimenPx(context, R.dimen.oem_card_margin);
        }

        void add(android.view.View card) {
            if (row == null || count % columns == 0) {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rowLp.bottomMargin = gap;
                parent.addView(row, rowLp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (count % columns != 0) lp.setMarginStart(gap);
            row.addView(card, lp);
            count++;
        }

        /** Son satırı boş hücrelerle doldurur ki kartlar genişlemesin. */
        void finish() {
            while (row != null && count % columns != 0) {
                // MATCH_PARENT şart: satırda sabit boylu bir çocuk olursa LinearLayout MATCH_PARENT kartların
                // boyunu saymaz ve eksik son satır 1 piksele çöker.
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
                lp.setMarginStart(gap);
                row.addView(new android.view.View(context), lp);
                count++;
            }
        }
    }

    /** Kartın ana düğmesinin yanındaki görünür ikincil işlem (İzinler, Kaldır, Aç). */
    private static final class CardAction {
        final int label;
        final int icon;
        final boolean destructive;
        final Runnable run;

        CardAction(int label, int icon, boolean destructive, Runnable run) {
            this.label = label;
            this.icon = icon;
            this.destructive = destructive;
            this.run = run;
        }
    }

    private static final class AppCard {
        LinearLayout root;
        TextView status;
        Button action;
    }

    /**
     * Ortak kart: üstte ikon + ad + durum, altta açıklama/uyarı, en altta ana düğme ve yanında görünür ikincil
     * işlemler (menüde gizlenmez). Durum yazısı ve ana düğme çağıran tarafından doldurulur.
     */
    private AppCard newAppCard(android.graphics.drawable.Drawable icon, String name,
                               String description, String warning, List<CardAction> extras) {
        float d = context.getResources().getDisplayMetrics().density;
        AppCard c = new AppCard();
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * d);
        card.setPadding(pad, pad, pad, pad);
        UiStyles.applySolidRoundedBackgroundDp(card, UiStyles.color(context, R.color.surfaceCardInner), 16f);
        card.setElevation(2f);

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);

        ImageView iconView = new ImageView(context);
        if (icon != null) {
            iconView.setImageDrawable(icon);
        } else {
            iconView.setImageResource(android.R.drawable.sym_def_app_icon);
        }
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int iconPx = Math.round(44 * d);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        iconLp.setMarginEnd(Math.round(12 * d));
        top.addView(iconView, iconLp);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView nameText = new TextView(context);
        nameText.setText(name);
        nameText.setMaxLines(1);
        nameText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameText.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(nameText, R.dimen.text_size_medium);
        UiStyles.setFontStyle(nameText, android.graphics.Typeface.BOLD);
        info.addView(nameText);
        c.status = new TextView(context);
        c.status.setMaxLines(1);
        c.status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        UiStyles.setTextSize(c.status, R.dimen.text_size_small);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = Math.round(2 * d);
        info.addView(c.status, statusLp);
        top.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(top);

        if (description != null && !description.isEmpty() && !"null".equals(description)) {
            TextView descText = new TextView(context);
            descText.setText(description);
            descText.setMaxLines(2);
            descText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            descText.setTextColor(UiStyles.color(context, R.color.textMuted));
            UiStyles.setTextSize(descText, R.dimen.text_size_small);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(10 * d);
            card.addView(descText, lp);
        }
        if (warning != null) {
            TextView warnText = new TextView(context);
            warnText.setText(warning);
            warnText.setTextColor(UiStyles.color(context, R.color.statusWarning));
            UiStyles.setTextSize(warnText, R.dimen.text_size_small);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(4 * d);
            card.addView(warnText, lp);
        }

        // Satırdaki kartlar eşit boyda; düğmeler aynı hizada en altta dursun.
        card.addView(new android.view.View(context), new LinearLayout.LayoutParams(1, 0, 1f));

        c.action = new Button(context);
        UiStyles.setTextSize(c.action, R.dimen.text_size_normal);
        UiStyles.setFontStyle(c.action, android.graphics.Typeface.BOLD);
        c.action.setMinHeight(Math.round(48 * d));
        c.action.setMinimumHeight(Math.round(48 * d));
        LinearLayout bottom = new LinearLayout(context);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(android.view.Gravity.CENTER_VERTICAL);
        bottom.addView(c.action, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (extras != null) {
            for (CardAction extra : extras) {
                int color = UiStyles.color(context, extra.destructive ? R.color.textDestructive : R.color.textPrimary);
                Button b = pageActionButton(context, extra.label, extra.icon, color, v -> extra.run.run());
                ((LinearLayout.LayoutParams) b.getLayoutParams()).setMarginStart(Math.round(8 * d));
                bottom.addView(b);
            }
        }
        LinearLayout.LayoutParams bottomLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bottomLp.topMargin = Math.round(14 * d);
        card.addView(bottom, bottomLp);

        c.root = card;
        return c;
    }

    private void addSectionTitle(LinearLayout parent, CharSequence text) {
        TextView title = new TextView(context);
        title.setText(text);
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(title, R.dimen.text_size_normal);
        UiStyles.setFontStyle(title, android.graphics.Typeface.BOLD);
        int v = UiStyles.dimenPx(context, R.dimen.spacing_small);
        title.setPadding(Math.round(4 * context.getResources().getDisplayMetrics().density), v, 0, v);
        parent.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    // ============================================================
    //  App operations (physically moved from MainActivity)
    // ============================================================

    public void loadLocalApps() {
        if (appsListContainer == null) return;

        new Thread(() -> {
            try {
                handler.post(() -> {
                    appsListContainer.removeAllViews();
                    TextView loadingText = new TextView(context);
                    loadingText.setText(R.string.common_loading);
                    loadingText.setTextColor(UiStyles.color(context, R.color.textLoading));
                    UiStyles.setTextSize(loadingText, R.dimen.text_size_small);
                    loadingText.setPadding(8, 8, 8, 8);
                    appsListContainer.addView(loadingText);
                });

                List<PackageInfo> user0Apps = getLocalApps();

                handler.post(() -> {
                    appsListContainer.removeAllViews();
                    displayLocalAppsList(user0Apps);
                });

                callback.log("" + user0Apps.size() + " yerel uygulama yüklendi");
            } catch (Exception e) {
                handler.post(() -> {
                    appsListContainer.removeAllViews();
                    TextView errorText = new TextView(context);
                    errorText.setText(context.getString(R.string.common_error_prefix, e.getMessage()));
                    errorText.setTextColor(UiStyles.color(context, R.color.statusErrorBright));
                    UiStyles.setTextSize(errorText, R.dimen.text_size_small);
                    errorText.setPadding(8, 8, 8, 8);
                    appsListContainer.addView(errorText);
                });
                callback.log("Yerel uygulama listesi yükleme hatası: " + e.getMessage());
            }
        }).start();
    }

    private List<PackageInfo> getLocalApps() {
        PackageManager pm = context.getPackageManager();
        List<PackageInfo> user0Apps = new ArrayList<>();
        for (PackageInfo pkgInfo : pm.getInstalledPackages(0)) {
            try {
                String packageName = pkgInfo.packageName;
                if (packageName.equals("com.mapcontrol")) continue;

                ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
                if (callback.isSystemOrPrivApp(appInfo)) continue;

                if (appInfo.uid / 100000 == 0 && pm.getLaunchIntentForPackage(packageName) != null) {
                    user0Apps.add(pkgInfo);
                }
            } catch (Exception ignored) {
            }
        }
        return user0Apps;
    }

    private void displayLocalAppsList(List<PackageInfo> packages) {
        if (appsListContainer == null) return;
        serverListBound = false;
        appRows.clear();

        try {
            PackageManager pm = context.getPackageManager();

            CardGrid grid = new CardGrid(appsListContainer);
            for (PackageInfo pkgInfo : packages) {
                String packageName = pkgInfo.packageName;
                String currentVersion = pkgInfo.versionName != null ? pkgInfo.versionName : "0";

                String displayName = packageName;
                try {
                    ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
                    CharSequence label = pm.getApplicationLabel(appInfo);
                    if (label != null) displayName = label.toString();
                } catch (Exception ignored) {
                }
                android.graphics.drawable.Drawable icon = null;
                try {
                    icon = pm.getApplicationIcon(packageName);
                } catch (Exception ignored) {
                }

                final String finalPackageName = packageName;
                final String finalDisplayName = displayName;

                List<CardAction> extras = new ArrayList<>();
                extras.add(new CardAction(R.string.apps_menu_permissions, R.drawable.ic_mdi_shield_car, false,
                        () -> showPermissionsDialog(finalPackageName, finalDisplayName)));
                extras.add(new CardAction(R.string.apps_menu_remove, R.drawable.ic_mdi_delete, true,
                        () -> uninstallApp(finalPackageName, finalDisplayName)));

                AppCard c = newAppCard(icon, finalDisplayName, null, null, extras);
                c.status.setText(context.getString(R.string.apps_status_installed, plainVersion(currentVersion)));
                c.status.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));

                c.action.setText(R.string.apps_action_open);
                UiStyles.styleOemButton(c.action, UiStyles.color(context, R.color.buttonCta));
                c.action.setOnClickListener(v -> {
                    try {
                        Intent launchIntent = pm.getLaunchIntentForPackage(finalPackageName);
                        if (launchIntent != null && activity != null) {
                            activity.startActivity(launchIntent);
                            callback.log(finalDisplayName + " açıldı");
                        } else {
                            Toast.makeText(context, R.string.apps_open_failed, Toast.LENGTH_SHORT).show();
                        }
                    } catch (Exception e) {
                        callback.log("Uygulama açma hatası: " + e.getMessage());
                        Toast.makeText(context, context.getString(R.string.common_error_prefix, e.getMessage()), Toast.LENGTH_SHORT).show();
                    }
                });
                grid.add(c.root);
            }
            grid.finish();

            if (packages.isEmpty()) {
                float d = context.getResources().getDisplayMetrics().density;
                LinearLayout emptyCard = new LinearLayout(context);
                emptyCard.setOrientation(LinearLayout.VERTICAL);
                emptyCard.setGravity(android.view.Gravity.CENTER);
                emptyCard.setPadding(32, 48, 32, 48);

                AppCompatImageView emptyIcon = new AppCompatImageView(context);
                emptyIcon.setImageResource(R.drawable.ic_mdi_package_variant);
                emptyIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int iconPx = Math.round(56 * d);
                emptyIcon.setLayoutParams(new LinearLayout.LayoutParams(iconPx, iconPx));
                emptyIcon.setImageTintList(ColorStateList.valueOf(UiStyles.color(context, R.color.textMuted)));
                emptyCard.addView(emptyIcon);

                TextView emptyText = new TextView(context);
                emptyText.setText(R.string.apps_local_empty);
                emptyText.setTextColor(UiStyles.color(context, R.color.textMuted));
                UiStyles.setTextSize(emptyText, R.dimen.text_size_normal);
                emptyText.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                etLp.topMargin = Math.round(16 * d);
                emptyCard.addView(emptyText, etLp);

                appsListContainer.addView(emptyCard);
            }
        } catch (Exception e) {
            callback.log("Yerel uygulama listesi gösterim hatası: " + e.getMessage());
        }
    }

    /** Sol menüden Uygulama Yönetimi sekmesi görünür olduğunda. */
    public void onTabVisible() {
        tabVisible = true;
        registerNetworkCallback();
        if (!watchingRemovals) {
            IntentFilter removed = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
            removed.addDataScheme("package");
            context.registerReceiver(packageRemoved, removed);
            watchingRemovals = true;
        }
        for (String packageName : new ArrayList<>(downloadProgress.keySet())) {
            refreshRow(packageName);
        }
        if (!isLocalMode && serverLoadNeedsRetry) {
            loadAppsFromServer();
        }
    }

    /** Kurulum oturumu başarısız olunca "Kuruluyor" yazısını yerel dosya veya indirme durumuna çevirir. */
    public void clearInstallingProgress() {
        Runnable clear = () -> {
            ArrayList<String> packages = new ArrayList<>();
            for (Map.Entry<String, DownloadProgress> entry : downloadProgress.entrySet()) {
                if (entry.getValue().phase == DownloadProgress.INSTALLING) {
                    packages.add(entry.getKey());
                }
            }
            for (String packageName : packages) {
                releaseInstallUi(packageName);
            }
        };
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            clear.run();
        } else {
            handler.post(clear);
        }
    }

    public void onTabHidden() {
        tabVisible = false;
        unregisterNetworkCallback();
        if (watchingRemovals) {
            context.unregisterReceiver(packageRemoved);
            watchingRemovals = false;
        }
        cancelServerAutoRetry();
    }

    public void loadAppsFromServer() {
        serverRetryDelayMs = SERVER_RETRY_INITIAL_MS;
        cancelServerAutoRetry();
        loadAppsFromServerInternal(true);
    }

    private void loadAppsFromServerInternal(boolean userInitiated) {
        if (appsListContainer == null || isLocalMode) return;

        final int generation = ++serverLoadGeneration;
        if (userInitiated) {
            serverLoadNeedsRetry = false;
        }

        new Thread(() -> {
            try {
                handler.post(() -> {
                    if (generation != serverLoadGeneration) return;
                    if (setupListener == null) showServerLoadingState(serverLoadNeedsRetry);
                });

                URL url = new URL(publicListMode ? PUBLIC_LIST_URL : SERVER_LIST_URL);
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);

                int responseCode = connection.getResponseCode();
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    InputStream inputStream = connection.getInputStream();
                    BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream));
                    StringBuilder response = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) response.append(line);
                    reader.close();
                    inputStream.close();

                    JSONObject jsonObject = new JSONObject(response.toString());
                    JSONArray listArray = jsonObject.getJSONArray("list");
                    JSONArray groupsArray = jsonObject.optJSONArray("groups");

                    handler.post(() -> {
                        if (generation != serverLoadGeneration) return;
                        serverLoadNeedsRetry = false;
                        cancelServerAutoRetry();
                        lastServerList = listArray;
                        lastServerGroups = groupsArray;
                        if (setupListener != null) {
                            rebuildCatalog(listArray);
                            List<String> packages = new ArrayList<>();
                            for (CatalogApp app : catalogApps.values()) {
                                if (!app.packageName.equals(context.getPackageName()) && !app.downloadUrl.isEmpty()) {
                                    packages.add(app.packageName);
                                }
                            }
                            setupListener.onCatalog(packages);
                        } else {
                            appsListContainer.removeAllViews();
                            displayAppsList(listArray);
                        }
                    });

                    callback.log("" + listArray.length() + " uygulama yüklendi");
                } else {
                    handler.post(() -> {
                        if (generation != serverLoadGeneration) return;
                        onServerLoadFailed("HTTP " + responseCode);
                    });
                    callback.log("HTTP hatası: " + responseCode);
                }
                connection.disconnect();
            } catch (Exception e) {
                handler.post(() -> {
                    if (generation != serverLoadGeneration) return;
                    onServerLoadFailed(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                });
                callback.log("Uygulama listesi yükleme hatası: " + e.getMessage());
            }
        }).start();
    }

    private void showServerLoadingState(boolean reconnecting) {
        if (serverListBound && hasActiveTransfer()) {
            return;
        }
        serverListBound = false;
        appRows.clear();
        appsListContainer.removeAllViews();
        TextView loadingText = new TextView(context);
        loadingText.setText(reconnecting ? R.string.apps_server_reconnecting : R.string.common_loading);
        loadingText.setTextColor(UiStyles.color(context, reconnecting ? R.color.textSecondaryCool : R.color.textLoading));
        UiStyles.setTextSize(loadingText, R.dimen.text_size_small);
        loadingText.setPadding(8, 8, 8, 8);
        appsListContainer.addView(loadingText);
    }

    private void onServerLoadFailed(String detail) {
        if (setupListener != null) {
            setupListener.onCatalogError();
            return;
        }
        serverLoadNeedsRetry = true;
        showServerLoadingState(true);
        callback.log("Sunucu listesi yeniden denenecek: " + detail);
        scheduleServerAutoRetry();
    }

    private void scheduleServerAutoRetry() {
        if (isLocalMode) return;
        handler.removeCallbacks(serverRetryRunnable);
        handler.postDelayed(serverRetryRunnable, serverRetryDelayMs);
        serverRetryDelayMs = Math.min(serverRetryDelayMs * 2, SERVER_RETRY_MAX_MS);
    }

    private void cancelServerAutoRetry() {
        handler.removeCallbacks(serverRetryRunnable);
        serverRetryDelayMs = SERVER_RETRY_INITIAL_MS;
    }

    private void registerNetworkCallback() {
        if (networkCallbackRegistered) return;
        connectivityManager = (ConnectivityManager) context.getApplicationContext()
                .getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager == null) return;

        if (networkCallback == null) {
            networkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    if (!tabVisible || isLocalMode || !serverLoadNeedsRetry) return;
                    if (!NetworkWifiHelper.isWifiConnectedWithInternet(context)) return;
                    handler.post(() -> {
                        serverRetryDelayMs = SERVER_RETRY_INITIAL_MS;
                        cancelServerAutoRetry();
                        loadAppsFromServerInternal(false);
                    });
                }
            };
        }

        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                connectivityManager.registerDefaultNetworkCallback(networkCallback);
            } else {
                connectivityManager.registerNetworkCallback(request, networkCallback);
            }
            networkCallbackRegistered = true;
        } catch (Exception e) {
            callback.log("Ağ dinleyicisi kaydı başarısız: " + e.getMessage());
        }
    }

    private void unregisterNetworkCallback() {
        if (!networkCallbackRegistered || connectivityManager == null || networkCallback == null) return;
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        } catch (Exception ignored) {
        }
        networkCallbackRegistered = false;
    }

    private void displayAppsList(JSONArray listArray) {
        if (appsListContainer == null || listArray == null) return;
        serverListBound = true;
        appRows.clear();

        try {
            PackageManager pm = context.getPackageManager();
            rebuildCatalog(listArray);
            if (publicListMode) {
                addPublicListNotice();
            }

            // Güncellemesi olanlar en üstte; aşağıda tekrar gösterilmez (satır kaydı paket başına tek).
            Set<String> updatable = new HashSet<>();
            for (int i = 0; i < listArray.length(); i++) {
                JSONObject appObj = listArray.getJSONObject(i);
                if (hasUpdate(appObj, pm)) {
                    updatable.add(appObj.getString("packageName"));
                }
            }
            if (!updatable.isEmpty()) {
                addSectionTitle(appsListContainer, context.getString(R.string.apps_section_updates, updatable.size()));
                CardGrid updates = new CardGrid(appsListContainer);
                for (int i = 0; i < listArray.length(); i++) {
                    JSONObject appObj = listArray.getJSONObject(i);
                    if (updatable.contains(appObj.getString("packageName"))) {
                        updates.add(buildServerAppCard(appObj, pm));
                    }
                }
                updates.finish();
                if (updatable.size() < listArray.length()) {
                    addSectionTitle(appsListContainer, context.getString(R.string.apps_section_all));
                }
            }

            CardGrid grid = new CardGrid(appsListContainer);
            Set<String> renderedGroups = new HashSet<>();
            for (int i = 0; i < listArray.length(); i++) {
                JSONObject appObj = listArray.getJSONObject(i);
                String groupId = appObj.optString("group", "").trim();
                if (!groupId.isEmpty()) {
                    if (renderedGroups.add(groupId)) {
                        grid.finish();
                        addGroupSection(groupId, listArray, pm, updatable);
                        grid = new CardGrid(appsListContainer);
                    }
                    continue;
                }
                if (updatable.contains(appObj.getString("packageName"))) continue;
                grid.add(buildServerAppCard(appObj, pm));
            }
            grid.finish();

            if (listArray.length() == 0) {
                float d = context.getResources().getDisplayMetrics().density;
                LinearLayout emptyCard = new LinearLayout(context);
                emptyCard.setOrientation(LinearLayout.VERTICAL);
                emptyCard.setGravity(android.view.Gravity.CENTER);
                emptyCard.setPadding(32, 48, 32, 48);
                AppCompatImageView emptyIcon = new AppCompatImageView(context);
                emptyIcon.setImageResource(R.drawable.ic_mdi_package_variant);
                emptyIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int iconPx = Math.round(56 * d);
                emptyIcon.setLayoutParams(new LinearLayout.LayoutParams(iconPx, iconPx));
                emptyIcon.setImageTintList(ColorStateList.valueOf(UiStyles.color(context, R.color.textMuted)));
                emptyCard.addView(emptyIcon);
                TextView emptyText = new TextView(context);
                emptyText.setText(R.string.apps_remote_empty);
                emptyText.setTextColor(UiStyles.color(context, R.color.textMuted));
                UiStyles.setTextSize(emptyText, R.dimen.text_size_normal);
                emptyText.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                etLp.topMargin = Math.round(16 * d);
                emptyCard.addView(emptyText, etLp);
                appsListContainer.addView(emptyCard);
            }
        } catch (Exception e) {
            callback.log("Uygulama listesi gösterim hatası: " + e.getMessage());
        }
    }

    /** Metin zaten "v%s" diye yazar; "v0.1.0" gibi sürüm adları "vv0.1.0" olmasın. */
    private static String plainVersion(String version) {
        if (version == null) return "?";
        return version.startsWith("v") || version.startsWith("V") ? version.substring(1) : version;
    }

    /** Kurulu ve sunucudaki sürümden farklı. */
    private static boolean hasUpdate(JSONObject appObj, PackageManager pm) {
        try {
            PackageInfo info = pm.getPackageInfo(appObj.getString("packageName"), 0);
            return !appObj.getString("version").equals(info.versionName);
        } catch (Exception e) {
            return false;
        }
    }

    private void addGroupSection(String groupId, JSONArray listArray, PackageManager pm,
                                 Set<String> skip) throws JSONException {
        List<JSONObject> members = new ArrayList<>();
        for (int i = 0; i < listArray.length(); i++) {
            JSONObject appObj = listArray.getJSONObject(i);
            if (groupId.equals(appObj.optString("group", "").trim())
                    && !skip.contains(appObj.getString("packageName"))) {
                members.add(appObj);
            }
        }
        if (members.isEmpty()) return;

        CatalogGroup group = catalogGroups.get(groupId);
        float density = context.getResources().getDisplayMetrics().density;
        int pad = Math.round(12 * density);

        LinearLayout section = new LinearLayout(context);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(pad, pad, pad, Math.round(4 * density));
        UiStyles.applySolidRoundedBackgroundDp(section,
                UiStyles.color(context, R.color.surfaceCardElevated), 16f);

        TextView title = new TextView(context);
        String titleText = group != null && !group.title.trim().isEmpty() ? group.title.trim() : groupId;
        title.setText(titleText);
        title.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(title, R.dimen.text_size_normal);
        UiStyles.setFontStyle(title, android.graphics.Typeface.BOLD);
        section.addView(title);

        LinearLayout.LayoutParams afterTitle = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        afterTitle.topMargin = Math.round(4 * density);
        afterTitle.bottomMargin = Math.round(8 * density);
        if (group != null && !group.warning.trim().isEmpty()) {
            TextView warn = new TextView(context);
            warn.setText(group.warning.trim());
            warn.setTextColor(UiStyles.color(context, R.color.statusWarning));
            UiStyles.setTextSize(warn, R.dimen.text_size_small);
            section.addView(warn, afterTitle);
        } else {
            section.addView(new android.view.View(context), afterTitle);
        }

        CardGrid grid = new CardGrid(section);
        for (JSONObject appObj : members) {
            grid.add(buildServerAppCard(appObj, pm));
        }
        grid.finish();

        LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        sectionParams.setMargins(0, 0, 0, UiStyles.dimenPx(context, R.dimen.oem_card_margin));
        appsListContainer.addView(section, sectionParams);
    }

    private android.view.View buildServerAppCard(JSONObject appObj, PackageManager pm) throws JSONException {
        String packageName = appObj.getString("packageName");
        String displayName = appObj.getString("displayName");
        String downloadUrl = appObj.getString("downloadUrl");
        String version = appObj.getString("version");
        String currentVersion = "0";

        boolean isInstalled;
        android.graphics.drawable.Drawable icon = null;
        try {
            PackageInfo info = pm.getPackageInfo(packageName, 0);
            currentVersion = info.versionName;
            callback.log("currentVersion: " + currentVersion + " packageName: " + packageName);
            isInstalled = true;
            try {
                icon = pm.getApplicationIcon(packageName);
            } catch (Exception ignored) {
            }
        } catch (PackageManager.NameNotFoundException e) {
            isInstalled = false;
        }

        DownloadProgress progress = downloadProgress.get(packageName);
        if (progress != null && progress.phase == DownloadProgress.INSTALLING && isInstalled) {
            downloadProgress.remove(packageName);
            progress = null;
        }
        if (progress != null && progress.phase == DownloadProgress.FAILED
                && readyCachedApk(packageName) != null) {
            downloadProgress.remove(packageName);
            progress = null;
        }
        boolean trackProgress = progress != null;
        File readyFile = trackProgress ? null : readyCachedApk(packageName);

        final boolean hasUpdate = isInstalled && !version.equals(currentVersion);
        final boolean isLocked = packageName.equals("com.mapcontrol");

        List<CardAction> extras = new ArrayList<>();
        if (isInstalled && !isLocked) {
            if (hasUpdate) {
                extras.add(new CardAction(R.string.apps_menu_open, R.drawable.ic_mdi_open_in_new, false,
                        () -> launchApp(packageName)));
            }
            extras.add(new CardAction(R.string.apps_menu_remove, R.drawable.ic_mdi_delete, true,
                    () -> uninstallApp(packageName, displayName)));
        }

        AppCard c = newAppCard(icon, displayName, appObj.optString("description", "").trim(),
                missingCompanionLabel(appObj), extras);
        TextView statusText = c.status;
        Button actionButton = c.action;

        if (!trackProgress && readyFile != null) {
            statusText.setText(context.getString(R.string.apps_status_local_ready, formatFileSize(readyFile.length())));
            statusText.setTextColor(UiStyles.color(context, R.color.statusSuccess));
        } else if (hasUpdate) {
            statusText.setText(context.getString(R.string.apps_status_update, plainVersion(currentVersion), plainVersion(version)));
            statusText.setTextColor(UiStyles.color(context, R.color.statusInfo));
        } else if (isInstalled) {
            statusText.setText(context.getString(R.string.apps_status_installed, plainVersion(currentVersion)));
            statusText.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
        } else {
            statusText.setText(R.string.apps_status_not_installed);
            statusText.setTextColor(UiStyles.color(context, R.color.textMuted));
        }

        if (trackProgress) {
            actionButton.setEnabled(false);
        } else if (hasUpdate) {
            actionButton.setText(R.string.apps_action_update);
            actionButton.setTextColor(UiStyles.color(context, R.color.textPrimary));
            UiStyles.styleOemButton(actionButton, UiStyles.color(context, R.color.buttonCta));
            actionButton.setOnClickListener(v -> {
                if (isLocked) {
                    confirmSelfUpdate(() -> {
                        callback.log(displayName + " güncelleniyor...");
                        requestInstallChecked(packageName, displayName, downloadUrl, null);
                    });
                    return;
                }
                callback.log(displayName + " güncelleniyor...");
                requestInstallChecked(packageName, displayName, downloadUrl, null);
            });
        } else if (isInstalled && !isLocked) {
            actionButton.setText(R.string.apps_action_open);
            actionButton.setTextColor(UiStyles.color(context, R.color.textPrimary));
            UiStyles.styleOemButton(actionButton, UiStyles.color(context, R.color.buttonCta));
            actionButton.setOnClickListener(v -> launchApp(packageName));
        } else if (isLocked) {
            actionButton.setText(R.string.apps_action_locked);
            actionButton.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
            UiStyles.styleOemButton(actionButton, UiStyles.color(context, R.color.textMuted));
            actionButton.setEnabled(false);
        } else if (readyFile != null) {
            bindLocalInstallButton(actionButton, statusText, displayName, readyFile);
        } else {
            actionButton.setText(R.string.apps_action_install);
            actionButton.setTextColor(UiStyles.color(context, R.color.textPrimary));
            UiStyles.styleOemButton(actionButton, UiStyles.color(context, R.color.buttonCta));
            actionButton.setOnClickListener(v -> requestInstallChecked(packageName, displayName, downloadUrl, null));
        }

        appRows.put(packageName, new AppRow(actionButton, statusText, displayName));
        if (trackProgress) {
            refreshRow(packageName);
        }
        return c.root;
    }

    /**
     * MapControl kendini guncellerken kurulum sureci oldurur; kamera ve kayit kurulumdan hemen once
     * {@link #installApkFile(File, int)} icinde durdurulur. Kullaniciya bu yuzden sorulur.
     */
    private void confirmSelfUpdate(Runnable proceed) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.apps_self_update_rec_title)
                .setMessage(R.string.apps_self_update_rec_msg)
                .setPositiveButton(R.string.common_yes, (d, w) -> proceed.run())
                .setNegativeButton(R.string.common_no, null)
                .show();
    }

    /** APK MapControl'in kendisi mi. Dosya okunamazsa dosya adina bakar (paket.apk). */
    private boolean isSelfApk(File apkFile, String nameFromFile) {
        PackageInfo info = context.getPackageManager()
                .getPackageArchiveInfo(apkFile.getAbsolutePath(), 0);
        String packageName = info != null ? info.packageName : nameFromFile;
        return context.getPackageName().equals(packageName);
    }

    private void rebuildCatalog(JSONArray listArray) {
        catalogApps.clear();
        catalogGroups.clear();
        if (lastServerGroups != null) {
            for (int i = 0; i < lastServerGroups.length(); i++) {
                JSONObject obj = lastServerGroups.optJSONObject(i);
                if (obj == null) continue;
                String id = obj.optString("id", "").trim();
                if (id.isEmpty()) continue;
                catalogGroups.put(id, new CatalogGroup(obj.optString("title", ""), obj.optString("warning", "")));
            }
        }
        for (int i = 0; i < listArray.length(); i++) {
            JSONObject appObj = listArray.optJSONObject(i);
            if (appObj == null) continue;
            CatalogApp app = CatalogApp.from(appObj);
            if (!app.packageName.isEmpty()) {
                catalogApps.put(app.packageName, app);
            }
        }
    }

    private String missingCompanionLabel(JSONObject appObj) {
        JSONArray requires = appObj.optJSONArray("requires");
        if (requires == null || requires.length() == 0) return null;
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < requires.length(); i++) {
            String req = requires.optString(i, "").trim();
            if (req.isEmpty() || isPackageInstalled(req)) continue;
            if (names.length() > 0) names.append(", ");
            CatalogApp app = catalogApps.get(req);
            names.append(app != null && app.displayName != null && !app.displayName.trim().isEmpty()
                    ? app.displayName.trim() : req);
        }
        if (names.length() == 0) return null;
        return context.getString(R.string.apps_companion_required, names.toString());
    }

    private boolean isPackageInstalled(String packageName) {
        try {
            context.getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private List<CatalogApp> missingRequires(String packageName) {
        List<CatalogApp> missing = new ArrayList<>();
        collectMissingRequires(packageName, missing, new HashSet<>());
        return missing;
    }

    private void collectMissingRequires(String packageName, List<CatalogApp> missing, Set<String> seen) {
        CatalogApp app = catalogApps.get(packageName);
        if (app == null) return;
        for (String req : app.requires) {
            if (!seen.add(req)) continue;
            collectMissingRequires(req, missing, seen);
            if (isPackageInstalled(req)) continue;
            CatalogApp required = catalogApps.get(req);
            if (required != null) missing.add(required);
        }
    }

    /**
     * Public listeden kurulum: uygulamalar bizim katalogda değildir ve araçta test edilmemiştir; kullanıcı her kurulum
     * ve güncellemeden önce uyarıyı onaylar. Bizim listede doğrudan {@link #requestInstall} çağrılır.
     */
    private void requestInstallChecked(String packageName, String displayName, String downloadUrl, File readyFile) {
        if (!publicListMode) {
            requestInstall(packageName, displayName, downloadUrl, readyFile);
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.apps_public_install_title)
                .setMessage(context.getString(R.string.apps_public_install_msg, displayName))
                .setPositiveButton(R.string.apps_public_install_confirm,
                        (d, w) -> requestInstall(packageName, displayName, downloadUrl, readyFile))
                .setNegativeButton(R.string.wifi_cancel, null)
                .show();
    }

    /** Topluluk listesi açıkken en üstte kısa uyarı; tam metin "Ayrıntılar"da (kurulumda da ayrıca sorulur). */
    private void addPublicListNotice() {
        float density = context.getResources().getDisplayMetrics().density;
        int pad = Math.round(12 * density);
        LinearLayout notice = new LinearLayout(context);
        notice.setOrientation(LinearLayout.HORIZONTAL);
        notice.setGravity(android.view.Gravity.CENTER_VERTICAL);
        notice.setPadding(pad, Math.round(4 * density), Math.round(4 * density), Math.round(4 * density));
        UiStyles.applySolidRoundedBackgroundDp(notice, UiStyles.color(context, R.color.surfaceCardElevated), 16f);

        AppCompatImageView icon = new AppCompatImageView(context);
        icon.setImageResource(R.drawable.ic_mdi_alert);
        icon.setImageTintList(ColorStateList.valueOf(UiStyles.color(context, R.color.statusWarning)));
        int iconPx = Math.round(22 * density);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        iconLp.setMarginEnd(Math.round(10 * density));
        notice.addView(icon, iconLp);

        TextView text = new TextView(context);
        text.setText(R.string.apps_public_notice_short);
        text.setTextColor(UiStyles.color(context, R.color.statusWarning));
        UiStyles.setTextSize(text, R.dimen.text_size_small);
        notice.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button details = new Button(context);
        details.setAllCaps(false);
        details.setText(R.string.apps_public_notice_details);
        UiStyles.setTextSize(details, R.dimen.text_size_small);
        details.setTextColor(UiStyles.color(context, R.color.textPrimary));
        details.setBackgroundColor(UiStyles.color(context, R.color.transparent));
        details.setOnClickListener(v -> new AlertDialog.Builder(context)
                .setTitle(R.string.apps_tab_community)
                .setMessage(R.string.apps_public_notice)
                .setPositiveButton(R.string.apps_perm_close, null)
                .show());
        notice.addView(details);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, UiStyles.dimenPx(context, R.dimen.oem_card_margin));
        appsListContainer.addView(notice, lp);
    }

    private void requestInstall(String packageName, String displayName, String downloadUrl, File readyFile) {
        List<CatalogApp> missing = missingRequires(packageName);
        if (missing.isEmpty()) {
            startSingleInstall(packageName, displayName, downloadUrl, readyFile);
            return;
        }
        showCompanionDialog(packageName, displayName, downloadUrl, readyFile, missing);
    }

    private void showCompanionDialog(String packageName, String displayName, String downloadUrl,
                                     File readyFile, List<CatalogApp> missing) {
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.apps_companion_dialog_title)
                .setMessage(companionWarning(packageName, displayName, missing))
                .setPositiveButton(R.string.apps_companion_install_all, (d, which) ->
                        startCompanionInstall(packageName, displayName, downloadUrl, readyFile, missing))
                .setNeutralButton(R.string.apps_companion_install_one, (d, which) ->
                        startSingleInstall(packageName, displayName, downloadUrl, readyFile))
                .setNegativeButton(R.string.wifi_cancel, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(UiStyles.color(context, R.color.statusSuccess));
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(UiStyles.color(context, R.color.textPrimary));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(UiStyles.color(context, R.color.statusNeutralGray));
    }

    private String companionWarning(String packageName, String displayName, List<CatalogApp> missing) {
        CatalogApp selected = catalogApps.get(packageName);
        if (selected != null && selected.groupId != null && !selected.groupId.isEmpty()) {
            CatalogGroup group = catalogGroups.get(selected.groupId);
            if (group != null && !group.warning.trim().isEmpty()) {
                return group.warning.trim();
            }
        }
        StringBuilder names = new StringBuilder();
        for (CatalogApp app : missing) {
            if (names.length() > 0) names.append(", ");
            names.append(app.displayName != null && !app.displayName.trim().isEmpty()
                    ? app.displayName.trim() : app.packageName);
        }
        return context.getString(R.string.apps_companion_fallback_warning, displayName, names.toString());
    }

    private void startSingleInstall(String packageName, String displayName, String downloadUrl, File readyFile) {
        if (readyFile != null) {
            callback.log(displayName + " kuruluyor (indirilmiş dosyadan)...");
            installApkFile(readyFile);
            return;
        }
        if (downloadUrl == null || downloadUrl.isEmpty()) {
            callback.log("İndirme adresi yok: " + packageName);
            return;
        }
        downloadAndInstallApp(packageName, displayName, downloadUrl);
    }

    private void startCompanionInstall(String packageName, String displayName, String downloadUrl,
                                       File readyFile, List<CatalogApp> missing) {
        List<InstallJob> jobs = new ArrayList<>();
        for (CatalogApp req : missing) {
            File cached = readyCachedApk(req.packageName);
            if (cached == null && (req.downloadUrl == null || req.downloadUrl.isEmpty())) {
                callback.log("Bağımlılık atlandı, adres yok: " + req.packageName);
                continue;
            }
            jobs.add(new InstallJob(req.packageName, req.displayName, req.downloadUrl, cached));
        }
        jobs.add(new InstallJob(packageName, displayName, downloadUrl, readyFile));
        beginInstallSequence(jobs);
    }

    private void beginInstallSequence(List<InstallJob> jobs) {
        installQueueGeneration++;
        if (installQueueGeneration == Integer.MAX_VALUE) installQueueGeneration = 1;
        installQueue.clear();
        installQueue.addAll(jobs);
        advanceInstallQueue(installQueueGeneration);
    }

    private void advanceInstallQueue(int generation) {
        if (generation != installQueueGeneration) return;
        InstallJob next = installQueue.pollFirst();
        if (next == null) return;
        int continueGeneration = installQueue.isEmpty() ? 0 : generation;
        if (next.readyFile != null && next.readyFile.isFile()) {
            installApkFile(next.readyFile, continueGeneration);
            return;
        }
        if (next.downloadUrl == null || next.downloadUrl.isEmpty()) {
            callback.log("İndirme adresi yok: " + next.packageName);
            advanceInstallQueue(generation);
            return;
        }
        downloadAndInstallApp(next.packageName, next.displayName, next.downloadUrl, continueGeneration);
    }

    private void abandonInstallQueue(int generation) {
        if (generation != 0 && generation == installQueueGeneration) {
            installQueue.clear();
            installQueueGeneration++;
        }
    }

    public void deleteApp(String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
            String displayName = pm.getApplicationLabel(appInfo).toString();

            if (callback.isSystemOrPrivApp(packageName)) {
                callback.log("Sistem uygulaması silinemez: " + packageName);
                return;
            }

            if ("com.mapcontrol".equals(packageName)) {
                callback.log("Bu uygulama silinemez: " + packageName);
                return;
            }

            context.startActivity(KadranInstallCheck.uninstallIntent(context, packageName));
            callback.log("Uygulama silme başlatıldı: " + displayName + " (" + packageName + ")");
        } catch (Exception e) {
            callback.log("Uygulama silme hatası: " + e.getMessage());
        }
    }

    public void launchApp(String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            Intent launchIntent = pm.getLaunchIntentForPackage(packageName);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK |
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT |
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED |
                        Intent.FLAG_ACTIVITY_CLEAR_TOP |
                        Intent.FLAG_ACTIVITY_SINGLE_TOP);
                context.getApplicationContext().startActivity(launchIntent);
                callback.log("Uygulama açıldı: " + packageName);
            } else {
                callback.log("Uygulama açılamadı (launch intent bulunamadı): " + packageName);
            }
        } catch (Exception e) {
            callback.log("Uygulama açma hatası: " + e.getMessage());
            try {
                PackageManager pm = context.getPackageManager();
                Intent launchIntent = pm.getLaunchIntentForPackage(packageName);
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.getApplicationContext().startActivity(launchIntent);
                    callback.log("Uygulama açıldı (ikinci deneme): " + packageName);
                }
            } catch (Exception e2) {
                callback.log("Uygulama açma hatası (ikinci deneme): " + e2.getMessage());
            }
        }
    }

    private void uninstallApp(String packageName, String displayName) {
        if (activity == null) return;

        Intent intent = KadranInstallCheck.uninstallIntent(context, packageName);
        // Kadran penceresi onayı kendisi sorar.
        if (KadranInstallCheck.ACTION_UNINSTALL.equals(intent.getAction())) {
            startUninstall(intent, displayName);
            return;
        }

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.apps_dialog_uninstall_title)
                .setMessage(context.getString(R.string.apps_dialog_uninstall_message, displayName))
                .setPositiveButton(R.string.common_yes, (d, which) -> startUninstall(intent, displayName))
                .setNegativeButton(R.string.common_no, null)
                .create();

        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(UiStyles.color(context, R.color.statusErrorBright));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextSize(17);
        UiStyles.setFontStyle(dialog.getButton(AlertDialog.BUTTON_POSITIVE), android.graphics.Typeface.BOLD);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(UiStyles.color(context, R.color.statusNeutralGray));
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextSize(17);
        UiStyles.setFontStyle(dialog.getButton(AlertDialog.BUTTON_NEGATIVE), android.graphics.Typeface.BOLD);
    }

    private void startUninstall(Intent intent, String displayName) {
        try {
            context.startActivity(intent);
            callback.log(displayName + " kaldırılıyor...");
        } catch (Exception e) {
            callback.log("Uygulama kaldırma hatası: " + e.getMessage());
            Toast.makeText(context, context.getString(R.string.common_error_prefix, e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    private File cacheDownloadDir() {
        return new File(context.getCacheDir(), "downloads");
    }

    private File cachedApkFile(String packageName) {
        return new File(cacheDownloadDir(), packageName + ".apk");
    }

    /** Tamamlanmış önbellek APK'si. İndirme sırasındaki .part dosyası sayılmaz. */
    private File readyCachedApk(String packageName) {
        File file = cachedApkFile(packageName);
        if (file.isFile() && file.length() > 0) return file;
        return null;
    }

    private boolean hasActiveTransfer() {
        for (DownloadProgress progress : downloadProgress.values()) {
            if (progress.phase == DownloadProgress.DOWNLOADING
                    || progress.phase == DownloadProgress.INSTALLING) {
                return true;
            }
        }
        return false;
    }

    private void bindLocalInstallButton(Button button, TextView status, String displayName, File readyFile) {
        status.setText(context.getString(R.string.apps_status_local_ready, formatFileSize(readyFile.length())));
        status.setTextColor(UiStyles.color(context, R.color.statusSuccess));
        button.setEnabled(true);
        button.setText(R.string.apps_action_install_local);
        button.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.styleOemButton(button, UiStyles.color(context, R.color.buttonCta));
        UiStyles.clearButtonCompoundDrawables(button);
        button.setOnClickListener(v -> {
            String pkg = packageNameFromApkFile(readyFile);
            if (pkg == null) {
                callback.log(displayName + " kuruluyor (indirilmiş dosyadan)...");
                installApkFile(readyFile);
                return;
            }
            requestInstall(pkg, displayName, null, readyFile);
        });
    }

    private CharSequence progressLabel(DownloadProgress progress) {
        if (progress.percent >= 0) {
            return context.getString(R.string.apps_downloading_percent, progress.percent);
        }
        if (progress.bytes > 0) {
            return context.getString(R.string.apps_downloading_size, formatFileSize(progress.bytes));
        }
        return context.getString(R.string.apps_downloading);
    }

    private void refreshRow(String packageName) {
        AppRow row = appRows.get(packageName);
        DownloadProgress progress = downloadProgress.get(packageName);
        if (setupListener != null && progress != null) {
            if (progress.phase == DownloadProgress.FAILED) {
                finishSetupTransfer(packageName, false);
            } else {
                CharSequence status = progress.phase == DownloadProgress.INSTALLING
                        ? context.getString(R.string.apps_installing) : progressLabel(progress);
                setupListener.onTransfer(packageName, status, true, false);
            }
            return;
        }
        if (row == null || progress == null) return;

        Button button = row.button;
        TextView status = row.status;
        int iconGap = UiStyles.dimenPx(context, R.dimen.spacing_small);
        int iconColor = UiStyles.color(context, R.color.textPrimary);

        if (progress.phase == DownloadProgress.DOWNLOADING) {
            CharSequence label = progressLabel(progress);
            button.setEnabled(false);
            button.setText(label);
            button.setTextColor(iconColor);
            status.setText(label);
            status.setTextColor(UiStyles.color(context, R.color.statusInfo));
            UiStyles.styleOemButton(button, UiStyles.color(context, R.color.buttonCta));
            UiStyles.setButtonStartIconTinted(button, R.drawable.ic_mdi_timer_sand, iconColor, iconGap);
        } else if (progress.phase == DownloadProgress.INSTALLING) {
            button.setEnabled(false);
            button.setText(R.string.apps_installing);
            button.setTextColor(iconColor);
            status.setText(R.string.apps_installing);
            status.setTextColor(UiStyles.color(context, R.color.statusInfo));
            UiStyles.styleOemButton(button, UiStyles.color(context, R.color.buttonCta));
            UiStyles.setButtonStartIconTinted(button, R.drawable.ic_mdi_package_variant, iconColor, iconGap);
        } else if (progress.phase == DownloadProgress.FAILED) {
            button.setEnabled(true);
            button.setText(R.string.apps_manual_download);
            button.setTextColor(iconColor);
            status.setText(R.string.apps_status_download_failed);
            status.setTextColor(UiStyles.color(context, R.color.statusError));
            UiStyles.styleOemButton(button, UiStyles.color(context, R.color.buttonCta));
            UiStyles.setButtonStartIconTinted(button, R.drawable.ic_mdi_download, iconColor, iconGap);
            String retryName = progress.displayName != null ? progress.displayName : row.displayName;
            String retryUrl = progress.downloadUrl;
            button.setOnClickListener(v -> requestInstall(packageName, retryName, retryUrl, null));
        }
    }

    private void postDownloadUi(String packageName, int generation, int percent, long bytes) {
        handler.post(() -> {
            DownloadProgress progress = downloadProgress.get(packageName);
            if (progress == null || progress.generation != generation) return;
            if (progress.phase != DownloadProgress.DOWNLOADING) return;
            progress.percent = percent;
            progress.bytes = bytes;
            refreshRow(packageName);
        });
    }

    private void onDownloadFailedUi(String packageName, int generation) {
        DownloadProgress progress = downloadProgress.get(packageName);
        if (progress == null || progress.generation != generation) return;
        File ready = readyCachedApk(packageName);
        AppRow row = appRows.get(packageName);
        if (ready != null && row != null) {
            downloadProgress.remove(packageName);
            bindLocalInstallButton(row.button, row.status, row.displayName, ready);
            return;
        }
        progress.phase = DownloadProgress.FAILED;
        refreshRow(packageName);
    }

    private void markInstalling(String packageName) {
        if (setupListener == null && !appRows.containsKey(packageName) && !downloadProgress.containsKey(packageName)) return;
        DownloadProgress progress = downloadProgress.get(packageName);
        if (progress == null) {
            progress = new DownloadProgress();
            progress.displayName = packageName;
            downloadProgress.put(packageName, progress);
        }
        progress.phase = DownloadProgress.INSTALLING;
        refreshRow(packageName);
    }

    private void releaseInstallUi(String packageName) {
        if (setupListener != null) {
            finishSetupTransfer(packageName, false);
            return;
        }
        DownloadProgress progress = downloadProgress.get(packageName);
        if (progress == null || progress.phase != DownloadProgress.INSTALLING) return;
        File ready = readyCachedApk(packageName);
        AppRow row = appRows.get(packageName);
        if (ready != null && row != null) {
            downloadProgress.remove(packageName);
            bindLocalInstallButton(row.button, row.status, row.displayName, ready);
            return;
        }
        if (progress.downloadUrl != null) {
            progress.phase = DownloadProgress.FAILED;
            refreshRow(packageName);
            return;
        }
        downloadProgress.remove(packageName);
    }

    private void publishCompletedApk(File downloadDir, String packageName, File partial) throws Exception {
        File dest = new File(downloadDir, packageName + ".apk");
        File backup = new File(downloadDir, packageName + ".apk.bak");
        if (backup.exists()) backup.delete();
        if (dest.exists() && !dest.renameTo(backup)) {
            throw new Exception("Eski APK yedeklenemedi");
        }
        if (!partial.renameTo(dest)) {
            if (backup.exists()) backup.renameTo(dest);
            throw new Exception("APK tamamlanamadı");
        }
        if (!dest.exists() || dest.length() == 0) {
            if (dest.exists()) dest.delete();
            if (backup.exists()) backup.renameTo(dest);
            throw new Exception("APK dosyası boş veya oluşturulamadı");
        }
        if (backup.exists()) backup.delete();
    }

    private void restoreBackupIfNeeded(String packageName) {
        File dest = cachedApkFile(packageName);
        File backup = new File(cacheDownloadDir(), packageName + ".apk.bak");
        if (!dest.exists() && backup.exists()) {
            backup.renameTo(dest);
        } else if (dest.exists() && backup.exists()) {
            backup.delete();
        }
    }

    private HttpURLConnection openDownloadConnection(URL url) throws IOException {
        HttpURLConnection connection = Ipv4Http.open(url);
        String connectedHost = connection.getURL().getHost();
        if (connectedHost != null && !connectedHost.equalsIgnoreCase(url.getHost())) {
            callback.log("[INFO] IPv4: " + connectedHost);
        }
        return connection;
    }

    private static boolean isHttpRedirect(int responseCode) {
        return responseCode == HttpURLConnection.HTTP_MOVED_PERM
                || responseCode == HttpURLConnection.HTTP_MOVED_TEMP
                || responseCode == HttpURLConnection.HTTP_SEE_OTHER
                || responseCode == 307
                || responseCode == 308;
    }

    private void downloadAndInstallApp(String packageName, String displayName, String downloadUrl) {
        downloadAndInstallApp(packageName, displayName, downloadUrl, 0);
    }

    private void downloadAndInstallApp(String packageName, String displayName, String downloadUrl, int queueGeneration) {
        DownloadProgress progress = downloadProgress.get(packageName);
        if (progress == null) {
            progress = new DownloadProgress();
            downloadProgress.put(packageName, progress);
        }
        progress.generation = ++downloadGenerationSeq;
        progress.phase = DownloadProgress.DOWNLOADING;
        progress.percent = -1;
        progress.bytes = 0;
        progress.displayName = displayName;
        progress.downloadUrl = downloadUrl;
        final int generation = progress.generation;
        refreshRow(packageName);

        new Thread(() -> {
            File partial = null;
            InputStream inputStream = null;
            FileOutputStream outputStream = null;
            HttpURLConnection connection = null;
            try {
                callback.log("[INFO] APK indirme başlatılıyor: " + displayName);
                callback.log("[INFO] URL: " + downloadUrl);

                URL url = new URL(downloadUrl);
                connection = openDownloadConnection(url);
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(60000);
                connection.setReadTimeout(60000);
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.120 Mobile Safari/537.36");
                connection.setRequestProperty("Accept", "*/*");
                connection.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
                connection.setRequestProperty("Cache-Control", "no-cache");

                int responseCode = connection.getResponseCode();
                int redirectCount = 0;
                while (isHttpRedirect(responseCode)) {
                    redirectCount++;
                    if (redirectCount > 5) throw new Exception("Çok fazla yönlendirme (redirect)");
                    String location = connection.getHeaderField("Location");
                    if (location == null) break;
                    callback.log("[INFO] Redirect takip ediliyor: " + location);
                    connection.disconnect();
                    url = new URL(url, location);
                    connection = openDownloadConnection(url);
                    connection.setRequestMethod("GET");
                    connection.setConnectTimeout(60000);
                    connection.setReadTimeout(60000);
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.120 Mobile Safari/537.36");
                    connection.setRequestProperty("Accept", "*/*");
                    responseCode = connection.getResponseCode();
                }

                if (responseCode != HttpURLConnection.HTTP_OK) throw new Exception("HTTP hatası: " + responseCode);

                String contentType = connection.getContentType();
                callback.log("[INFO] Content-Type: " + contentType);
                if (contentType != null && !contentType.contains("application/vnd.android.package-archive") &&
                        !contentType.contains("application/octet-stream") && !contentType.contains("application/zip")) {
                    callback.log("[WARN] Beklenmeyen Content-Type: " + contentType + " (devam ediliyor)");
                }

                long fileLength = connection.getContentLengthLong();
                callback.log("[INFO] Beklenen dosya boyutu: " + fileLength + " bytes");

                inputStream = connection.getInputStream();
                File downloadDir = cacheDownloadDir();
                if (!downloadDir.exists()) downloadDir.mkdirs();
                partial = new File(downloadDir, packageName + ".apk.part");
                if (partial.exists()) partial.delete();

                outputStream = new FileOutputStream(partial);
                byte[] buffer = new byte[8192];
                long total = 0;
                int count;
                long lastLogTime = System.currentTimeMillis();
                int lastUiPercent = -1;
                long lastUiBytesUpdate = 0L;

                while ((count = inputStream.read(buffer)) != -1) {
                    total += count;
                    outputStream.write(buffer, 0, count);
                    long currentTime = System.currentTimeMillis();
                    if (fileLength > 0) {
                        int percent = (int) ((total * 100L) / fileLength);
                        if (percent > 100) percent = 100;
                        if (percent != lastUiPercent) {
                            lastUiPercent = percent;
                            postDownloadUi(packageName, generation, percent, total);
                        }
                    } else if (currentTime - lastUiBytesUpdate >= 400L) {
                        lastUiBytesUpdate = currentTime;
                        postDownloadUi(packageName, generation, -1, total);
                    }
                    if (currentTime - lastLogTime > 1000) {
                        if (fileLength > 0) {
                            int percent = (int) ((total * 100L) / fileLength);
                            if (percent > 100) percent = 100;
                            callback.log("[INFO] İndirme ilerlemesi: " + percent + "% (" + total + "/" + fileLength + " bytes)");
                        } else {
                            callback.log("[INFO] İndirilen: " + total + " bytes");
                        }
                        lastLogTime = currentTime;
                    }
                }

                outputStream.flush();
                outputStream.close();
                outputStream = null;
                inputStream.close();
                inputStream = null;
                connection.disconnect();
                connection = null;

                publishCompletedApk(downloadDir, packageName, partial);
                partial = null;
                File apkFile = cachedApkFile(packageName);
                callback.log("[INFO] İndirilen dosya boyutu: " + apkFile.length() + " bytes");

                callback.log(displayName + " indirildi ve kuruluyor...");
                handler.post(() -> {
                    DownloadProgress current = downloadProgress.get(packageName);
                    if (current == null || current.generation != generation) return;
                    Toast.makeText(context, context.getString(R.string.apps_installing_named, displayName), Toast.LENGTH_SHORT).show();
                    installApkFile(apkFile, queueGeneration);
                });
            } catch (Exception e) {
                if (partial != null && partial.exists()) partial.delete();
                restoreBackupIfNeeded(packageName);
                callback.log("[ERROR] APK indirme/yükleme hatası: " + e.getMessage());
                handler.post(() -> {
                    onDownloadFailedUi(packageName, generation);
                    abandonInstallQueue(queueGeneration);
                });
            } finally {
                try { if (inputStream != null) inputStream.close(); } catch (Exception ignored) {}
                try { if (outputStream != null) outputStream.close(); } catch (Exception ignored) {}
                try { if (connection != null) connection.disconnect(); } catch (Exception ignored) {}
            }
        }).start();
    }

    public void showDownloadedFiles() {
        showDownloadedFilesDialog();
    }

    private void showDownloadedFilesDialog() {
        // Use the original MainActivity logic, but with context replacements.
        try {
            if (downloadedFilesDialog != null) {
                try {
                    if (downloadedFilesDialog.isShowing()) {
                        downloadedFilesDialog.dismiss();
                    }
                } catch (Exception ignored) {}
                downloadedFilesDialog = null;
            }

            File downloadDir;
            String folderName;
            if (isLocalMode) {
                downloadDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
                folderName = context.getString(R.string.apps_folder_downloads);
            } else {
                downloadDir = new File(context.getCacheDir(), "downloads");
                folderName = context.getString(R.string.apps_folder_cache);
            }
            if (!downloadDir.exists()) downloadDir.mkdirs();

            File[] files = downloadDir.listFiles();
            int fileCount = 0;
            if (files != null) {
                for (File file : files) {
                    if (file.isFile() && file.getName().endsWith(".apk")) fileCount++;
                }
            }

            LinearLayout dialogLayout = new LinearLayout(context);
            dialogLayout.setOrientation(LinearLayout.VERTICAL);
            dialogLayout.setPadding(0, 0, 0, 0);
            dialogLayout.setBackgroundColor(UiStyles.color(context, R.color.backgroundPage));

            LinearLayout headerLayout = new LinearLayout(context);
            headerLayout.setOrientation(LinearLayout.HORIZONTAL);
            headerLayout.setBackgroundColor(UiStyles.color(context, R.color.surfaceCardInner));
            headerLayout.setPadding(24, 20, 24, 20);
            headerLayout.setGravity(android.view.Gravity.CENTER_VERTICAL);

            LinearLayout titleContainer = new LinearLayout(context);
            titleContainer.setOrientation(LinearLayout.VERTICAL);

            TextView titleText = new TextView(context);
            titleText.setText(R.string.apps_downloads_title);
            titleText.setTextColor(UiStyles.color(context, R.color.textPrimary));
            UiStyles.setTextSize(titleText, R.dimen.text_size_large);
            UiStyles.setFontStyle(titleText, android.graphics.Typeface.BOLD);
            titleContainer.addView(titleText);

            TextView subtitleText = new TextView(context);
            subtitleText.setText(context.getString(R.string.apps_downloads_subtitle, fileCount, folderName));
            subtitleText.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
            UiStyles.setTextSize(subtitleText, R.dimen.text_size_small);
            subtitleText.setPadding(0, 4, 0, 0);
            titleContainer.addView(subtitleText);

            LinearLayout.LayoutParams titleContainerParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            headerLayout.addView(titleContainer, titleContainerParams);

            if (fileCount > 0) {
                Button deleteAllButton = new Button(context);
                deleteAllButton.setText(R.string.apps_delete_all);
                UiStyles.setTextSize(deleteAllButton, R.dimen.text_size_small);
                deleteAllButton.setTextColor(UiStyles.color(context, R.color.textDestructive));
                deleteAllButton.setBackgroundColor(UiStyles.color(context, R.color.transparent));
                deleteAllButton.setPadding(12, 8, 12, 8);
                UiStyles.setButtonStartIconTinted(deleteAllButton, R.drawable.ic_mdi_delete,
                        UiStyles.color(context, R.color.textDestructive),
                        UiStyles.dimenPx(context, R.dimen.spacing_small));
                deleteAllButton.setOnClickListener(v -> {
                    AlertDialog confirmDialog = new AlertDialog.Builder(context)
                            .setTitle(R.string.apps_dialog_delete_all_title)
                            .setMessage(R.string.apps_dialog_delete_all_message)
                            .setPositiveButton(R.string.dialog_delete, (d, which) -> {
                                File dirToDelete = isLocalMode
                                        ? android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                                        : new File(context.getCacheDir(), "downloads");
                                if (dirToDelete.exists()) {
                                    File[] del = dirToDelete.listFiles();
                                    if (del != null) {
                                        for (File f : del) {
                                            if (f.isFile() && f.getName().endsWith(".apk")) f.delete();
                                        }
                                    }
                                }
                                showDownloadedFilesDialog();
                            })
                            .setNegativeButton(R.string.wifi_cancel, null)
                            .create();
                    confirmDialog.show();
                });
                headerLayout.addView(deleteAllButton);
            }

            dialogLayout.addView(headerLayout);

            ScrollView scrollView = new ScrollView(context);
            scrollView.setBackgroundColor(UiStyles.color(context, R.color.backgroundPage));
            scrollView.setPadding(16, 16, 16, 16);
            scrollView.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    500));

            LinearLayout filesLayout = new LinearLayout(context);
            filesLayout.setOrientation(LinearLayout.VERTICAL);

            if (fileCount == 0) {
                LinearLayout emptyWrap = new LinearLayout(context);
                emptyWrap.setOrientation(LinearLayout.VERTICAL);
                emptyWrap.setGravity(android.view.Gravity.CENTER);
                emptyWrap.setPadding(32, 64, 32, 64);
                AppCompatImageView emptyIco = new AppCompatImageView(context);
                emptyIco.setImageResource(R.drawable.ic_mdi_inbox_outline);
                emptyIco.setScaleType(ImageView.ScaleType.FIT_CENTER);
                int epx = Math.round(48 * context.getResources().getDisplayMetrics().density);
                emptyIco.setLayoutParams(new LinearLayout.LayoutParams(epx, epx));
                emptyIco.setImageTintList(ColorStateList.valueOf(
                        UiStyles.color(context, R.color.textSecondaryCool)));
                emptyWrap.addView(emptyIco);
                TextView emptyText = new TextView(context);
                emptyText.setText(R.string.apps_downloads_empty);
                emptyText.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
                UiStyles.setTextSize(emptyText, R.dimen.text_size_normal);
                emptyText.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams etP = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                etP.topMargin = Math.round(12 * context.getResources().getDisplayMetrics().density);
                emptyWrap.addView(emptyText, etP);
                filesLayout.addView(emptyWrap);
            } else if (files != null) {
                for (File file : files) {
                    if (!file.isFile() || !file.getName().endsWith(".apk")) continue;

                    LinearLayout fileCard = new LinearLayout(context);
                    fileCard.setOrientation(LinearLayout.HORIZONTAL);
                    fileCard.setPadding(UiStyles.dimenPx(context, R.dimen.spacing_medium),
                            UiStyles.dimenPx(context, R.dimen.spacing_medium),
                            UiStyles.dimenPx(context, R.dimen.spacing_medium),
                            UiStyles.dimenPx(context, R.dimen.spacing_medium));
                    UiStyles.applySolidRoundedBackgroundDp(fileCard,
                            UiStyles.color(context, R.color.surfaceCardElevated), 16f);
                    LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
                    cardParams.setMargins(0, 0, 0, UiStyles.dimenPx(context, R.dimen.oem_card_margin));

                    LinearLayout iconBox = new LinearLayout(context);
                    iconBox.setOrientation(LinearLayout.VERTICAL);
                    iconBox.setGravity(android.view.Gravity.CENTER);
                    UiStyles.applySolidRoundedBackgroundDp(iconBox,
                            UiStyles.color(context, R.color.buttonPrimary), 12f);
                    iconBox.setPadding(16, 16, 16, 16);

                    AppCompatImageView iconApk = new AppCompatImageView(context);
                    iconApk.setImageResource(R.drawable.ic_mdi_package_variant);
                    iconApk.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    int innerIcon = Math.round(28 * context.getResources().getDisplayMetrics().density);
                    iconApk.setLayoutParams(new LinearLayout.LayoutParams(innerIcon, innerIcon));
                    iconApk.setImageTintList(ColorStateList.valueOf(
                            UiStyles.color(context, R.color.textPrimary)));
                    iconBox.addView(iconApk);

                    LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(60, 60);
                    iconParams.setMargins(0, 0, 12, 0);
                    fileCard.addView(iconBox, iconParams);

                    LinearLayout infoLayout = new LinearLayout(context);
                    infoLayout.setOrientation(LinearLayout.VERTICAL);
                    infoLayout.setGravity(android.view.Gravity.CENTER_VERTICAL);

                    String sizeStr = formatFileSize(file.length());
                    TextView nameText = new TextView(context);
                    nameText.setText(file.getName().replace(".apk", ""));
                    nameText.setTextColor(UiStyles.color(context, R.color.textPrimary));
                    UiStyles.setTextSize(nameText, R.dimen.text_size_small);
                    UiStyles.setFontStyle(nameText, android.graphics.Typeface.BOLD);
                    nameText.setMaxLines(1);
                    nameText.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    infoLayout.addView(nameText);

                    TextView sizeText = new TextView(context);
                    sizeText.setText(context.getString(R.string.apps_file_size, sizeStr));
                    sizeText.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
                    UiStyles.setTextSize(sizeText, R.dimen.text_size_small);
                    sizeText.setPadding(0, 2, 0, 0);
                    infoLayout.addView(sizeText);

                    fileCard.addView(infoLayout, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                    LinearLayout buttonsContainer = new LinearLayout(context);
                    buttonsContainer.setOrientation(LinearLayout.HORIZONTAL);
                    buttonsContainer.setGravity(android.view.Gravity.CENTER_VERTICAL);

                    Button installButton = new Button(context);
                    installButton.setText(R.string.apps_action_install);
                    installButton.setTextColor(UiStyles.color(context, R.color.textPrimary));
                    UiStyles.styleOemButton(installButton, UiStyles.color(context, R.color.buttonCta));
                    UiStyles.setTextSize(installButton, R.dimen.text_size_small);
                    UiStyles.setFontStyle(installButton, android.graphics.Typeface.BOLD);
                    installButton.setPadding(16, 12, 16, 12);
                    UiStyles.setButtonStartIconTinted(installButton, R.drawable.ic_mdi_package_variant,
                            UiStyles.color(context, R.color.textPrimary),
                            UiStyles.dimenPx(context, R.dimen.spacing_small));
                    buttonsContainer.addView(installButton);

                    Button deleteButton = new Button(context);
                    deleteButton.setTextColor(UiStyles.color(context, R.color.textPrimary));
                    UiStyles.styleOemButton(deleteButton, UiStyles.color(context, R.color.buttonDestructiveBg));
                    UiStyles.setTextSize(deleteButton, R.dimen.text_size_medium);
                    deleteButton.setPadding(16, 12, 16, 12);
                    UiStyles.setButtonIconOnlyTinted(deleteButton, R.drawable.ic_mdi_delete,
                            UiStyles.color(context, R.color.textPrimary), context.getString(R.string.apps_cd_delete_file));
                    buttonsContainer.addView(deleteButton);

                    fileCard.addView(buttonsContainer);
                    filesLayout.addView(fileCard, cardParams);

                    File finalFile = file;
                    installButton.setOnClickListener(v -> installApkFile(finalFile));
                    deleteButton.setOnClickListener(v -> {
                        AlertDialog confirmDialog = new AlertDialog.Builder(context)
                                .setTitle(R.string.apps_dialog_delete_file_title)
                                .setMessage(context.getString(R.string.apps_dialog_delete_file_message, finalFile.getName()))
                                .setPositiveButton(R.string.common_yes, (d, which) -> {
                                    if (finalFile.delete()) {
                                        Toast.makeText(context, R.string.apps_file_deleted, Toast.LENGTH_SHORT).show();
                                        callback.log("Dosya silindi: " + finalFile.getName());
                                        showDownloadedFilesDialog();
                                    } else {
                                        Toast.makeText(context, R.string.apps_file_delete_failed, Toast.LENGTH_SHORT).show();
                                        callback.log("Dosya silinemedi: " + finalFile.getName());
                                    }
                                })
                                .setNegativeButton(R.string.common_no, null)
                                .create();
                        confirmDialog.show();
                    });
                }
            }

            scrollView.addView(filesLayout);
            dialogLayout.addView(scrollView);

            AlertDialog dialog = new AlertDialog.Builder(context)
                    .setView(dialogLayout)
                    .setPositiveButton(R.string.dialog_close, null)
                    .create();

            dialog.setOnDismissListener(d -> {
                if (downloadedFilesDialog == d) {
                    downloadedFilesDialog = null;
                }
            });
            if (dialog.getWindow() != null) dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            downloadedFilesDialog = dialog;
            dialog.show();
        } catch (Exception e) {
            callback.log("İndirilen dosyalar gösterim hatası: " + e.getMessage());
            Toast.makeText(context, context.getString(R.string.common_error_prefix, e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    private String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.2f KB", bytes / 1024.0);
        return String.format("%.2f MB", bytes / (1024.0 * 1024.0));
    }

    public void installApkFile(String fileName) {
        try {
            File downloadDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS);
            File apkFile = new File(downloadDir, fileName);
            installApkFile(apkFile);
        } catch (Exception e) {
            callback.log("APK kurulum hatası: " + e.getMessage());
            handler.post(() -> Toast.makeText(context, context.getString(R.string.apps_apk_install_error, e.getMessage()), Toast.LENGTH_SHORT).show());
        }
    }

    public void installApkFile(File apkFile) {
        installApkFile(apkFile, 0);
    }

    private void installApkFile(File apkFile, int queueGeneration) {
        if (apkFile == null || !apkFile.exists()) {
            handler.post(() -> {
                Toast.makeText(context, R.string.apps_apk_not_found, Toast.LENGTH_SHORT).show();
                if (apkFile != null) finishSetupTransfer(packageNameFromApkFile(apkFile), false);
                abandonInstallQueue(queueGeneration);
            });
            callback.log("APK dosyası bulunamadı");
            return;
        }

        final String trackedPackage = packageNameFromApkFile(apkFile);
        if (trackedPackage != null) {
            Runnable mark = () -> markInstalling(trackedPackage);
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                mark.run();
            } else {
                handler.post(mark);
            }
        }

        new Thread(() -> {
            handler.post(() -> Toast.makeText(context, R.string.apps_install_starting, Toast.LENGTH_SHORT).show());
            final boolean selfInstall = isSelfApk(apkFile, trackedPackage);
            if (selfInstall) {
                boolean stopped = com.mapcontrol.dvr.DvrController.get(context)
                        .prepareForSelfInstall(SELF_INSTALL_AUTO_RESUME_MS);
                callback.log(stopped ? "Kurulum öncesi kamera ve kayıt kapatıldı"
                        : "[WARN] Kamera zamanında kapanmadı, kurulum yine de başlıyor");
            }
            callback.log("Sessiz dex kurulumu başlıyor: " + apkFile.getAbsolutePath());
            SilentDexInstaller.Result dexResult = SilentDexInstaller.install(context, apkFile);
            if (dexResult.success) {
                handler.post(() -> {
                    callback.log(dexResult.message);
                    Toast.makeText(context, R.string.apps_installed_success, Toast.LENGTH_SHORT).show();
                    finishSetupTransfer(trackedPackage, true);
                    if (queueGeneration != 0 && queueGeneration == installQueueGeneration) {
                        advanceInstallQueue(queueGeneration);
                    }
                    if (setupListener == null) loadAppsFromServer();
                });
                return;
            }

            callback.log("Sessiz dex kurulumu olmadı: " + dexResult.message);
            handler.post(() -> {
                if (setupListener == null) abandonInstallQueue(queueGeneration);
                else {
                    setupSessionPackage = trackedPackage;
                    setupSessionQueue = queueGeneration;
                }
            });
            if (activity == null) {
                handler.post(() -> {
                    Toast.makeText(context,
                            context.getString(R.string.apps_install_start_failed, "Activity"), Toast.LENGTH_LONG).show();
                    setupSessionPackage = null;
                    abandonInstallQueue(queueGeneration);
                    if (trackedPackage != null) releaseInstallUi(trackedPackage);
                });
                callback.log("[ERROR] APK kurulumu için Activity yok");
                return;
            }

            try {
                callback.log("PackageInstaller session başlatılıyor: " + apkFile.getAbsolutePath());
                ApkSessionInstaller.install(activity, apkFile, null);
                handler.post(() -> {
                    callback.log("APK session commit edildi: " + apkFile.getName());
                    Toast.makeText(context, R.string.apps_install_started, Toast.LENGTH_SHORT).show();
                });
                handler.postDelayed(() -> { if (setupListener == null) loadAppsFromServer(); }, 2000);
            } catch (Exception e) {
                String detail = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                handler.post(() -> {
                    Toast.makeText(context,
                            context.getString(R.string.apps_install_start_failed, detail), Toast.LENGTH_LONG).show();
                    setupSessionPackage = null;
                    abandonInstallQueue(queueGeneration);
                    if (trackedPackage != null) releaseInstallUi(trackedPackage);
                });
                if (selfInstall) {
                    com.mapcontrol.dvr.DvrController.get(context).cancelSelfInstallPrepare();
                }
                callback.log("[ERROR] APK session kurulum hatası: " + detail);
            }
        }).start();
    }

    private static String packageNameFromApkFile(File apkFile) {
        String name = apkFile.getName();
        if (name.endsWith(".apk")) {
            return name.substring(0, name.length() - 4);
        }
        return null;
    }

    public void performReset() {
        callback.log("Reset işlemi başlatılıyor...");

        new Thread(() -> {
            try {
                ArrayList<String> matchingPackages = new ArrayList<>();
                for (PackageInfo info : getLocalApps()) {
                    matchingPackages.add(info.packageName);
                    callback.log("Silinecek yerel uygulama: " + info.packageName);
                }

                handler.post(() -> {
                    AlertDialog.Builder builder = new AlertDialog.Builder(context);
                    builder.setTitle(R.string.apps_dialog_reset_option_title);
                    builder.setMessage(R.string.apps_dialog_reset_option_message);

                    if (!matchingPackages.isEmpty()) {
                        builder.setPositiveButton(R.string.apps_dialog_remove_local_only, (dialog, which) ->
                                showDeleteConfirmationDialog(matchingPackages, true, false));
                    }

                    builder.setNeutralButton(R.string.apps_dialog_remove_local_and_self, (dialog, which) ->
                            showDeleteConfirmationDialog(matchingPackages, true, true));

                    builder.setNegativeButton(R.string.wifi_cancel, (dialog, which) -> {
                        dialog.dismiss();
                        callback.log("Reset işlemi iptal edildi");
                    });
                    builder.setCancelable(false);
                    builder.show();
                });

            } catch (Exception e) {
                handler.post(() -> Toast.makeText(context, context.getString(R.string.common_error_prefix, e.getMessage()), Toast.LENGTH_SHORT).show());
                callback.log("Reset işlemi hatası: " + e.getMessage());
            }
        }).start();
    }

    private void showDeleteConfirmationDialog(ArrayList<String> matchingPackages, boolean deleteRelatedFiles, boolean deleteSelf) {
        int appCount = matchingPackages != null ? matchingPackages.size() : 0;
        String message;
        if (appCount == 0) {
            message = context.getString(R.string.apps_dialog_reset_confirm_self);
        } else {
            message = context.getString(deleteSelf
                    ? R.string.apps_dialog_reset_confirm_multi
                    : R.string.apps_dialog_reset_confirm_local, appCount);
            if (deleteRelatedFiles) {
                message += context.getString(R.string.apps_dialog_reset_confirm_multi_files);
            }
            message += context.getString(R.string.apps_dialog_reset_confirm_multi_suffix);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(R.string.apps_dialog_reset_confirm_title);
        builder.setMessage(message);
        builder.setPositiveButton(R.string.common_yes, (dialog, which) -> deleteMatchingApps(matchingPackages, deleteRelatedFiles, deleteSelf));
        builder.setNegativeButton(R.string.common_no, (dialog, which) -> {
            dialog.dismiss();
            callback.log("Reset işlemi iptal edildi");
        });
        builder.setCancelable(false);
        builder.show();
    }

    private void deleteMatchingApps(ArrayList<String> packages, boolean deleteRelatedFiles, boolean deleteSelf) {
        new Thread(() -> {
            try {
                callback.log("Uygulama silme işlemi başlatılıyor...");
                if (packages != null && packages.size() > 0) {
                    deletePackagesSequentially(packages, 0, deleteRelatedFiles, deleteSelf);
                } else {
                    if (deleteSelf) deleteSelfApp();
                }
            } catch (Exception e) {
                callback.log("Uygulama silme işlemi hatası: " + e.getMessage());
            }
        }).start();
    }

    /**
     * Seçili uygulama için araç içinden verilebilen izinleri (tehlikeli runtime izinleri,
     * erişilebilirlik, bildirim erişimi) anahtarlarla listeler. Shell gerektirenler "USB gerekir"
     * başlığı altında bilgi olarak gösterilir.
     */
    private void showPermissionsDialog(String packageName, String displayName) {
        final AppPermissionManager manager = new AppPermissionManager(context);
        final List<AppPermissionManager.Entry> entries = manager.read(packageName);

        int pad = UiStyles.dimenPx(context, R.dimen.spacing_medium);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        if (!manager.isDeviceOwner()) {
            root.addView(hintText(R.string.apps_perm_no_owner, R.color.statusErrorBright));
        }
        if (!manager.canWriteSecureSettings()) {
            root.addView(hintText(R.string.apps_perm_no_secure, R.color.statusErrorBright));
        }

        boolean addedControllableHeader = false;
        boolean addedAdbHeader = false;
        boolean anyRow = false;

        // Bir izni değiştirmek gruptaki diğerlerini de etkileyebilir (ör. FINE_LOCATION verilince
        // sistem COARSE_LOCATION'ı da verir). Her değişiklikten sonra tüm anahtarlar gerçek
        // durumdan yeniden okunur.
        final java.util.Map<String, SwitchCompat> toggles = new java.util.HashMap<>();
        final java.util.Map<String, AppPermissionManager.Entry> byKey = new java.util.HashMap<>();
        final Runnable resync = () -> {
            for (AppPermissionManager.Entry fresh : manager.read(packageName)) {
                String key = fresh.kind + "|" + fresh.id;
                SwitchCompat sw = toggles.get(key);
                AppPermissionManager.Entry shown = byKey.get(key);
                if (sw != null && shown != null) {
                    shown.granted = fresh.granted;
                    sw.setChecked(fresh.granted);
                }
            }
        };

        for (AppPermissionManager.Entry entry : entries) {
            if (entry.controllable()) {
                if (!addedControllableHeader) {
                    root.addView(sectionHeader(R.string.apps_perm_runtime_header));
                    addedControllableHeader = true;
                }
                String key = entry.kind + "|" + entry.id;
                byKey.put(key, entry);
                root.addView(buildPermissionRow(manager, packageName, entry, toggles, key, resync));
                anyRow = true;
            }
        }

        for (AppPermissionManager.Entry entry : entries) {
            if (!entry.controllable()) {
                if (!addedAdbHeader) {
                    root.addView(sectionHeader(R.string.apps_perm_adb_header));
                    root.addView(hintText(R.string.apps_perm_adb_note, R.color.textSecondaryCool));
                    addedAdbHeader = true;
                }
                TextView adbRow = new TextView(context);
                adbRow.setText(entry.label);
                adbRow.setTextColor(UiStyles.color(context, R.color.textSecondaryCool));
                adbRow.setAlpha(0.6f);
                UiStyles.setTextSize(adbRow, R.dimen.text_size_small);
                adbRow.setPadding(0, UiStyles.dimenPx(context, R.dimen.spacing_small), 0, 0);
                root.addView(adbRow);
                anyRow = true;
            }
        }

        if (!anyRow) {
            root.addView(hintText(R.string.apps_perm_empty, R.color.textSecondaryCool));
        }

        ScrollView scroll = new ScrollView(context);
        scroll.addView(root);

        new AlertDialog.Builder(context)
                .setTitle(context.getString(R.string.apps_perm_dialog_title, displayName))
                .setView(scroll)
                .setPositiveButton(R.string.apps_perm_close, null)
                .show();
    }

    private LinearLayout buildPermissionRow(AppPermissionManager manager, String packageName,
                                            AppPermissionManager.Entry entry,
                                            java.util.Map<String, SwitchCompat> toggles,
                                            String key, Runnable resync) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, UiStyles.dimenPx(context, R.dimen.spacing_small), 0,
                UiStyles.dimenPx(context, R.dimen.spacing_small));

        TextView label = new TextView(context);
        String suffix = "";
        if (entry.kind == AppPermissionManager.Kind.ACCESSIBILITY) {
            suffix = " " + context.getString(R.string.apps_perm_accessibility_suffix);
        } else if (entry.kind == AppPermissionManager.Kind.NOTIFICATION_LISTENER) {
            suffix = " " + context.getString(R.string.apps_perm_notification_suffix);
        }
        label.setText(entry.label + suffix);
        label.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(label, R.dimen.text_size_small);
        row.addView(label, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        SwitchCompat toggle = new SwitchCompat(context);
        toggle.setChecked(entry.granted);
        toggles.put(key, toggle);
        toggle.setOnClickListener(v -> {
            boolean want = toggle.isChecked();
            boolean ok = manager.apply(packageName, entry, want);
            if (ok) {
                entry.granted = want;
                callback.log((want ? "İzin verildi: " : "İzin geri alındı: ")
                        + packageName + " / " + entry.id);
            } else {
                toggle.setChecked(entry.granted);
                Toast.makeText(context,
                        context.getString(R.string.apps_perm_apply_failed, entry.label),
                        Toast.LENGTH_SHORT).show();
            }
            resync.run();
        });
        row.addView(toggle);
        return row;
    }

    private TextView sectionHeader(int stringRes) {
        TextView header = new TextView(context);
        header.setText(stringRes);
        header.setTextColor(UiStyles.color(context, R.color.textPrimary));
        UiStyles.setTextSize(header, R.dimen.text_size_medium);
        UiStyles.setFontStyle(header, android.graphics.Typeface.BOLD);
        header.setPadding(0, UiStyles.dimenPx(context, R.dimen.spacing_medium), 0,
                UiStyles.dimenPx(context, R.dimen.spacing_small));
        return header;
    }

    private TextView hintText(int stringRes, int colorRes) {
        TextView hint = new TextView(context);
        hint.setText(stringRes);
        hint.setTextColor(UiStyles.color(context, colorRes));
        UiStyles.setTextSize(hint, R.dimen.text_size_small);
        hint.setPadding(0, UiStyles.dimenPx(context, R.dimen.spacing_small), 0,
                UiStyles.dimenPx(context, R.dimen.spacing_small));
        return hint;
    }

    private void deletePackagesSequentially(ArrayList<String> packages, int index, boolean deleteRelatedFiles, boolean deleteSelf) {
        if (index >= packages.size()) {
            if (deleteRelatedFiles) deleteRelatedFiles();
            if (deleteSelf) deleteSelfApp();
            return;
        }

        String packageName = packages.get(index);
        callback.log("Siliniyor: " + packageName);

        try {
            Intent uninstallIntent = KadranInstallCheck.uninstallIntent(context, packageName);
            handler.post(() -> {
                try {
                    context.startActivity(uninstallIntent);
                    callback.log("Silme Intent'i gönderildi: " + packageName);
                } catch (Exception e) {
                    callback.log("Intent ile silme başarısız, pm komutu deneniyor: " + e.getMessage());
                    tryUninstallViaPm(packageName);
                }
            });

            handler.postDelayed(() -> deletePackagesSequentially(packages, index + 1, deleteRelatedFiles, deleteSelf), 500);
        } catch (Exception intentEx) {
            callback.log("Intent hatası, pm komutu deneniyor: " + intentEx.getMessage());
            tryUninstallViaPm(packageName);
            handler.postDelayed(() -> deletePackagesSequentially(packages, index + 1, deleteRelatedFiles, deleteSelf), 500);
        }
    }

    private void deleteRelatedFiles() {
        new Thread(() -> {
            try {
                callback.log("/data/local/tmp altındaki APK'lar siliniyor...");
                Process process = Runtime.getRuntime().exec(new String[]{"sh", "-c", "rm -f /data/local/tmp/*.apk"});
                process.waitFor();
                callback.log("/data/local/tmp temizleme işlemi tamamlandı");
            } catch (Exception e) {
                callback.log("/data/local/tmp temizleme hatası: " + e.getMessage());
            }
        }).start();
    }

    @SuppressWarnings("deprecation")
    private void releaseDeviceOwnerIfNeeded(String selfPackage) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm == null || !dpm.isDeviceOwnerApp(selfPackage)) {
                return;
            }
            dpm.clearDeviceOwnerApp(selfPackage);
            callback.log("Cihaz sahibi bırakıldı: " + selfPackage);
        } catch (SecurityException e) {
            callback.log("Cihaz sahibi bırakılamadı: " + e.getMessage());
        } catch (Exception e) {
            callback.log("Cihaz sahibi bırakma hatası: " + e.getMessage());
        }
    }

    private void deleteSelfApp() {
        handler.post(() -> {
            try {
                String selfPackage = context.getPackageName();
                callback.log("Uygulama kendisini siliyor: " + selfPackage);
                releaseDeviceOwnerIfNeeded(selfPackage);
                Toast.makeText(context, R.string.apps_self_uninstall, Toast.LENGTH_SHORT).show();

                handler.postDelayed(() -> {
                    try {
                        Intent uninstallIntent = new Intent(Intent.ACTION_DELETE);
                        uninstallIntent.setData(android.net.Uri.parse("package:" + selfPackage));
                        uninstallIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(uninstallIntent);
                        callback.log("Uygulama silme Intent'i gönderildi");
                        handler.postDelayed(() -> {
                            new Thread(() -> {
                                try {
                                    Runtime.getRuntime().exec(new String[]{"sh", "-c", "pm uninstall " + selfPackage});
                                    callback.log("Uygulama silme pm komutu da gönderildi");
                                } catch (Exception ignored) {
                                }
                            }).start();
                        }, 2000);
                    } catch (Exception e) {
                        callback.log("Uygulama silme hatası: " + e.getMessage());
                    }
                }, 1000);
            } catch (Exception e) {
                callback.log("Uygulama silme hatası: " + e.getMessage());
            }
        });
    }

    private void tryUninstallViaPm(String packageName) {
        new Thread(() -> {
            try {
                callback.log("pm komutu ile silme deneniyor: " + packageName);
                Process process = Runtime.getRuntime().exec(new String[]{"sh", "-c", "pm uninstall " + packageName});
                process.waitFor();
            } catch (Exception e) {
                callback.log("pm komutu silme hatası (" + packageName + "): " + e.getMessage());
            }
        }).start();
    }
}

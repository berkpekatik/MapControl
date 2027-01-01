package com.mapcontrol.ui.activity;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInstaller;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.graphics.drawable.Drawable;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import com.desaysv.ivi.vdb.client.bind.VDServiceDef;
import com.desaysv.ivi.vdb.client.listener.VDBindListener;
import com.desaysv.ivi.vdb.event.VDEvent;
import com.desaysv.ivi.vdb.event.base.VDKey;
import com.desaysv.ivi.vdb.event.id.carlan.VDEventCarLan;
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDNaviDisplayArea;
import com.desaysv.ivi.vdb.event.id.carlan.bean.VDNaviDisplayCluster;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.ArrayList;
import android.content.pm.PackageInfo;
import android.content.SharedPreferences;
import androidx.core.content.FileProvider;
import android.app.ActivityManager;
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoHelper;
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo;
import com.desaysv.ivi.extra.project.carinfo.NewEnergyID;
import com.desaysv.ivi.extra.project.carinfo.CarSettingID;
import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID;
import android.content.pm.PackageManager;
import android.view.MotionEvent;
import com.mapcontrol.R;
import com.mapcontrol.manager.ClusterDisplayManager;
import com.mapcontrol.manager.MapControlVDBusKeyBridge;
import com.mapcontrol.util.AlertSoundHelper;
import com.mapcontrol.util.ApkSessionInstaller;
import com.mapcontrol.manager.WebServerHost;
import com.mapcontrol.manager.WebServerManager;
import com.mapcontrol.service.GlobalBackService;
import com.mapcontrol.service.ServiceInitializer;
import com.mapcontrol.ui.builder.AppsTabBuilder;
import com.mapcontrol.ui.builder.AssistTabBuilder;
import com.mapcontrol.ui.builder.DriveModeTabBuilder;

import com.mapcontrol.service.DmsFaceRecognitionManager;
import com.mapcontrol.ui.builder.Camera360TabBuilder;
import com.mapcontrol.ui.builder.ClimateAutomationTabBuilder;
import com.mapcontrol.ui.builder.SunroofAutomationTabBuilder;
import com.mapcontrol.ui.builder.DriveAutomationTabBuilder;
import com.mapcontrol.ui.builder.DmsFaceRecognitionTabBuilder;
import com.mapcontrol.ui.builder.EqualizerTabBuilder;
import com.mapcontrol.ui.builder.AboutTabBuilder;
import com.mapcontrol.ui.builder.FileBrowserTabBuilder;
import com.mapcontrol.ui.builder.FileUploadTabBuilder;
import com.mapcontrol.ui.builder.LogTabBuilder;
import com.mapcontrol.ui.builder.ProjectionTabBuilder;
import com.mapcontrol.ui.builder.HomeScreenTabBuilder;
import com.mapcontrol.ui.builder.SettingsTabBuilder;
import com.mapcontrol.ui.builder.SplitScreenTabBuilder;
import com.mapcontrol.ui.builder.SideRailBuilder;
import com.mapcontrol.ui.builder.TopBarBuilder;
import com.mapcontrol.ui.builder.VehicleInfoTabBuilder;
import com.mapcontrol.ui.builder.WallpaperThemesTabBuilder;
import com.mapcontrol.ui.builder.WelcomeSoundTabBuilder;
import com.mapcontrol.ui.builder.WifiTabBuilder;
import com.mapcontrol.util.DialogHelper;
import com.mapcontrol.ui.setup.SetupAssistant;
import com.mapcontrol.util.DisplayHelper;
import com.mapcontrol.nav.GoogleMapsNavNotificationCoordinator;
import com.mapcontrol.util.ClusterNavigationState;
import com.mapcontrol.util.ImmersiveFullscreenHelper;
import com.mapcontrol.util.LauncherModeManager;
import com.mapcontrol.ui.menu.MenuTabs;
import com.mapcontrol.ui.setup.SetupMenu;
import com.mapcontrol.launcher.HomeLauncherActivity;
import com.mapcontrol.util.TargetPackageStore;
import com.mapcontrol.vehicle.VehicleMetricsRepository;
import com.mapcontrol.vehicle.VehicleQuickControls;
import com.mapcontrol.vehicle.SunroofGestureOverlayManager;
import com.mapcontrol.util.LinkOpener;
import com.mapcontrol.ui.theme.UiStyles;
import com.mapcontrol.ui.HeaderStatusMonitor;

public class MainActivity extends AppCompatActivity {

    /** Yüzen yansıtma çubuğundan hedef uygulama seçiciyi açmak için {@link Intent} extra anahtarı. */
    public static final String EXTRA_OPEN_PROJECTION_TARGET_PICKER = "com.mapcontrol.extra.OPEN_PROJECTION_TARGET_PICKER";
    /** Açılışta seçilecek sekme indeksi (int extra); yoksa Wi-Fi sekmesi. Yeni launcher "Ayarlar" için kullanır. */
    public static final String EXTRA_OPEN_TAB = "com.mapcontrol.extra.OPEN_TAB";
    public static final int TAB_WIFI = 0;
    public static final int TAB_SETTINGS = 7;
    public static final int TAB_HOME_SCREEN = 17;
    private static final int TAB_EQUALIZER = 11;
    public static final int TAB_CLIMATE_AUTOMATION = 12;
    public static final int TAB_FACE_RECOGNITION = 13;
    public static final int TAB_CAMERA_360 = 14;
    public static final int TAB_SPLIT_SCREEN = 15;
    public static final int TAB_SUNROOF_AUTOMATION = 16;
    public static final int TAB_DRIVE_AUTOMATION = SideRailBuilder.TAB_DRIVE_AUTOMATION;
    private static final int TAB_EXTRA = SideRailBuilder.TAB_EXTRA;
    public static final int TAB_WALLPAPER_THEMES = SideRailBuilder.TAB_WALLPAPER_THEMES;
    public static final int TAB_FILE_BROWSER = SideRailBuilder.TAB_FILE_BROWSER;
    public static final int TAB_ABOUT = SideRailBuilder.TAB_ABOUT;
    private ScrollView climateAutomationScrollView;
    private ScrollView faceRecognitionScrollView;
    private ScrollView sunroofAutomationScrollView;
    private ScrollView wallpaperThemesScrollView;
    private ClimateAutomationTabBuilder climateAutomationTabBuilder;
    private DmsFaceRecognitionTabBuilder dmsFaceRecognitionTabBuilder;
    private SunroofAutomationTabBuilder sunroofAutomationTabBuilder;
    private DriveAutomationTabBuilder driveAutomationTabBuilder;
    private ScrollView driveAutomationScrollView;
    private WallpaperThemesTabBuilder wallpaperThemesTabBuilder;
    private FileBrowserTabBuilder fileBrowserTabBuilder;
    private AboutTabBuilder aboutTabBuilder;
    private boolean faceRecognitionStatusBroadcastRegistered;
    private final BroadcastReceiver faceRecognitionStatusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (dmsFaceRecognitionTabBuilder != null) {
                dmsFaceRecognitionTabBuilder.refresh();
            }
        }
    };
    private TextView tvLogs;
    private ScrollView scrollView;
    /** Log sekmesi metni; sınırsız büyüyüp her satırda tamamı yeniden çizilince ana iş parçacığını kasıyordu. */
    private final StringBuilder logBuffer = new StringBuilder();
    static final int LOG_BUFFER_MAX_CHARS = 64 * 1024;
    static final int LOG_BUFFER_KEEP_CHARS = 48 * 1024;
    private volatile boolean logRenderPending;
    private Handler handler;
    private volatile boolean isNavigationOpen = false; // Navigasyon durumu
    private String targetPackage = ""; // Seçilen uygulama paketi
    private ClusterDisplayManager clusterDisplayManager;
    private TextView targetAppLabel; // Seçilen uygulamayı gösteren TextView
    private FrameLayout tabContentArea; // Tab içerik alanı
    private LinearLayout settingsTabContent; // Ayarlar tab içeriği
    private ScrollView settingsScrollView; // Ayarlar tab ScrollView
    private LinearLayout projectionTabContent; // Yansıtma tab içeriği
    private ScrollView projectionScrollView; // Yansıtma tab ScrollView
    private LinearLayout wifiTabContent; // Wi-Fi tab içeriği
    private WifiTabBuilder wifiTabBuilder;
    private LinearLayout logTabContent; // LOG tab içeriği
    private LinearLayout appsTabContent; // Uygulamalar tab içeriği
    private AppsTabBuilder appsTabBuilder;
    private LinearLayout driveModeTabContent; // Hafıza Modu tab içeriği
    private ScrollView driveModeScrollView; // Hafıza Modu tab ScrollView
    private FileUploadTabBuilder fileUploadTabBuilder;
    private static final String STATE_PAIR_PAGE = "transferPairPage";
    private boolean restorePairPage;
    private WelcomeSoundTabBuilder welcomeSoundTabBuilder;
    private final ActivityResultLauncher<Intent> welcomeAudioPicker =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (welcomeSoundTabBuilder != null) {
                            welcomeSoundTabBuilder.onAudioPicked(result);
                        }
                    });
    private final ActivityResultLauncher<Intent> wallpaperImagePicker =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (wallpaperThemesTabBuilder != null) {
                            wallpaperThemesTabBuilder.onImagePicked(result);
                        }
                    });
    private EqualizerTabBuilder equalizerTabBuilder;
    private VehicleInfoTabBuilder vehicleInfoTabBuilder;
    private VehicleMetricsRepository vehicleMetricsRepository;
    private ScrollView vehicleInfoScrollView;
    private SettingsTabBuilder settingsTabBuilder;
    private HomeScreenTabBuilder homeScreenTabBuilder;
    private DriveModeTabBuilder driveModeTabBuilder;
    private AssistTabBuilder assistTabBuilder;
    private LogTabBuilder logTabBuilder;
    private Camera360TabBuilder camera360TabBuilder;
    private android.view.View camera360TabContent;
    private SplitScreenTabBuilder splitScreenTabBuilder;
    /** Bu görev, Android'in Ana Ekran (HOME) isteğiyle mi başlatıldı? */
    private volatile int currentTab = 0; // 0=Wi-Fi, 1=Web, 2=(boş; Profil kaldırıldı), 3=Yansıtma, 4=LOG, 5=Uygulamalar, 6=Hafıza, 7=Ayarlar, 8=Açılış Sesi, 9=Araç Bilgi, 11=Ekolayzer
    private WebServerManager webServerManager; // HTTP Server Manager (sahibi WebServerHost; activity kapanınca kapanmaz)
    private WebServerHost webServerHost;
    private WebServerManager.WebServerListener webServerListener;
    private ServiceInitializer serviceInitializer;
    private SideRailBuilder sideRailBuilder;
    /** {@link ClusterVDBusTestActivity} bench — yalnızca görünürken; {@link #onResume()} atanır. */
    private static volatile MainActivity sBenchHost;
    /** Oturumda LOG sekmesine ilk geçişte hoşgeldin TTS bir kez */
    private boolean logWelcomeTtsDone;
    private TextToSpeech systemTts;
    private String pendingTtsText;
    private TextView topBarTitle; // Üst bar başlığı (dinamik)
    private FrameLayout mainRootContainer;
    /** Gece/gündüz uiMode — Activity recreate etmeden soft tema yenilemek için. */
    private int lastNightModeUiBits = -1;
    private final boolean[] tabNeedsRebuild = new boolean[TAB_ABOUT + 1];
    // İki görev aynı süreçte, tüm sekme geçişleri ana iş parçacığında. Arka plandaki tam
    // arayüz, launcher'da açılmış sekmelerin eski görünümlerini ilk kullanımda yeniler.
    private static final int[] launcherTabVisits = new int[TAB_ABOUT + 1];
    private final int[] seenLauncherVisits = launcherTabVisits.clone();
    /** Son uygulanan yön; configChanges orientation activity'yi yeniden kurmaz. */
    private int lastOrientation = -1;
    /** Son yerleşimin genişliği; {@link #mountShell} içerik genişliğini piksel olarak sabitler. */
    private int lastScreenWidthDp = -1;
    private LinearLayout shellHost;
    private boolean portraitShell;
    private LinearLayout sideRail; // Sol kenar çubuğu kök view'ı (Launcher modunda gizlenebilir)
    private LinearLayout mainContent; // Ana içerik kök view'ı (Launcher modunda tam genişlik olur)
    private LinearLayout.LayoutParams mainContentParams;
    private int sidebarWidthPx;
    private boolean contentWide;
    /** Kamera 360 izleme ekrani tam ekranda: ust cubuk gizli. */
    private boolean contentFullscreen;
    private int screenWidthPx;
    private TopBarBuilder topBarBuilder;
    private LinearLayout topBar;
    private HeaderStatusMonitor headerStatusMonitor;
    private boolean activityStarted;
    /** Menü yumuşatması: içerik alfa’sı değil, tema renkli örtü. İptal edilen geçiş burada durur. */
    private final IdentityHashMap<View, ValueAnimator> transitionVeils = new IdentityHashMap<>();
    private ProjectionTabBuilder projectionTabBuilder;
    /** Yüzen kontrolden veya tekilleştirilmiş intent ile hedef uygulama diyaloğu ertelenmiş. */
    private boolean deferredOpenProjectionTargetPicker;
    private boolean targetPackageBroadcastRegistered;
    private boolean navigationClusterBroadcastRegistered;
    private boolean googleMapsNavBroadcastRegistered;
    private final BroadcastReceiver navigationClusterStateReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null
                    || !ClusterNavigationState.ACTION_NAVIGATION_CLUSTER_STATE.equals(intent.getAction())) {
                return;
            }
            boolean open = intent.getBooleanExtra(ClusterNavigationState.EXTRA_IS_OPEN, false);
            if (handler != null) {
                handler.post(() -> applyNavigationClusterOpenFromBus(open));
            } else {
                applyNavigationClusterOpenFromBus(open);
            }
        }
    };
    private final BroadcastReceiver googleMapsNavSnapshotReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null
                    || !GoogleMapsNavNotificationCoordinator.ACTION_GOOGLE_MAPS_NAV_SNAPSHOT
                            .equals(intent.getAction())) {
                return;
            }
            Runnable apply = () -> {
                if (projectionTabBuilder != null) {
                    projectionTabBuilder.updateGoogleMapsNavSummary(
                            GoogleMapsNavNotificationCoordinator.getLastSnapshot());
                }
            };
            if (handler != null) {
                handler.post(apply);
            } else {
                apply.run();
            }
        }
    };
    private final BroadcastReceiver targetPackageUpdatedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (handler != null) {
                handler.post(() -> {
                    loadTargetPackage();
                    updateTargetLabel();
                });
            }
        }
    };

    private static final String SETUP_STATE = "setupAssistant";
    private SetupAssistant setup;
    private boolean replaySetup;
    private View launchSplashRoot;
    private ApkSessionInstaller.Listener apkSessionListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Ana Ekran (HOME) rolü artık com.mapcontrol.launcher.HomeLauncherActivity'de; HOME
        // intent'i yine de buraya düşerse yeni launcher'a yönlendir.
        if (LauncherModeManager.isHomeIntent(getIntent())) {
            openHomeLauncher();
            finish();
            return;
        }

        handler = new Handler(Looper.getMainLooper());
        // Güncelleme/yeniden kurulum alias'ı manifest varsayılanına (kapalı) döndürür; tercihle eşitle.
        LauncherModeManager.syncAliasWithPreference(this);
        if (savedInstanceState == null && getIntent() != null
                && getIntent().getBooleanExtra(EXTRA_OPEN_PROJECTION_TARGET_PICKER, false)) {
            deferredOpenProjectionTargetPicker = true;
            getIntent().removeExtra(EXTRA_OPEN_PROJECTION_TARGET_PICKER);
        }
        if (savedInstanceState == null) handleInstallResult(getIntent());

        restorePairPage = savedInstanceState != null && savedInstanceState.getBoolean(STATE_PAIR_PAGE);
        createSettingsUi(savedInstanceState);
    }

    protected final boolean requiresSetup(Bundle restored) {
        SharedPreferences prefs = TargetPackageStore.prefs(this);
        return !prefs.getBoolean("disclaimerAccepted", false)
                || !prefs.getBoolean(SetupAssistant.COMPLETED, false) || restored != null;
    }

    /** Launcher aynı sekmeleri kendi sayfasına yerleştirir, tam arayüzü kurmaz. */
    protected void createSettingsUi(Bundle savedInstanceState) {
        // Cold start: önce splash boyansın — initializeApp uzun sürer, siyah frame olmasın
        launchSplashRoot = DisplayHelper.createAppLaunchSplashView(this);
        setContentView(launchSplashRoot);

        Bundle restored = savedInstanceState == null ? SetupAssistant.pendingInstall(this)
                : savedInstanceState.getBundle(SETUP_STATE);
        if (requiresSetup(restored)) {
            handler.post(() -> showAssistant(restored));
        } else {
            handler.post(this::initializeApp);
        }
    }

    private boolean vdbusBridgeAcquired;

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (currentTab == MenuTabs.FILE && fileUploadTabBuilder != null) {
            outState.putBoolean(STATE_PAIR_PAGE, fileUploadTabBuilder.isPairPageShown());
        }
        if (setup != null) outState.putBundle(SETUP_STATE, setup.save());
        else if (replaySetup) outState.putBundle(SETUP_STATE, new Bundle());
    }

    private void showAssistant(Bundle restored) {
        if (isFinishing() || isDestroyed()) return;
        DisplayHelper.stopAppLaunchSplashAnimations();
        applyThemedWindowBackground();
        int previousInputMode = getWindow().getAttributes().softInputMode;
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setup = new SetupAssistant(this, restored, new SetupAssistant.Host() {
            @Override public AppsTabBuilder store() {
                ensureAppsBuilder();
                return appsTabBuilder;
            }

            @Override public void project(String pkg) {
                saveTargetPackage(pkg);
                ensureClusterManager();
                acquireKeyBridge();
                clusterDisplayManager.openClusterDisplay();
            }

            @Override public void complete(Boolean launcher, boolean manualProjection) {
                setup.close();
                getWindow().setSoftInputMode(previousInputMode);
                setup = null;
                initializeApp();
                if (launcher == null) {
                    switchTab(TAB_SETTINGS);
                    return;
                }
                if (manualProjection) switchTab(MenuTabs.PROJECTION);
                if (launcher != LauncherModeManager.isEnabled(MainActivity.this)) {
                    if (launcher) enterLauncherMode();
                    else exitLauncherMode();
                }
                if (launcher && !manualProjection && LauncherModeManager.isDefaultHome(MainActivity.this)) {
                    openHomeLauncher();
                }
            }
        });
        launchSplashRoot = setup.getRoot();
        setContentView(launchSplashRoot);
    }

    private void showMenuSetupDialog() {
        SetupMenu.edit(this, () -> {
            if (sideRailBuilder != null) sideRailBuilder.applyMenuProfile();
        });
    }

    /**
     * Dosyalar sekmesinden APK: Uygulamalar sekmesiyle aynı kurulum akışı. Uygulama yönetimi
     * sorumluluk reddi daha önce kabul edilmediyse önce o gösterilir.
     */
    private void installApkFromFileBrowser(java.io.File apk) {
        if (appsTabBuilder == null) {
            return;
        }
        withAppManagementConsent(() -> appsTabBuilder.installApkFile(apk));
    }

    private void showAppManagementDisclaimer() {
        withAppManagementConsent(() -> {
            switchTab(5);
            if (sideRailBuilder != null) {
                sideRailBuilder.setSelectionForTabIndex(5);
            }
        });
    }

    protected final void withAppManagementConsent(Runnable open) {
        SharedPreferences prefs = TargetPackageStore.prefs(this);
        if (prefs.getBoolean("appManagementDisclaimerAccepted", false)) {
            open.run();
            return;
        }
        DialogHelper.showAppManagementDisclaimer(this, () -> {
            prefs.edit().putBoolean("appManagementDisclaimerAccepted", true).apply();
            open.run();
        }, () -> {});
    }

    /**
     * Kurulumda seçilen uygulamayı ana arayüzü kurmadan yansıtmak için de kullanılır.
     */
    private void ensureClusterManager() {
        if (clusterDisplayManager != null) return;
        clusterDisplayManager = new ClusterDisplayManager(this,
                new ClusterDisplayManager.ClusterCallback() {
                    @Override
                    public void onNavigationStateChanged(boolean isOpen) {
                        isNavigationOpen = isOpen;
                        ClusterNavigationState.setLastKnownOpen(isOpen);
                        if (topBarBuilder != null) topBarBuilder.setProjectionActive(isOpen);
                        if (projectionTabBuilder != null) {
                            projectionTabBuilder.refreshProjectionStatusUi();
                        }
                    }

                    @Override
                    public String getTargetPackage() {
                        return targetPackage;
                    }

                    @Override
                    public void log(String message) {
                        MainActivity.this.log(message);
                    }
                });
    }

    private void acquireKeyBridge() {
        if (!vdbusBridgeAcquired) {
            vdbusBridgeAcquired = true;
            MapControlVDBusKeyBridge.acquire(this);
        }
    }

    private void ensureAppsBuilder() {
        if (appsTabBuilder != null) return;
        appsTabBuilder = new AppsTabBuilder(this, new AppsTabBuilder.AppsCallback() {
            @Override
            public boolean isSystemOrPrivApp(ApplicationInfo appInfo) {
                return MainActivity.this.isSystemOrPrivApp(appInfo);
            }

            @Override
            public boolean isSystemOrPrivApp(String packageName) {
                return MainActivity.this.isSystemOrPrivApp(packageName);
            }

            @Override
            public void log(String msg) {
                MainActivity.this.log(msg);
            }
        });
        appsTabContent = MainActivity.this.appsTabBuilder.getTabContent();
        apkSessionListener = (status, message) -> handler.post(() -> onApkSessionStatus(status, message));
        ApkSessionInstaller.setListener(apkSessionListener);
    }

    private void createProjectionTab(SharedPreferences prefs) {
        // Yansıtma tab içeriği (Builder)
        projectionTabBuilder = new ProjectionTabBuilder(this, prefs,
                new ProjectionTabBuilder.ProjectionCallback() {
                    @Override
                    public void onOpenCluster(ClusterDisplayManager.DisplayArea area) {
                        clusterDisplayManager.openClusterDisplay(area);
                    }

                    @Override
                    public void onCloseCluster() {
                        clusterDisplayManager.closeClusterDisplay(true);
                    }

                    @Override
                    public void onSavePowerMode(int mode) {
                        savePrefInt("powerModeSetting", mode);
                    }

                    @Override
                    public void onStartKeyEventListener() {
                        MapControlVDBusKeyBridge.start();
                    }

                    @Override
                    public void onStopKeyEventListener() {
                        MapControlVDBusKeyBridge.stop();
                    }

                    @Override
                    public String getTargetPackage() {
                        return targetPackage;
                    }

                    @Override
                    public void onTargetPackageSelected(String packageName) {
                        saveTargetPackage(packageName);
                        updateTargetLabel();
                        log("Seçilen uygulama: " + targetPackage);
                    }

                    @Override
                    public boolean isSystemOrPrivApp(ApplicationInfo appInfo) {
                        return MainActivity.this.isSystemOrPrivApp(appInfo);
                    }

                    @Override
                    public void log(String msg) {
                        MainActivity.this.log(msg);
                    }

                    @Override
                    public void onBringToMainDisplayCheckClusterSplash() {
                        if (clusterDisplayManager != null) {
                            clusterDisplayManager.showBootSplashOnClusterIfNoForegroundApp();
                        }
                    }
                });
        projectionScrollView = projectionTabBuilder.getScrollView();
        projectionTabContent = projectionTabBuilder.getProjectionTabContent();
        targetAppLabel = projectionTabBuilder.getTargetAppLabel();
        tryConsumeDeferredProjectionTargetPicker();
    }

    private void createDriveModeTab(SharedPreferences prefs) {
        // === HAFIZA MODU TAB İÇERİĞİ ===
        driveModeTabBuilder = new DriveModeTabBuilder(this, prefs,
                new DriveModeTabBuilder.DriveModeCallback() {
                    @Override
                    public void onModeSelected(int modeValue) {
                        savePrefInt("driveModeSetting", modeValue);
                        if (sideRailBuilder != null) sideRailBuilder.refreshDriveMemoryColor();
                        log("Hafıza modu kaydedildi: " + modeValue);
                        if (headerStatusMonitor != null) {
                            headerStatusMonitor.refresh();
                        }
                    }

                    @Override
                    public void log(String msg) {
                        MainActivity.this.log(msg);
                    }
                });
        driveModeScrollView = driveModeTabBuilder.getScrollView();
        driveModeTabContent = driveModeTabBuilder.getTabContent();

        assistTabBuilder = new AssistTabBuilder(this, prefs,
                new AssistTabBuilder.AssistCallback() {
                    @Override
                    public void onSettingChanged(String key, int value) {
                        saveAssistSetting(key, value);
                    }

                    @Override
                    public void onSafetyWarningRequired(String key, int value, Runnable onUserConfirmed) {
                        DialogHelper.showSafetyWarningDialog(MainActivity.this, key, value, onUserConfirmed);
                    }

                    @Override
                    public void log(String message) {
                        MainActivity.this.log(message);
                    }
                });
        driveModeTabContent.addView(assistTabBuilder.build(), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private void createWifiTab() {
        wifiTabBuilder = new WifiTabBuilder(this, msg -> MainActivity.this.log(msg));
        wifiTabContent = wifiTabBuilder.getTabContent();
    }

    private void createHomeScreenTab() {
        homeScreenTabBuilder = new HomeScreenTabBuilder(this, new HomeScreenTabBuilder.Callback() {
            @Override
            public void log(String msg) {
                MainActivity.this.log(msg);
            }

            @Override
            public void onLauncherModeChanged(boolean enabled) {
                if (enabled) {
                    enterLauncherMode();
                } else {
                    exitLauncherMode();
                }
            }
        });
    }

    /** Yalnız açılan sayfayı kur. Özellikle Wi-Fi taraması ve mağaza isteği çarka basınca başlamasın. */
    protected final void showLauncherTab(FrameLayout parent, int tab) {
        SharedPreferences prefs = TargetPackageStore.prefs(this);
        if (currentTab == MenuTabs.APPS && appsTabBuilder != null) appsTabBuilder.onTabHidden();
        switch (tab) {
            case MenuTabs.HOME_SCREEN:
            case MenuTabs.FILE:
            case MenuTabs.EQUALIZER:
            case MenuTabs.SPLIT_SCREEN:
                break; // attachTabContent oluşturur veya günceller.
            case MenuTabs.WIFI:
                if (wifiTabBuilder == null) createWifiTab();
                else wifiTabBuilder.updateWifiStatus();
                break;
            case MenuTabs.PROJECTION:
                if (projectionTabBuilder == null) {
                    loadTargetPackage();
                    ensureClusterManager();
                    acquireKeyBridge();
                    createProjectionTab(prefs);
                    autoSelectPreferredApp();
                }
                projectionTabBuilder.refreshProjectionStatusUi();
                projectionTabBuilder.updateGoogleMapsNavSummary(GoogleMapsNavNotificationCoordinator.getLastSnapshot());
                break;
            case MenuTabs.DRIVE_MODE:
                if (driveModeTabBuilder == null) createDriveModeTab(prefs);
                break;
            case MenuTabs.APPS:
                if (appsTabBuilder == null) {
                    ensureAppsBuilder();
                    appsTabBuilder.loadAppsFromServer();
                }
                appsTabBuilder.onTabVisible();
                break;
            default:
                throw new IllegalArgumentException("Launcher sekmesi: " + tab);
        }
        launcherTabVisits[tab]++;
        currentTab = tab;
        parent.removeAllViews();
        attachTabContent(parent, tab);
    }

    private void initializeApp() {
        // SharedPreferences (tüm bölümler için ortak)
        SharedPreferences prefs = getSharedPreferences("MapControlPrefs", MODE_PRIVATE);
        // SharedPreferences'tan targetPackage'ı yükle
        loadTargetPackage();

        ensureClusterManager();
        isNavigationOpen = ClusterNavigationState.getLastKnownOpen();

        // Servisleri başlat ve log alıcıyı kaydet
        serviceInitializer = new ServiceInitializer(this,
                new ServiceInitializer.ServiceCallback() {
                    @Override
                    public void onLogReceived(String message) {
                        MainActivity.this.log(message);
                    }

                    @Override
                    public void log(String msg) {
                        MainActivity.this.log(msg);
                    }
                });
        serviceInitializer.onCreate();
        

        // FrameLayout (Ana container - overlay için)
        mainRootContainer = new FrameLayout(this);
        UiStyles.setRootBackground(mainRootContainer);

        // Sol sabit kenar çubuğu (Builder)
        sideRailBuilder = new SideRailBuilder(this, prefs,
                new SideRailBuilder.SideRailCallback() {
                    @Override
                    public void onTabSelected(int tabIndex, String title) {
                        if (tabIndex == 8 && welcomeSoundTabBuilder != null) {
                            welcomeSoundTabBuilder.showPublicSound();
                        }
                        crossfadeContent(() -> {
                            switchTab(tabIndex);
                        });
                    }

                    @Override
                    public void onAppManagementRequested() {
                        showAppManagementDisclaimer();
                    }

                    @Override
                    public void log(String msg) {
                        MainActivity.this.log(msg);
                    }

                    @Override
                    public void onHomeRequested() {
                        returnToLauncherHome();
                    }

                    @Override
                    public void onBackPressedRequested() {
                        onBackPressed();
                    }
                });
        // Ana içerik alanı (yatayda sağ kolon, dikeyde şeridin altı)
        LinearLayout mainContent = new LinearLayout(this);
        mainContent.setOrientation(LinearLayout.VERTICAL);
        mainContent.setBackgroundColor(UiStyles.color(this, R.color.transparent));
        this.mainContent = mainContent;
        
        // Üst başlık bar (Builder)
        topBarBuilder = new TopBarBuilder(this,
                new TopBarBuilder.TopBarCallback() {
                    @Override
                    public void onStatusSelected(int tabIndex) {
                        crossfadeContent(() -> switchTab(tabIndex));
                        if (sideRailBuilder != null) sideRailBuilder.setSelectionForTabIndex(tabIndex);
                    }

                    @Override
                    public void onLogTabToggle(boolean show) {
                        if (logTabContent != null) {
                            logTabContent.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
                        }
                        if (show) {
                            switchTab(4);
                        } else if (currentTab == 4) {
                            switchTab(0);
                        }
                    }

                    @Override
                    public void log(String msg) {
                        MainActivity.this.log(msg);
                    }
                });
        topBar = topBarBuilder.build();
        topBarTitle = topBarBuilder.getTitleView();
        
        // Status widgets TopBar içine taşındı

        // Tab içerik alanı (FrameLayout: launcher park ederken SurfaceView GONE olmasın)
        tabContentArea = new FrameLayout(this);
        tabContentArea.setPadding(0, 0, 0, 0);
        UiStyles.setTabContentBackdrop(tabContentArea);
        LinearLayout.LayoutParams tabContentParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 1f);

        mainContent.addView(topBar, new LinearLayout.LayoutParams(-1, -2));
        mainContent.addView(tabContentArea, tabContentParams);
        mountShell(isPortraitConfiguration());
        
        // Sunucu activity'ye bağlı değildir: WebServerHost uygulama genelinde tek örnektir (MapControlService de kullanır).
        webServerHost = WebServerHost.get(this);
        webServerManager = webServerHost.manager();
        webServerListener = new WebServerManager.WebServerListener() {
            @Override
            public void onServerStarted(int port, String localIp) {
                handler.post(() -> {
                    String serverUrl = "http://" + localIp + ":" + port;
                    if (headerStatusMonitor != null) headerStatusMonitor.refresh();
                    log("Web Server başlatıldı: " + serverUrl);
                });
            }

            @Override
            public void onServerStopped() {
                handler.post(() -> {
                    if (headerStatusMonitor != null) headerStatusMonitor.refresh();
                    log("Web Server durduruldu");
                });
            }

            @Override
            public void onError(String error) {
                handler.post(() -> {
                    if (headerStatusMonitor != null) headerStatusMonitor.refresh();
                    log("Web Server hatası: " + error);
                });
            }

            @Override
            public void onInstallApk(String fileName) {
                handler.post(() -> {
                    if (appsTabBuilder != null) appsTabBuilder.installApkFile(fileName);
                });
            }

            @Override
            public void onDeleteApp(String packageName) {
                handler.post(() -> {
                    if (appsTabBuilder != null) appsTabBuilder.deleteApp(packageName);
                });
            }

            @Override
            public void onLaunchApp(String packageName) {
                handler.post(() -> {
                    if (appsTabBuilder != null) appsTabBuilder.launchApp(packageName);
                });
            }

            @Override
            public void onLog(String message) {
                handler.post(() -> {
                    log(message);
                });
            }

            @Override
            public void onOpenMapUrl(String url) {
                handler.post(() -> LinkOpener.open(MainActivity.this, url, MainActivity.this::log));
            }

            @Override
            public void onTypeKeyboardText(String text, boolean showDeviceFeedback) {
                handler.post(() -> {
                    if (!GlobalBackService.isRegisteredInSystemAccessibilitySettings(MainActivity.this)) {
                        if (showDeviceFeedback) {
                            Toast.makeText(MainActivity.this,
                                    "Ayarlar > Erişilebilirlik: Global Back servisini açın; diğer uygulamada girdi alanının odaklı olması gerekir.",
                                    Toast.LENGTH_LONG).show();
                        }
                        return;
                    }
                    if (GlobalBackService.typeIntoFocusedField(MainActivity.this, text)) {
                        if (showDeviceFeedback) {
                            Toast.makeText(MainActivity.this, R.string.web_text_sent, Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        if (showDeviceFeedback) {
                            Toast.makeText(MainActivity.this,
                                    "Metin eklenemedi. Hedef uygulamada arama/Metin alanına bir kez dokunup odağın açık olduğundan emin olun (bazı uygulamalar ağaçta desteklemez).",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        };

        createProjectionTab(prefs);
        createDriveModeTab(prefs);
        createWifiTab();

        logTabBuilder = new LogTabBuilder(this, new LogTabBuilder.LogCallback() {
            @Override
            public void onClearLogs() {
                synchronized (logBuffer) {
                    logBuffer.setLength(0);
                }
                if (logTabBuilder != null && logTabBuilder.getLogsTextView() != null) {
                    logTabBuilder.getLogsTextView().setText("");
                }
                log("Loglar temizlendi");
            }

            @Override
            public void log(String msg) {
                MainActivity.this.log(msg);
            }

            @Override
            public void onReadAloud(String text) {
                speakTtsText(text);
            }

            @Override
            public void onWelcomeTts() {
                speakTtsText(getString(R.string.log_tts_welcome_phrase));
            }

            @Override
            public void onOpenSoundGenerate() {
                crossfadeContent(() -> {
                    if (welcomeSoundTabBuilder != null) {
                        welcomeSoundTabBuilder.openGenerateTools();
                    }
                    switchTab(8);
                    if (topBarTitle != null) {
                        topBarTitle.setText(R.string.welcome_sound_title);
                    }
                    if (sideRailBuilder != null) {
                        sideRailBuilder.setSelectionForTabIndex(8);
                    }
                });
            }
        });
        logTabContent = logTabBuilder.getTabContent();
        tvLogs = logTabBuilder.getLogsTextView();
        scrollView = logTabBuilder.getScrollView();

        welcomeSoundTabBuilder = new WelcomeSoundTabBuilder(this, prefs, welcomeAudioPicker);
        camera360TabBuilder = new Camera360TabBuilder(this);
        camera360TabContent = camera360TabBuilder.getTabContent();
        camera360TabBuilder.setWideListener(this::setContentWide);
        camera360TabBuilder.setFullscreenListener(this::setContentFullscreen);
        camera360TabBuilder.setSubpageListener((isNested, subpageTitle) -> {
            if (currentTab == TAB_CAMERA_360 && topBarBuilder != null) {
                if (isNested && subpageTitle != null && !subpageTitle.isEmpty()) {
                    topBarBuilder.setTitle(subpageTitle);
                } else {
                    topBarBuilder.setTitle(tabTitle(TAB_CAMERA_360));
                }
            }
        });


        climateAutomationTabBuilder = new ClimateAutomationTabBuilder(this, prefs,
                msg -> MainActivity.this.log(msg));
        rebuildClimateAutomationTab();

        sunroofAutomationTabBuilder = new SunroofAutomationTabBuilder(this,
                msg -> MainActivity.this.log(msg));
        rebuildSunroofAutomationTab();

        driveAutomationTabBuilder = new DriveAutomationTabBuilder(this,
                msg -> MainActivity.this.log(msg));

        wallpaperThemesTabBuilder = new WallpaperThemesTabBuilder(this,
                wallpaperImagePicker,
                msg -> MainActivity.this.log(msg));

        fileBrowserTabBuilder = new FileBrowserTabBuilder(this, new FileBrowserTabBuilder.Callback() {
            @Override
            public void log(String message) {
                MainActivity.this.log(message);
            }

            @Override
            public void installApk(java.io.File apk) {
                installApkFromFileBrowser(apk);
            }

            @Override
            public void openPhoneUpload() {
                crossfadeContent(() -> switchTab(1));
            }
        });

        dmsFaceRecognitionTabBuilder = new DmsFaceRecognitionTabBuilder(this, prefs,
                msg -> MainActivity.this.log(msg));
        faceRecognitionScrollView = new ScrollView(this);
        faceRecognitionScrollView.setFillViewport(true);
        faceRecognitionScrollView.addView(dmsFaceRecognitionTabBuilder.build(),
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT));

        vehicleMetricsRepository = VehicleMetricsRepository.getInstance(getApplicationContext());
        headerStatusMonitor = new HeaderStatusMonitor(this, topBarBuilder,
                () -> webServerManager != null && webServerManager.isRunning());
        if (activityStarted) headerStatusMonitor.start();
        // Onbellek yalnizca dinleyici varken doluyordu; hiz overlay'i (ve launcher)
        // icin izlemeyi bastan acik tut (VDBus olay gudumlu, hafif).
        vehicleMetricsRepository.startMonitoring();
        // Kontak, ağ ve bekçi tetikleyicileri WebServerHost'ta (servis de başlatır); burada yalnızca arayüz bağlanır.
        // Sunucunun şu anki durumu ve activity yokken kuyruğa alınan komutlar bağlanınca iletilir.
        webServerHost.attachUi(webServerListener);

        vehicleInfoTabBuilder = new VehicleInfoTabBuilder(this, vehicleMetricsRepository,
                msg -> MainActivity.this.log(msg));
        vehicleInfoScrollView = vehicleInfoTabBuilder.getScrollView();

        ensureAppsBuilder();

        // Ayarlar tab içeriği (Builder) — initializeApp içinde bir kez oluşturulur
        settingsTabBuilder = new SettingsTabBuilder(this, prefs,
                new SettingsTabBuilder.SettingsCallback() {
                    @Override
                    public void log(String msg) {
                        MainActivity.this.log(msg);
                    }

                    @Override
                    public String getCarToken() {
                        return prefs.getString("carToken", null);
                    }

                    @Override
                    public void onLauncherModeChanged(boolean enabled) {
                        if (enabled) {
                            enterLauncherMode();
                        } else {
                            exitLauncherMode();
                        }
                    }

                    @Override
                    public void onOpenHomeScreenTab() {
                        switchTab(TAB_HOME_SCREEN);
                    }

                    @Override
                    public void onMenuSetupRequested() {
                        showMenuSetupDialog();
                    }

                    @Override
                    public void onSetupRequested() {
                        replaySetup = true;
                        recreate();
                    }

                    @Override
                    public void onLocaleChanged() {
                        MainActivity.this.recreate();
                    }

                    @Override
                    public void onNightModeChanged(int mode) {
                        handler.post(() -> applyNightModeDynamically(mode));
                    }

                    @Override
                    public void onHeaderPositionChanged(boolean isBottom) {
                    }
                });
        aboutTabBuilder = new AboutTabBuilder(this, new AboutTabBuilder.Callback() {
            @Override
            public void log(String msg) {
                MainActivity.this.log(msg);
            }

            @Override
            public String getCarToken() {
                return prefs.getString("carToken", null);
            }

            @Override
            public void openAppsTab() {
                // Yan menüdeki Uygulamalar ile aynı kapı: uyarı kabul edilmediyse önce o sorulur.
                if (getSharedPreferences("MapControlPrefs", MODE_PRIVATE)
                        .getBoolean("appManagementDisclaimerAccepted", false)) {
                    crossfadeContent(() -> switchTab(5));
                } else {
                    showAppManagementDisclaimer();
                }
            }
        });
        settingsScrollView = settingsTabBuilder.getScrollView();
        settingsTabContent = settingsTabBuilder.getSettingsTabContent();

        lastOrientation = getResources().getConfiguration().orientation;
        lastScreenWidthDp = getResources().getConfiguration().screenWidthDp;
        lastNightModeUiBits = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        UiStyles.setUiModeOverride(getResources().getConfiguration());
        presentMainUi(mainRootContainer);

        applyLauncherChrome(LauncherModeManager.isEnabled(this));
        switchTab(0);
        applyOpenTabExtra(getIntent());
        
        // Uygulamaları yükle
        if (appsTabBuilder != null) appsTabBuilder.loadAppsFromServer();

        acquireKeyBridge();

        // Otomatik seçim modu: Uygulama açıldığında önerilen uygulamayı otomatik seç
        autoSelectPreferredApp();
    }

    /** Splash → ana UI (splash initializeApp süresince zaten görünürdü). */
    private void presentMainUi(View mainRoot) {
        setTheme(R.style.Theme_MapControl);
        DisplayHelper.stopAppLaunchSplashAnimations();
        launchSplashRoot = null;
        setContentView(mainRoot);
        applyThemedWindowBackground();
    }

    /**
     * Pencere arka planı açılış splash temasında kalır. Menü yumuşatması veya alfa düşüşü
     * bu yüzeyi gösterince gece modunda açık gradient flaş gibi patlar; güncel paleti bas.
     */
    private void applyThemedWindowBackground() {
        if (getWindow() == null) {
            return;
        }
        Drawable background = UiStyles.drawable(this, R.drawable.bg_root_gradient);
        if (background != null) {
            getWindow().setBackgroundDrawable(background);
        }
        // uiMode configChanges yüzünden Activity yeniden kurulmaz; tema XML'indeki
        // status/navigation renkleri pencereye bir kez yapışır. Gündüz #E8ECF3 bu yüzden kalır.
        int bar = UiStyles.color(this, R.color.backgroundColor);
        getWindow().setStatusBarColor(bar);
        getWindow().setNavigationBarColor(bar);
        int night = UiStyles.uiModeContext(this).getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        boolean lightBars = night != Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(lightBars);
            controller.setAppearanceLightNavigationBars(lightBars);
        }
    }

    /**
     * logcat'i dinleyerek SMS servisinden gelen key event'leri yakalar.
     * VDS-SMS-SourceFile tag'ini ve keyCode pattern'ini dinler.
     */
    private Thread keyEventLogcatThread;
    private volatile boolean keyEventLogcatRunning = false;
    
    private void playSoftAlert() {
        AlertSoundHelper.playSoftAlert(this, msg -> MainActivity.this.log(msg));
    }

    /**
     * Bir uygulamanın sistem uygulaması veya priv-app olup olmadığını kontrol eder
     */
    /**
     * ApplicationInfo ile sistem/priv uygulaması kontrolü (WebServerManager'daki gibi)
     */
    private boolean isSystemOrPrivApp(ApplicationInfo appInfo) {
        try {
            if (appInfo == null) {
                return true;
            }
            
            // com.mapcontrol hariç tut
            if ("com.mapcontrol".equals(appInfo.packageName)) {
                return false;
            }
            
            // Sistem uygulaması kontrolü
            boolean isSystemApp = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            boolean isUpdatedSystemApp = (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            
            if (isSystemApp || isUpdatedSystemApp) {
                return true;
            }
            
            // Priv-app kontrolü (sourceDir ve publicSourceDir kontrolü)
            String sourceDir = appInfo.sourceDir;
            String publicSourceDir = appInfo.publicSourceDir;
            
            if (sourceDir != null && (sourceDir.contains("/system/priv-app/") || sourceDir.contains("/system/app/"))) {
                return true;
            }
            
            if (publicSourceDir != null && (publicSourceDir.contains("/system/priv-app/") || publicSourceDir.contains("/system/app/"))) {
                return true;
            }
            
            return false;
        } catch (Exception e) {
            // Hata durumunda güvenli tarafta kal (sistem uygulaması say)
            return true;
        }
    }
    
    /**
     * Package name ile sistem/priv uygulaması kontrolü
     */
    private boolean isSystemOrPrivApp(String packageName) {
        try {
            if (packageName == null || packageName.isEmpty()) {
                return true; // Null veya boş ise sistem uygulaması say
            }
            
            // com.mapcontrol hariç tut
            if (packageName.equals("com.mapcontrol")) {
                return false;
            }
            
            PackageManager pm = getPackageManager();
            ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
            
            // ApplicationInfo overload'unu kullan
            return isSystemOrPrivApp(appInfo);
        } catch (Exception e) {
            log("isSystemOrPrivApp kontrol hatası (" + packageName + "): " + e.getMessage());
            // Hata durumunda güvenli tarafta kal, sistem uygulaması say
            return true;
        }
    }
    
    private void showPreparingMessageOnDisplay(int displayId) {
        DisplayHelper.showPreparingMessageOnDisplay(this, displayId);
    }

    private void hidePreparingMessage() {
        DisplayHelper.hidePreparingMessage();
    }

    /**
     * Cluster display ID'sini al
     */
    private int getClusterDisplayId() {
        try {
            DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
            Display[] displays = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
            if (displays.length == 0) {
                displays = dm.getDisplays();
            }
            for (Display d : displays) {
                if (d.getDisplayId() != Display.DEFAULT_DISPLAY) {
                    return d.getDisplayId();
                }
            }
        } catch (Exception e) {
            log("getClusterDisplayId hatası: " + e.getMessage());
        }
        return 2; // Varsayılan cluster display ID
    }

    /**
     * İlk kurulum / boş hedef: yüklü önerilen uygulamalardan birini otomatik seçer.
     * Daha önce kaydedilmiş {@code targetPackage} hâlâ başlatılabiliyorsa onu ezmek için çağrılmamalı;
     * aksi halde her açılışta liste sırasındaki ilk uygulama (ör. Yandex) ile kullanıcı seçiminin üstüne yazılırdı.
     */
    private void autoSelectPreferredApp() {
        try {
            PackageManager pm = getPackageManager();
            if (targetPackage != null && !targetPackage.trim().isEmpty()) {
                try {
                    if (pm.getLaunchIntentForPackage(targetPackage.trim()) != null) {
                        updateTargetLabel();
                        return;
                    }
                } catch (Exception ignored) {
                    // Kaldırıldı / geçersiz: aşağıda öneri listesinden yeniden dene
                }
            }
            String[] preferred = new String[] {
                    "ru.yandex.yandexnavi",
                    "ru.yandex.yandexmaps",
                    "com.google.android.apps.maps",
                    "com.waze",
                    "com.sygic.aura"
            };

            for (String pkg : preferred) {
                try {
                    Intent launchIntent = pm.getLaunchIntentForPackage(pkg);
                    if (launchIntent != null) {
                        saveTargetPackage(pkg);
                        updateTargetLabel();
                        log("Otomatik seçim: " + pkg);
                        return;
                    }
                } catch (Exception e) {
                    continue;
                }
            }
            log("Önerilen uygulama bulunamadı, manuel seçim gerekli");
        } catch (Exception e) {
            log("autoSelectPreferredApp hatası: " + e.getMessage());
        }
    }

    // createMenuItemView / createRailMenuItemView SideRailBuilder'a taşındı.
    
    // updateMenuSelection artık SideRailBuilder içinde yönetiliyor.

    /**
     * Tab değiştirme metodu
     * 0=Wi-Fi, 1=Web, 2=(boş; Profil kaldırıldı), 3=Yansıtma, 4=LOG, 5=Uygulamalar, 6=Hafıza, 7=Ayarlar, 8=Açılış Sesi, 9=Araç Bilgi, 11=Ekolayzer
     */
    private void switchTab(int tabIndex) {
        if (tabIndex >= 0 && tabIndex < tabNeedsRebuild.length && tabNeedsRebuild[tabIndex]) {
            rebuildTab(tabIndex);
            tabNeedsRebuild[tabIndex] = false;
        }

        if (tabContentArea == null || projectionTabContent == null || wifiTabContent == null || logTabContent == null || appsTabContent == null || driveModeTabContent == null || welcomeSoundTabBuilder == null || vehicleInfoScrollView == null || camera360TabContent == null) {
            return;
        }

        welcomeSoundTabBuilder.onHostPause();

        if (currentTab == 9 && tabIndex != 9 && vehicleInfoTabBuilder != null) {
            vehicleInfoTabBuilder.stopListening();
        }
        if (currentTab == 5 && tabIndex != 5 && appsTabBuilder != null) {
            appsTabBuilder.onTabHidden();
        }
        if (currentTab == TAB_CAMERA_360 && tabIndex != TAB_CAMERA_360 && camera360TabBuilder != null) {
            camera360TabBuilder.onTabHidden();
        }

        currentTab = tabIndex;

        contentWide = false;
        applyLauncherChrome(LauncherModeManager.isEnabled(this));
        if (sideRailBuilder != null) {
            sideRailBuilder.setSelectionForTabIndex(tabIndex);
        }

        tabContentArea.removeAllViews();
        attachTabContent(tabIndex);

        applyTabChrome(tabIndex);

        if (tabIndex == 5 && appsTabBuilder != null) {
            appsTabBuilder.onTabVisible();
        }
        if (tabIndex == TAB_CAMERA_360 && camera360TabBuilder != null) {
            camera360TabBuilder.onTabVisible();
        }
    }

    /** İçeriği verilen parent'a ekler; başlık / top-bar chrome {@link #applyTabChrome} ile. */
    private void attachTabContent(int tabIndex) {
        attachTabContent(tabContentArea, tabIndex);
    }

    private void attachTabContent(FrameLayout parent, int tabIndex) {
        FrameLayout.LayoutParams matchParent = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
        if (tabIndex == 0) {
            addTabChild(parent, wifiTabContent, matchParent);
        } else if (tabIndex == MenuTabs.FILE) {
            if (fileUploadTabBuilder == null) {
                fileUploadTabBuilder = new FileUploadTabBuilder(this, WebServerHost.get(this), restorePairPage);
            }
            addTabChild(parent, fileUploadTabBuilder.getScrollView(), matchParent);
        } else if (tabIndex == 3) {
            addTabChild(parent, projectionScrollView, matchParent);
        } else if (tabIndex == 4) {
            addTabChild(parent, logTabContent, matchParent);
            renderLogs(); // sekme kapalıyken gelen satırlar çizilmedi
        } else if (tabIndex == 5) {
            addTabChild(parent, appsTabContent, matchParent);
        } else if (tabIndex == 6) {
            addTabChild(parent, driveModeScrollView, matchParent);
        } else if (tabIndex == 7) {
            addTabChild(parent, settingsScrollView, matchParent);
        } else if (tabIndex == 8) {
            addTabChild(parent, welcomeSoundTabBuilder.getScrollView(), matchParent);
        } else if (tabIndex == 9) {
            addTabChild(parent, vehicleInfoScrollView, matchParent);
        } else if (tabIndex == TAB_EQUALIZER) {
            if (equalizerTabBuilder == null) equalizerTabBuilder = new EqualizerTabBuilder(this);
            addTabChild(parent, equalizerTabBuilder.getScrollView(), matchParent);
        } else if (tabIndex == TAB_CLIMATE_AUTOMATION) {
            rebuildClimateAutomationTab();
            addTabChild(parent, climateAutomationScrollView, matchParent);
        } else if (tabIndex == TAB_SUNROOF_AUTOMATION) {
            rebuildSunroofAutomationTab();
            addTabChild(parent, sunroofAutomationScrollView, matchParent);
        } else if (tabIndex == TAB_DRIVE_AUTOMATION) {
            rebuildDriveAutomationTab();
            addTabChild(parent, driveAutomationScrollView, matchParent);
        } else if (tabIndex == TAB_FACE_RECOGNITION) {
            addTabChild(parent, faceRecognitionScrollView, matchParent);
            if (dmsFaceRecognitionTabBuilder != null) {
                dmsFaceRecognitionTabBuilder.refresh();
            }
        } else if (tabIndex == TAB_CAMERA_360) {
            addTabChild(parent, camera360TabContent, matchParent);
        } else if (tabIndex == TAB_SPLIT_SCREEN) {
            if (splitScreenTabBuilder == null) splitScreenTabBuilder = new SplitScreenTabBuilder(this, this::log);
            addTabChild(parent, splitScreenTabBuilder.getScrollView(), matchParent);
            splitScreenTabBuilder.onTabVisible();
        } else if (tabIndex == TAB_HOME_SCREEN) {
            seenLauncherVisits[tabIndex] = launcherTabVisits[tabIndex];
            if (homeScreenTabBuilder == null) createHomeScreenTab();
            else homeScreenTabBuilder.rebuild();
            addTabChild(parent, homeScreenTabBuilder.getScrollView(), matchParent);
        } else if (tabIndex == TAB_WALLPAPER_THEMES) {
            rebuildWallpaperThemesTab();
            addTabChild(parent, wallpaperThemesScrollView, matchParent);
        } else if (tabIndex == TAB_ABOUT && aboutTabBuilder != null) {
            addTabChild(parent, aboutTabBuilder.getScrollView(), matchParent);
            aboutTabBuilder.onTabVisible();
        } else if (tabIndex == TAB_FILE_BROWSER && fileBrowserTabBuilder != null) {
            addTabChild(parent, fileBrowserTabBuilder.getView(), matchParent);
            fileBrowserTabBuilder.onTabVisible();
        } else if (tabIndex == TAB_EXTRA) {
            com.mapcontrol.ext.DevExtensions ext = com.mapcontrol.ext.DevExtensionsLoader.get();
            if (ext != null) {
                addTabChild(parent, ext.buildExtraTab(this), matchParent);
            }
        }
    }

    private static void addTabChild(FrameLayout parent, View child, FrameLayout.LayoutParams lp) {
        if (child.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) child.getParent()).removeView(child);
        }
        lp.gravity = Gravity.TOP | Gravity.START;
        parent.addView(child, lp);
        if (child instanceof ScrollView) {
            ((ScrollView) child).scrollTo(0, 0);
        }
    }

    private void setTopBarTitle(int tabIndex) {
        com.mapcontrol.ext.DevExtensions ext = tabIndex == TAB_EXTRA ? com.mapcontrol.ext.DevExtensionsLoader.get() : null;
        String extraTitle = ext == null ? null : ext.extraTabTitle(this);
        if (extraTitle != null) {
            topBarBuilder.setTitle(extraTitle);
        } else {
            topBarBuilder.setTitle(tabTitle(tabIndex));
        }
    }

    private int tabTitle(int tabIndex) {
        switch (tabIndex) {
            case 0: return R.string.side_rail_wifi;
            case 1: return R.string.side_rail_web;
            case 3: return R.string.side_rail_projection;
            case 4: return R.string.topbar_system_logs;
            case 5: return R.string.side_rail_apps;
            case 6: return R.string.side_rail_drive_mode;
            case 7: return R.string.side_rail_settings;
            case 8: return R.string.side_rail_welcome_sound;
            case 9: return R.string.side_rail_vehicle_info;
            case TAB_EQUALIZER: return R.string.side_rail_equalizer;
            case TAB_CAMERA_360: return R.string.camera360_title;
            case TAB_SPLIT_SCREEN: return R.string.side_rail_split_screen;
            case TAB_CLIMATE_AUTOMATION: return R.string.side_rail_climate_automation;
            case TAB_FACE_RECOGNITION: return R.string.side_rail_face_recognition;
            case TAB_SUNROOF_AUTOMATION: return R.string.side_rail_sunroof_automation;
            case TAB_DRIVE_AUTOMATION: return R.string.side_rail_drive_automation;
            case TAB_HOME_SCREEN: return R.string.side_rail_home_screen;
            case TAB_WALLPAPER_THEMES: return R.string.side_rail_wallpaper_themes;
            case TAB_FILE_BROWSER: return R.string.side_rail_file_browser;
            case TAB_ABOUT: return R.string.side_rail_about;
            default: return R.string.topbar_vehicle_home;
        }
    }

    private void applyTabChrome(int tabIndex) {
        updateNavigationDockParent();
        if (topBarBuilder != null) {
            topBarBuilder.setTopBarVisible(true);
            setTopBarTitle(tabIndex);
        }
        if (tabIndex == 0 && wifiTabBuilder != null) {
            wifiTabBuilder.updateWifiStatus();
        } else if (tabIndex == 4 && !logWelcomeTtsDone) {
            logWelcomeTtsDone = true;
            handler.postDelayed(() -> speakTtsText(getString(R.string.log_tts_welcome_phrase)), 450);
        } else if (tabIndex == 7 && settingsTabBuilder != null) {
            settingsTabBuilder.syncLauncherModeFromPrefs();
        } else if (tabIndex == 8 && welcomeSoundTabBuilder != null) {
            welcomeSoundTabBuilder.onTabVisible();
        } else if (tabIndex == 9 && vehicleInfoTabBuilder != null) {
            vehicleInfoTabBuilder.startListening();
        }
    }

    /**
     * Launcher modu chrome'unu uygular: sol menü görünürlüğü, içerik genişliği ve TopBar geri düğmesi.
     */
    private void applyLauncherChrome(boolean active) {
        if (sideRailBuilder != null) {
            sideRailBuilder.setContentWide(contentWide);
        }
        boolean railHidden = contentWide;
        if (mainContent != null && mainContentParams != null) {
            if (portraitShell) {
                mainContentParams.width = LinearLayout.LayoutParams.MATCH_PARENT;
                mainContentParams.height = 0;
                mainContentParams.weight = 1f;
            } else {
                mainContentParams.width = railHidden ? screenWidthPx : (screenWidthPx - sidebarWidthPx);
                mainContentParams.height = LinearLayout.LayoutParams.MATCH_PARENT;
                mainContentParams.weight = 0f;
            }
            mainContent.setLayoutParams(mainContentParams);
        }
        updateNavigationDockParent();
        if (topBarBuilder != null) {
            topBarBuilder.setTopBarVisible(!contentFullscreen);
        }
        ImmersiveFullscreenHelper.setImmersiveFullscreen(this, active);
    }

    private void updateNavigationDockParent() {
        if (sideRailBuilder == null || mainRootContainer == null) return;
        View dock = sideRailBuilder.getGoldenDock();
        if (portraitShell && shellHost != null) {
            if (dock.getParent() != shellHost) {
                if (dock.getParent() instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) dock.getParent()).removeView(dock);
                }
                shellHost.addView(dock, new LinearLayout.LayoutParams(-1, -2));
            }
        } else if (dock.getParent() != mainRootContainer) {
            if (dock.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) dock.getParent()).removeView(dock);
            }
            mainRootContainer.addView(dock, new FrameLayout.LayoutParams(
                    portraitShell ? FrameLayout.LayoutParams.MATCH_PARENT : sidebarWidthPx,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | (portraitShell ? Gravity.CENTER_HORIZONTAL : Gravity.START)));
        }
    }

    /** Sekme içeriği sol menüyü gizleyip tam genişlik ister (launcher modundan bağımsız). */
    private void setContentWide(boolean wide) {
        if (contentWide == wide) return;
        contentWide = wide;
        applyLauncherChrome(LauncherModeManager.isEnabled(this));
    }

    /** Sekme içeriği (Kamera 360 izleme) tam ekran ister: üst çubuk da gizlenir. */
    private void setContentFullscreen(boolean fullscreen) {
        if (contentFullscreen == fullscreen) return;
        contentFullscreen = fullscreen;
        if (topBarBuilder != null) {
            topBarBuilder.setTopBarVisible(!fullscreen);
        }
    }

    /**
     * Alt gezinme "Ana ekran" düğmesi: Launcher Modu açıksa yeni launcher'a (HomeLauncherActivity)
     * döner, kapalıysa sistemin Ana Ekranına gider.
     */
    private void returnToLauncherHome() {
        if (LauncherModeManager.isEnabled(this)) {
            openHomeLauncher();
        } else {
            startActivity(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    /** {@link #EXTRA_OPEN_TAB} varsa o sekmeyi açar ve extra'yı tüketir (yeniden kurulumda tekrar açılmasın). */
    private void applyOpenTabExtra(Intent intent) {
        if (intent == null || !intent.hasExtra(EXTRA_OPEN_TAB)) {
            return;
        }
        if (tabContentArea == null) {
            // Arayüz henüz kurulmadı (soğuk başlangıç: initializeApp sırada ya da açılış/yasal ekranı açık) ve
            // switchTab sessizce döner. Extra tüketilmez: onNewIntent setIntent yaptı, initializeApp onu uygular.
            return;
        }
        int tab = intent.getIntExtra(EXTRA_OPEN_TAB, 0);
        intent.removeExtra(EXTRA_OPEN_TAB);
        switchTab(tab);
        if (sideRailBuilder != null) {
            sideRailBuilder.setSelectionForTabIndex(tab);
        }
    }

    private void openHomeLauncher() {
        // Launcher'dan gelişteki geçişin tersi: launcher ayarların üstünde solarak belirir (TaskSwitch).
        startActivity(new Intent(this, HomeLauncherActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                com.mapcontrol.launcher.TaskSwitch.options(this));
    }

    /** Page transitions leave the shared header and side rail visible. */
    private void crossfadeContent(Runnable change) {
        crossfadeWithVeil(tabContentArea, 110L, 200L, change);
    }

    /**
     * İçeriğin kendi alfasını 0’a çekmez. O yol, arkadaki açık pencereyi (veya katman temizleme
     * rengini) gece modunda flaş gibi gösterir. Örtü {@code bg_root_gradient} olduğu için
     * gündüz açık, gece koyu tona yumuşar; sekme ve launcher geçişlerinin ikisi de buradan geçer.
     */
    private void crossfadeWithVeil(View target, long coverMs, long revealMs, Runnable change) {
        if (target == null || target.getWidth() <= 0 || target.getHeight() <= 0) {
            if (change != null) {
                change.run();
            }
            return;
        }
        target.animate().cancel();
        target.setAlpha(1f);
        ValueAnimator running = transitionVeils.remove(target);
        if (running != null) {
            running.cancel();
        }
        Drawable veil = UiStyles.drawable(this, R.drawable.bg_root_gradient);
        if (veil == null) {
            if (change != null) {
                change.run();
            }
            return;
        }
        veil.setAlpha(0);
        veil.setBounds(0, 0, target.getWidth(), target.getHeight());
        target.getOverlay().add(veil);
        View.OnLayoutChangeListener layout = (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                veil.setBounds(0, 0, v.getWidth(), v.getHeight());
        target.addOnLayoutChangeListener(layout);

        ValueAnimator cover = ValueAnimator.ofInt(0, 255);
        cover.setDuration(coverMs);
        cover.addUpdateListener(animation -> veil.setAlpha((int) animation.getAnimatedValue()));
        transitionVeils.put(target, cover);
        final boolean[] dropped = {false};
        cover.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationCancel(Animator animation) {
                dropped[0] = true;
                finishTransitionVeil(target, veil, layout);
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (dropped[0] || transitionVeils.get(target) != cover) {
                    return;
                }
                try {
                    if (change != null) {
                        change.run();
                    }
                } finally {
                    veil.setBounds(0, 0, Math.max(target.getWidth(), 0), Math.max(target.getHeight(), 0));
                    ValueAnimator reveal = ValueAnimator.ofInt(255, 0);
                    reveal.setDuration(revealMs);
                    reveal.addUpdateListener(revealAnim -> veil.setAlpha((int) revealAnim.getAnimatedValue()));
                    transitionVeils.put(target, reveal);
                    final boolean[] revealDropped = {false};
                    reveal.addListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationCancel(Animator animation) {
                            revealDropped[0] = true;
                            finishTransitionVeil(target, veil, layout);
                        }

                        @Override
                        public void onAnimationEnd(Animator animation) {
                            if (revealDropped[0]) {
                                return;
                            }
                            if (transitionVeils.get(target) == reveal) {
                                transitionVeils.remove(target);
                            }
                            finishTransitionVeil(target, veil, layout);
                        }
                    });
                    reveal.start();
                }
            }
        });
        cover.start();
    }

    private void finishTransitionVeil(View target, Drawable veil, View.OnLayoutChangeListener layout) {
        target.removeOnLayoutChangeListener(layout);
        target.getOverlay().remove(veil);
        target.setAlpha(1f);
    }

    private static final int REQUEST_HOME_ROLE = 4711;

    private void enterLauncherMode() {
        LauncherModeManager.setEnabled(this, true);
        applyLauncherChrome(true);
        syncLauncherModeSettingsUi();
        // Alias kapatılınca Android HOME rolünü düşürür; yeniden açınca rol kendiliğinden gelmez.
        // PackageManager alias değişikliğini yayınlayınca rol isteği gösterilir (bkz. LauncherModeManager).
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed() && LauncherModeManager.isEnabled(this)) {
                LauncherModeManager.requestHomeRoleAutomatically(this, REQUEST_HOME_ROLE);
            }
        }, 600L);
    }

    private void exitLauncherMode() {
        final int tabToKeep = currentTab;
        final Context appContext = getApplicationContext();
        LauncherModeManager.setEnabled(this, false);
        applyLauncherChrome(false);
        syncLauncherModeSettingsUi();
        // Alias devre dışı kalınca sistem, kökü bu alias olan görevi (launcher görevi) kapatır. MapControl
        // ekranı o görevin içinde açılmışsa (bazı cihazlarda) onunla birlikte kapanır ve kullanıcı sistem
        // launcher'ına düşer. Kapanmışsa aynı sekmede ayrı görevde yeniden aç.
        handler.postDelayed(() -> {
            if (isFinishing() || isDestroyed()) {
                appContext.startActivity(new Intent(appContext, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(EXTRA_OPEN_TAB, tabToKeep));
            }
        }, 1200L);
    }

    private void syncLauncherModeSettingsUi() {
        if (settingsTabBuilder != null) {
            settingsTabBuilder.syncLauncherModeFromPrefs();
        }
        if (homeScreenTabBuilder != null) {
            homeScreenTabBuilder.rebuild();
        }
    }


    /**
     * Seçilen uygulamayı TextView'de göster
     */
    private void updateTargetLabel() {
        if (targetAppLabel != null) {
            if (targetPackage == null || targetPackage.trim().isEmpty()) {
                targetAppLabel.setText(R.string.common_not_selected);
            } else {
                try {
                    PackageManager pm = getPackageManager();
                    ApplicationInfo appInfo = pm.getApplicationInfo(targetPackage, 0);
                    String appName = pm.getApplicationLabel(appInfo).toString();
                    targetAppLabel.setText(appName);
                } catch (Exception e) {
                    targetAppLabel.setText(targetPackage);
                }
            }
        }
    }

    private void speakTtsText(String text) {
        if (text == null) {
            return;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            log("TTS: metin boş");
            return;
        }
        if (systemTts == null) {
            pendingTtsText = t;
            systemTts = new TextToSpeech(getApplicationContext(), status -> {
                if (status != TextToSpeech.SUCCESS) {
                    log("TTS: sistem ses sentezi başlatılamadı");
                    pendingTtsText = null;
                    return;
                }
                systemTts.setLanguage(new Locale("tr", "TR"));
                if (pendingTtsText != null) {
                    String queued = pendingTtsText;
                    pendingTtsText = null;
                    speakTtsTextNow(queued);
                }
            });
            return;
        }
        speakTtsTextNow(t);
    }

    private void speakTtsTextNow(String text) {
        int result = systemTts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mapcontrol-tts");
        if (result == TextToSpeech.SUCCESS) {
            log("TTS: sistem ses sentezi ile okunuyor");
        } else {
            log("TTS: konuşma başlatılamadı (kod=" + result + ")");
        }
    }

    private String now() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(new Date());
    }

    private boolean handleInstallResult(Intent intent) {
        if (intent == null || !ApkSessionInstaller.ACTION_SESSION_RESULT.equals(intent.getAction())) return false;
        // İki ayar ekranı aynı süreçte yaşayabilir. Sonucu çağıranın dinleyicisine bağla.
        // Soğuk başlangıçta dinleyici henüz yoksa ensureAppsBuilder kurulana kadar kuyrukta kalır.
        ApkSessionInstaller.setListener(apkSessionListener);
        return ApkSessionInstaller.handleSessionResultIntent(this, intent);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (handleInstallResult(intent)) {
            return;
        }
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra(EXTRA_OPEN_PROJECTION_TARGET_PICKER, false)) {
            intent.removeExtra(EXTRA_OPEN_PROJECTION_TARGET_PICKER);
            deferredOpenProjectionTargetPicker = true;
        }
        // HOME intent'i yine de buraya düşerse yeni launcher'a yönlendir.
        if (LauncherModeManager.isHomeIntent(intent)) {
            openHomeLauncher();
            return;
        }
        applyOpenTabExtra(intent);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            ImmersiveFullscreenHelper.reapplyIfLauncherMode(this);
        if (DmsFaceRecognitionManager.isEnabled(this)
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            try {
                DmsFaceRecognitionManager.start(this);
            } catch (RuntimeException e) {
                log(getString(R.string.dms_recognition_error, e.getMessage()));
            }
        }
        if (dmsFaceRecognitionTabBuilder != null) {
            dmsFaceRecognitionTabBuilder.refresh();
        }
        }
    }

    @Override
    public void onBackPressed() {
        if (setup != null) {
            setup.back();
            return;
        }
        if (currentTab == TAB_CAMERA_360 && camera360TabBuilder != null && camera360TabBuilder.handleBackPressed()) {
            return;
        }
        if (LauncherModeManager.isEnabled(this)) {
            // Launcher modunda geri tuşu uygulamayı kapatmaz; yeni launcher'a döner.
            openHomeLauncher();
            return;
        }
        // Kullanıcı isteği: Geri tuşuna basınca tam ekranın sağ tarafta açılması engellendi, hiçbir şey olmasın.
    }

    private void applyHeaderPosition(boolean isBottom) {
        // Header kalıcı olarak yukarıda sabitlenmiştir
    }

    private void tryConsumeDeferredProjectionTargetPicker() {
        if (!deferredOpenProjectionTargetPicker || projectionTabBuilder == null) {
            return;
        }
        deferredOpenProjectionTargetPicker = false;
        handler.post(() -> projectionTabBuilder.openTargetAppPicker());
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (setup != null) {
            UiStyles.setUiModeOverride(newConfig);
            applyThemedWindowBackground();
            setup.refresh();
            return;
        }
        // -1: arayüz henüz kurulmadı (açılış/onboarding); kurulum o anki boyutu kendisi okur.
        if (lastOrientation != -1 && (newConfig.orientation != lastOrientation
                || newConfig.screenWidthDp != lastScreenWidthDp)) {
            lastOrientation = newConfig.orientation;
            lastScreenWidthDp = newConfig.screenWidthDp;
            mountShell(newConfig.orientation == Configuration.ORIENTATION_PORTRAIT);
            if (sideRailBuilder != null) {
                sideRailBuilder.setSelectionForTabIndex(currentTab);
            }
            applyLauncherChrome(LauncherModeManager.isEnabled(this));
        }
        int night = newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (night == lastNightModeUiBits) {
            return;
        }
        lastNightModeUiBits = night;
        // AppCompat Activity Resources yapışmasın diye çözümlemeyi newConfig'e kilitle.
        UiStyles.setUiModeOverride(newConfig);
        com.mapcontrol.launcher.ThemeTransition.INSTANCE.applyInPlace(this, () -> {
            applyThemedWindowBackground();
            reapplyUiModeTheme();
        });
    }

    /**
     * Karanlık mod ayarı değiştiğinde Activity'yi kapatıp açmadan (recreate etmeden)
     * temayı dinamik ve anında uygular.
     */
    public void applyNightModeDynamically(int mode) {
        int targetNightBits;
        if (mode == androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES) {
            targetNightBits = Configuration.UI_MODE_NIGHT_YES;
        } else if (mode == androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO) {
            targetNightBits = Configuration.UI_MODE_NIGHT_NO;
        } else {
            // Otomatik: sistemin gerçek gündüz/gece durumunu izle.
            targetNightBits = android.content.res.Resources.getSystem().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
        }
        Configuration currentConfig = getResources().getConfiguration();
        Configuration newConfig = new Configuration(currentConfig);
        newConfig.uiMode = (currentConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | targetNightBits;
        lastNightModeUiBits = targetNightBits;
        UiStyles.setUiModeOverride(newConfig);
        try {
            getResources().updateConfiguration(newConfig, getResources().getDisplayMetrics());
        } catch (Throwable ignored) {
        }
        try {
            getDelegate().setLocalNightMode(mode);
        } catch (Throwable ignored) {
        }
        com.mapcontrol.launcher.ThemeTransition.INSTANCE.applyInPlace(this, () -> {
            applyThemedWindowBackground();
            reapplyUiModeTheme();
        });
        com.mapcontrol.nav.GoogleMapsClusterNavOverlay.getInstance(this).restyle();
        com.mapcontrol.nav.YandexClusterNavOverlay.getInstance(this).restyle();
    }

    /** Sistem light/dark değişince chrome + aktif sekmeyi anında yeniler; diğer sekmeler lazy kurulur. */
    private void reapplyUiModeTheme() {
        if (mainRootContainer != null) {
            UiStyles.setRootBackground(mainRootContainer);
        }
        if (tabContentArea != null) {
            UiStyles.setTabContentBackdrop(tabContentArea);
        }

        rebuildSideRailForUiMode();
        rebuildTopBarForUiMode();

        // Diğer sekmeleri bayrakla, yalnızca o an açık olan sekmeyi hemen güncelle (anında geçiş)
        java.util.Arrays.fill(tabNeedsRebuild, true);

        int tab = currentTab;
        rebuildTab(tab);
        if (tab >= 0 && tab < tabNeedsRebuild.length) {
            tabNeedsRebuild[tab] = false;
        }

        applyLauncherChrome(LauncherModeManager.isEnabled(this));
        if (sideRailBuilder != null) {
            sideRailBuilder.setSelectionForTabIndex(tab);
        }
        if (tabContentArea == null) {
            return;
        }
        tabContentArea.removeAllViews();
        attachTabContent(tab);
        applyTabChrome(tab);
    }

    private void rebuildSideRailForUiMode() {
        if (sideRailBuilder == null || shellHost == null) {
            return;
        }
        int selectTab = currentTab;
        if (sideRail != null) {
            shellHost.removeView(sideRail);
        }
        sideRail = portraitShell ? sideRailBuilder.buildPortrait() : sideRailBuilder.build();
        // Alt dok önbellekten gelir; tema değişince yeni renkleri alması için ayrıca uygulanır.
        sideRailBuilder.reapplyTheme();
        LinearLayout.LayoutParams railParams = portraitShell
                ? new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(
                        sidebarWidthPx,
                        LinearLayout.LayoutParams.MATCH_PARENT);
        shellHost.addView(sideRail, portraitShell ? Math.min(1, shellHost.getChildCount()) : 0, railParams);
        sideRailBuilder.setSelectionForTabIndex(selectTab);
    }

    private boolean isPortraitConfiguration() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT;
    }

    /**
     * Yatay: sol şerit + sağ içerik. Dikey: üstte kaydırılan menü, içerik tam genişlik.
     * Genişlikler configChanges yüzünden activity yeniden kurulmadan burada ölçülür.
     */
    private void mountShell(boolean portrait) {
        portraitShell = portrait;
        android.util.DisplayMetrics displayMetrics = getResources().getDisplayMetrics();
        screenWidthPx = displayMetrics.widthPixels;
        sidebarWidthPx = portrait ? 0 : computeSidebarWidthPx(screenWidthPx, displayMetrics.density);

        if (shellHost == null) {
            shellHost = new LinearLayout(this);
            shellHost.setBackgroundColor(UiStyles.color(this, R.color.transparent));
            mainRootContainer.addView(shellHost, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
        }
        shellHost.setOrientation(portrait ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        shellHost.removeAllViews();

        sideRail = portrait ? sideRailBuilder.buildPortrait() : sideRailBuilder.build();
        LinearLayout.LayoutParams railParams = portrait
                ? new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT)
                : new LinearLayout.LayoutParams(
                        sidebarWidthPx,
                        LinearLayout.LayoutParams.MATCH_PARENT);
        shellHost.addView(sideRail, railParams);

        if (mainContent.getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) mainContent.getParent()).removeView(mainContent);
        }
        if (portrait) {
            mainContentParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f);
        } else {
            mainContentParams = new LinearLayout.LayoutParams(
                    screenWidthPx - sidebarWidthPx,
                    LinearLayout.LayoutParams.MATCH_PARENT);
        }
        if (portrait) {
            shellHost.addView(mainContent, 0, mainContentParams);
        } else {
            shellHost.addView(mainContent, mainContentParams);
        }

        if (sideRailBuilder != null) {
            View goldenDock = sideRailBuilder.getGoldenDock();
            if (goldenDock != null) {
                if (goldenDock.getParent() instanceof android.view.ViewGroup) {
                    ((android.view.ViewGroup) goldenDock.getParent()).removeView(goldenDock);
                }
                int dockWidth = portrait ? FrameLayout.LayoutParams.MATCH_PARENT : sidebarWidthPx;
                FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                        dockWidth,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | (portrait ? Gravity.CENTER_HORIZONTAL : Gravity.START));
                mainRootContainer.addView(goldenDock, dockLp);
            }
        }
        updateNavigationDockParent();
    }

    private void rebuildTopBarForUiMode() {
        if (topBarBuilder == null || mainContent == null) {
            return;
        }
        topBarBuilder.reapplyTheme();
        setTopBarTitle(currentTab);
    }

    /** Sekmeyi güncel tercihler ve tema renkleriyle yeniden kurar. */
    private void rebuildTab(int tabIndex) {
        switch (tabIndex) {
            case TAB_ABOUT:
                if (aboutTabBuilder != null) {
                    aboutTabBuilder.build();
                }
                break;
            case TAB_FILE_BROWSER:
                if (fileBrowserTabBuilder != null) {
                    fileBrowserTabBuilder.build();
                }
                break;
            case 0:
                if (wifiTabBuilder != null) {
                    wifiTabContent = wifiTabBuilder.build();
                }
                break;
            case MenuTabs.FILE:
                if (fileUploadTabBuilder != null) fileUploadTabBuilder.build();
                break;
            case 3:
                if (projectionTabBuilder != null) {
                    projectionScrollView = projectionTabBuilder.build();
                    projectionTabContent = projectionTabBuilder.getProjectionTabContent();
                    targetAppLabel = projectionTabBuilder.getTargetAppLabel();
                    updateTargetLabel();
                    projectionTabBuilder.refreshProjectionStatusUi();
                }
                break;
            case 4:
                if (logTabBuilder != null) {
                    logTabContent = logTabBuilder.build();
                    tvLogs = logTabBuilder.getLogsTextView();
                    scrollView = logTabBuilder.getScrollView();
                    renderLogs();
                }
                break;
            case 5:
                if (appsTabBuilder != null) {
                    appsTabContent = appsTabBuilder.build();
                    appsTabBuilder.loadAppsFromServer();
                }
                break;
            case 6:
                if (driveModeTabBuilder != null && assistTabBuilder != null) {
                    driveModeScrollView = driveModeTabBuilder.build();
                    driveModeTabContent = driveModeTabBuilder.getTabContent();
                    driveModeTabContent.addView(assistTabBuilder.build(), new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT));
                }
                break;
            case 7:
                int settingsScrollY = (settingsScrollView != null) ? settingsScrollView.getScrollY() : 0;
                if (settingsTabBuilder != null) {
                    settingsScrollView = settingsTabBuilder.build();
                    settingsTabContent = settingsTabBuilder.getSettingsTabContent();
                    settingsTabBuilder.syncLauncherModeFromPrefs();
                    if (settingsScrollY > 0 && settingsScrollView != null) {
                        final int finalScrollY = settingsScrollY;
                        settingsScrollView.post(() -> settingsScrollView.scrollTo(0, finalScrollY));
                    }
                }
                break;
            case 8:
                if (welcomeSoundTabBuilder != null) {
                    welcomeSoundTabBuilder.rebuild();
                }
                break;
            case 9:
                if (vehicleInfoTabBuilder != null) {
                    boolean listening = currentTab == 9;
                    if (listening) {
                        vehicleInfoTabBuilder.stopListening();
                    }
                    vehicleInfoTabBuilder.rebuild();
                    vehicleInfoScrollView = vehicleInfoTabBuilder.getScrollView();
                    if (listening) {
                        vehicleInfoTabBuilder.startListening();
                    }
                }
                break;
            case TAB_EQUALIZER:
                if (equalizerTabBuilder != null) {
                    equalizerTabBuilder.rebuild();
                }
                break;
            case TAB_CLIMATE_AUTOMATION:
                if (climateAutomationTabBuilder != null) {
                    rebuildClimateAutomationTab();
                }
                break;
            case TAB_FACE_RECOGNITION:
                if (dmsFaceRecognitionTabBuilder != null && faceRecognitionScrollView != null) {
                    faceRecognitionScrollView.removeAllViews();
                    faceRecognitionScrollView.addView(dmsFaceRecognitionTabBuilder.build(),
                            new ScrollView.LayoutParams(
                                    ScrollView.LayoutParams.MATCH_PARENT,
                                    ScrollView.LayoutParams.WRAP_CONTENT));
                }
                break;
            case TAB_CAMERA_360:
                if (camera360TabBuilder != null) {
                    camera360TabContent = camera360TabBuilder.rebuildForUiMode();
                }
                break;
            case TAB_SPLIT_SCREEN:
                if (splitScreenTabBuilder != null) {
                    splitScreenTabBuilder.rebuild();
                }
                break;
            case TAB_SUNROOF_AUTOMATION:
                if (sunroofAutomationTabBuilder != null) {
                    rebuildSunroofAutomationTab();
                }
                break;
            case TAB_DRIVE_AUTOMATION:
                if (driveAutomationTabBuilder != null) {
                    rebuildDriveAutomationTab();
                }
                break;
            case TAB_WALLPAPER_THEMES:
                if (wallpaperThemesTabBuilder != null) {
                    rebuildWallpaperThemesTab();
                }
                break;
        }
    }

    private void rebuildWallpaperThemesTab() {
        if (wallpaperThemesTabBuilder == null) {
            return;
        }
        wallpaperThemesScrollView = wallpaperThemesTabBuilder.build();
    }

    private void rebuildClimateAutomationTab() {
        if (climateAutomationTabBuilder == null) {
            return;
        }
        if (climateAutomationScrollView == null) {
            climateAutomationScrollView = new ScrollView(this);
            climateAutomationScrollView.setFillViewport(true);
        } else {
            climateAutomationScrollView.removeAllViews();
        }
        climateAutomationScrollView.addView(climateAutomationTabBuilder.build(),
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT));
    }

    private void rebuildDriveAutomationTab() {
        if (driveAutomationTabBuilder == null) {
            return;
        }
        if (driveAutomationScrollView == null) {
            driveAutomationScrollView = new ScrollView(this);
            driveAutomationScrollView.setFillViewport(true);
        } else {
            driveAutomationScrollView.removeAllViews();
        }
        driveAutomationScrollView.addView(driveAutomationTabBuilder.build(),
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT));
    }

    private void rebuildSunroofAutomationTab() {
        if (sunroofAutomationTabBuilder == null) {
            return;
        }
        if (sunroofAutomationScrollView == null) {
            sunroofAutomationScrollView = new ScrollView(this);
            sunroofAutomationScrollView.setFillViewport(true);
        } else {
            sunroofAutomationScrollView.removeAllViews();
        }
        sunroofAutomationScrollView.addView(sunroofAutomationTabBuilder.build(),
                new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (setup != null && setup.permissionResult(requestCode, grantResults)) return;
        if (requestCode == WifiTabBuilder.LOCATION_PERMISSION_REQUEST && wifiTabBuilder != null) {
            wifiTabBuilder.onLocationPermissionResult(grantResults);
            return;
        }
        if (requestCode == DmsFaceRecognitionTabBuilder.CAMERA_PERMISSION_REQUEST
                && dmsFaceRecognitionTabBuilder != null) {
            boolean granted = grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED;
            dmsFaceRecognitionTabBuilder.onCameraPermissionResult(granted);
        }
    }

    private void registerFaceRecognitionStatusReceiver() {
        if (faceRecognitionStatusBroadcastRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(DmsFaceRecognitionManager.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(faceRecognitionStatusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(faceRecognitionStatusReceiver, filter);
        }
        faceRecognitionStatusBroadcastRegistered = true;
    }

    private void refreshSharedTabs() {
        for (int tab = 0; tab < launcherTabVisits.length; tab++) {
            if (seenLauncherVisits[tab] == launcherTabVisits[tab]) continue;
            seenLauncherVisits[tab] = launcherTabVisits[tab];
            if (tab == MenuTabs.DRIVE_MODE) sideRailBuilder.refreshDriveMemoryColor();
            tabNeedsRebuild[tab] = true;
        }
        if (currentTab >= 0 && currentTab < tabNeedsRebuild.length && tabNeedsRebuild[currentTab]) {
            switchTab(currentTab);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (setup != null) setup.resume();
        if (tabContentArea != null) refreshSharedTabs();
        // Açılış ekranı ancak 5 sn önde kalınca ya da kullanıcı dokununca onaylanır (UiLaunchConfirm).
        com.mapcontrol.util.UiLaunchConfirm.onResumed(this);
        // Görev zaten varken am start onCreate'i çalıştırmaz; güncelleme sonrası launcher modunu her
        // öne gelişte eşitle (alias + cihaz sahibi sabitlemesi), rol düştüyse sürüm başına bir kez iste.
        android.content.SharedPreferences guardPrefs = getSharedPreferences(
                com.mapcontrol.launcher.LauncherCrashGuard.PREFS, MODE_PRIVATE);
        if (guardPrefs.getBoolean(com.mapcontrol.launcher.LauncherCrashGuard.KEY_NOTICE, false)) {
            guardPrefs.edit().remove(com.mapcontrol.launcher.LauncherCrashGuard.KEY_NOTICE).apply();
            Toast.makeText(this, "Ana ekran hata verdi, aracın kendi ana ekranına dönüldü",
                    Toast.LENGTH_LONG).show();
        }
        LauncherModeManager.restoreIfEnabled(this);
        LauncherModeManager.requestHomeRoleOncePerVersion(this, REQUEST_HOME_ROLE);
        SunroofGestureOverlayManager.getInstance(this).onActivityResumed();
        if (currentTab == TAB_CAMERA_360 && camera360TabBuilder != null) {
            camera360TabBuilder.onTabVisible();
        }
        if (currentTab == 0 && wifiTabBuilder != null) {
            wifiTabBuilder.onHostResumed();
        }
        MapControlVDBusKeyBridge.refreshSubscription(true, true);
        ImmersiveFullscreenHelper.reapplyIfLauncherMode(this);
        if (DmsFaceRecognitionManager.isEnabled(this)
                && ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            try {
                DmsFaceRecognitionManager.start(this);
            } catch (RuntimeException e) {
                log(getString(R.string.dms_recognition_error, e.getMessage()));
            }
        }
        if (dmsFaceRecognitionTabBuilder != null) {
            dmsFaceRecognitionTabBuilder.refresh();
        }
        sBenchHost = this;
        // Arka plandayken Floating Back / overlay hedef seçimi prefs'e yazılır; yayın onPause'da
        // alıcı kapatıldığı için kaçırılabilir — her öne gelişte disk ile bellek senkronu.
        loadTargetPackage();
        updateTargetLabel();
        tryConsumeDeferredProjectionTargetPicker();
        registerTargetPackageBroadcastReceiver();
        registerNavigationClusterBroadcastReceiver();
        registerGoogleMapsNavBroadcastReceiver();
        registerFaceRecognitionStatusReceiver();
        isNavigationOpen = ClusterNavigationState.getLastKnownOpen();
        if (projectionTabBuilder != null) {
            projectionTabBuilder.refreshProjectionStatusUi();
            projectionTabBuilder.updateGoogleMapsNavSummary(
                    GoogleMapsNavNotificationCoordinator.getLastSnapshot());
        }
    }

    @Override
    public void onUserInteraction() {
        super.onUserInteraction();
        com.mapcontrol.util.UiLaunchConfirm.onUserAction(this);
    }

    @Override
    protected void onUserLeaveHint() {
        com.mapcontrol.util.UiLaunchConfirm.onUserAction(this);
        super.onUserLeaveHint();
    }

    @Override
    protected void onPause() {
        if (setup != null) setup.pause();
        com.mapcontrol.util.UiLaunchConfirm.onPaused(this);
        SunroofGestureOverlayManager.getInstance(this).onActivityPaused();
        unregisterTargetPackageBroadcastReceiver();
        unregisterNavigationClusterBroadcastReceiver();
        unregisterGoogleMapsNavBroadcastReceiver();
        if (faceRecognitionStatusBroadcastRegistered) {
            unregisterReceiver(faceRecognitionStatusReceiver);
            faceRecognitionStatusBroadcastRegistered = false;
        }
        if (welcomeSoundTabBuilder != null) {
            welcomeSoundTabBuilder.onHostPause();
        }
        if (currentTab == TAB_CAMERA_360 && camera360TabBuilder != null) {
            camera360TabBuilder.onTabHidden();
        }
        super.onPause();
    }



    @Override
    protected void onStart() {
        super.onStart();
        activityStarted = true;
        if (headerStatusMonitor != null) headerStatusMonitor.start();
    }

    @Override
    protected void onStop() {
        activityStarted = false;
        if (headerStatusMonitor != null) headerStatusMonitor.stop();
        super.onStop();
    }

    /** Çok parmaklı cam tavan / perde hareketleri; launcher ile ortak. */
    private final com.mapcontrol.vehicle.SunroofSwipeDispatcher sunroofSwipe =
            new com.mapcontrol.vehicle.SunroofSwipeDispatcher(this, () -> true);

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        return sunroofSwipe.dispatch(event, super::dispatchTouchEvent);
    }

    private void registerTargetPackageBroadcastReceiver() {
        if (targetPackageBroadcastRegistered) {
            return;
        }
        try {
            IntentFilter filter = new IntentFilter(TargetPackageStore.ACTION_TARGET_PACKAGE_UPDATED);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(targetPackageUpdatedReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(targetPackageUpdatedReceiver, filter);
            }
            targetPackageBroadcastRegistered = true;
        } catch (Exception e) {
            log("Hedef paket yayını kaydı: " + e.getMessage());
        }
    }

    private void unregisterTargetPackageBroadcastReceiver() {
        if (!targetPackageBroadcastRegistered) {
            return;
        }
        try {
            unregisterReceiver(targetPackageUpdatedReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        targetPackageBroadcastRegistered = false;
    }

    private void registerNavigationClusterBroadcastReceiver() {
        if (navigationClusterBroadcastRegistered) {
            return;
        }
        try {
            IntentFilter filter = new IntentFilter(ClusterNavigationState.ACTION_NAVIGATION_CLUSTER_STATE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(navigationClusterStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(navigationClusterStateReceiver, filter);
            }
            navigationClusterBroadcastRegistered = true;
        } catch (Exception e) {
            log("Cluster durum yayını kaydı: " + e.getMessage());
        }
    }

    private void unregisterNavigationClusterBroadcastReceiver() {
        if (!navigationClusterBroadcastRegistered) {
            return;
        }
        try {
            unregisterReceiver(navigationClusterStateReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        navigationClusterBroadcastRegistered = false;
    }

    private void registerGoogleMapsNavBroadcastReceiver() {
        if (googleMapsNavBroadcastRegistered) {
            return;
        }
        try {
            IntentFilter filter = new IntentFilter(
                    GoogleMapsNavNotificationCoordinator.ACTION_GOOGLE_MAPS_NAV_SNAPSHOT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(googleMapsNavSnapshotReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(googleMapsNavSnapshotReceiver, filter);
            }
            googleMapsNavBroadcastRegistered = true;
        } catch (Exception e) {
            log("Google Maps bildirim yayını kaydı: " + e.getMessage());
        }
    }

    private void unregisterGoogleMapsNavBroadcastReceiver() {
        if (!googleMapsNavBroadcastRegistered) {
            return;
        }
        try {
            unregisterReceiver(googleMapsNavSnapshotReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        googleMapsNavBroadcastRegistered = false;
    }

    private void applyNavigationClusterOpenFromBus(boolean open) {
        isNavigationOpen = open;
        ClusterNavigationState.setLastKnownOpen(open);
        if (topBarBuilder != null) topBarBuilder.setProjectionActive(open);
        if (projectionTabBuilder != null) {
            projectionTabBuilder.refreshProjectionStatusUi();
        }
    }

    private void onApkSessionStatus(int status, String message) {
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            log("APK kurulumu kullanıcı onayı bekliyor");
            return;
        }
        if (appsTabBuilder != null) appsTabBuilder.onSetupSessionResult(status == PackageInstaller.STATUS_SUCCESS);
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Toast.makeText(this, R.string.apps_installed_success, Toast.LENGTH_SHORT).show();
            log("APK kuruldu");
            if (appsTabBuilder != null) {
                appsTabBuilder.loadAppsFromServer();
            }
            return;
        }
        String detail = message != null && !message.isEmpty() ? message : ("status " + status);
        Toast.makeText(this, getString(R.string.apps_install_error, detail), Toast.LENGTH_LONG).show();
        log("[ERROR] APK kurulum sonucu: " + detail);
        // Kendi kurulumu icin kapatilan kameralar varsa geri acilir; yoksa etkisizdir.
        com.mapcontrol.dvr.DvrController.get(this).cancelSelfInstallPrepare();
        if (appsTabBuilder != null) {
            appsTabBuilder.clearInstallingProgress();
        }
    }

    @Override
    protected void onDestroy() {
        if (setup != null) setup.close();
        if (headerStatusMonitor != null) {
            headerStatusMonitor.stop();
        }
        if (topBarBuilder != null) topBarBuilder.release();
        if (appsTabBuilder != null) appsTabBuilder.onTabHidden();
        if (driveModeTabBuilder != null) driveModeTabBuilder.release();
        if (climateAutomationTabBuilder != null) climateAutomationTabBuilder.release();
        if (driveAutomationTabBuilder != null) driveAutomationTabBuilder.detach();
        ApkSessionInstaller.clearListener(apkSessionListener);
        if (sBenchHost == this) {
            sBenchHost = null;
        }
        if (welcomeSoundTabBuilder != null) {
            welcomeSoundTabBuilder.releaseAudioFully();
        }
        if (vehicleInfoTabBuilder != null) {
            vehicleInfoTabBuilder.release();
        }
        // Ortak VehicleMetricsRepository singleton'ı launcher/TripRecorder ile paylaşılır; release() çağrılmaz.
        if (systemTts != null) {
            systemTts.stop();
            systemTts.shutdown();
            systemTts = null;
        }
        pendingTtsText = null;
        // Kilit dinleyicileri launcher'a ait; burada yalnızca dinleyen kalmadıysa takip durdurulur.
        VehicleQuickControls.getInstance(getApplicationContext()).release();
        super.onDestroy();
        // Sunucu kapanmaz (WebServerHost'ta yaşar); yalnızca bu activity'nin arayüz bağlantısı bırakılır.
        if (webServerHost != null) {
            webServerHost.detachUi(webServerListener);
        }
        // KeyEvent logcat thread'ini temizle
        keyEventLogcatRunning = false;
        if (keyEventLogcatThread != null) {
            keyEventLogcatThread.interrupt();
        }
        if (vdbusBridgeAcquired) {
            vdbusBridgeAcquired = false;
            MapControlVDBusKeyBridge.release(this);
        }
        if (serviceInitializer != null) serviceInitializer.onDestroy();
    }

    private void log(String msg) {
        // Log sekmesi yalnızca bellekte; tanılama paketine girsin diye kalıcı günlüğe de yazılır.
        com.mapcontrol.util.DiagJournal.uiLog(msg);
        String timestamp = now();
        String line = "[" + timestamp + "] " + msg + "\n";
        
        // Renkli log seviyelerini tespit et ve ayarla
        String coloredLine = line;
        if (msg.contains("[INFO]") || msg.contains("ℹ️") || msg.contains("📡") || msg.contains("🔌")) {
            coloredLine = "[" + timestamp + "] INFO " + msg.replace("[INFO]", "").trim() + "\n";
        } else if (msg.contains("[WARN]") || msg.contains("⚠️")) {
            coloredLine = "[" + timestamp + "] WARN " + msg.replace("[WARN]", "").trim() + "\n";
        } else if (msg.contains("[ERROR]") || msg.contains("❌") || msg.contains("ERR")) {
            coloredLine = "[" + timestamp + "] ERR " + msg.replace("[ERROR]", "").trim() + "\n";
        } else if (msg.contains("[SUCCESS]") || msg.contains("✅") || msg.contains("✓")) {
            coloredLine = "[" + timestamp + "] OK " + msg.replace("[SUCCESS]", "").trim() + "\n";
        } else if (msg.contains("[DEBUG]") || msg.contains("🐛") || msg.contains("DBG")) {
            coloredLine = "[" + timestamp + "] DBG " + msg.replace("[DEBUG]", "").trim() + "\n";
        }
        
        synchronized (logBuffer) {
            logBuffer.append(coloredLine);
            trimLogBuffer(logBuffer);
        }
        // Yalnız Log sekmesi açıkken çizilir; arka arkaya gelen satırlar tek çizimde birleşir.
        if (currentTab == 4 && !logRenderPending) {
            logRenderPending = true;
            handler.post(this::renderLogs);
        }
    }

    /** Log sekmesi metni: tüm buffer bir kez verilir (sekme açılınca ve açıkken gelen satırlarda). */
    private void renderLogs() {
        logRenderPending = false;
        // UI henüz kurulmadan (initializeApp başında) gelen loglar buffer'da kalır
        if (tvLogs == null || currentTab != 4) {
            return;
        }
        String text;
        synchronized (logBuffer) {
            text = logBuffer.toString();
        }
        tvLogs.setText(text);
        if (scrollView != null) {
            scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
        }
    }

    /**
     * Buffer'ı {@link #LOG_BUFFER_MAX_CHARS} altında tutar: aşınca en eski satırlar atılıp
     * {@link #LOG_BUFFER_KEEP_CHARS} kalır (her satırda değil, ara ara kesilir). Satır ortasından kesilmez.
     */
    static void trimLogBuffer(StringBuilder buffer) {
        if (buffer.length() <= LOG_BUFFER_MAX_CHARS) {
            return;
        }
        int cut = buffer.length() - LOG_BUFFER_KEEP_CHARS;
        int newline = buffer.indexOf("\n", cut);
        buffer.delete(0, newline < 0 ? cut : newline + 1);
    }


    // App operations moved to `AppsTabBuilder`.

    /**
     * Foreground Service'i başlat (arka planda çalışması için)
     */
    private void savePrefInt(String key, int value) {
        getSharedPreferences("MapControlPrefs", MODE_PRIVATE).edit().putInt(key, value).apply();
    }

    private void savePrefBool(String key, boolean value) {
        getSharedPreferences("MapControlPrefs", MODE_PRIVATE).edit().putBoolean(key, value).apply();
    }

    // saveDriveModeSetting / savePowerModeSetting / saveMapControlKeySetting / saveAutoCloseOnPowerOffSetting removed.

    /**
     * Seçili ISS ayarını kaydet
     */
    private void saveAssistSetting(String settingKey, int value) {
        savePrefInt(settingKey, value);
    }

    /**
     * Araç / tablet: şerit genişliği ekranın ~%30–36’sı + dp clamp ({@code rail_min_width}..{@code rail_max_width}).
     */
    private int computeSidebarWidthPx(int screenWidthPx, float density) {
        int screenWidthDp = Math.round(screenWidthPx / density);
        float ratio;
        if (screenWidthDp >= 960) {
            ratio = 0.27f;
        } else if (screenWidthDp >= 720) {
            ratio = 0.279f;
        } else if (screenWidthDp >= 600) {
            ratio = 0.288f;
        } else {
            ratio = 0.306f;
        }
        int w = Math.round(screenWidthPx * ratio);
        int minPx = Math.round(getResources().getDimension(R.dimen.rail_min_width));
        int maxPx = Math.round(getResources().getDimension(R.dimen.rail_max_width));
        return Math.max(minPx, Math.min(maxPx, w));
    }

    /**
     * SharedPreferences'a targetPackage'ı kaydet
     */
    private void saveTargetPackage(String packageName) {
        try {
            targetPackage = TargetPackageStore.normalize(packageName);
            TargetPackageStore.writeAndBroadcast(this, targetPackage);
        } catch (Exception e) {
            log("saveTargetPackage hatası: " + e.getMessage());
        }
    }

    /**
     * SharedPreferences'tan targetPackage'ı yükle (boş kayıtta bellek de temizlenir).
     */
    private void loadTargetPackage() {
        try {
            targetPackage = TargetPackageStore.read(this);
            if (targetPackage != null && !targetPackage.isEmpty()) {
                log("Kaydedilmiş uygulama yüklendi: " + targetPackage);
            }
        } catch (Exception e) {
            log("loadTargetPackage hatası: " + e.getMessage());
        }
    }

    // App operations moved to `AppsTabBuilder`.
    
    // parseMarkdown / processBoldText `SettingsTabBuilder` içine taşındı.
    
    // Settings tab builder is created in initializeApp.

    /**
     * Yüzen geri tuşu MapControl öndeyken sistem BACK'i yutuyor; sekme geri mantığını burada uygula.
     */
    public static boolean dispatchOverlayBack() {
        MainActivity activity = sBenchHost;
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        activity.handler.post(() -> {
            if (activity.isFinishing()) {
                return;
            }
            activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
            activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
        });
        return true;
    }

    /**
     * Bench ekranından ana loga satır düşer (MainActivity yaşıyorsa).
     */
    public static void appendBenchLogToMainIfActive(String msg) {
        MainActivity a = sBenchHost;
        if (a == null || msg == null) {
            return;
        }
        a.handler.post(() -> a.log(msg));
    }

    /** VDBus 26/4 ile aynı cluster toggle yolu. */
    public static void benchNavKeyToggle() {
        MainActivity a = sBenchHost;
        if (a == null) {
            Log.w("MainActivity", "[Bench] Ana ekran hazır değil (MainActivity yok)");
            return;
        }
        a.handler.post(() -> {
            if (a.clusterDisplayManager == null) {
                a.log("[Bench] clusterDisplayManager yok");
                return;
            }
            if (a.isNavigationOpen) {
                a.clusterDisplayManager.closeClusterDisplay(false);
            } else {
                a.clusterDisplayManager.openClusterDisplay();
            }
        });
    }

    public static void benchAlertTone() {
        MainActivity a = sBenchHost;
        if (a == null) {
            Log.w("MainActivity", "[Bench] Ana ekran hazır değil; uyarı sesi atlandı");
            return;
        }
        a.handler.post(a::playSoftAlert);
    }

    public static void benchClusterOpenDirect() {
        MainActivity a = sBenchHost;
        if (a == null) {
            Log.w("MainActivity", "[Bench] Ana ekran hazır değil; cluster aç atlandı");
            return;
        }
        a.handler.post(() -> {
            if (a.clusterDisplayManager == null) {
                a.log("[Bench] clusterDisplayManager yok");
                return;
            }
            a.clusterDisplayManager.openClusterDisplay();
        });
    }

    public static void benchClusterCloseDirect() {
        MainActivity a = sBenchHost;
        if (a == null) {
            Log.w("MainActivity", "[Bench] Ana ekran hazır değil; cluster kapat atlandı");
            return;
        }
        a.handler.post(() -> {
            if (a.clusterDisplayManager == null) {
                a.log("[Bench] clusterDisplayManager yok");
                return;
            }
            a.clusterDisplayManager.closeClusterDisplay(false);
        });
    }
}

package com.mapcontrol.nav

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.mapcontrol.api.KadranThemeLink
import com.mapcontrol.launcher.NavigationSource
import com.mapcontrol.launcher.NavigationState
import com.mapcontrol.service.GlobalBackService
import com.mapcontrol.util.ClusterNavigationState

/**
 * "Kadran teması" kart tasarımı: kadran kartı açık ve tasarımı THEME olan uygulamanın yol tarifi göstergenin kendi
 * alanlarına gider. Tüm yöntemler ana iş parçacığından çağrılır.
 */
class ThemeNavManager private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(ClusterNavOverlayOffsets.PREFS, Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val session = ThemeNavSession(
        ThemeNavSender(
            ThemeNavCarTransport(app),
            prefs.getBoolean(OWNED, false),
            persistOwned = { prefs.edit().putBoolean(OWNED, it).commit() },
            projected = ClusterNavigationState::getLastKnownOpen,
            later = { delay, task -> main.postDelayed(task, delay) },
        ),
    ) { SystemClock.elapsedRealtime() }
    private val resend = Runnable { session.resend() }
    private var running = false
    private var listening = false
    /** Kurulu tema yaklaşma basamağını okuyor. Okumayan temada basamaklı numara yanlış ok çizer. */
    private var approach = false
    private val kadran = KadranThemeLink(app) {
        if (it != approach) {
            approach = it
            apply()
        }
    }
    private val routeListener: (Map<String, NavigationState>) -> Unit = { session.onRoutes(it) }
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in WATCHED || STYLE_KEYS.any { key.startsWith(it + "_") }) apply()
    }

    fun start() {
        if (running) return
        running = true
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        apply()
    }

    fun stop() {
        if (!running) return
        running = false
        main.removeCallbacks(resend)
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        apply()
    }

    /** Erişilebilirlik hizmetinin Yandex okuması; kapalıyken yok sayılır. */
    fun onYandexSnapshot(snapshot: YandexNavSnapshot, frame: YandexClusterFeed.Frame?) {
        if (listening) session.onYandex(snapshot, frame)
    }

    /** Harita alanı veya açıklık değiştiğinde yeni profilin kart tercihini ana iş parçacığında oku. */
    fun onProfileChanged() {
        main.post { if (running) apply() }
    }

    private fun resendSoon() {
        if (!listening) return
        main.removeCallbacks(resend)
        main.postDelayed(resend, RESEND_AFTER_OPEN_MS)
    }

    private fun apply() {
        val google = running && GoogleMapsNavNotificationCoordinator.isClusterOverlayEnabled(app) &&
            usesTheme(ClusterNavOverlayOffsets.Provider.GOOGLE)
        val yandex = running && YandexClusterNavOverlay.isEnabled(app) &&
            usesTheme(ClusterNavOverlayOffsets.Provider.YANDEX)
        val on = google || yandex
        // Açıkken önce oturum açılır: dinleyici eklenir eklenmez son durumu verir.
        // Kapalıyken araca yalnız önceki çalışmadan kalan bir yazı varsa dokunulur (harita açılınca silme yinelenir).
        if (!on) approach = false
        session.setSources(google, yandex, approach)
        // Kadran yalnız tema seçiliyken sorulur ve dinlenir.
        if (on) kadran.start() else kadran.stop()
        if (on == listening) return
        listening = on
        if (on) NavigationSource.addPackageListener(routeListener)
        else NavigationSource.removePackageListener(routeListener)
        GlobalBackService.refreshHudNavigation()
    }

    private fun usesTheme(provider: ClusterNavOverlayOffsets.Provider): Boolean =
        ClusterNavOverlayOffsets.getStyle(app, provider) == ClusterNavOverlayOffsets.Style.THEME

    companion object {
        private const val OWNED = "themeNavOwned"
        private const val RESEND_AFTER_OPEN_MS = 1_500L
        private val STYLE_KEYS = setOf(ClusterNavOverlayOffsets.GOOGLE_STYLE, ClusterNavOverlayOffsets.YANDEX_STYLE)
        private val WATCHED = STYLE_KEYS + setOf(GoogleMapsClusterNavOverlay.PREF_ENABLED, YandexClusterNavOverlay.PREF_ENABLED)
        private var instance: ThemeNavManager? = null

        @JvmStatic @Synchronized fun get(context: Context): ThemeNavManager =
            instance ?: ThemeNavManager(context.applicationContext).also { instance = it }

        /** Göstergeye yansıtma açıldığında çağrılır; kadran teması seçili değilken yalnız silinememiş eski oku siler. */
        @JvmStatic fun onProjectionOpened() {
            instance?.run {
                session.onProjectionOpened()
                resendSoon()
                kadran.ask()
            }
        }
    }
}

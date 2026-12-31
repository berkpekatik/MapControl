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

/**
 * "Kadran teması" kart tasarımı: kadran kartı açık ve tasarımı THEME olan uygulamanın yol tarifi göstergenin kendi
 * alanlarına gider. Tüm yöntemler ana iş parçacığından çağrılır.
 */
class ThemeNavManager private constructor(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val session = ThemeNavSession(
        ThemeNavSender(ThemeNavCarTransport(app), prefs.getBoolean(OWNED, false)) {
            prefs.edit().putBoolean(OWNED, it).commit()
        },
    ) { SystemClock.elapsedRealtime() }
    private val main = Handler(Looper.getMainLooper())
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
        if (key in WATCHED) apply()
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
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        apply()
    }

    /** Erişilebilirlik hizmetinin Yandex okuması; kapalıyken yok sayılır. */
    fun onYandexSnapshot(snapshot: YandexNavSnapshot, frame: YandexClusterFeed.Frame?) {
        if (listening) session.onYandex(snapshot, frame)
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
        // Kapalıyken araca yalnız önceki çalışmadan kalan bir yazı varsa (bir kez) dokunulur.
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
        private const val PREFS = "MapControlPrefs"
        private const val OWNED = "themeNavOwned"
        private const val RESEND_AFTER_OPEN_MS = 1_500L
        private val WATCHED = setOf(
            ClusterNavOverlayOffsets.GOOGLE_STYLE, ClusterNavOverlayOffsets.YANDEX_STYLE,
            GoogleMapsClusterNavOverlay.PREF_ENABLED, YandexClusterNavOverlay.PREF_ENABLED,
        )
        private var instance: ThemeNavManager? = null

        @JvmStatic @Synchronized fun get(context: Context): ThemeNavManager =
            instance ?: ThemeNavManager(context.applicationContext).also { instance = it }

        /** Göstergeye yansıtma açıldığında çağrılır; kadran teması seçili değilken bir şey yapmaz. */
        @JvmStatic fun onProjectionOpened() {
            instance?.run {
                resendSoon()
                kadran.ask()
            }
        }
    }
}

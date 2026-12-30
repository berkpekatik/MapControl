package com.mapcontrol.nav

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.mapcontrol.launcher.NavigationSource
import com.mapcontrol.launcher.NavigationState
import com.mapcontrol.service.GlobalBackService

/**
 * "Yol tarifini kadran temasına gönder" ayarı: açıkken bildirim ve Yandex verisi göstergenin kendi yol tarifi
 * alanlarına gider. Varsayılan kapalıdır. Tüm yöntemler ana iş parçacığından çağrılır.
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
    /** Erişilebilirlik okuyucusu arka iş parçacığından da sorar. */
    @Volatile private var listening = false
    private val routeListener: (Map<String, NavigationState>) -> Unit = { session.onRoutes(it) }
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ENABLED || key == HIDE_CARD) {
            apply()
            hideCardsIfRequested()
        }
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

    fun needsYandexScraping(): Boolean = listening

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
        val on = running && isEnabled(app)
        // Açıkken önce oturum açılır: dinleyici eklenir eklenmez son durumu verir.
        // Kapalıyken araca yalnız önceki çalışmadan kalan bir yazı varsa (bir kez) dokunulur.
        session.setEnabled(on)
        if (on == listening) return
        listening = on
        if (on) NavigationSource.addPackageListener(routeListener)
        else NavigationSource.removePackageListener(routeListener)
        GlobalBackService.refreshHudNavigation()
    }

    private fun hideCardsIfRequested() {
        if (!hidesCard(app)) return
        GoogleMapsClusterNavOverlay.getInstance(app).hide()
        YandexClusterNavOverlay.getInstance(app).hide()
    }

    companion object {
        private const val PREFS = "MapControlPrefs"
        private const val ENABLED = "themeNavEnabled"
        private const val HIDE_CARD = "themeNavHideCard"
        private const val OWNED = "themeNavOwned"
        private const val RESEND_AFTER_OPEN_MS = 1_500L
        private var instance: ThemeNavManager? = null

        @JvmStatic @Synchronized fun get(context: Context): ThemeNavManager =
            instance ?: ThemeNavManager(context.applicationContext).also { instance = it }

        /** Göstergeye yansıtma açıldığında çağrılır; ayar kapalıyken bir şey yapmaz. */
        @JvmStatic fun onProjectionOpened() {
            instance?.resendSoon()
        }

        @JvmStatic fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(ENABLED, false)

        @JvmStatic fun setEnabled(context: Context, value: Boolean) {
            prefs(context).edit().putBoolean(ENABLED, value).apply()
        }

        @JvmStatic fun isCardHidden(context: Context): Boolean = prefs(context).getBoolean(HIDE_CARD, false)

        @JvmStatic fun setCardHidden(context: Context, value: Boolean) {
            prefs(context).edit().putBoolean(HIDE_CARD, value).apply()
        }

        /** FrostNav'ın kendi yol kartı çizilmesin mi: yalnız temaya gerçekten gönderilirken. */
        @JvmStatic fun hidesCard(context: Context): Boolean =
            instance?.running == true && isEnabled(context) && isCardHidden(context)

        private fun prefs(context: Context) =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}

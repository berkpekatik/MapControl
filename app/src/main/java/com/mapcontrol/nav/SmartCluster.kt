package com.mapcontrol.nav

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.mapcontrol.media.LauncherMediaController
import com.mapcontrol.util.AppLaunchHelper
import com.mapcontrol.util.ClusterNavigationState
import com.mapcontrol.util.DiagJournal
import com.mapcontrol.util.TargetPackageStore

/** "Akıllı gösterge" ([NavOpenMode.SMART]): [SmartClusterPolicy]'yi ana iş parçacığında güç, rota ve gösterge durumuyla besler. */
object SmartCluster {

    interface Host {
        fun openCluster()
        fun closeCluster()
    }

    const val KEY_ENABLED = "smart_cluster_enabled"

    /** Rota durumu [onRoute] ile bildirilen harita uygulamaları. */
    private val SUPPORTED_MAPS = setOf(AppLaunchHelper.GOOGLE_MAPS_PACKAGE)

    private val main = Handler(Looper.getMainLooper())
    private val policy = SmartClusterPolicy()
    private val routes = HashMap<String, Boolean?>()
    private var app: Context? = null
    private var host: Host? = null
    private var ready = false

    private val tick = Runnable { evaluate() }
    private val stateListener = ClusterNavigationState.Listener { onMain { evaluate() } }
    // Güçlü başvuru: SharedPreferences dinleyicileri zayıf tutar.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key == KEY_ENABLED || key == GoogleMapsNavNotificationCoordinator.PREF_AUTO_PROJECTION ||
            key == TargetPackageStore.KEY_TARGET_PACKAGE
        ) {
            onMain { evaluate() }
        }
    }

    @JvmStatic
    fun isEnabled(context: Context): Boolean =
        GoogleMapsNavNotificationCoordinator.getOpenMode(context) == NavOpenMode.SMART

    /** Sürücü "Akıllı"yı seçtiğinde açık olan yansıtma sahiplenilir. */
    @JvmStatic
    fun onSelected() = onMain {
        if (ClusterNavigationState.getLastKnownOpen()) policy.adoptOpen()
        evaluate()
    }

    @JvmStatic
    fun supports(packageName: String): Boolean = packageName in SUPPORTED_MAPS

    /** Doğruyken diğer otomatik açma yolları devre dışıdır. */
    @JvmStatic
    fun appliesTo(context: Context): Boolean = isEnabled(context) &&
        LauncherMediaController.isNotificationAccessEnabled(context) &&
        supports(TargetPackageStore.read(context))

    @JvmStatic
    fun start(context: Context, host: Host) = onMain {
        val appContext = context.applicationContext
        app = appContext
        this.host = host
        ready = false
        ClusterNavigationState.addListener(stateListener)
        TargetPackageStore.prefs(appContext).registerOnSharedPreferenceChangeListener(prefsListener)
        evaluate()
    }

    @JvmStatic
    fun stop() = onMain {
        main.removeCallbacks(tick)
        ClusterNavigationState.removeListener(stateListener)
        app?.let { TargetPackageStore.prefs(it).unregisterOnSharedPreferenceChangeListener(prefsListener) }
        host = null
        ready = false
    }

    /** Servis çalışıyor mu; çalışmıyorsa rota başlayınca başlatılmalı. */
    @JvmStatic
    fun hasHost(): Boolean = host != null

    /** Sürücünün kapatma komutu. */
    @JvmStatic
    fun onDriverClose() = onMain {
        policy.driverClose()
        evaluate()
    }

    /** 1 hazır, 2 motor; diğerleri hazır değil. */
    @JvmStatic
    fun onPowerMode(mode: Int) = onMain {
        ready = mode == 1 || mode == 2
        evaluate()
    }

    /** Servis yokken de saklanır: servis sonradan başlarsa süren rota bilinsin. */
    @JvmStatic
    fun onRoute(packageName: String, active: Boolean?) = onMain {
        if (routes.put(packageName, active) != active) evaluate()
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == main.looper) block() else main.post(block)
    }

    private fun evaluate() {
        val context = app ?: return
        val target = host ?: return
        main.removeCallbacks(tick)
        val now = SystemClock.uptimeMillis()
        val action = policy.evaluate(
            now,
            appliesTo(context),
            ready,
            routes[TargetPackageStore.read(context)],
            ClusterNavigationState.getLastKnownOpen(),
        )
        policy.wakeAtMs?.let { main.postDelayed(tick, it - now) }
        when (action) {
            SmartClusterPolicy.Action.OPEN -> {
                log("Akıllı gösterge: yol tarifi başladı, yansıtma açılıyor")
                target.openCluster()
            }
            SmartClusterPolicy.Action.CLOSE -> {
                log("Akıllı gösterge: yol tarifi bitti, yansıtma kapatılıyor")
                target.closeCluster()
            }
            SmartClusterPolicy.Action.NONE -> Unit
        }
    }

    private fun log(message: String) {
        Log.d("SmartCluster", message)
        DiagJournal.event("gosterge", message)
    }
}

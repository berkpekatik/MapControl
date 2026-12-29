package com.mapcontrol.ui.setup

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import com.mapcontrol.R
import com.mapcontrol.launcher.CarFeatures
import com.mapcontrol.launcher.WifiAccess
import com.mapcontrol.service.BootReceiver
import com.mapcontrol.ui.builder.AppsTabBuilder
import com.mapcontrol.util.*

class SetupAssistant(private val activity: Activity, saved: Bundle?, private val host: Host) {
    interface Host {
        fun store(): AppsTabBuilder
        fun project(pkg: String)
        fun complete(launcher: Boolean?, manualProjection: Boolean)
    }

    companion object {
        const val COMPLETED = "onboardingCompleted"

        // Android may kill the caller when the installer changes REQUEST_INSTALL_PACKAGES,
        // before onSaveInstanceState. Keep the vehicle draft with the package for this handoff.
        private fun handoff(ctx: Context) = ctx.getSharedPreferences("setup_install", Context.MODE_PRIVATE)

        @JvmStatic fun pendingInstall(ctx: Context): Bundle? {
            val prefs = TargetPackageStore.prefs(ctx)
            if (!prefs.getBoolean("disclaimerAccepted", false) ||
                !prefs.getBoolean("appManagementDisclaimerAccepted", false)) return null
            val state = handoff(ctx)
            val pkg = state.getString("package", null) ?: return null
            return Bundle().apply {
                putStringArrayList("path", ArrayList(Step.installPath().map { it.name }))
                putInt("vehicle", state.getInt("vehicle", 0))
                putString("plate", state.getString("plate", null))
                putString("paint", state.getString("paint", null))
                if (ctx.packageManager.getLaunchIntentForPackage(pkg) != null) {
                    putStringArrayList("installed", arrayListOf(pkg))
                }
            }
        }
    }

    val root = FrameLayout(activity)
    private val prefs = TargetPackageStore.prefs(activity)
    private val replay = prefs.getBoolean(COMPLETED, false) && prefs.getBoolean("disclaimerAccepted", false)
    private val path = saved?.getStringArrayList("path")?.mapNotNull { name ->
        Step.values().find { it.name == name }
    }?.toMutableList()?.takeIf { it.isNotEmpty() } ?: mutableListOf(Step.LANGUAGE)
    private val step get() = path.last()
    private val car = SetupCar(activity, saved)
    private var language = AppLocaleManager.getStoredLocaleTag(activity)
    private var home = saved?.takeIf { it.containsKey("home") }?.getBoolean("home") ?: LauncherModeManager.isEnabled(activity)
    private var boot = saved?.takeIf { it.containsKey("boot") }?.getBoolean("boot") ?: prefs.getBoolean(BootReceiver.KEY_BOOT_AUTO_LAUNCH_UI, true)
    private var quick = saved?.getBoolean("quick") ?: false
    private var closed = false
    private val drive = SetupDrive(prefs, saved)
    private val assists = SetupAssists(prefs, saved)
    private val climate = SetupClimate(activity, saved) { if (step == Step.CLIMATE) refresh() }
    private val menu = SetupMenu(activity, saved, !replay)
    private val wifi = SetupWifi(activity) { if (step.isWifi) refresh() }
    private val mobile = SetupMobile(activity, wifi) { if (step == Step.PAIR) refresh() }
    private var apps: SetupStore? = null
    private fun store() = apps ?: SetupStore(activity, host.store(), { pkg ->
        car.handoff(handoff(activity).edit()).putString("package", pkg).apply()
    }) {
        if (step == Step.APPS || step == Step.DISPLAY) refresh()
    }.also { apps = it }

    init {
        if (step == Step.INSTALL) path.removeAt(path.lastIndex)
        saved?.getStringArrayList("installed")?.takeIf { it.isNotEmpty() }?.let { store().installed.addAll(it) }
        show(1)
        startStep()
    }

    fun save() = Bundle().apply {
        putStringArrayList("path", ArrayList(path.map { it.name }))
        putStringArrayList("installed", ArrayList(apps?.installed.orEmpty()))
        car.save(this)
        drive.save(this)
        assists.save(this)
        climate.save(this)
        menu.save(this)
        putBoolean("home", home)
        putBoolean("boot", boot)
        putBoolean("quick", quick)
    }

    fun close() {
        closed = true
        pause()
        apps?.close()
    }

    private fun startStep() {
        if (step.isWifi) wifi.start()
        if (step == Step.PAIR) mobile.start()
        if (step == Step.CLIMATE) climate.start()
        if (step == Step.VEHICLE) CarFeatures.init(activity)
    }

    fun resume() {
        startStep()
        when (step) {
            Step.ACCESS, Step.APPS, Step.DISPLAY -> refresh()
            else -> Unit
        }
    }

    fun pause() {
        if (step.isWifi) wifi.stop()
        if (step == Step.PAIR) mobile.stop()
        if (step == Step.CLIMATE) climate.stop()
    }
    fun refresh() = show(0)
    fun permissionResult(code: Int, results: IntArray): Boolean {
        if (code != SetupWifi.PERMISSION) return false
        WifiAccess.onPermissionResult(results)
        if (step.isWifi) { wifi.stop(); wifi.start() }
        return true
    }

    private fun dismissKeyboard() {
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(root.windowToken, 0)
    }

    fun back() {
        dismissKeyboard()
        if (step.isWifi && wifi.back()) return
        if (path.size == 1) {
            cancel()
            return
        }
        pause()
        if (step == Step.APPS) clearHandoff()
        path.removeAt(path.lastIndex)
        show(-1)
        startStep()
    }

    private fun cancel() {
        if (replay) host.complete(null, false) else activity.finish()
    }

    private fun clearHandoff() { handoff(activity).edit().clear().apply() }

    private fun go(next: Step) {
        if (step == Step.APPS && next != Step.INSTALL) clearHandoff()
        dismissKeyboard()
        pause()
        // Reconnecting returns to the existing pairing screen. Do not stack a second copy.
        if (step == Step.PAIR_WIFI && next == Step.PAIR) path.removeAt(path.lastIndex)
        else path.add(next)
        show(1)
        startStep()
    }

    private fun advance(yes: Boolean = true) = go(step.next(yes))

    private fun show(direction: Int) {
        if (closed || activity.isFinishing || activity.isDestroyed) return
        val page = SetupPage(activity, step, if (path.size > 1) ::back else null)
        with<SetupPage, Unit>(page) {
            when (step) {
                Step.LANGUAGE -> {
                    heading(R.mipmap.ic_launcher, R.string.onboarding_title, R.string.onboarding_subtitle)
                    for ((tag, label) in listOf("tr" to R.string.settings_language_tr, "en" to R.string.settings_language_en)) {
                        option(str(label), selected = tag == language, symbol = R.drawable.ic_mdi_web) {
                            language = tag
                            refresh()
                        }
                    }
                    primary {
                        if (language == AppLocaleManager.getStoredLocaleTag(ctx)) advance()
                        else {
                            path.add(step.next())
                            AppLocaleManager.setLocale(ctx, language)
                            ctx.recreate()
                        }
                    }
                    if (replay) secondary(R.string.menu_setup_cancel, ::cancel)
                }
                Step.VEHICLE -> car.choose(page) { advance() }
                Step.TERMS -> {
                    val terms = str(R.string.dialog_legal_disclaimer).lines()
                    heading(R.drawable.ic_mdi_shield_car, terms.first().removePrefix("### "), str(R.string.setup_terms_hint))
                    for (line in terms.drop(1)) {
                        choices.addView(text(MarkdownUtil.parse(line), 18).apply {
                            gravity = Gravity.START
                            setLineSpacing(dp(4).toFloat(), 1f)
                        }, lp(18))
                    }
                    primary(R.string.dialog_accept) {
                        prefs.edit().putBoolean("disclaimerAccepted", true).apply()
                        advance()
                    }
                    secondary(R.string.dialog_decline, ::cancel)
                }
                Step.APPEARANCE -> car.personalize(page) { advance() }
                Step.WIFI, Step.PAIR_WIFI -> wifi.show(page, step == Step.PAIR_WIFI, ::advance)
                Step.APPS -> store().show(page, { go(Step.INSTALL) }, ::advance)
                Step.INSTALL -> store().confirmation(page, {
                    val pkg = store().pending
                    prefs.edit().putBoolean("appManagementDisclaimerAccepted", true).apply()
                    back()
                    if (pkg != null) store().install(pkg)
                }, ::back)
                Step.DISPLAY -> store().targets(page, { pkg -> host.project(pkg); advance() }, { advance(false) })
                Step.QUICK -> {
                    val iflytek = SetupProjection.includesIflytek(ctx)
                    heading(R.drawable.ic_sahne_cluster, R.string.setup_quick,
                        if (iflytek) R.string.setup_quick_iflytek_hint else R.string.setup_quick_hint)
                    option(str(R.string.projection_power_engine), str(R.string.setup_engine), symbol = R.drawable.ic_mdi_play)
                    option(str(R.string.projection_map_key_title), str(R.string.setup_swipe), symbol = R.drawable.ic_mdi_map)
                    option(str(R.string.projection_cluster_style_glass), str(R.string.setup_cards), symbol = R.drawable.ic_mdi_view_grid)
                    if (iflytek) option(str(R.string.diag_iflytek_loop_title), str(R.string.setup_iflytek), symbol = R.drawable.ic_mdi_lock)
                    primary(R.string.setup_use_quick) {
                        quick = true
                        advance(!SetupProjection.ready(ctx))
                    }
                    secondary(R.string.setup_custom) { quick = false; advance(false) }
                }
                Step.ACCESS -> SetupProjection.access(page) { advance() }
                Step.DRIVE -> drive.show(page, car, ::refresh) { advance() }
                Step.ASSISTS -> assists.show(page, car) { advance() }
                Step.CLIMATE -> climate.show(page) { advance() }
                Step.MOBILE -> mobile.show(page, ::advance)
                Step.PAIR -> mobile.pair(page, ::advance)
                Step.HOME -> {
                    car.heading(page, str(R.string.setup_home), R.string.setup_home_hint)
                    option(str(R.string.menu_setup_launcher_yes), str(R.string.setup_home_yes), home) { home = true; refresh() }
                    option(str(R.string.menu_setup_launcher_no), str(R.string.setup_home_no), !home) { home = false; refresh() }
                    primary { advance() }
                }
                Step.STARTUP -> {
                    car.heading(page, str(R.string.setup_startup), R.string.setup_startup_hint)
                    option(str(R.string.common_yes), str(R.string.settings_boot_ui_help_on), boot) { boot = true; refresh() }
                    option(str(R.string.common_no), str(R.string.settings_boot_ui_help_off), !boot) { boot = false; refresh() }
                    primary { advance() }
                }
                Step.MENU -> menu.show(page) { advance() }
                Step.FINISH -> {
                    car.heading(page, str(R.string.setup_done), R.string.setup_done_hint)
                    summaryRow(car.name, car.summary())
                    if (Step.QUICK in path) {
                        val mode = when {
                            !quick -> R.string.setup_manual
                            !SetupProjection.ready(ctx) -> R.string.setup_partial
                            else -> R.string.setup_quick
                        }
                        summaryRow(str(R.string.projection_title), str(mode), symbol = R.drawable.ic_sahne_cluster)
                        if (quick && SetupProjection.includesIflytek(ctx)) {
                            summaryRow(str(R.string.diag_iflytek_loop_title), str(R.string.setup_local_vpn), R.drawable.ic_mdi_lock)
                        }
                    }
                    summaryRow(str(R.string.drive_modes_title), str(drive.label), symbol = R.drawable.ic_mdi_steering)
                    summaryRow(str(R.string.setup_startup_features), assists.summary(page), symbol = R.drawable.ic_mdi_shield_car)
                    climate.confirmedLabel?.let {
                        summaryRow(str(R.string.home_screen_climate_scale), str(it), R.drawable.ic_mdi_thermometer)
                    }
                    summaryRow(str(R.string.settings_launcher_mode_title), str(if (home) R.string.common_yes else R.string.common_no),
                        symbol = R.drawable.ic_mdi_home)
                    summaryRow(str(R.string.settings_boot_ui_title), str(if (boot) R.string.common_yes else R.string.common_no),
                        symbol = R.drawable.ic_mdi_play)
                    summaryRow(str(R.string.setup_main_menu), menu.summary(page), symbol = R.drawable.ic_mdi_view_grid)
                    primary(R.string.setup_finish) { finish() }
                }
            }
        }
        root.removeAllViews()
        root.addView(page.root)
        if (direction != 0) {
            page.root.alpha = .35f
            page.root.translationX = page.dp(30).toFloat() * direction
            page.root.animate().alpha(1f).translationX(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
        }
    }

    private fun finish() {
        if (closed || !prefs.getBoolean("disclaimerAccepted", false)) return
        car.apply(home)
        climate.apply()
        if (quick && Step.QUICK in path) SetupProjection.apply(activity)
        val edit = prefs.edit().putBoolean(BootReceiver.KEY_BOOT_AUTO_LAUNCH_UI, boot)
        drive.apply(edit)
        assists.apply(edit)
        menu.apply(edit)
        if (boot) edit.putBoolean(BootReceiver.KEY_BOOT_AUTO_START, true)
        edit.putBoolean(COMPLETED, true).apply()
        host.complete(home, Step.QUICK in path && !quick)
    }
}

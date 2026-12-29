package com.mapcontrol.ui.setup

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.widget.TextView
import com.mapcontrol.R
import com.mapcontrol.ui.builder.AppsTabBuilder
import com.mapcontrol.util.ProjectionTargetApps
import com.mapcontrol.util.TargetPackageStore

/** Map-first presentation of the same catalogue used in Applications. */
internal class SetupStore(
    private val activity: Activity,
    private val store: AppsTabBuilder,
    private val remember: (String) -> Unit,
    private val redraw: () -> Unit,
) : AppsTabBuilder.SetupListener {
    private val pm = activity.packageManager
    private var catalog: List<String>? = null
    private var loading = false
    private var failure: String? = null
    private var active: String? = null
    private var progress: TextView? = null
    private var status: CharSequence = ""
    private var expanded = false
    var pending: String? = null
    val installed = linkedSetOf<String>()
    private val busy get() = active != null

    init { store.setSetupListener(this) }

    private fun load() {
        loading = true
        store.loadAppsFromServer()
    }

    override fun onCatalog(packages: List<String>) {
        catalog = packages
        loading = false
        redraw()
    }

    override fun onCatalogError() = onCatalog(emptyList())

    override fun onTransfer(packageName: String, status: CharSequence, busy: Boolean, installed: Boolean) {
        this.status = status
        if (busy && active == packageName) {
            progress?.text = status
            return
        }
        active = if (busy) packageName else null
        failure = if (!busy && !installed) packageName else null
        if (installed) this.installed.add(packageName)
        redraw()
    }

    fun close() {
        progress = null
        store.setSetupListener(null)
    }

    fun install(pkg: String) {
        pending = null
        if (!busy) {
            remember(pkg)
            store.installForSetup(pkg)
        }
    }

    private fun launchable(pkg: String) = pm.getLaunchIntentForPackage(pkg) != null

    // Launcher activity labels may both say “Maps”. Use the full app name on both pages.
    private fun appName(pkg: String) = runCatching {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(store.setupAppName(pkg))

    // Include navigation apps installed outside the MapControl catalogue too.
    private fun installedMaps(): List<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0).mapNotNull { result ->
            val app = result.activityInfo?.applicationInfo ?: return@mapNotNull null
            app.packageName.takeIf { app.category == ApplicationInfo.CATEGORY_MAPS && it != activity.packageName }
        }.distinct()
    }

    fun show(page: SetupPage, consent: () -> Unit, advance: (Boolean) -> Unit) = with(page) {
        heading(R.drawable.ic_mdi_download, R.string.setup_apps, R.string.setup_apps_hint)
        if (catalog == null && !loading) load()
        val packages = catalog.orEmpty()
        val maps = (SetupMaps.packages + packages.filter { pkg ->
            listOf("maps", "navi", "harita").any { pkg.contains(it, true) }
        }).distinct()
        val available = (installed + maps + installedMaps()).filter(::launchable)
        if (active != null) {
            note(store.setupAppName(active!!))
            progress = text(status, 21, accent, true).also { choices.addView(it, lp(12)) }
            note(str(R.string.setup_background))
            secondary(R.string.setup_skip) { advance(false) }
            return@with
        }
        failure?.let { note(ctx.getString(R.string.setup_failed, store.setupAppName(it)), color(R.color.textDestructive)) }
        available.forEach { pkg ->
            option(appName(pkg), str(R.string.apps_tab_installed), true, R.drawable.ic_mdi_map)
        }
        fun addApp(pkg: String) {
            if (pkg in available || runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess) return
            option(store.setupAppName(pkg), symbol = if (pkg in maps) R.drawable.ic_mdi_map else R.drawable.ic_mdi_download,
                trailing = str(R.string.setup_install)) {
                if (TargetPackageStore.prefs(ctx).getBoolean("appManagementDisclaimerAccepted", false)) install(pkg)
                else { pending = pkg; consent() }
            }
        }
        when {
            loading -> note(str(R.string.setup_wait))
            packages.isEmpty() -> option(str(R.string.setup_offline), str(R.string.wifi_refresh), symbol = R.drawable.ic_mdi_refresh) {
                load()
                redraw()
            }
            else -> {
                maps.filter { it in packages }.forEach(::addApp)
                val others = packages - maps.toSet()
                if (others.isNotEmpty()) {
                    if (expanded || packages.none { it in maps }) others.forEach(::addApp)
                    else option(str(R.string.setup_more)) { expanded = true; redraw() }
                }
            }
        }
        if (available.isNotEmpty()) primary { advance(true) }
        secondary(R.string.setup_skip) { advance(false) }
    }

    fun confirmation(page: SetupPage, accept: () -> Unit, cancel: () -> Unit) = with(page) {
        heading(R.drawable.ic_mdi_download, str(R.string.dialog_app_mgmt_title), store.setupAppName(pending.orEmpty()))
        note(str(R.string.dialog_app_mgmt_disclaimer))
        primary(R.string.dialog_accept) { accept() }
        secondary(R.string.menu_setup_cancel, cancel)
    }

    fun targets(page: SetupPage, select: (String) -> Unit, skip: () -> Unit) = with(page) {
        heading(R.drawable.ic_sahne_cluster, R.string.projection_title, R.string.setup_display_hint)
        val preferred = (installed + SetupMaps.packages + installedMaps()).filter(::launchable)
        val rows = runCatching { ProjectionTargetApps.loadSortedRows(ctx) }.getOrDefault(emptyList())
        val choices = (preferred + rows.map { it.packageName }).distinct()
        if (choices.isEmpty()) note(str(R.string.projection_list_failed))
        choices.forEach { pkg ->
            val item = option(appName(pkg), symbol = R.drawable.ic_mdi_map, trailing = str(R.string.setup_project)) {
                if (launchable(pkg)) select(pkg) else redraw()
            }
            runCatching { pm.getApplicationIcon(pkg) }.getOrNull()?.let {
                (item.getChildAt(0) as android.widget.ImageView).apply { clearColorFilter(); setImageDrawable(it) }
            }
        }
        secondary(R.string.setup_skip, skip)
    }
}

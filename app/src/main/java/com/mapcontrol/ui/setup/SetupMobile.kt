package com.mapcontrol.ui.setup

import android.app.Activity
import android.os.Handler
import android.os.Looper
import com.mapcontrol.R
import com.mapcontrol.launcher.AppMapControlFeatures
import com.mapcontrol.launcher.LauncherIo
import com.mapcontrol.launcher.QrMatrix
import com.mapcontrol.launcher.QrView
import com.mapcontrol.trip.PhoneAccess

/** Store codes are public. Only the pairing screen reads the vehicle's live transfer credentials. */
internal class SetupMobile(activity: Activity, private val wifi: SetupWifi, private val redraw: () -> Unit) {
    private val features = AppMapControlFeatures(activity)
    private val main = Handler(Looper.getMainLooper())
    private val worker = LauncherIo.serial()
    private val app = activity.applicationContext
    private val stores by lazy {
        listOf(
            "Google Play" to features.qr("https://play.google.com/store/apps/details?id=com.frostblack.mapcontrol"),
            "App Store" to features.qr("https://apps.apple.com/tr/app/mapcontrol/id6829233441")
        )
    }

    fun show(page: SetupPage, advance: (Boolean) -> Unit) = with(page) {
        heading(R.drawable.ic_mdi_cellphone, R.string.setup_mobile, R.string.setup_mobile_hint)
        val narrow = ctx.resources.configuration.screenWidthDp < 520
        val codes = if (narrow) column() else row()
        for ((store, matrix) in stores) {
            val card = column()
            card.background = tile(false)
            card.setPadding(dp(8), dp(20), dp(8), dp(20))
            card.addView(text(store, 22, ink, true), lp())
            card.addView(code(matrix, store, 264))
            codes.addView(card, if (narrow) lp(12) else weighted().apply { setMargins(dp(7), 0, dp(7), 0) })
        }
        choices.addView(codes, lp())
        note(str(R.string.setup_mobile_scan))
        primary(R.string.setup_downloaded) { advance(true) }
        secondary(R.string.setup_skip) { advance(false) }
    }

    private fun SetupPage.code(matrix: QrMatrix?, label: String, size: Int) = QrView(ctx).apply {
        contentDescription = label
        setMatrix(matrix)
        layoutParams = lp(12).apply { height = dp(size) }
    }

    private var unwatch: (() -> Unit)? = null
    private var generation = 0
    private var starting = false
    private var error: String? = null
    private var state: PairState? = null
    private class PairState(val online: Boolean, val running: Boolean, val uri: String?,
                            val matrix: QrMatrix?, val key: String?)

    fun start() {
        if (unwatch != null) return
        unwatch = features.watchWebPanel { refresh() }
    }

    fun stop() {
        generation++
        unwatch?.invoke()
        unwatch = null
        main.removeCallbacksAndMessages(null)
        state = null
        starting = false
        error = null
    }

    // The server can stay running while the Wi-Fi address changes.
    private fun refresh() {
        if (unwatch == null) return
        main.removeCallbacksAndMessages(null)
        val request = ++generation
        val previous = state
        worker.execute {
            val online = wifi.canPair()
            val running = online && features.readWebPanel().running
            val uri = if (running) features.readPairingUri() else null
            val changed = previous == null || online != previous.online || running != previous.running || uri != previous.uri
            val updated = if (changed) PairState(online, running, uri, uri?.let(features::qr),
                uri?.let { PhoneAccess.token(app) }) else null
            main.post {
                if (request != generation) return@post
                if (updated != null) {
                    state = updated
                    redraw()
                }
                main.postDelayed(::refresh, 2500L)
            }
        }
    }

    fun pair(page: SetupPage, advance: (Boolean) -> Unit) = with(page) {
        val current = state
        heading(R.drawable.ic_sahne_qr, str(R.string.setup_pair),
            str(if (current?.uri != null) R.string.setup_pair_scan else R.string.setup_pair_network))
        when {
            current == null || starting -> note(str(R.string.setup_wait))
            !current.online -> {
                note(str(R.string.transfer_app_no_network))
                primary(R.string.setup_wifi) { advance(false) }
            }
            !current.running -> {
                option(str(R.string.transfer_seg_app), str(R.string.setup_pair_start), symbol = R.drawable.ic_mdi_wifi)
                error?.let { note(it, color(R.color.textDestructive)) }
                primary(R.string.setup_pair_button) {
                    if (!wifi.canPair()) { refresh(); return@primary }
                    starting = true
                    error = null
                    redraw()
                    features.setWebPanel(true) { message ->
                        if (unwatch != null) {
                            starting = false
                            error = message
                            refresh()
                            redraw()
                        }
                    }
                }
            }
            current.uri == null -> {
                note(str(R.string.transfer_app_no_network))
                primary(R.string.setup_wifi) { advance(false) }
            }
            else -> {
                if (current.matrix != null) {
                    choices.addView(code(current.matrix, str(R.string.transfer_app_scan), 350))
                }
                note(str(R.string.transfer_app_key_label))
                choices.addView(text(current.key.orEmpty(), 22, ink, true), lp(6))
                primary { advance(true) }
                return@with
            }
        }
        secondary(R.string.setup_skip) { advance(true) }
    }
}

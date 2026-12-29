package com.mapcontrol.ui.setup

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.CheckBox
import android.widget.Toast
import com.mapcontrol.R
import com.mapcontrol.launcher.*
import com.mapcontrol.util.NetworkWifiHelper
import com.mapcontrol.vehicle.VehicleMetricsRepository

/** Shares the launcher's radio and connection backend. No credentials in saved state. */
internal class SetupWifi(private val activity: Activity, private val redraw: () -> Unit) {
    private val backend = LauncherEdition.wifiBackend(activity)
    private val main = Handler(Looper.getMainLooper())
    private var listening = false
    private var passwordFor: WifiScan? = null
    private var joining: String? = null
    private var error = false
    private var scanning = false
    private var enabling = false
    private var attempt = 0
    private val scanEnd = Runnable { scanning = false; update() }
    private val timeout = Runnable { failed() }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == WifiManager.SCAN_RESULTS_AVAILABLE_ACTION) {
                scanning = false
                main.removeCallbacks(scanEnd)
            }
            update()
        }
    }

    fun canPair() = backend.current() != null || NetworkWifiHelper.isAccessPointOff(activity) == false

    fun start() {
        if (listening) return
        listening = true
        activity.registerReceiver(receiver, IntentFilter().apply {
            addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
        })
        scan()
    }

    fun stop() {
        if (listening) activity.unregisterReceiver(receiver)
        listening = false
        main.removeCallbacksAndMessages(null)
        attempt++
        scanning = false
        enabling = false
        joining = null
        passwordFor = null
    }

    fun back(): Boolean {
        if (passwordFor == null) return false
        passwordFor = null
        redraw()
        return true
    }

    private fun gate() = WifiAccess.gate(backend.hasLocationPermission(), backend.isLocationOn())
    private fun scan() {
        if (!listening) return
        scanning = backend.isEnabled() && gate() == WifiAccess.Gate.LIST && backend.startScan()
        main.removeCallbacks(scanEnd)
        if (scanning) main.postDelayed(scanEnd, 6000)
        update()
    }

    private fun update() {
        if (!listening || passwordFor != null) return
        val network = backend.current()
        if (joining != null && network?.first == joining) {
            main.removeCallbacks(timeout)
            joining = null
            error = false
        }
        redraw()
    }

    private fun failed() {
        main.removeCallbacks(timeout)
        joining = null
        error = true
        update()
    }

    private fun connect(network: WifiScan, password: String?) {
        passwordFor = null
        joining = network.ssid
        error = false
        val id = ++attempt
        main.postDelayed(timeout, 25000)
        update()
        Thread({
            val started = runCatching { backend.connect(network, password) }.getOrDefault(false)
            main.post {
                if (id == attempt && joining != null && listening) {
                    if (started) update() else failed()
                }
            }
        }, "setup-wifi").start()
    }

    private fun open(intent: Intent) {
        runCatching { activity.startActivity(intent) }.onFailure {
            Toast.makeText(activity, R.string.apps_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestAccess() {
        val fine = Manifest.permission.ACCESS_FINE_LOCATION
        val action = WifiAccess.permissionAction(WifiAccess.isDeniedBefore(), activity.shouldShowRequestPermissionRationale(fine))
        if (action == WifiAccess.PermissionAction.OPEN_APP_SETTINGS) {
            open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + activity.packageName)))
        } else {
            activity.requestPermissions(arrayOf(fine, Manifest.permission.ACCESS_COARSE_LOCATION), PERMISSION)
        }
    }

    fun show(page: SetupPage, pairing: Boolean, advance: (Boolean) -> Unit) = with(page) {
        val network = passwordFor
        if (network != null) {
            heading(R.drawable.ic_mdi_lock, network.ssid, str(R.string.launcher_wifi_password_title))
            val password = input(str(R.string.wifi_password_hint), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            password.isSaveEnabled = false
            password.requestFocus()
            password.post {
                if (password.isAttachedToWindow) {
                    ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                        ?.showSoftInput(password, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
                }
            }
            choices.addView(CheckBox(ctx).apply {
                setText(R.string.launcher_wifi_show_password)
                setTextColor(ink)
                setOnCheckedChangeListener { _, visible ->
                    password.transformationMethod = if (visible) null else android.text.method.PasswordTransformationMethod.getInstance()
                    password.setSelection(password.length())
                }
            }, lp(8))
            primary(R.string.wifi_connect) {
                if (password.length() == 0) password.error = str(R.string.wifi_password_empty)
                else if (moving()) password.error = str(R.string.launcher_wifi_park_for_password)
                else connect(network, password.text.toString())
            }
            secondary(R.string.wifi_cancel) { back() }
            return@with
        }
        heading(R.drawable.ic_mdi_wifi, R.string.setup_wifi, if (pairing) R.string.setup_pair_network else R.string.setup_wifi_hint)
        val current = backend.current()
        if (joining != null) {
            note(ctx.getString(R.string.launcher_wifi_connecting, joining))
        } else {
            if (error) note(str(R.string.wifi_connect_failed), color(R.color.textDestructive))
            if (current != null) {
                option(current.first ?: str(R.string.launcher_wifi_title), str(R.string.wifi_connected), true, R.drawable.ic_mdi_wifi)
                primary { if (backend.current() != null) advance(true) else update() }
            }
            when {
                enabling -> note(str(R.string.setup_wait))
                !backend.isEnabled() -> option(str(R.string.wifi_turn_on), symbol = R.drawable.ic_mdi_wifi) {
                    enabling = true
                    update()
                    backend.setEnabled(true) {
                        enabling = false
                        error = !backend.isEnabled()
                        scan()
                    }
                }
                gate() == WifiAccess.Gate.NEED_PERMISSION -> option(str(R.string.launcher_wifi_need_location),
                    str(R.string.launcher_wifi_grant), action = ::requestAccess)
                gate() == WifiAccess.Gate.LOCATION_OFF -> option(str(R.string.launcher_wifi_location_off),
                    str(R.string.launcher_wifi_location_settings)) { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
                else -> {
                    val networks = WifiListShaper.shape(backend.scanResults(), current?.first, backend::isSaved, false)
                    networks.forEach { row ->
                        val scan = row.scan
                        option(scan.ssid, symbol = if (scan.secured) R.drawable.ic_mdi_lock else R.drawable.ic_mdi_wifi) {
                            when {
                                !scan.secured || (row.saved && !error) -> connect(scan, null)
                                moving() -> Toast.makeText(ctx, R.string.launcher_wifi_park_for_password, Toast.LENGTH_SHORT).show()
                                else -> { passwordFor = scan; redraw() }
                            }
                        }
                    }
                    if (current == null && networks.isEmpty() && !scanning) note(str(R.string.wifi_no_networks))
                    option(str(if (scanning) R.string.wifi_scanning else R.string.wifi_refresh),
                        symbol = R.drawable.ic_mdi_refresh) { if (!scanning) scan() }
                }
            }
        }
        secondary(R.string.setup_skip) { advance(false) }
    }

    private fun moving() = LauncherSafeArea.isMoving(VehicleMetricsRepository.getInstance(activity).currentSnapshot())

    companion object { const val PERMISSION = 4723 }
}

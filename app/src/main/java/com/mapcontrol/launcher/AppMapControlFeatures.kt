package com.mapcontrol.launcher

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.mapcontrol.audio.AudioEqualizerController
import com.mapcontrol.gps.Wire
import com.mapcontrol.manager.WebServerHost
import com.mapcontrol.service.DmsFaceRecognitionManager
import com.mapcontrol.service.MapControlService
import com.mapcontrol.trip.PairingUri
import com.mapcontrol.trip.PhoneAccess
import com.mapcontrol.trip.TripRecorder
import com.mapcontrol.ui.activity.MainActivity
import com.mapcontrol.util.ClusterNavigationState
import com.mapcontrol.util.SplitScreenLauncher
import com.mapcontrol.util.SplitScreenMessages
import com.mapcontrol.util.SplitScreenStore
import com.mapcontrol.util.TargetPackageStore
import com.mapcontrol.vehicle.ClimateAutomationEngine
import com.mapcontrol.vehicle.ClimateAutomationStore
import com.mapcontrol.vehicle.SunroofAutomationEngine

/**
 * [MapControlFeatures]'ın gerçek sürümü: her çağrı MapControl'ın kendi ayar sekmesinin kullandığı yoldan geçer. MapControl'sız bir
 * derleme bunun yerine [MapControlFeatures.NONE] kullanır.
 *
 * Web sunucusu: süreç genelindeki tek sahibi [WebServerHost]'tur; MapControl'ın Aktar sekmesi de aynı örneği kullanır. Durum
 * ondan okunur ve dinlenir, adres MapControl'ın kendi adres seçiminden ([WebServerHost.currentHost]) gelir; başlat/durdur
 * doğrudan yapılır. Yasal uyarı onaylanmadan (MapControl hiç kurulmamışken) sunucu açılmaz, MapControl'a yönlendirilir.
 */
internal class AppMapControlFeatures(context: Context) : MapControlFeatures {

    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    override val available = true

    // --- Web paneli ---

    private val web: WebServerHost get() = WebServerHost.get(app)

    override fun readWebPanel(): WebPanelState {
        if (!web.isRunning) return WebPanelState(running = false, url = null, reachable = false)
        // Adres her okumada güncel (hotspot sunucudan sonra açılmış olabilir); MapControl'ın gösterdiği adresle aynı seçim.
        val host = try { web.currentHost() } catch (e: RuntimeException) { null }
        return WebPanelState(true, MapControlWidgetMath.webUrl(host), !MapControlWidgetMath.isLoopback(host))
    }

    override fun setWebPanel(on: Boolean, done: (String?) -> Unit) {
        if (!on) {
            web.stopServer()
            main.post { done(null) }
            return
        }
        if (!app.getSharedPreferences(PREFS_MAIN, Context.MODE_PRIVATE).getBoolean(KEY_DISCLAIMER_ACCEPTED, false)) {
            main.post { done(app.getString(com.mapcontrol.R.string.launcher_fn_web_needs_mapcontrol)) }
            return
        }
        web.startServer { error ->
            if (error != null) Log.w(TAG, "web start: $error")
            done(if (error == null) null else app.getString(com.mapcontrol.R.string.launcher_fn_web_start_failed))
        }
    }

    override fun watchWebPanel(onChange: () -> Unit): () -> Unit {
        val host = web
        val listener = WebServerHost.StateListener { onChange() }
        host.addStateListener(listener)
        return { host.removeStateListener(listener) }
    }

    override fun isRecording(): Boolean = com.mapcontrol.dvr.DvrController.get(app).isRecording

    override fun watchRecording(onChange: () -> Unit): () -> Unit {
        val dvr = com.mapcontrol.dvr.DvrController.get(app)
        val listener = object : com.mapcontrol.dvr.DvrController.Listener {
            override fun onStarted(source: com.mapcontrol.dvr.DvrController.Source?, file: java.io.File?) = onChange()
            override fun onStopped(source: com.mapcontrol.dvr.DvrController.Source?, file: java.io.File?, elapsedMs: Long) = onChange()
            override fun onError(source: com.mapcontrol.dvr.DvrController.Source?, message: String?) = onChange()
            override fun onStateChanged() = onChange()
        }
        dvr.addListener(listener)
        return { dvr.removeListener(listener) }
    }

    // --- Elle USB kaydı (Camera360TabBuilder.toggleRecording ile aynı kurallar) ---

    override fun readUsbRecord(): UsbRecordState {
        val dvr = com.mapcontrol.dvr.DvrController.get(app)
        return UsbRecordState(
            recordingUsb = dvr.isRecordingUsb,
            recordingInternal = dvr.isRecordingInternal,
            usbPresent = com.mapcontrol.dvr.DvrController.findUsbRoot(app) != null,
            blockedByInternal = dvr.isAutoInternalEnabled,
        )
    }

    override fun setUsbRecording(on: Boolean, done: (String?) -> Unit) {
        val dvr = com.mapcontrol.dvr.DvrController.get(app)
        if (!on) {
            dvr.stopRecording(true)
            main.post { done(null) }
            return
        }
        dvr.startManualUsbAsync { r ->
            Log.i(TAG, "usb record -> $r")
            done(manualStartText(r))
        }
    }

    private fun manualStartText(r: com.mapcontrol.dvr.DvrController.ManualStart): String? {
        val res = when (r) {
            com.mapcontrol.dvr.DvrController.ManualStart.STARTED -> return null
            com.mapcontrol.dvr.DvrController.ManualStart.UNSUPPORTED -> com.mapcontrol.R.string.camera360_unsupported
            com.mapcontrol.dvr.DvrController.ManualStart.BLOCKED_INTERNAL -> com.mapcontrol.R.string.camera360_usb_blocked_internal
            com.mapcontrol.dvr.DvrController.ManualStart.BUSY -> com.mapcontrol.R.string.launcher_fn_rec_busy
            com.mapcontrol.dvr.DvrController.ManualStart.NO_USB -> com.mapcontrol.R.string.launcher_fn_rec_no_usb
            com.mapcontrol.dvr.DvrController.ManualStart.NOT_WRITABLE -> com.mapcontrol.R.string.camera360_auto_st_not_writable
            com.mapcontrol.dvr.DvrController.ManualStart.USB_FULL -> com.mapcontrol.R.string.camera360_auto_st_usb_full
            com.mapcontrol.dvr.DvrController.ManualStart.NO_CAMERA -> com.mapcontrol.R.string.camera360_auto_st_no_camera
        }
        return app.getString(res)
    }

    override fun readPairingUri(): String? {
        if (!web.isRunning) return null
        val host = try { web.currentHost() } catch (e: RuntimeException) { null }
        if (MapControlWidgetMath.isLoopback(host)) return null
        return PairingUri.build(host, MapControlWidgetMath.WEB_PORT, PhoneAccess.token(app),
            TripRecorder.get(app).vinOrEmpty(), Wire.PORT, PhoneAccess.carId(app))
    }

    override fun qr(text: String): QrMatrix? = try {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 0,
        )
        // 0×0 istenince zxing modül çözünürlüğünde (1 piksel = 1 modül) üretir; çizim launcher'da ölçeklenir.
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val size = minOf(m.width, m.height)
        QrMatrix(size, BooleanArray(size * size) { m.get(it % size, it / size) })
    } catch (e: WriterException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }

    // --- Ekolayzer (EqualizerTabBuilder.onPresetSelected ile aynı yol) ---

    override fun readEqualizer(): EqState {
        val s = AudioEqualizerController.read(app)
        return EqState(s.supported, s.enabled, s.preset, PRESETS)
    }

    override fun setEqualizer(enabled: Boolean, preset: String) {
        val s = AudioEqualizerController.read(app)
        val bands = if (preset == AudioEqualizerController.PRESET_CUSTOM) s.bands
        else AudioEqualizerController.bandsForPreset(preset, s.centerHz, s.minLevelMb, s.maxLevelMb)
        AudioEqualizerController.update(app, enabled, s.gainMb, bands, preset)
    }

    // --- Otomasyon (ClimateAutomationTabBuilder / SunroofAutomationTabBuilder ana anahtarlarıyla aynı yol) ---

    private fun climatePrefs() = app.getSharedPreferences(PREFS_MAIN, Context.MODE_PRIVATE)

    override fun readAutomations(): List<AutomationItem> = listOf(
        AutomationItem(AutomationId.CLIMATE, ClimateAutomationStore.isMasterEnabled(climatePrefs()), toggleable = true),
        AutomationItem(AutomationId.SUNROOF,
            SunroofAutomationEngine.getInstance(app).prefs.getBoolean(SunroofAutomationEngine.KEY_ENABLED, false), toggleable = true),
        // Yüz tanımayı açmak kamera izni ve kayıt akışı ister (DmsFaceRecognitionTabBuilder): yalnızca durumu gösterilir.
        AutomationItem(AutomationId.FACE, DmsFaceRecognitionManager.isEnabled(app), toggleable = false),
    )

    override fun setAutomation(id: AutomationId, on: Boolean) {
        when (id) {
            AutomationId.CLIMATE -> {
                ClimateAutomationStore.setMasterEnabled(climatePrefs(), on)
                val engine = ClimateAutomationEngine.getInstance(app)
                if (on) engine.notifyRulesChanged() else engine.disableAllRules()
            }
            AutomationId.SUNROOF -> SunroofAutomationEngine.getInstance(app).prefs.edit()
                .putBoolean(SunroofAutomationEngine.KEY_ENABLED, on).apply()
            AutomationId.FACE -> Unit
        }
        Log.i(TAG, "automation $id -> $on")
    }

    // --- Bölünmüş ekran (SplitScreenTabBuilder.onStartClicked ile aynı yol) ---

    /** Kayıtlı çift; eski sürümden kalan geçersiz seçim (ör. kaldırılan Mini gösterge bileşeni) boş sayılır. */
    override fun readSplitPair() = SplitPair(allowed(SplitScreenStore.getPkg1(app)), allowed(SplitScreenStore.getPkg2(app)))

    private fun allowed(entry: String?): String? = entry?.takeIf { com.mapcontrol.util.SplitSlot.isAllowed(it, app.packageName) }

    override fun readSplitAxis(): Int = SplitScreenStore.getAxis(app).ordinal

    override fun setSplitAxis(axis: Int) {
        val all = SplitScreenLauncher.Axis.values()
        SplitScreenStore.setAxis(app, all[axis.coerceIn(0, all.size - 1)])
        Log.i(TAG, "split axis -> $axis")
    }

    override fun splitCandidates(): List<SplitCandidate> {
        val out = ArrayList<SplitCandidate>()
        try {
            com.mapcontrol.util.ProjectionTargetApps.loadSortedRows(app).forEach { out += SplitCandidate(it.packageName, it.label) }
        } catch (e: Exception) {
            Log.w(TAG, "split candidates: ${e.javaClass.simpleName}")
        }
        return out
    }

    override fun setSplitApp(slot: Int, entry: String?) {
        if (entry != null && !splitEntryValid(entry)) return
        if (slot == 0) SplitScreenStore.setPkg1(app, entry) else SplitScreenStore.setPkg2(app, entry)
        Log.i(TAG, "split app ${slot + 1} -> $entry")
    }

    /** SplitScreenTabBuilder.isSlotValid ile aynı: sistem dışı kullanıcı uygulaması (bileşen dizesi geçersiz). */
    private fun splitEntryValid(entry: String): Boolean {
        if (!com.mapcontrol.util.SplitSlot.isAllowed(entry, app.packageName)) return false
        return try {
            !com.mapcontrol.util.ProjectionTargetApps.isSystemOrPrivApp(app.packageManager.getApplicationInfo(entry, 0))
        } catch (e: Exception) {
            false
        }
    }

    override fun startSplit(done: (String?) -> Unit) {
        val pair = readSplitPair()
        if (!MapControlWidgetMath.splitReady(pair)) {
            main.post { done(app.getString(com.mapcontrol.R.string.split_select_both)) }
            return
        }
        SplitScreenLauncher.start(app, pair.first!!, pair.second!!, SplitScreenStore.getRatio(app)) { result ->
            Log.i(TAG, "split -> $result")
            done(if (result == SplitScreenLauncher.Result.STARTED) null else SplitScreenMessages.resultText(app, result))
        }
    }

    override fun openFullScreen(pkg: String) = SplitScreenLauncher.openFullScreenAsync(app, pkg)

    override fun restoreStaleMap(pkg: String) = SplitScreenLauncher.restoreStaleMap(app, pkg)

    // --- Göstergeye yansıt (MapControlService aç/kapa eylemleri → ClusterDisplayManager, Yansıtma sekmesiyle aynı) ---

    override fun readCluster() = ClusterState(ClusterNavigationState.getLastKnownOpen(), TargetPackageStore.read(app).ifEmpty { null })

    override fun setCluster(open: Boolean) {
        val intent = Intent(app, MapControlService::class.java)
            .setAction(if (open) MapControlService.ACTION_BENCH_OPEN_CLUSTER else MapControlService.ACTION_BENCH_CLOSE_CLUSTER)
            // Yansıtma sekmesindeki gibi true: hedef uygulama ana ekrana taşınınca HOME ile launcher yeniden öne gelir.
            .putExtra(MapControlService.EXTRA_CLUSTER_CLOSE_SEND_BACKGROUND, true)
        try {
            app.startService(intent)
        } catch (e: RuntimeException) {
            Log.w(TAG, "cluster $open: ${e.message}")
        }
    }

    override fun openTab(activity: Activity, tab: MapControlTab) {
        activity.startActivity(
            Intent(activity, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, tabIndex(tab)),
            TaskSwitch.options(activity),
        )
    }

    private fun tabIndex(tab: MapControlTab): Int = when (tab) {
        MapControlTab.CAMERA_360 -> MainActivity.TAB_CAMERA_360
        // Web yönetimi ("Aktar"), Yansıtma ve Ses ayarları için MainActivity'de herkese açık sabit yok (tabTitle: 1, 3, 11).
        MapControlTab.WEB -> TAB_WEB
        MapControlTab.PROJECTION -> TAB_PROJECTION
        MapControlTab.EQUALIZER -> TAB_EQUALIZER
        MapControlTab.CLIMATE_AUTOMATION -> MainActivity.TAB_CLIMATE_AUTOMATION
        MapControlTab.SUNROOF_AUTOMATION -> MainActivity.TAB_SUNROOF_AUTOMATION
        MapControlTab.FACE_RECOGNITION -> MainActivity.TAB_FACE_RECOGNITION
        MapControlTab.SPLIT_SCREEN -> MainActivity.TAB_SPLIT_SCREEN
    }

    private companion object {
        const val TAG = "MapControlWidgets"
        const val PREFS_MAIN = "MapControlPrefs"
        /** MainActivity'nin yasal uyarı onayı; onaysız web sunucusu açılmaz. */
        const val KEY_DISCLAIMER_ACCEPTED = "disclaimerAccepted"
        const val TAB_WEB = 1
        const val TAB_PROJECTION = 3
        const val TAB_EQUALIZER = 11

        /** EqualizerTabBuilder'daki hazır ayar sırası. */
        val PRESETS = listOf(
            AudioEqualizerController.PRESET_FLAT,
            AudioEqualizerController.PRESET_BASS,
            AudioEqualizerController.PRESET_VOCAL,
            AudioEqualizerController.PRESET_TREBLE,
        )
    }
}

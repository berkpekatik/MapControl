package com.mapcontrol.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.desaysv.ivi.extra.project.carinfo.CarSettingID
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo
import com.mapcontrol.util.DiagJournal
import com.mapcontrol.vehicle.CarInfoRead
import com.mapcontrol.vehicle.VehicleSunroofController
import com.mapcontrol.vehicle.material.OemEolConfigReader
import java.io.File

/** Cam / tavan balonunun araç tarafı. [read] ve [send] arka iş parçacığında çağrılır. */
internal interface GlassCar {
    fun read(): GlassReadings

    /** true: komut gönderildi. Koşullar çağıran tarafından [GlassLogic] ile denetlenmiş olmalıdır. */
    fun send(action: GlassAction, target: GlassTarget, readings: GlassReadings): Boolean

    companion object {
        fun create(context: Context): GlassCar =
            if (LauncherDemo.enabled) DemoGlassCar else RealGlassCar(context.applicationContext)
    }
}

private class RealGlassCar(private val context: Context) : GlassCar {
    private var config3: IntArray? = null

    override fun read(): GlassReadings {
        WidgetWriter.attach(context)
        val proxy = CarInfoProxy.getInstance()
        if (!proxy.isServiceConnnected) proxy.init(context)
        if (config3 == null) config3 = localConfig3() ?: OemEolConfigReader.readConfig3Bytes(context)
        fun cs(id: Int) = CarInfoRead.read(VDEventCarInfo.MODULE_CAR_SETTING, id)?.firstOrNull()
        fun ro(id: Int) = CarInfoRead.readOnly(id)?.firstOrNull()
        return GlassReadings(
            powerControl = GlassLogic.powerControl(config3),
            roofType = GlassLogic.roofType(config3),
            accessoryPower = cs(CS_ACCESSORY_POWER),
            gear = ro(RO_GEAR),
            carLock = cs(CarSettingID.ID_CAR_IVI_LOCK),
            windowLock = cs(CS_WINDOW_LOCK),
            openings = RO_OPENINGS.map { ro(it) },
            windows = (0..3).map { cs(CarSettingID.ID_CAR_FL_WINDOW + it) },
            shade = cs(CarSettingID.ID_CAR_SUNSHADE),
            roofPosi = cs(CarSettingID.ID_CAR_SPF_POSI),
            roofSimple = cs(CarSettingID.ID_CAR_SPF_OPERATE),
            roofOperate = cs(CarSettingID.ID_CAR_SPF_OPERATE),
        )
    }

    /**
     * Bazı araçlar yapılandırma servisini üçüncü parti uygulamaya açmıyor. O araçta değer aracın kendi sistem günlüğünden
     * okunup bu dosyaya bir kez yazılır (on altı haneli onaltılık metin). Dosya varsa servisten önce o okunur: bağlanamayan
     * servis her balonda saniyelerce bekletiyordu. Dosya yoksa ya da bozuksa servise bakılır; o da vermezse komut gitmez.
     */
    private fun localConfig3(): IntArray? {
        val file = File(context.filesDir, LOCAL_CONFIG3)
        if (!file.isFile) return null
        val parsed = GlassLogic.parseConfigHex(runCatching { file.readText() }.getOrNull())
        DiagJournal.event("Cam", "yapılandırma yerel dosyadan: ${if (parsed != null) "okundu" else "geçersiz"}")
        return parsed
    }

    override fun send(action: GlassAction, target: GlassTarget, readings: GlassReadings): Boolean {
        val (id, value) = if (target is GlassTarget.Window) {
            GlassLogic.VR_WINDOW to (GlassLogic.windowCode(action, target.index) ?: return false)
        } else {
            if (CarModel.active == CarModel.OMODA5 && !action.allowedOnCompactRoof()) return false
            GlassLogic.roofCommand(action, readings.roofType) ?: return false
        }
        // Otomasyonun bekleyen tavan darbeleri bu komutu ezmesin.
        if (target == GlassTarget.Roof) VehicleSunroofController.getInstance(context).cancelPendingCommands()
        val sent = LauncherEdition.sendItemValue(CarInfoProxy.getInstance(), VDEventCarInfo.MODULE_VR, id, value)
        DiagJournal.event("Cam", "istek=$action hedef=${(target as? GlassTarget.Window)?.index ?: "tavan"} vr=$id deger=$value " +
            "gönderildi=$sent perde=${readings.shade} konum=${readings.roofPosi} tip=${readings.roofType}")
        if (sent && target is GlassTarget.Window) {
            ExtraSource.expectWindows(GlassLogic.expectedWindows(action, target.index).mapKeys { WINDOW_PARTS[it.key] })
        }
        return sent
    }

    private companion object {
        const val LOCAL_CONFIG3 = "vehicle_configs3.hex"
        /** [GlassTarget.Window] sırası. */
        val WINDOW_PARTS = listOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RF, BodyPart.WINDOW_LR, BodyPart.WINDOW_RR)
        /** OEM ID_NON_PWR_OFF_SWT: 1 iken sesli komut cam ve tavanı reddeder. */
        const val CS_ACCESSORY_POWER = 237
        const val CS_WINDOW_LOCK = 168
        const val RO_GEAR = 26
        /** Dört kapı, bagaj, kaput. */
        val RO_OPENINGS = listOf(15, 16, 17, 18, 19, 47)
    }
}

/** Demo (emülatör): araca hiçbir şey gitmez; durum bellekte taklit edilir ki balon ve 3D araç denenebilsin. */
private object DemoGlassCar : GlassCar {
    private val keys = listOf("wlf", "wrf", "wlr", "wrr")
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var shade = RoofDecode.SHADE_CLOSED
    @Volatile private var posi = RoofDecode.POSI_CLOSED
    @Volatile private var operate = 2

    override fun read(): GlassReadings {
        val compact = CarModel.active == CarModel.OMODA5
        val tilt = LauncherDemo.roof?.tilt == true
        return GlassReadings(
            powerControl = true, roofType = 2, accessoryPower = 0, gear = 1, carLock = 2, windowLock = 0,
            openings = List(6) { 0 }, windows = keys.map { if (it in LauncherDemo.openParts) 3 else 2 },
            shade = if (compact) RoofDecode.SHADE_UNSUPPORTED else shade,
            roofPosi = if (compact) (if (tilt) RoofDecode.POSI_TILT else RoofDecode.POSI_CLOSED) else posi,
            roofSimple = operate, roofOperate = if (compact) 2 else operate,
        )
    }

    override fun send(action: GlassAction, target: GlassTarget, readings: GlassReadings): Boolean {
        val compact = CarModel.active == CarModel.OMODA5 && target == GlassTarget.Roof
        if (compact && !action.allowedOnCompactRoof()) return false
        main.post {
            if (target is GlassTarget.Window) {
                val code = GlassLogic.windowCode(action, target.index) ?: return@post
                val changed = if (code >= 13) keys else listOf(keys[(code - 1) / 2])
                val open = if (code >= 13) code != 14 else code % 2 == 1
                LauncherDemo.previewWindows(changed, open)
            } else if (compact) {
                val tilt = action == GlassAction.ROOF_TILT
                LauncherDemo.previewRoof(RoofState(shade = null, tilt = tilt), tilt)
            } else when (action) {
                GlassAction.SHADE_OPEN -> moveShade(RoofDecode.SHADE_OPENING, RoofDecode.SHADE_OPEN)
                GlassAction.SHADE_CLOSE -> moveShade(RoofDecode.SHADE_CLOSING, RoofDecode.SHADE_CLOSED)
                else -> GlassLogic.roofCommand(action, 2)?.let { moveRoof(it.second) }
            }
        }
        return true
    }

    private fun moveShade(moving: Int, end: Int) {
        shade = moving
        show(MOVE_MS)
        main.postDelayed({ shade = end; show(0L) }, MOVE_MS)
    }

    private fun moveRoof(to: Int) {
        operate = if (to == RoofDecode.POSI_CLOSED) 5 else 3
        posi = to
        show(0L)
        main.postDelayed({ operate = 2; show(0L) }, MOVE_MS)
    }

    private fun show(shadeMs: Long) {
        val shadeOpen = if (shade == RoofDecode.SHADE_OPEN || shade == RoofDecode.SHADE_OPENING) 1f else 0f
        val tilt = posi == RoofDecode.POSI_TILT
        val glass = if (tilt) 0f else (posi - 1) / 10f
        LauncherDemo.previewRoof(RoofState(shadeOpen, shadeMs, glass, tilt), open = glass > 0f || tilt)
    }

    private const val MOVE_MS = 3_000L
}

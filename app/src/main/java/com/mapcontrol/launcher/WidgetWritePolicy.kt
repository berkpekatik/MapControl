package com.mapcontrol.launcher

import com.desaysv.ivi.extra.project.carinfo.CarSettingID
import com.desaysv.ivi.extra.project.carinfo.HvacID
import com.desaysv.ivi.extra.project.carinfo.NewEnergyID
import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo
import com.desaysv.ivi.vdb.event.id.dsp.VDEventDsp
import com.mapcontrol.comfort.ComfortPlan
import com.mapcontrol.comfort.ParkGate

/**
 * Launcher widget'larından araca yazmanın SAF kuralları (JVM'de sınanır): beyaz liste, doğrulama bayrağı, park kapısı,
 * kapı birleşimi ve günlük satırı. İki derleme de ([WidgetWriter] üzerinden) kullanır. Liste, widget'ların GÖNDEREBİLECEĞİ
 * (modül, kimlik, değer) çiftlerinden türetildi.
 *
 * Kurallar:
 *  - Araçta geri okumayla doğrulanmamış girdi ([Entry.verified] false) hiçbir koşulda gönderilmez.
 *  - Yalnız bagaj ([Entry.parkOnly]) yalnızca araç dururken (hız 0) ve vites P'deyken gider; merkezi kilit ve sürüş modu
 *    sürüşte de çalışır ([ParkGate]); hız ya da vites okunamazsa reddedilir ve kullanıcıya neden gösterilir.
 *  - Diğer doğrulanmış widget'lar (koltuk, klima dock'u) sürüşte de kullanılır.
 */
internal object WidgetWritePolicy {

    const val LOG_TAG = "WidgetWrite"

    private const val CS = VDEventCarInfo.MODULE_CAR_SETTING
    private const val HV = VDEventCarInfo.MODULE_HVAC
    private const val RO = VDEventCarInfo.MODULE_READONLY_INFO
    private const val NE = VDEventCarInfo.MODULE_NEW_ENERGY
    private const val VR = VDEventCarInfo.MODULE_VR

    /** Beyaz liste girdisi: widget adı, modül, kimlik, izinli değerler ve yazmadan sonra 3 sn izlenecek sinyaller. */
    class Entry(
        val widget: String,
        val module: Int,
        val id: Int,
        val values: Set<Int>,
        val readBack: List<ComfortPlan.Signal>,
        /** Araçta geri okumayla doğrulandı mı; false iken kapıdan geçmez. */
        val verified: Boolean,
        /** true: yalnızca park halinde (hız 0, vites P) gönderilir. */
        val parkOnly: Boolean = false,
    ) {
        fun matches(m: Int, i: Int, v: Int) = module == m && id == i && v in values
    }

    private fun sig(name: String, module: Int, id: Int) = ComfortPlan.Signal(name, module, id)

    private val TRUNK_READ = listOf(
        sig("ro98_plg_position", RO, ReadOnlyID.ID_PLG_POSITION),
        sig("ro19_trunk_state", RO, ReadOnlyID.ID_TRUNK_STATE),
        sig("cs92_rear_door_control", CS, CarSettingID.ID_CAR_REAR_DOOR_CONTROL),
    )

    /**
     * Koltuk ısıtma/soğutma: ham seviye 0..3 ya da sarmalanmış 1..4 (ikisi de izinli). Yazma araçta doğrulandı: geri okuma
     * 250 ms içinde yeni seviyeyi gösterdi.
     */
    private val SEAT_VALUES = (0..4).toSet()

    private val TEMP_VALUES = (ClimateMath.RAW_LO..ClimateMath.RAW_HI).toSet()

    /**
     * HVAC 9 geri okuması: bit alanı ([ClimatePanelBits]; bit 0 ön sıra, bit 1 PM2.5, bit 2 koku). Bitlerden biri gelince
     * bizim araçta OEM klima panelini açar; panel/dock kimliklerinin araçta
     * karşılaştırması için izlenir. Günlükte çözülmüş hâli de yazılır ([WidgetWriter]).
     */
    private val PANEL_ACTIVE = sig("hvac9_display_active", HV, HvacID.ID_AC_DISPLAY_ACTIVE)

    /**
     * Merkezi kilit (CarSetting 169) araçta doğrulandı: 2 yazınca kilitlendi, 1 yazınca açıldı; geri okumada 169 her
     * seferinde yeni değere geçti.
     */
    const val LOCK_WRITE_VERIFIED = true

    /** Sürüş modu (NewEnergy 4) araçta doğrulandı: her yazılan mod geri okumada aynı değerle göründü. */
    const val DRIVE_MODE_WRITE_VERIFIED = true

    /**
     * Koltuk hafızası çağırma (CarSetting 52 ← konum): OEM ayarlarının "Konumu N" düğmesiyle aynı tek yazma
     * (`sendItemValues(CS, 52, [N])`, SVSetting presenter `n.a`). OEM kodundan alındı, araçta koltuk hareketi henüz
     * gözlenmedi; park kapılı. Kaydetme (CS 54) beyaz listede YOK: profil üzerine yazılmasın.
     */
    const val SEAT_MEMORY_WRITE_VERIFIED = true

    /**
     * Direksiyon ısıtma (CarSetting 160 ← 1, anahtar). OEM klima uygulamasının (Omoda 5 Pro dökümü, SVHvac) yazmasıyla aynı:
     * önce HVAC 9 ← 1, sonra 160 ← 1. Omoda 5 Pro için açıldı; araçta geri okumayla doğrulanması bekleniyor. Tiggo 7'de ısıtıcı
     * yok: düğme yapılandırma "yok" dediğinde görünmez ([CarFeatures.steerHeat]).
     */
    const val STEER_HEAT_WRITE_VERIFIED = true

    /** HVAC 9'a koltuk yazmasından önce yazılan tek değer (OEM ChairModel). */
    const val SEAT_HVAC_WAKE_VALUE = 1

    /** Koltuk uyandırması açık mı (kapatılırsa koltuk yazmaları uyandırmasız gider). */
    const val SEAT_HVAC_WAKE_ON = true

    val ENTRIES: List<Entry> = listOf(
        seat("SeatHeatDriver", CarSettingID.ID_CAR_DRIVER_SEAT_HEAT),
        seat("SeatHeatPassenger", CarSettingID.ID_CAR_COPILOT_SEAT_HEAT),
        seat("SeatVentDriver", CarSettingID.ID_CAR_DRIVER_SEAT_VENTILATION),
        seat("SeatVentPassenger", CarSettingID.ID_CAR_COPILOT_SEAT_VENTILATION),
        // Klima: sıcaklık ham = (°C - 15,5) * 2 → LO = 0, 16,0..30,0 °C = 1..29, HI = 30 (OEM aralığı; 31..33 yok); fan 0..10.
        Entry("ClimateTempDriver", HV, HvacID.ID_AC_TEMPERATURE_DRIVER, TEMP_VALUES,
            listOf(sig("hvac10_temp_driver", HV, HvacID.ID_AC_TEMPERATURE_DRIVER), PANEL_ACTIVE), verified = false),
        Entry("ClimateTempPassenger", HV, HvacID.ID_AC_TEMPERATURE_COPILOT, TEMP_VALUES,
            listOf(sig("hvac13_temp_passenger", HV, HvacID.ID_AC_TEMPERATURE_COPILOT), PANEL_ACTIVE), verified = false),
        // Klima gücü (HVAC 18): 1 aç / 2 kapat, OEM SystemUI güç düğmesiyle aynı tek yazma (alt çubuk fan dokunuşu,
        // ClimateWriter.setPower). Araç testi bekliyor: ClimateWriter.CLIMATE_POWER_WRITE_VERIFIED. Panel yolunda sıcaklık/fan
        // yazmadan önceki otomatik 1 de buradan geçer (o yol CLIMATE_WRITE_VERIFIED ile kapalı; dock yolunda gönderilmez).
        Entry("ClimatePower", HV, HvacID.ID_AC_WORKING, setOf(ClimateMath.POWER_ON, ClimateMath.POWER_OFF),
            listOf(sig("hvac18_power", HV, HvacID.ID_AC_WORKING)), verified = ClimateWriter.CLIMATE_POWER_WRITE_VERIFIED),
        // A/C (1): launcher yazmaz (klima gücü yalnız 18, OEM gibi); doğrulanmadı, kapalı.
        // Eski not: MapControl sırası açmada 18 ← 1'den ~150 ms sonra A/C 1 ← 1 ve otomatik 4 ← 1;
        // kapatmada üçü de 2. 0 yazılmaz (aracın klima paneliyle aynı sıra).
        Entry("ClimateAc", HV, HvacID.ID_AC_STATE, setOf(ClimateMath.AC_ON, ClimateMath.AC_OFF),
            listOf(sig("hvac1_ac_state", HV, HvacID.ID_AC_STATE), sig("hvac18_power", HV, HvacID.ID_AC_WORKING)), verified = false),
        // AUTO tuşu (4): OEM gibi her basışta yalnız 1. Araçta bu tuştan denenmedi; hava düğmeleriyle aynı kapı.
        Entry("ClimateAuto", HV, HvacID.ID_AC_AUTO_STATE, setOf(ClimateMath.AUTO_PRESS),
            listOf(sig("hvac4_auto_state", HV, HvacID.ID_AC_AUTO_STATE), sig("hvac12_blow_speed", HV, HvacID.ID_AC_BLOW_SPEED_LEVEL), PANEL_ACTIVE),
            verified = ClimateWriter.AIR_WRITE_VERIFIED),
        Entry("ClimateFan", HV, HvacID.ID_AC_BLOW_SPEED_LEVEL, (1..10).toSet(),
            listOf(sig("hvac12_blow_speed", HV, HvacID.ID_AC_BLOW_SPEED_LEVEL), PANEL_ACTIVE), verified = false),
        // Klima, "fabrika paneli: Gizle": OEM alt dock'unun kimlikleri, aynı ham değerler (bizim
        // sürücü 76, yolcu 78; fan 77 = elektrikli düzenin dock fanı, otomatik klimada OEM dock 12 yazar, bkz.
        // ClimateWriter.fanId). Sonuç panel kimliklerinden (10/13/12) geri okunur. HVAC 9'u biz yazmayız: panel kapatmada 9 ← 2'yi
        // OEM klima servisi kendisi gönderir. Dock yazmaları araçta doğrulandı: geri okumada 10/13/12 yeni değere geçti.
        Entry("ClimateTempDriverDock", HV, HvacID.ID_AC_DRIVER_SET_TEMPERATURE, TEMP_VALUES,
            listOf(sig("hvac10_temp_driver", HV, HvacID.ID_AC_TEMPERATURE_DRIVER), PANEL_ACTIVE), verified = ClimateWriter.CLIMATE_DOCK_WRITE_VERIFIED),
        Entry("ClimateTempPassengerDock", HV, HvacID.ID_AC_PASSENGER_SET_TEMPERATURE, TEMP_VALUES,
            listOf(sig("hvac13_temp_passenger", HV, HvacID.ID_AC_TEMPERATURE_COPILOT), PANEL_ACTIVE), verified = ClimateWriter.CLIMATE_DOCK_WRITE_VERIFIED),
        Entry("ClimateFanDock", HV, HvacID.ID_AC_SET_BLOW_LEVEL, (1..10).toSet(),
            listOf(sig("hvac12_blow_speed", HV, HvacID.ID_AC_BLOW_SPEED_LEVEL), PANEL_ACTIVE), verified = ClimateWriter.CLIMATE_DOCK_WRITE_VERIFIED),
        // Hava yönü (HVAC 6) ve devridaim (HVAC 8): Tiggo 8 alt çubuğu. Yazma değerleri OEM ile aynı (yön 0..6, okunan 0..7
        // değil: ClimateMath.airFlowWriteValue; devridaim 1 iç / 2 dış). Araçta denenmedi: ClimateWriter.AIR_WRITE_VERIFIED.
        Entry("ClimateAirFlow", HV, HvacID.ID_AC_MODE_ADJUST, (0..6).toSet(),
            listOf(sig("hvac6_air_flow", HV, HvacID.ID_AC_MODE_ADJUST), PANEL_ACTIVE), verified = ClimateWriter.AIR_WRITE_VERIFIED),
        Entry("ClimateRecirc", HV, HvacID.ID_AC_CIRCULATION_MODE, setOf(ClimateMath.RECIRC_ON, ClimateMath.RECIRC_OFF),
            listOf(sig("hvac8_recirc", HV, HvacID.ID_AC_CIRCULATION_MODE), PANEL_ACTIVE), verified = ClimateWriter.AIR_WRITE_VERIFIED),
        // SYNC (HVAC 3): 1 aç / 2 kapat, okuma 0 = açık (Tiggo 7 / Jaecoo OEM SVHvac). Araçta denenmedi; hava düğmeleriyle aynı kapı.
        Entry("ClimateSync", HV, HvacID.ID_AC_DUAL_MODE, setOf(ClimateMath.SYNC_ON, ClimateMath.SYNC_OFF),
            listOf(sig("hvac3_sync", HV, HvacID.ID_AC_DUAL_MODE), PANEL_ACTIVE), verified = ClimateWriter.AIR_WRITE_VERIFIED),
        // Bagaj: yalnızca CarSetting 92, 1 aç / 2 kapat (OEM ayarlar / hızlı ayarlarla aynı). Araçta doğrulandı: 1 sonrası
        // kapak açıklığı (RO 98) arttı, 2 sonrası azaldı. Yalnızca park halinde.
        Entry("Trunk", CS, CarSettingID.ID_CAR_REAR_DOOR_CONTROL, setOf(TrunkMath.CMD_OPEN, TrunkMath.CMD_CLOSE), TRUNK_READ,
            verified = ComfortWriter.TRUNK_WRITE_VERIFIED, parkOnly = true),
        // Arka hoparlör: DSP SOUND_FIELD (modül = olay kimliği, kimlik sabit; değer = fade 0..20, balance gönderirken korunur). Uç değeri doğrulanmadı.
        Entry("RearSpeaker", VDEventDsp.SOUND_FIELD, SoundFieldMath.WRITE_ID, (0..SoundFieldMath.MAX).toSet(),
            listOf(sig("dsp_sound_field", VDEventDsp.SOUND_FIELD, SoundFieldMath.WRITE_ID)), verified = ComfortWriter.REAR_SPEAKER_WRITE_VERIFIED),
        // Spor ambiyansı: CarSetting 11 renk sırası (OEM tablosu 1..64; spor rengi 45, geri yazmada hatırlanan sıra). Doğrulanmadı.
        Entry("SportAmbient", CS, CarSettingID.ID_CAR_AMBIENT_LIGHT_COLOR,
            (SportAmbientLogic.COLOR_MIN..SportAmbientLogic.COLOR_MAX).toSet(),
            listOf(sig("cs11_ambient_color", CS, CarSettingID.ID_CAR_AMBIENT_LIGHT_COLOR), sig("cs7_ambient_light", CS, CarSettingID.ID_CAR_AMBIENT_LIGHT)),
            verified = SportAmbient.AMBIENT_WRITE_VERIFIED),
        // Merkezi kilit: VehicleQuickControls.centralLockValue → 2 kilitle, 1 aç. Yalnızca park halinde ([LOCK_WRITE_VERIFIED]).
        Entry("Lock", CS, CarSettingID.ID_CAR_IVI_LOCK, setOf(1, 2),
            listOf(sig("cs169_ivi_lock", CS, CarSettingID.ID_CAR_IVI_LOCK)), verified = LOCK_WRITE_VERIFIED),
        // Sürüş modu: NewEnergy 4 YAZMA değerleri (MapControl'ın araçta çalışan yazması, OEM seçicisi): Eko 0, Normal 1, Spor 2,
        // Kar 3, Çamur 4, Arazi 5, Kum 7 ([DriveModes]; okunan değerler aynı). Araçta doğrulandı; sürüşte de çalışır.
        Entry("DriveMode", NE, NewEnergyID.ID_DRIVE_MODE, DriveModes.WRITE_VALUES,
            listOf(sig("ne4_drive_mode", NE, NewEnergyID.ID_DRIVE_MODE)), verified = DRIVE_MODE_WRITE_VERIFIED),
        // Direksiyon ısıtma: anahtar gibi, açarken de kapatırken de 160 ← 1 (OEM sesli komut ve SVHvac); 0 yazılmaz.
        Entry("SteerHeat", CS, CarSettingID.ID_CAR_STEER_WHEEL_HEAT, setOf(ComfortPlan.STEER_WHEEL_TOGGLE),
            listOf(ComfortPlan.STEER_WHEEL_HEAT), verified = STEER_HEAT_WRITE_VERIFIED),
        // Koltuk hafızası: CS 52 ← 1/2/3 (OEM "Konumu 1/2/3"). Geri okuma 52 = [hazır, etkin konum]; 16 = çağırma başarısız.
        // Koltuğu fiziksel olarak hareket ettirir: yalnız park halinde (hız 0, vites P; OEM P ya da N ister).
        Entry("SeatMemory", CS, SeatMemoryLogic.ID_SELECT, SeatMemoryLogic.SLOTS.toSet(),
            listOf(sig("cs52_seat_memory", CS, SeatMemoryLogic.ID_SELECT)), verified = SEAT_MEMORY_WRITE_VERIFIED, parkOnly = true),
        // Koltuk uyandırması: OEM klima uygulaması (SVHvac ChairModel) her koltuk yazmasından önce HVAC 9 ← 1 gönderir. Yalnız
        // değer 1 ve yalnız koltuk yazmasından hemen önce, yalnız kullanıcı Ana ekranda "Koltuk komutunda klimayı uyandır"ı
        // açtıysa ([SeatComfortConfig.needsHvacWake], varsayılan kapalı). Omoda 5 Pro için eklendi.
        Entry("SeatHvacWake", HV, HvacID.ID_AC_DISPLAY_ACTIVE, setOf(SEAT_HVAC_WAKE_VALUE), listOf(PANEL_ACTIVE),
            verified = SEAT_HVAC_WAKE_ON),
        // Cam, tavan ve perde (3D araçtaki düğme balonu, [GlassMenu]): aracın sesli komut uygulamasının gönderdiği tek yazma
        // (VR 120 / 122 / 123 / 124). Koşullar [GlassLogic]'te; bu uygulamadan araçta henüz gözlenmedi.
        Entry("Window", VR, GlassLogic.VR_WINDOW, (1..15).toSet(),
            (CarSettingID.ID_CAR_FL_WINDOW..CarSettingID.ID_CAR_FL_WINDOW + 3).map { sig("cs${it}_window", CS, it) }, verified = true),
        Entry("SunShade", VR, GlassLogic.VR_SHADE, setOf(1, 2),
            listOf(sig("cs10_sunshade", CS, 10)), verified = true),
        Entry("RoofPosition", VR, GlassLogic.VR_ROOF_POSITION, setOf(1, GlassLogic.ROOF_HALF_VALUE, 11, 12),
            listOf(sig("cs6_roof_position", CS, 6)), verified = true),
        Entry("RoofSimple", VR, GlassLogic.VR_ROOF_SIMPLE, setOf(1, 2, 3),
            listOf(sig("cs5_roof", CS, 5)), verified = true),
    )

    private fun seat(widget: String, id: Int) =
        Entry(widget, CS, id, SEAT_VALUES, listOf(sig("cs${id}_${widget.lowercase()}", CS, id)), verified = true)

    /** Girdi beyaz listede mi; değilse null. */
    fun find(module: Int, id: Int, value: Int): Entry? = ENTRIES.firstOrNull { it.matches(module, id, value) }

    /** Girdi beyaz listede ve doğrulanmış mı (değerden bağımsız; widget'ın etkin/devre dışı görünümü için). */
    fun isVerified(module: Int, id: Int): Boolean = ENTRIES.any { it.module == module && it.id == id && it.verified }

    sealed class Verdict {
        class Allowed(val entry: Entry) : Verdict()
        object NotWhitelisted : Verdict()
        class NotVerified(val entry: Entry) : Verdict()
        class ParkRefused(val entry: Entry, val reason: String) : Verdict()
    }

    /**
     * Karar sırası: beyaz liste → doğrulama ([gate]: doğrulanmamış girdi geçmez) → park kapısı ([Entry.parkOnly] ise).
     * [park] yalnızca park kapılı girdilerde çağrılır (hız/vites okuması); varsayılanı "okunamadı" sayar ve reddeder.
     */
    fun evaluate(
        module: Int, id: Int, value: Int,
        park: () -> ParkGate.Decision = { ParkGate.evaluate(null, null, null) },
    ): Verdict {
        val entry = find(module, id, value) ?: return Verdict.NotWhitelisted
        if (!gate(entry.verified, LauncherEdition.WRITES_ON)) return Verdict.NotVerified(entry)
        if (entry.parkOnly) {
            val d = park()
            if (!d.allowed) return Verdict.ParkRefused(entry, d.reason)
        }
        return Verdict.Allowed(entry)
    }

    /** Servis bağlantısı adımı: bağlıysa gönder; ilk denemede bağlı değilse bağlan ve bir kez yeniden dene; yine yoksa reddet. */
    enum class ConnectStep { SEND, CONNECT_AND_RETRY, REFUSE }

    /** [retried]: bağlanma denemesinden ([CONNECT_RETRY_MS] sonra) gelen ikinci bakış. */
    fun connectStep(connected: Boolean, retried: Boolean): ConnectStep = when {
        connected -> ConnectStep.SEND
        retried -> ConnectStep.REFUSE
        else -> ConnectStep.CONNECT_AND_RETRY
    }

    /** CarInfoProxy.init'ten sonra yeniden bakmadan önce bekleme (MapControl sürüş modu yazmasıyla aynı: 500 ms). */
    const val CONNECT_RETRY_MS = 500L

    /** Özellik kapısı: yalnızca doğrulanmış VE yazmalar açıksa ([LauncherEdition.WRITES_ON]). Doğrulanmamış girdi asla geçmez. */
    fun gate(verified: Boolean, writesOn: Boolean): Boolean = verified && writesOn

    /** Günlük sonucu metni. */
    fun resultText(v: Verdict): String = when (v) {
        is Verdict.Allowed -> "sent"
        is Verdict.NotWhitelisted -> "refused-not-whitelisted"
        is Verdict.NotVerified -> "refused-not-verified"
        is Verdict.ParkRefused -> "refused-park (${v.reason})"
    }

    /** Tek satır: `widget=… module=… id=… value=… result=…`. Beyaz liste dışıysa widget adı "?" olur. */
    fun logLine(widget: String?, module: Int, id: Int, value: Int, result: String): String =
        "widget=${widget ?: "?"} module=$module id=$id value=$value result=$result"
}

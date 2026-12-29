package com.mapcontrol.launcher

/** 3D araçta dokunulan cam: yan camlar (sıra [Car3DLayer.NODE_WINDOWS]: sol ön, sağ ön, sol arka, sağ arka) ya da tavan. */
internal sealed class GlassTarget {
    data class Window(val index: Int) : GlassTarget()
    object Roof : GlassTarget()
}

/** Balon düğmeleri. */
internal enum class GlassAction {
    WINDOW_OPEN, WINDOW_CLOSE, ALL_MENU, ALL_OPEN, ALL_VENT, ALL_CLOSE,
    SHADE_OPEN, SHADE_CLOSE, ROOF_TILT, ROOF_HALF, ROOF_FULL, ROOF_CLOSE,
}

internal fun GlassAction.allowedOnCompactRoof(): Boolean =
    this == GlassAction.ROOF_TILT || this == GlassAction.ROOF_CLOSE

/** Balonda düğme yerine ya da düğmelerin üstünde gösterilen durum / neden. */
internal enum class GlassNote {
    NO_DATA, UNSUPPORTED, ACCESSORY_POWER, CAR_LOCKED, WINDOW_LOCK, DOOR_OPEN,
    SHADE_OPENING, SHADE_CLOSING, ROOF_MOVING,
}

/**
 * Araçtan o an okunan ham değerler; null = okunamadı. Kimlikler aracın sesli komut uygulamasındaki
 * cam ve tavan işleyicilerinden: CS = CarSetting, RO = ReadOnly.
 */
internal data class GlassReadings(
    /** Yapılandırma 54: cam / tavan elektrik kontrolü var mı. */
    val powerControl: Boolean?,
    /** Yapılandırma 59: tavan tipi (0 yok, 1 basit, 2 yüzdeli, 3 desteklenmiyor). */
    val roofType: Int?,
    /** CS 237: 1 = aksesuar güç modu (cam ve tavan komutu kabul edilmez). */
    val accessoryPower: Int?,
    /** RO 26: 1 = vites P. */
    val gear: Int?,
    /** CS 169: P'de 0 ise araç kilitli sayılır (açma yapılmaz). */
    val carLock: Int?,
    /** CS 168: 1 = cam kilidi açık. */
    val windowLock: Int?,
    /** RO 15..19 ve 47: kapılar, bagaj, kaput (1 = açık). */
    val openings: List<Int?>,
    /** CS 100..103: 2 kapalı, 3 tam açık, diğer 1..15 ara konum. */
    val windows: List<Int?>,
    /** CS 10: perde ([RoofDecode.SHADE_CLOSED] ...). */
    val shade: Int?,
    /** CS 6: yüzdeli tavan konumu: 1 kapalı, 2..11 (%10 adım), 12 arka kalkık. */
    val roofPosi: Int?,
    /** CS 5: basit tavan durumu: 1 kalkık, 2 kapalı, 6 açık. */
    val roofSimple: Int?,
    /** CS SPF_OPERATE: 3 açılıyor, 5 kapanıyor. */
    val roofOperate: Int?,
)

internal data class GlassMenuState(
    val actions: List<GlassAction> = emptyList(),
    val note: GlassNote? = null,
)

/** Hangi durumda hangi düğmenin çıkacağı ve hangi komutun gideceği (saf, JVM'de sınanır). */
internal object GlassLogic {
    /** VR modülü cam öğesi. */
    const val VR_WINDOW = 120
    /** VR modülü yüzdeli tavan konumu öğesi ve yarım açık değeri. */
    const val VR_ROOF_POSITION = 123
    const val ROOF_HALF_VALUE = 6
    /** VR modülü basit tavan öğesi (1 aç, 2 kapat, 3 arka kaldır) ve perde öğesi (1 aç, 2 kapat). */
    const val VR_ROOF_SIMPLE = 122
    const val VR_SHADE = 124

    private const val WINDOW_CLOSED = 2
    private const val WINDOW_FULL = 3

    private const val ROOF_PERCENT = 2
    private const val ROOF_SIMPLE = 1
    private const val SIMPLE_TILTED = 1
    private const val SIMPLE_CLOSED = 2
    private const val SIMPLE_OPEN = 6
    private const val POSI_FULL = 11
    private const val OPERATE_OPENING = 3
    private const val OPERATE_CLOSING = 5

    /** Cam komut kodu: sol ön 1/2, sağ ön 3/4, sol arka 5/6, sağ arka 7/8, tümü 13/14, tümünü arala 15. */
    fun windowCode(action: GlassAction, index: Int = 0): Int? = when (action) {
        GlassAction.WINDOW_OPEN -> if (index in 0..3) index * 2 + 1 else null
        GlassAction.WINDOW_CLOSE -> if (index in 0..3) index * 2 + 2 else null
        GlassAction.ALL_OPEN -> 13
        GlassAction.ALL_CLOSE -> 14
        GlassAction.ALL_VENT -> 15
        else -> null
    }

    /** Cam komutunun beklenen sonucu: cam sırası -> açık mı. Cam komutu olmayan istek boş. */
    fun expectedWindows(action: GlassAction, index: Int): Map<Int, Boolean> = when (action) {
        GlassAction.WINDOW_OPEN -> if (index in 0..3) mapOf(index to true) else emptyMap()
        GlassAction.WINDOW_CLOSE -> if (index in 0..3) mapOf(index to false) else emptyMap()
        GlassAction.ALL_OPEN, GlassAction.ALL_VENT -> (0..3).associateWith { true }
        GlassAction.ALL_CLOSE -> (0..3).associateWith { false }
        else -> emptyMap()
    }

    /**
     * Perde / tavan komutu (VR öğesi, değer): aracın sesli komutunun gönderdiği tek yazma. Bu tavan tipinde karşılığı
     * olmayan istek null.
     */
    fun roofCommand(action: GlassAction, roofType: Int?): Pair<Int, Int>? {
        if (action == GlassAction.SHADE_OPEN) return VR_SHADE to 1
        if (action == GlassAction.SHADE_CLOSE) return VR_SHADE to 2
        return when (roofType) {
            ROOF_PERCENT -> when (action) {
                GlassAction.ROOF_CLOSE -> VR_ROOF_POSITION to RoofDecode.POSI_CLOSED
                GlassAction.ROOF_HALF -> VR_ROOF_POSITION to ROOF_HALF_VALUE
                GlassAction.ROOF_FULL -> VR_ROOF_POSITION to POSI_FULL
                GlassAction.ROOF_TILT -> VR_ROOF_POSITION to RoofDecode.POSI_TILT
                else -> null
            }
            ROOF_SIMPLE -> when (action) {
                GlassAction.ROOF_FULL -> VR_ROOF_SIMPLE to 1
                GlassAction.ROOF_CLOSE -> VR_ROOF_SIMPLE to 2
                GlassAction.ROOF_TILT -> VR_ROOF_SIMPLE to 3
                else -> null
            }
            else -> null
        }
    }

    private fun opens(a: GlassAction) = a == GlassAction.WINDOW_OPEN || a == GlassAction.ALL_OPEN || a == GlassAction.ALL_VENT

    /**
     * Cam komutunun engeli; null = gönderilebilir. Okunamayan koşul sağlanmamış sayılır (komut gitmez). "P'de ve kilitli"
     * yalnız açmayı engeller.
     */
    fun windowBlock(r: GlassReadings, opening: Boolean): GlassNote? = when {
        r.powerControl == null || r.accessoryPower == null || r.windowLock == null -> GlassNote.NO_DATA
        r.powerControl == false -> GlassNote.UNSUPPORTED
        r.accessoryPower == 1 -> GlassNote.ACCESSORY_POWER
        opening && (r.gear == null || (r.gear == 1 && r.carLock == null)) -> GlassNote.NO_DATA
        opening && r.gear == 1 && r.carLock == 0 -> GlassNote.CAR_LOCKED
        r.windowLock == 1 -> GlassNote.WINDOW_LOCK
        r.openings.any { it == null } -> GlassNote.NO_DATA
        r.openings.any { it == 1 } -> GlassNote.DOOR_OPEN
        else -> null
    }

    /** Dokunulan camın menüsü: engellenen düğme gösterilmez, nedeni [GlassMenuState.note] olur. */
    fun windowMenu(r: GlassReadings, index: Int): GlassMenuState {
        val raw = r.windows.getOrNull(index) ?: return GlassMenuState(note = GlassNote.NO_DATA)
        val wanted = buildList {
            if (raw != WINDOW_FULL) add(GlassAction.WINDOW_OPEN)
            if (raw != WINDOW_CLOSED) add(GlassAction.WINDOW_CLOSE)
            add(GlassAction.ALL_MENU)
        }
        return filterWindows(r, wanted)
    }

    fun allWindowsMenu(r: GlassReadings): GlassMenuState =
        filterWindows(r, listOf(GlassAction.ALL_OPEN, GlassAction.ALL_VENT, GlassAction.ALL_CLOSE))

    private fun filterWindows(r: GlassReadings, wanted: List<GlassAction>): GlassMenuState {
        var note: GlassNote? = null
        val allowed = wanted.filter { a ->
            if (a == GlassAction.ALL_MENU) return@filter true
            val block = windowBlock(r, opens(a))
            if (block != null && note == null) note = block
            block == null
        }
        // Yalnız "Tüm camlar" kaldıysa ve o da engelliyse menü boş kalsın (yalnız neden).
        val useful = if (allowed == listOf(GlassAction.ALL_MENU) && windowBlock(r, false) != null) emptyList() else allowed
        return GlassMenuState(useful, note)
    }

    private fun shadeMoving(shade: Int?) = shade == RoofDecode.SHADE_OPENING || shade == RoofDecode.SHADE_CLOSING

    private fun roofMoving(r: GlassReadings) = r.roofOperate == OPERATE_OPENING || r.roofOperate == OPERATE_CLOSING

    /**
     * Tavan menüsü. Perde kapalıyken yalnız "Perdeyi aç"; perde açılınca tavan düğmeleri. Desteği ya da konumu okunamayan
     * araçta komut düğmesi çıkmaz. "Yarım aç" yalnız yüzdeli tavanda.
     */
    fun roofMenu(r: GlassReadings): GlassMenuState {
        val type = r.roofType
        if (r.powerControl == null || type == null || r.accessoryPower == null) return GlassMenuState(note = GlassNote.NO_DATA)
        if (r.powerControl == false || (type != ROOF_SIMPLE && type != ROOF_PERCENT)) return GlassMenuState(note = GlassNote.UNSUPPORTED)
        if (r.accessoryPower == 1) return GlassMenuState(note = GlassNote.ACCESSORY_POWER)
        // Hareket sırasında yalnız açılırken "Tavanı kapat" (geri çevirme); durdurma komutu bu araçta bilinmiyor.
        if (roofMoving(r)) return GlassMenuState(
            if (r.roofOperate == OPERATE_OPENING) listOf(GlassAction.ROOF_CLOSE) else emptyList(), GlassNote.ROOF_MOVING)
        if (r.shade == RoofDecode.SHADE_OPENING) return GlassMenuState(note = GlassNote.SHADE_OPENING)
        if (r.shade == RoofDecode.SHADE_CLOSING) return GlassMenuState(note = GlassNote.SHADE_CLOSING)

        val closed: Boolean
        val tilted: Boolean
        if (type == ROOF_PERCENT) {
            val p = r.roofPosi?.takeIf { it >= 1 } ?: return GlassMenuState(note = GlassNote.NO_DATA)
            closed = p == RoofDecode.POSI_CLOSED
            tilted = p == RoofDecode.POSI_TILT
        } else {
            val s = r.roofSimple?.takeIf { it == SIMPLE_TILTED || it == SIMPLE_CLOSED || it == SIMPLE_OPEN }
                ?: return GlassMenuState(note = GlassNote.NO_DATA)
            closed = s == SIMPLE_CLOSED
            tilted = s == SIMPLE_TILTED
        }
        val noShade = r.shade == RoofDecode.SHADE_UNSUPPORTED
        val shadeOpen = noShade || r.shade == RoofDecode.SHADE_OPEN

        if (closed && !shadeOpen) {
            return when (r.shade) {
                RoofDecode.SHADE_CLOSED -> GlassMenuState(listOf(GlassAction.SHADE_OPEN))
                RoofDecode.SHADE_STOPPED, RoofDecode.SHADE_STOPPED_2 ->
                    GlassMenuState(listOf(GlassAction.SHADE_OPEN, GlassAction.SHADE_CLOSE))
                else -> GlassMenuState(note = GlassNote.NO_DATA)
            }
        }
        val actions = buildList {
            if (closed) {
                add(GlassAction.ROOF_TILT)
                if (type == ROOF_PERCENT) add(GlassAction.ROOF_HALF)
                add(GlassAction.ROOF_FULL)
                if (!noShade) add(GlassAction.SHADE_CLOSE)
            } else {
                add(GlassAction.ROOF_CLOSE)
                // Perde açık değilken tavanı daha fazla açma yok.
                if (shadeOpen) {
                    if (type == ROOF_PERCENT) {
                        if (r.roofPosi != ROOF_HALF_VALUE) add(GlassAction.ROOF_HALF)
                        if (r.roofPosi != POSI_FULL) add(GlassAction.ROOF_FULL)
                    } else if (tilted) {
                        add(GlassAction.ROOF_FULL)
                    }
                }
            }
        }
        return GlassMenuState(actions)
    }

    fun menu(r: GlassReadings, target: GlassTarget, allWindows: Boolean): GlassMenuState = when (target) {
        is GlassTarget.Window -> if (allWindows) allWindowsMenu(r) else windowMenu(r, target.index)
        GlassTarget.Roof -> roofMenu(r)
    }

    /** Bir şey hareket ediyor mu (balon kendiliğinden kapanmasın). */
    fun moving(r: GlassReadings): Boolean = roofMoving(r) || shadeMoving(r.shade)

    /** Tam 8 baytlık onaltılık yapılandırma metni; başka her şey null. */
    fun parseConfigHex(text: String?): IntArray? {
        val hex = text?.trim() ?: return null
        if (!CONFIG_HEX.matches(hex)) return null
        return IntArray(8) { hex.substring(it * 2, it * 2 + 2).toInt(16) }
    }

    private val CONFIG_HEX = Regex("[0-9a-fA-F]{16}")

    /** Yapılandırma bloğu 3'ten (en az 8 bayt) 54 numaralı öğe: cam / tavan elektrik kontrolü. */
    fun powerControl(config3: IntArray?): Boolean? =
        if (config3 == null || config3.size < 8) null else ((config3[4] shr 1) and 1) == 1

    /** Yapılandırma bloğu 3'ten 59 numaralı öğe: tavan tipi. */
    fun roofType(config3: IntArray?): Int? =
        if (config3 == null || config3.size < 8) null else config3[6] and 3
}

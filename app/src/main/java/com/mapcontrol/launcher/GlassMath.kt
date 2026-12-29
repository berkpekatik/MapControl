package com.mapcontrol.launcher

/**
 * Cam kart stilinin saf hesapları (Android'e bağlı değil, JVM'de sınanır): ton opaklığı, zemin renk lekeleri,
 * bulanık kopyadan kırpılacak bölge ve kutu bulanıklığı.
 */
internal object GlassMath {

    /** Tasarım ölçüsü: lekeler 1920x720 için tanımlıdır, gerçek ekrana oranlanır. */
    const val DESIGN_W = 1920f
    const val DESIGN_H = 720f

    /** Zeminin küçültme oranı: bulanık kopya ekranın 1/8'i (1920x720 → 240x90, ~86 KB). */
    const val DOWNSCALE = 8

    /** Küçük kopyadaki kutu bulanıklığı yarıçapı; üç geçiş tam ekranda ~32 px Gauss bulanıklığına denk gelir. */
    const val BLUR_RADIUS = 3
    const val BLUR_PASSES = 3

    /**
     * Cam tonunun opaklığı (0..1). Gündüz bir kademe daha opak: açık zeminde yazı okunur kalsın. [LOW] az saydam
     * demektir (en opak), [HIGH] çok saydam.
     */
    fun tintAlpha(level: GlassLevel, night: Boolean): Float = when (level) {
        GlassLevel.LOW -> if (night) 0.72f else 0.80f
        GlassLevel.MEDIUM -> if (night) 0.55f else 0.66f
        GlassLevel.HIGH -> if (night) 0.40f else 0.52f
    }

    /** Tonun üst ve alt durağı: üst biraz daha saydam, alt biraz daha yoğun (önizlemedeki gibi). */
    fun tintStops(level: GlassLevel, night: Boolean): Pair<Float, Float> {
        val a = tintAlpha(level, night)
        return (a - 0.08f).coerceIn(0f, 1f) to (a + 0.06f).coerceIn(0f, 1f)
    }

    /** [color]'ın RGB'si, [alpha] (0..1) opaklıkla. */
    fun withAlpha(color: Int, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (a shl 24) or (color and 0x00FFFFFF)
    }

    /** Eliptik renk lekesi; konum ve yarıçaplar tasarım ölçüsünde (1920x720), renk ARGB. */
    data class Blob(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val color: Int)

    /** Sürüş modu vurgusu yoksa (Normal ya da seçenek kapalı) kullanılan mavi. */
    const val DEFAULT_DRIVE_NIGHT = 0xFF4C82D0.toInt()
    const val DEFAULT_DRIVE_DAY = 0xFF1D5FC4.toInt()

    /**
     * Cam stilinde zemine eklenen lekeler. [driveAccent]: etkin sürüş modunun vurgu rengi (yoksa null).
     * [GlassGround.BACKGROUND] leke eklemez: yalnız kullanıcının seçtiği arka plan rengi görünür.
     */
    fun blobs(ground: GlassGround, night: Boolean, driveAccent: Int?): List<Blob> = when (ground) {
        GlassGround.BACKGROUND -> emptyList()
        GlassGround.DRIVE -> {
            val c = driveAccent ?: if (night) DEFAULT_DRIVE_NIGHT else DEFAULT_DRIVE_DAY
            listOf(
                Blob(960f, 420f, 900f, 420f, withAlpha(c, if (night) 0.42f else 0.30f)),
                Blob(250f, 150f, 420f, 300f, withAlpha(c, if (night) 0.30f else 0.22f)),
                Blob(1700f, 160f, 420f, 300f, withAlpha(c, if (night) 0.26f else 0.18f)),
            )
        }
        GlassGround.COLORFUL -> if (night) listOf(
            Blob(300f, 220f, 460f, 360f, 0x8C7846C8.toInt()),
            Blob(1650f, 200f, 480f, 340f, 0x8C148CBE.toInt()),
            Blob(960f, 650f, 620f, 260f, 0x66D25A78),
            Blob(1400f, 520f, 340f, 260f, 0x733C5ADC),
        ) else listOf(
            Blob(300f, 220f, 460f, 360f, 0x8C966EE6.toInt()),
            Blob(1650f, 200f, 480f, 340f, 0x8C3CAADC.toInt()),
            Blob(960f, 650f, 620f, 260f, 0x80F08C78.toInt()),
            Blob(1400f, 520f, 340f, 260f, 0x735A82F0),
        )
    }

    /**
     * Ekranda ([left], [top], [right], [bottom]; zemin koordinatı) duran bir kartın, [rootW]x[rootH] zeminin
     * [bmpW]x[bmpH] boyutlu bulanık kopyasındaki karşılığı: {sol, üst, sağ, alt}. Kopyanın dışına taşan kısım
     * kenara kıstırılır (kart ekran kenarına yakınsa kenar pikseli uzar, boşluk görünmez).
     */
    fun sourceRect(left: Float, top: Float, right: Float, bottom: Float, rootW: Int, rootH: Int, bmpW: Int, bmpH: Int): FloatArray {
        if (rootW <= 0 || rootH <= 0) return floatArrayOf(0f, 0f, 0f, 0f)
        val sx = bmpW / rootW.toFloat()
        val sy = bmpH / rootH.toFloat()
        return floatArrayOf(
            (left * sx).coerceIn(0f, bmpW.toFloat()),
            (top * sy).coerceIn(0f, bmpH.toFloat()),
            (right * sx).coerceIn(0f, bmpW.toFloat()),
            (bottom * sy).coerceIn(0f, bmpH.toFloat()),
        )
    }

    /**
     * ARGB pikseller üzerinde yerinde kutu bulanıklığı: her geçişte yatay sonra dikey, kenarlar kıstırılır. Üç geçiş
     * Gauss bulanıklığına yaklaşır. Küçük kopyada (240x90) bir kez çalışır; kare başına çalışmaz.
     */
    fun boxBlur(pixels: IntArray, w: Int, h: Int, radius: Int, passes: Int = BLUR_PASSES) {
        if (radius <= 0 || w <= 0 || h <= 0 || pixels.size < w * h) return
        val tmp = IntArray(w * h)
        repeat(passes) {
            blurLine(pixels, tmp, w, h, radius, horizontal = true)
            blurLine(tmp, pixels, w, h, radius, horizontal = false)
        }
    }

    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val window = 2 * r + 1
        for (line in 0 until lines) {
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (i in -r..r) {
                val p = src[idx(i)]
                sa += p ushr 24; sr += (p shr 16) and 0xFF; sg += (p shr 8) and 0xFF; sb += p and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = ((sa / window) shl 24) or ((sr / window) shl 16) or ((sg / window) shl 8) or (sb / window)
                val out = src[idx(i - r)]
                val inn = src[idx(i + r + 1)]
                sa += (inn ushr 24) - (out ushr 24)
                sr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                sg += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                sb += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }
}

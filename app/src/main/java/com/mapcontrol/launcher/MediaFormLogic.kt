package com.mapcontrol.launcher

/**
 * Medya kartının (Sahne yüzü, [MediaCard]) boyut biçimine göre ne göstereceği (saf; JVM'de sınanır).
 * COMPACT (4×2): küçük kapak + kaynak/başlık/sanatçı + sağda oynat (+ sonraki, genişse önceki); ilerleme yok.
 * STANDARD (4×4): bugünkü tasarım. EXPANDED (4×6): kapak büyür ve metnin üstüne geçer (dikey düzen), ilerleme + süreler altta.
 */
object MediaFormLogic {
    /** COMPACT'ta önceki düğmesi için gereken en az kart genişliği (dp); dar (dikey) kartta önceki gizlenir. */
    const val COMPACT_PREV_MIN_W_DP = 420f

    /** Kapak kenarı (dp). */
    fun artDp(form: CardForm): Int = when (form) {
        CardForm.COMPACT -> 88
        CardForm.STANDARD -> 156
        CardForm.EXPANDED -> 176
    }

    /** İlerleme çizgisi ve süreler yalnız COMPACT dışında. */
    fun showProgress(form: CardForm): Boolean = form != CardForm.COMPACT

    /** Kapak metnin üstünde, ortalı (yalnız EXPANDED). */
    fun stacked(form: CardForm): Boolean = form == CardForm.EXPANDED

    /** Kontroller kapak satırının sağında (yalnız COMPACT). */
    fun controlsBesideText(form: CardForm): Boolean = form == CardForm.COMPACT

    /** Önceki düğmesi: COMPACT'ta yalnız yeterince genişse. */
    fun showPrev(form: CardForm, widthDp: Float): Boolean = form != CardForm.COMPACT || widthDp >= COMPACT_PREV_MIN_W_DP

    /** İzin yokken COMPACT'ta kapak gizlenir: "erişim ver" düğmesine yer açılır. */
    fun showArtwork(form: CardForm, noAccess: Boolean): Boolean = !(form == CardForm.COMPACT && noAccess)

    /** Başlık satır sayısı üst sınırı. */
    fun titleMaxLines(form: CardForm): Int = if (form == CardForm.COMPACT) 1 else 2

    /** Düğme boyutları (önceki/sonraki, oynat) dp. */
    fun sideButtonDp(form: CardForm): Int = if (form == CardForm.COMPACT) 44 else 76
    fun playButtonDp(form: CardForm): Int = if (form == CardForm.COMPACT) 56 else 100
}

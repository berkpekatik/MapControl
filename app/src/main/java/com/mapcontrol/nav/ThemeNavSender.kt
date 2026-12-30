package com.mapcontrol.nav

/** Göstergenin yol tarifi alanlarına giden dört olay; araçtaki karşılığı [ThemeNavCarTransport]. */
internal interface ThemeNavTransport {
    /** Rehberlik var / yok (721701). */
    fun guidance(active: Boolean)

    /** Yazılı tarif kartı (721706). */
    fun textCard(arrow: Int, distance: String, trip: String, road: String)

    /** Göstergenin kartı: yazılı (true) ya da sayılı (721708). */
    fun cardMode(text: Boolean)

    /** Sayılı tarif kartı (721698). */
    fun numericCard(arrow: Int, meters: Int, road: String)
}

/**
 * Göstergeye yalnız değişeni yollar, rota bitince yazdığı her alanı boşaltır. Ana iş parçacığından çağrılır.
 *
 * [persistOwned] ilk paketten önce true ile çağrılır: süreç rota sürerken ölürse sonraki açılışta
 * [initiallyOwned] true gelir ve [clear] eski oku siler.
 */
internal class ThemeNavSender(
    private val transport: ThemeNavTransport,
    initiallyOwned: Boolean,
    private val persistOwned: (Boolean) -> Unit,
) {
    private data class Text(val arrow: Int, val distance: String, val trip: String, val road: String)
    private data class Numeric(val arrow: Int, val meters: Int, val road: String)

    private var owned = initiallyOwned
    private var guiding = false
    private var textMode = false
    private var text: Text? = null
    private var numeric: Numeric? = null

    fun show(content: ThemeNavContent) {
        if (!owned) {
            owned = true
            persistOwned(true)
        }
        if (!guiding) {
            guiding = true
            transport.guidance(true)
        }
        val nextText = Text(content.themeArrow, content.distanceText, content.tripText, content.road)
        if (nextText != text) {
            text = nextText
            transport.textCard(nextText.arrow, nextText.distance, nextText.trip, nextText.road)
        }
        // Yazı önce, kart seçimi sonra: gösterge eski bir yazıyı göstermesin.
        if (!textMode) {
            textMode = true
            transport.cardMode(true)
        }
        val nextNumeric = Numeric(content.arrow, content.meters, content.road)
        if (nextNumeric != numeric) {
            numeric = nextNumeric
            transport.numericCard(nextNumeric.arrow, nextNumeric.meters, nextNumeric.road)
        }
    }

    /** Gönderilmiş sayılanları unutur, sonraki kare baştan gider. Silinmesi gereken bir şey olduğu akılda kalır. */
    fun forget() {
        guiding = false
        textMode = false
        text = null
        numeric = null
    }

    /** Hiçbir şey yazılmadıysa bir şey göndermez. */
    fun clear() {
        if (!owned) return
        // Gösterge yazıları yalnız yazılı kart açıkken yazar; bu yüzden kart kapanmadan boşaltılır.
        transport.textCard(0, "", "", "")
        transport.guidance(false)
        transport.cardMode(false)
        transport.numericCard(0, 0, "")
        forget()
        owned = false
        persistOwned(false)
    }
}

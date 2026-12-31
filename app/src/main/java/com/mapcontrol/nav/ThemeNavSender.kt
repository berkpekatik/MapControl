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
 * Gösterge her iletinin son değerini saklar; 100 ms'de bir ve yalnız harita göstergedeyken, rehberlik açıkken ekrana
 * yazar. Bu yüzden silerken önce boş kart gider, rehberlik ve kart [BLANK_HOLD_MS] sonra kapanır.
 *
 * [persistOwned] ilk paketten önce true ile çağrılır: süreç rota sürerken ölürse sonraki açılışta
 * [initiallyOwned] true gelir ve [clear] eski oku siler.
 *
 * [projected]: uygulamaya göre harita göstergede. [later]: verilen süre (ms) sonra ana iş parçacığında çalıştırır.
 */
internal class ThemeNavSender(
    private val transport: ThemeNavTransport,
    initiallyOwned: Boolean,
    private val persistOwned: (Boolean) -> Unit,
    private val projected: () -> Boolean,
    private val later: (Long, () -> Unit) -> Unit,
) {
    private data class Text(val arrow: Int, val distance: String, val trip: String, val road: String)
    private data class Numeric(val arrow: Int, val meters: Int, val road: String)

    private var owned = initiallyOwned
    private var guiding = false
    private var textMode = false
    private var text: Text? = null
    private var numeric: Numeric? = null
    /** Boş kart gitti, üstüne yeni kare gelmedi. */
    private var blanked = false
    /** Değişince bekleyen "rehberlik bitti" geçersiz olur. */
    private var turn = 0

    fun show(content: ThemeNavContent) {
        if (!owned) {
            owned = true
            persistOwned(true)
        }
        blanked = false
        turn++
        write(content)
    }

    private fun write(content: ThemeNavContent) {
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
        blanked = false
        turn++
    }

    /**
     * Hiçbir şey yazılmadıysa bir şey göndermez. Harita göstergede değilse boş kart okunmamıştır: silinmesi gerektiği
     * akılda kalır ve [retryClear] ile yinelenir.
     */
    fun clear() {
        if (!owned || blanked) return
        write(BLANK)
        blanked = true
        val expected = turn
        val shownAtStart = projected()
        later(BLANK_HOLD_MS) {
            if (turn != expected) return@later
            transport.guidance(false)
            transport.cardMode(false)
            guiding = false
            textMode = false
            if (shownAtStart && projected()) {
                owned = false
                persistOwned(false)
            }
        }
    }

    /** Harita göstergeye açıldı: başlamış ama okunduğu kesin olmayan silme baştan yapılır. */
    fun retryClear() {
        if (!blanked) return
        forget()
        clear()
    }

    private companion object {
        const val BLANK_HOLD_MS = 500L
        val BLANK = ThemeNavContent(arrow = 0, themeArrow = 0, meters = 0, distanceText = "", tripText = "", road = "")
    }
}

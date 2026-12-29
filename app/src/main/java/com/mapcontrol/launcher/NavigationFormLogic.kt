package com.mapcontrol.launcher

/**
 * Navigasyon kartının biçime göre ne göstereceği (saf; JVM'de sınanır). Görünüm [NavigationPanel]'de; burada yalnız karar var.
 *  - COMPACT (4×2): başlıksız tek bakışlık şerit. Rota varken manevra oku + mesafe + sokak; rota yokken Ev / İş tek satır.
 *  - STANDARD (4×4): bugünkü tasarım.
 *  - EXPANDED (4×6): bugünküne ek: rota varken varış/kalan mesafe/kalan süre hücreleri ve Ev / İş kısayolları;
 *    rota yokken kısayol kutularında konum koordinatı.
 */
internal object NavigationFormLogic {

    /** Bir biçimin yerleşim kararları. dp değerleri tasarım (doğal) yüksekliğine göredir. */
    data class Layout(
        val showHead: Boolean,
        /** Rota: alttaki "Varış · mesafe · süre" satırı ve "Bitir" hapı. */
        val showArrivalRow: Boolean,
        /** Rota: varış / kalan mesafe / kalan süre hücre satırı. */
        val showStats: Boolean,
        /** Rota: Ev / İş kutuları (rota sürerken de görünür). */
        val showRoutePlaces: Boolean,
        /** Rota yok: "Haritayı aç" düğmesi. */
        val showMapButton: Boolean,
        /** Ev / İş kutularında koordinat satırı. */
        val showCoords: Boolean,
        val arrowDp: Int,
        val tileDp: Int,
        val padTopDp: Int,
        val padBottomDp: Int,
        val messageMaxLines: Int,
        val buttonDp: Int,
    )

    private val COMPACT = Layout(
        showHead = false, showArrivalRow = false, showStats = false, showRoutePlaces = false, showMapButton = false,
        showCoords = false, arrowDp = 84, tileDp = 0, padTopDp = 14, padBottomDp = 14, messageMaxLines = 2, buttonDp = 52,
    )
    private val STANDARD = Layout(
        showHead = true, showArrivalRow = true, showStats = false, showRoutePlaces = false, showMapButton = true,
        showCoords = false, arrowDp = 128, tileDp = 136, padTopDp = 24, padBottomDp = 22, messageMaxLines = 3, buttonDp = 64,
    )
    private val EXPANDED = Layout(
        showHead = true, showArrivalRow = true, showStats = true, showRoutePlaces = true, showMapButton = true,
        showCoords = true, arrowDp = 120, tileDp = 112, padTopDp = 24, padBottomDp = 22, messageMaxLines = 3, buttonDp = 64,
    )

    fun layout(form: CardForm): Layout = when (form) {
        CardForm.COMPACT -> COMPACT
        CardForm.STANDARD -> STANDARD
        CardForm.EXPANDED -> EXPANDED
    }

    /** Rota yokken kutu yüksekliği: STANDARD 136; EXPANDED koordinat satırı için daha uzun; COMPACT kalan alanı doldurur (0 = doldur). */
    fun idleTileDp(form: CardForm): Int = when (form) {
        CardForm.COMPACT -> 0
        CardForm.STANDARD -> 136
        CardForm.EXPANDED -> 180
    }

    enum class Stat { ARRIVAL, DISTANCE, DURATION }

    /** Hücre satırında gösterilecek (verisi olan) hücreler, sabit sırada; hiç veri yoksa boş. */
    fun stats(arrivalTime: String?, remainingDistance: String?, remainingMinutes: Int?): List<Stat> = listOfNotNull(
        Stat.ARRIVAL.takeIf { !arrivalTime.isNullOrEmpty() },
        Stat.DISTANCE.takeIf { !remainingDistance.isNullOrEmpty() },
        Stat.DURATION.takeIf { remainingMinutes != null },
    )
}

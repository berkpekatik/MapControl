package com.mapcontrol.launcher

/**
 * Yolculuk kartının biçime göre içerik kararı (saf, JVM'de sınanır). COMPACT yalnız öncü mesafe + tek alt satır;
 * STANDARD bugünkü tasarım; EXPANDED bugünküne iki sayfanın (A/B) özet satırlarını ekler.
 */
internal object TripFormLogic {
    /** Biçimin katmanları: hangi bölümler görünür, kart kenar boşlukları (dp: üst, alt). */
    data class Layers(
        val showStats: Boolean,
        val showTotals: Boolean,
        val showPages: Boolean,
        val topPadDp: Int,
        val bottomPadDp: Int,
    )

    fun layers(form: CardForm): Layers = when (form) {
        CardForm.COMPACT -> Layers(showStats = false, showTotals = false, showPages = false, topPadDp = 14, bottomPadDp = 12)
        CardForm.STANDARD -> Layers(showStats = true, showTotals = true, showPages = false, topPadDp = 24, bottomPadDp = 20)
        CardForm.EXPANDED -> Layers(showStats = true, showTotals = true, showPages = true, topPadDp = 24, bottomPadDp = 20)
    }

    /** COMPACT'ın tek alt satırı: ortalama tüketim; yoksa sürüş süresi; ikisi de yoksa "…'dan beri" metni. */
    enum class CompactSub { AVG_CONSUMPTION, DRIVING_TIME, SINCE }

    fun compactSub(avgL100: Double?, drivingMin: Int?): CompactSub = when {
        avgL100 != null -> CompactSub.AVG_CONSUMPTION
        drivingMin != null -> CompactSub.DRIVING_TIME
        else -> CompactSub.SINCE
    }

    /** EXPANDED'ın sayfa özeti satırları: A sonra B; mesafesi okunamayan sayfa düşer. */
    fun pageRows(a: TripFigures, b: TripFigures): List<Pair<TripPage, TripFigures>> =
        listOf(TripPage.A to a, TripPage.B to b).filter { it.second.km != null }
}

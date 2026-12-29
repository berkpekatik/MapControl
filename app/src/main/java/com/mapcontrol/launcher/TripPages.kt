package com.mapcontrol.launcher

import android.content.Context
import androidx.annotation.StringRes
import com.mapcontrol.R

/**
 * Göstergenin iki yolculuk sayacı. B "sıfırlamadan beri" (40/37/41; Tiggo 7'de gösterge TripB ile eşleşti), A "çalıştırmadan
 * beri" (49/53/51; doğrulanmadı, bkz. [TripDecode.runKm]).
 */
internal enum class TripPage { A, B }

/** Bir sayfanın üç değeri: mesafe (km), ortalama tüketim (L/100 km), ortalama hız (km/sa). */
internal data class TripFigures(val km: Double?, val avgL100: Double?, val avgSpeedKmh: Int?)

/** Yolculuk sayfalarının saf kuralları (JVM'de sınanır). */
internal object TripPages {

    fun figures(d: TripData, page: TripPage): TripFigures = when (page) {
        TripPage.A -> TripFigures(d.runKm, d.driveAvgL100, d.runAvgSpeedKmh)
        TripPage.B -> TripFigures(d.tripKm, d.avgL100, d.avgSpeedKmh)
    }

    fun other(page: TripPage): TripPage = if (page == TripPage.A) TripPage.B else TripPage.A

    /** Sayfanın başlığı ("Yolculuk A"). */
    @StringRes
    fun title(page: TripPage): Int = if (page == TripPage.A) R.string.launcher_widget_trip_a else R.string.launcher_widget_trip_b

    /** Öncü sayının alt satırı: A çalıştırmadan beri, B sıfırlamadan beri. */
    @StringRes
    fun since(page: TripPage): Int = if (page == TripPage.A) R.string.launcher_trip_since_start else R.string.launcher_trip_since_reset

    /** Sayfa simgesinin erişilebilirlik metni: öbür sayfaya geçer. */
    @StringRes
    fun flipLabel(page: TripPage): Int = if (page == TripPage.A) R.string.launcher_trip_flip_to_b else R.string.launcher_trip_flip_to_a

    fun encode(page: TripPage): String = if (page == TripPage.A) A_KEY else B_KEY

    /** Bilinmeyen ya da boş kayıt B (eski davranış: kart hep sıfırlamadan beriyi gösteriyordu). */
    fun decode(raw: String?): TripPage = if (raw == A_KEY) TripPage.A else TripPage.B

    private const val A_KEY = "a"
    private const val B_KEY = "b"
}

/** Kaydırmalı yolculuk kartının son sayfası: profil başına kalıcı. */
internal class TripPageStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(Profiles.key(context, PREFS), Context.MODE_PRIVATE)

    fun load(): TripPage = TripPages.decode(prefs.getString(KEY, null))

    fun save(page: TripPage) = prefs.edit().putString(KEY, TripPages.encode(page)).apply()

    private companion object {
        const val PREFS = "launcher_trip_page"
        const val KEY = "page"
    }
}

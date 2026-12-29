package com.mapcontrol.launcher

/**
 * Büyük kartın (panel biçimi) gerçek boyuna göre çizim biçimi. Kart yüksekliği ızgaradan gelir (2 / 4 / 6 satır) ve araca
 * göre değişir; kart tasarımı satır sayısına değil bu üç biçime göre yapılır. Eşikler: [CardForms].
 */
enum class CardForm {
    /** 4×2: alçak, geniş şerit gibi kart (tek bakışlık özet). */
    COMPACT,

    /** 4×4: bugünkü panel tasarımı (378 dp tasarım boyu). */
    STANDARD,

    /** 4×6: uzun kart; ek içerik (liste, harita, ayrıntı) için yer var. */
    EXPANDED,
}

/**
 * Kartın biçime duyarlı olduğunu bildiren arayüz; büyük kart widget'ı ([LauncherWidget]) bunu uygular. Uygulamayan kart yalnız
 * [CardForm.STANDARD] (4×4) sunar ([CardFormSupport]).
 *
 * Sözleşme:
 *  - [supportedForms] ile [CardFormSupport]'taki kayıt AYNI kümeyi söylemeli (ızgara boy seçeneklerini kayıttan, çizimi buradan alır).
 *  - [applyForm] ana iş parçacığında, biçim değişince (ve ilk ölçümden sonra bir kez) çağrılır; ızgara yalnız desteklenen
 *    bir biçim verir (desteklenmeyen biçim STANDARD'a düşer). Çağrı sıklığı düşüktür; ağır iş yapma, görünürlük/yerleşim değiştir.
 *  - [MediaPhoneFlip] gibi başka kartları saran kap, çağrıyı sardığı kartlara ([MediaCard], [PhonePanel]) iletmelidir ve
 *    [supportedForms]'u onların kesişimi olarak vermelidir.
 */
interface FormAware {
    val supportedForms: Set<CardForm>
    fun applyForm(form: CardForm)
}

/**
 * Widget türü başına desteklenen kart biçimleri (saf; [SahneGrid.spansFor] bunu okur). Kayıt yoksa ve her durumda
 * [CardForm.STANDARD] vardır: kayıtlı eski 4×4 düzenler hep geçerli kalır. Her kart ekibi YALNIZ kendi türünün satırını
 * değiştirir (ör. `WidgetType.TRIP to setOf(STANDARD, EXPANDED)`) ve aynı kümeyi widget'ın [FormAware.supportedForms]'ünde verir.
 */
object CardFormSupport {
    private val STANDARD_ONLY = setOf(CardForm.STANDARD)
    private val ALL_FORMS = setOf(CardForm.COMPACT, CardForm.STANDARD, CardForm.EXPANDED)

    /** Tür → biçimler. Medya, yolculuk, navigasyon ve telefon üç biçimi de çizer (4×2 / 4×4 / 4×6); tüketim yalnız STANDARD. */
    private val SUPPORT: Map<WidgetType, Set<CardForm>> = mapOf(
        WidgetType.MEDIA to ALL_FORMS,
        WidgetType.TRIP to ALL_FORMS,
        WidgetType.TRIP_A to ALL_FORMS,
        WidgetType.NAVIGATION to ALL_FORMS,
        WidgetType.PHONE to ALL_FORMS,
        WidgetType.CONSUMPTION to STANDARD_ONLY,
    )

    /** [type]'ın desteklediği biçimler (STANDARD her zaman içinde). */
    fun forms(type: WidgetType): Set<CardForm> = (SUPPORT[type] ?: STANDARD_ONLY) + CardForm.STANDARD

    fun supports(type: WidgetType, form: CardForm): Boolean = form in forms(type)
}

/**
 * Kartın gerçek ölçüsünden (dp) [CardForm] seçimi ve biçimlerin tasarım yükseklikleri (saf; JVM'de sınanır).
 *
 * Kart yüksekliği = satır × satır_adımı − [GAP_DP]; satır_adımı = (orta_alan_yüksekliği + [GAP_DP]) / ızgara_satırı.
 * Orta alan = ekran − üst boşluk 12 − başlık 72 − aralık 16 − aralık 16 − alt çubuk − alt boşluk 12 ("Bizimki" alt çubuk).
 * Genişlik = 4 sütun = 4 × (ekran_dp − 48 + 16) / sütun − 16.
 *
 * | Araç (ızgara)            | Ekran dp   | Alt çubuk | Orta alan | Adım  | 2 satır | 4 satır | 6 satır | 4 sütun genişlik |
 * |--------------------------|------------|-----------|-----------|-------|---------|---------|---------|------------------|
 * | Tiggo 7 (16×6)           | 1920×720   | 104       | 488       | 84,0  | 152     | 320     | 488     | 456              |
 * | Tiggo 8 (16×10)          | 1920×1080  | 90        | 862       | 87,8  | 160     | 335     | 511     | 456              |
 * | Dikey (12×14)            | ~1275×1700 | 96        | 1476      | 106,6 | 197     | 410     | 623     | 398              |
 *
 * (Tiggo 8: 2560×1440 → [LauncherScale] ile 1920 dp genişlik; alt çubuk 1080×128/1440 = 90. Dikey: 1440×1920 → 1700 dp
 * yükseklik. Alt çubuk gizli/orijinal modda orta alan biraz büyür, kuşaklar aynı kalır.)
 *
 * Üç araçta da 2 satır ≤ 197 < [STANDARD_MIN_H_DP] (250) ≤ 320 ≤ 4 satır ≤ 410 < [EXPANDED_MIN_H_DP] (450) ≤ 488 ≤ 6 satır:
 * eşikler hiçbir araçta çakışmaz, 2→COMPACT, 4→STANDARD, 6→EXPANDED her araçta sağlanır. Dar kart (genişlik < [NARROW_W_DP],
 * 2 sütunluk şerit öğesi ≈ 220 dp) yüksekliğe bakmadan COMPACT'tır; 4 sütun en az 398 dp'dir.
 */
object CardForms {
    /** Hücreler arası boşluk (dp); [SahneGridView.GAP_DP] ile aynı. */
    const val GAP_DP = 16f

    /** Bu yüksekliğin (dp) altı COMPACT. En fazla 2 satır 197, en az 4 satır 320. */
    const val STANDARD_MIN_H_DP = 250f

    /** Bu yükseklik (dp) ve üstü EXPANDED. En fazla 4 satır 410, en az 6 satır 488. */
    const val EXPANDED_MIN_H_DP = 450f

    /** Bu genişliğin (dp) altı yükseklikten bağımsız COMPACT. */
    const val NARROW_W_DP = 300f

    /** Biçimlerin tasarım (doğal) yükseklikleri (dp): içerik bu boyda kurulur, kart kısaysa [PanelFit] ile küçülür, büyüğe çıkmaz. */
    const val COMPACT_NATURAL_H_DP = 152
    const val STANDARD_NATURAL_H_DP = 378
    const val EXPANDED_NATURAL_H_DP = 488

    fun of(widthDp: Float, heightDp: Float): CardForm = when {
        widthDp < NARROW_W_DP || heightDp < STANDARD_MIN_H_DP -> CardForm.COMPACT
        heightDp >= EXPANDED_MIN_H_DP -> CardForm.EXPANDED
        else -> CardForm.STANDARD
    }

    fun naturalHeightDp(form: CardForm): Int = when (form) {
        CardForm.COMPACT -> COMPACT_NATURAL_H_DP
        CardForm.STANDARD -> STANDARD_NATURAL_H_DP
        CardForm.EXPANDED -> EXPANDED_NATURAL_H_DP
    }

    /** Izgara satırı sayısından beklenen biçim (4 sütun): 2 → COMPACT, 4 → STANDARD, 6 → EXPANDED. */
    fun forRows(rows: Int): CardForm = when {
        rows <= 2 -> CardForm.COMPACT
        rows >= 6 -> CardForm.EXPANDED
        else -> CardForm.STANDARD
    }

    /** Biçime karşılık gelen kart boyu ([SahneGrid.spansFor]): 4×2 / 4×4 / 4×6. */
    fun spanOf(form: CardForm): Span = when (form) {
        CardForm.COMPACT -> Span(4, 2)
        CardForm.STANDARD -> Span(4, 4)
        CardForm.EXPANDED -> Span(4, 6)
    }
}

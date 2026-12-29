package com.mapcontrol.launcher

/**
 * Izgarada büyüdüğünde şerit öğesi ([StripSource]) yerine KENDİ widget görünümünü çizen küçük kontroller (saf; JVM'de
 * sınanır). 2×2'de bunlar da şerit öğesidir; 4+ sütunlu boyda widget'ın kendi geniş (4×2) ve büyük (4×4) tasarımı cam
 * panelin içinde gösterilir ([SahneGrid.usesOwnView], [SahneGridView]). Her tür yalnız tasarımı olan boyları sunar.
 */
object OwnViewTiles {
    private val SMALL = Span(2, 2)
    private val WIDE = Span(4, 2)
    private val LARGE = Span(4, 4)

    /** Alçak geniş (4×2) kendi tasarımı olan türler ([MapControlTile.buildWide], sürüş modu); diğerlerinin 4×2'si şerit öğesidir. */
    private val WIDE_DESIGN = setOf(
        WidgetType.SPLIT_SCREEN, WidgetType.CLUSTER_MIRROR, WidgetType.USB_RECORD, WidgetType.DRIVE_MODE,
    )

    /** Kendi görünümünü çizen türler (4×4 hepsinde var). */
    private val TYPES = setOf(
        WidgetType.WEB_PANEL, WidgetType.EQUALIZER, WidgetType.AUTOMATION, WidgetType.SPLIT_SCREEN, WidgetType.CLUSTER_MIRROR,
        WidgetType.USB_RECORD, WidgetType.SEAT_DRIVER, WidgetType.SEAT_PASSENGER, WidgetType.DRIVE_MODE,
    )

    val types: Set<WidgetType> get() = TYPES

    fun has(type: WidgetType): Boolean = type in TYPES

    /**
     * Türün sunulan boyları: 2×2, 4×2, 4×4. Alçak geniş tasarımı olmayan türde 4×2 eski kayıtlar bozulmasın diye sunulmaya
     * devam eder ama şerit öğesi olarak çizilir ([usesOwnView] false).
     */
    fun spans(type: WidgetType): List<Span> = if (type in TYPES) listOf(SMALL, WIDE, LARGE) else emptyList()

    /** Bu tür bu boyda kendi görünümünü mü çizer: 4×4 (kayıtlı türlerde) ya da tasarımı olan 4×2. 2×2 şerit öğesi kalır. */
    fun usesOwnView(type: WidgetType, span: Span): Boolean = type in TYPES && span.w >= 4 &&
        (span.h >= 4 || (span.h >= 2 && type in WIDE_DESIGN))
}

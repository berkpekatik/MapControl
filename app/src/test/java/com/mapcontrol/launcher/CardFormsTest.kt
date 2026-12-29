package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kart biçimi eşikleri: üç araçtaki gerçek 2/4/6 satırlık kart ölçüleri ([CardForms] KDoc tablosu) ve ızgara boy kuralları. */
class CardFormsTest {

    /** Araç, 4 sütun genişliği ve 2/4/6 satır yükseklikleri (dp; KDoc tablosu). */
    private data class Row(val name: String, val w: Float, val h2: Float, val h4: Float, val h6: Float)

    private val table = listOf(
        Row("tiggo7", 456f, 152f, 320f, 488f),
        Row("tiggo8", 456f, 160f, 335f, 511f),
        Row("portrait", 398f, 197f, 410f, 623f),
    )

    @Test
    fun `her aracta 2 satir COMPACT 4 satir STANDARD 6 satir EXPANDED`() {
        table.forEach { r ->
            assertEquals(r.name, CardForm.COMPACT, CardForms.of(r.w, r.h2))
            assertEquals(r.name, CardForm.STANDARD, CardForms.of(r.w, r.h4))
            assertEquals(r.name, CardForm.EXPANDED, CardForms.of(r.w, r.h6))
        }
    }

    @Test
    fun `esikler satir araliklarinin disinda kalir`() {
        assertTrue(table.maxOf { it.h2 } < CardForms.STANDARD_MIN_H_DP)
        assertTrue(CardForms.STANDARD_MIN_H_DP <= table.minOf { it.h4 })
        assertTrue(table.maxOf { it.h4 } < CardForms.EXPANDED_MIN_H_DP)
        assertTrue(CardForms.EXPANDED_MIN_H_DP <= table.minOf { it.h6 })
    }

    @Test
    fun `esik siniri ve dar kart`() {
        assertEquals(CardForm.COMPACT, CardForms.of(456f, CardForms.STANDARD_MIN_H_DP - 0.1f))
        assertEquals(CardForm.STANDARD, CardForms.of(456f, CardForms.STANDARD_MIN_H_DP))
        assertEquals(CardForm.STANDARD, CardForms.of(456f, CardForms.EXPANDED_MIN_H_DP - 0.1f))
        assertEquals(CardForm.EXPANDED, CardForms.of(456f, CardForms.EXPANDED_MIN_H_DP))
        // 2 sütunluk şerit öğesi uzun olsa da COMPACT.
        assertEquals(CardForm.COMPACT, CardForms.of(220f, 488f))
    }

    @Test
    fun `tasarim yukseklikleri`() {
        assertEquals(378, CardForms.naturalHeightDp(CardForm.STANDARD))
        assertTrue(CardForms.naturalHeightDp(CardForm.COMPACT) < CardForms.naturalHeightDp(CardForm.STANDARD))
        assertTrue(CardForms.naturalHeightDp(CardForm.STANDARD) < CardForms.naturalHeightDp(CardForm.EXPANDED))
        // COMPACT en küçük 2 satırdan, EXPANDED en küçük 6 satırdan büyük değil: hiçbir araçta içerik büyütülmez.
        assertTrue(CardForms.naturalHeightDp(CardForm.COMPACT) <= table.minOf { it.h2 })
        assertTrue(CardForms.naturalHeightDp(CardForm.EXPANDED) <= table.minOf { it.h6 })
    }

    @Test
    fun `satir sayisindan bicim ve boy`() {
        assertEquals(CardForm.COMPACT, CardForms.forRows(2))
        assertEquals(CardForm.STANDARD, CardForms.forRows(4))
        assertEquals(CardForm.EXPANDED, CardForms.forRows(6))
        CardForm.values().forEach { assertEquals(it, CardForms.forRows(CardForms.spanOf(it).h)) }
    }

    @Test
    fun `kayit hep STANDARD icerir ve buyuk kartlar uc bicimi destekler`() {
        val all = setOf(CardForm.COMPACT, CardForm.STANDARD, CardForm.EXPANDED)
        listOf(WidgetType.MEDIA, WidgetType.TRIP, WidgetType.TRIP_A, WidgetType.NAVIGATION, WidgetType.PHONE)
            .forEach { assertEquals(it.key, all, CardFormSupport.forms(it)) }
        assertEquals(setOf(CardForm.STANDARD), CardFormSupport.forms(WidgetType.CONSUMPTION))
        assertEquals(setOf(CardForm.STANDARD), CardFormSupport.forms(WidgetType.TRUNK))
    }

    @Test
    fun `desteklenen bicime gore boylar`() {
        val all = setOf(CardForm.COMPACT, CardForm.STANDARD, CardForm.EXPANDED)
        assertEquals(listOf(Span(4, 4)), SahneGrid.spansFor(WidgetType.MEDIA, setOf(CardForm.STANDARD)))
        assertEquals(listOf(Span(4, 2), Span(4, 4), Span(4, 6)), SahneGrid.spansFor(WidgetType.MEDIA, all))
        assertEquals(listOf(Span(4, 4), Span(4, 6)), SahneGrid.spansFor(WidgetType.TRIP, setOf(CardForm.EXPANDED)))
        // Tüketim ve şerit türleri kayıttan etkilenmez.
        assertEquals(listOf(Span(2, 2), Span(4, 2), Span(4, 4)), SahneGrid.spansFor(WidgetType.CONSUMPTION, all))
        assertEquals(listOf(Span(2, 2), Span(4, 2)), SahneGrid.spansFor(WidgetType.TRUNK, all))
    }

    @Test
    fun `panel bicimi COMPACT destegiyle 2 satirda da panel`() {
        val wide = GridItem("media", WidgetType.MEDIA, 0, 0, 4, 2)
        val tall = wide.sized(4, 4)
        val std = setOf(CardForm.STANDARD)
        val compact = setOf(CardForm.STANDARD, CardForm.COMPACT)
        assertFalse(SahneGrid.isPanelForm(wide, std))
        assertTrue(SahneGrid.isPanelForm(wide, compact))
        assertTrue(SahneGrid.isPanelForm(tall, std))
        assertTrue(SahneGrid.isPanelForm(tall.sized(4, 6), std))
        // Şerit türü hiçbir zaman panel değil; araç da.
        assertFalse(SahneGrid.isPanelForm(GridItem("trunk", WidgetType.TRUNK, 0, 0, 4, 4), compact))
        assertFalse(SahneGrid.isPanelForm(GridItem(SahneGrid.CAR_ID, null, 0, 0, 8, 4), compact))
        // Kayıtta medya COMPACT destekler: 4×2 medya cam panel biçiminde.
        assertTrue(SahneGrid.isPanelForm(wide))
    }

    @Test
    fun `4x6 her izgarada sigar ve kayit cozulur`() {
        listOf(GridSpecs.TIGGO7, GridSpecs.TIGGO8, GridSpecs.PORTRAIT).forEach { spec ->
            val l = GridLayout(spec, listOf(GridItem("media", WidgetType.MEDIA, 0, 0, 4, 6)))
            assertTrue(spec.key, l.inBounds(l.items[0]))
            assertTrue(spec.key, l.fits(l.items[0]))
        }
    }

    @Test
    fun `eski 4x4 kayit ve yeni 4x6 kayit cozulur`() {
        val old = "g1|16x6|media~media~0~0~4~4~;trip~trip~12~0~4~4~"
        val l = SahneGrid.decode(old, GridSpecs.TIGGO7)!!
        assertEquals(2, l.items.size)
        // Medya 4×6 (EXPANDED) destekler: kayıttaki 4×6 korunur.
        val tall = "g1|16x6|media~media~0~0~4~6~"
        assertEquals(Span(4, 6), SahneGrid.decode(tall, GridSpecs.TIGGO7)!!.items.single().span)
    }
}

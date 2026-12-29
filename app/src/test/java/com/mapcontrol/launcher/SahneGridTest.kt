package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tiggo 7 ızgara düzeninin saf mantığı: geçiş, taşıma/yer değiştirme, boyutlama, ekleme, kayıt biçimi ve temizleme. */
class SahneGridTest {

    private fun default(): GridLayout = SahneGrid.fromSahne(SahneSlots.forTiggo7(SahneSlots.defaultPark()))

    private fun noOverlaps(l: GridLayout) {
        l.items.forEachIndexed { i, a ->
            assertTrue("${a.id} taşıyor", l.inBounds(a))
            l.items.drop(i + 1).forEach { b -> assertFalse("${a.id} ile ${b.id} çakışıyor", a.overlaps(b)) }
        }
    }

    @Test
    fun `eski Sahne varsayilani ayni gorunume cevrilir`() {
        val g = default()
        noOverlaps(g)
        assertEquals(GridItem(SahneGrid.CAR_ID, null, 4, 0, 8, 4), g.car)
        assertEquals(GridItem("media", WidgetType.MEDIA, 0, 0, 4, 4), g.item("media"))
        assertEquals(GridItem("trip", WidgetType.TRIP, 12, 0, 4, 4), g.item("trip"))
        // Şerit alt iki satırda: koltuklar iki uçta 4×2, aradakiler 2×2; 16 sütun tam dolu.
        val bottom = g.items.filter { it.y == 4 }.sortedBy { it.x }
        assertEquals(listOf(0, 4, 6, 8, 10, 12), bottom.map { it.x })
        assertEquals(listOf(4, 2, 2, 2, 2, 4), bottom.map { it.w })
        assertEquals(WidgetType.SEAT_DRIVER, bottom.first().type)
        assertEquals(WidgetType.SEAT_PASSENGER, bottom.last().type)
    }

    @Test
    fun `bos serit yuvasi bos kalir`() {
        val s = SahneSlots.defaultPark()
        val g = SahneGrid.fromSahne(s.copy(strip = s.strip.mapIndexed { i, x -> if (i == 2) null else x }))
        assertNull(g.itemAt(6, 4))
        assertEquals(1 + 2 + 5, g.items.size)
    }

    @Test
    fun `bos yere tasinir, dolu tek oge ile yer degisir`() {
        val g = default()
        // Ekolayzeri (10,4) sürücü koltuğunun sol yarısına: koltuk 4×2 ekolayzerin yerine (10,4) sığmaz (12'de yolcu koltuğu).
        assertNull(SahneGrid.move(g, "equalizer", 0, 4))
        // Bölünmüş ekran (4,4) ile bagaj (8,4) yer değiştirir (ikisi de 2×2).
        val swapped = SahneGrid.move(g, "split_screen", 8, 4)!!
        noOverlaps(swapped)
        assertEquals(8, swapped.item("split_screen")!!.x)
        assertEquals(4, swapped.item("trunk")!!.x)
    }

    @Test
    fun `tasima izgaradan tasamaz ve ayni yer null`() {
        val g = default()
        assertNull(SahneGrid.move(g, "trunk", 15, 4))
        assertNull(SahneGrid.move(g, "trunk", 8, 4))
    }

    @Test
    fun `iki ogeyle cakisan tasima reddedilir`() {
        val g = default()
        // 4×2 koltuğu (5,4)'e: bölünmüş ekran, göstergeye yansıt ve bagajla çakışır.
        assertNull(SahneGrid.move(g, "seat_driver", 5, 4))
    }

    @Test
    fun `bosalan yere tasinir`() {
        val g = SahneGrid.remove(default(), "trunk")
        val moved = SahneGrid.move(g, "equalizer", 8, 4)!!
        assertEquals(8, moved.item("equalizer")!!.x)
        noOverlaps(moved)
    }

    @Test
    fun `boyut yalniz izinli ve sigan boylara`() {
        val g = SahneGrid.remove(SahneGrid.remove(default(), "trunk"), "equalizer")
        // Bölünmüş ekran 2×2 → 4×2: sağında göstergeye yansıt var, sığmaz.
        assertNull(SahneGrid.resize(g, "split_screen", Span(4, 2)))
        // Göstergeye yansıt (6,4) → 4×2: bagaj ve ekolayzer kalktı, sığar.
        val wide = SahneGrid.resize(g, "cluster_mirror", Span(4, 2))!!
        assertEquals(Span(4, 2), wide.item("cluster_mirror")!!.span)
        // Medya 4×2'ye (COMPACT) iner ve cam panel olarak kalır.
        val compact = SahneGrid.resize(g, "media", Span(4, 2))!!
        assertEquals(Span(4, 2), compact.item("media")!!.span)
        assertTrue(SahneGrid.isPanelForm(compact.item("media")!!))
    }

    @Test
    fun `arac boyutlanir`() {
        val g = default()
        // Alt sıra doluyken 8×6 sığmaz.
        assertNull(SahneGrid.resize(g, SahneGrid.CAR_ID, Span(8, 6)))
        val cleared = listOf("split_screen", "cluster_mirror", "trunk", "equalizer").fold(g) { l, id -> SahneGrid.remove(l, id) }
        val tall = SahneGrid.resize(cleared, SahneGrid.CAR_ID, Span(8, 6))!!
        assertEquals(Span(8, 6), tall.car!!.span)
        noOverlaps(tall)
    }

    @Test
    fun `arac kaldirilir ve dokunulan yere en kucuk sigan boyla geri eklenir`() {
        val g = SahneGrid.remove(default(), SahneGrid.CAR_ID)
        assertNull(g.car)
        // Kaydedilip okununca araç kendiliğinden geri gelmez.
        assertNull(SahneGrid.decode(SahneGrid.encode(g))!!.car)
        val back = SahneGrid.addCar(g, 9, 2)!!
        assertEquals(Span(6, 4), back.car!!.span)
        assertTrue(back.car!!.contains(9, 2))
        noOverlaps(back)
        // İkinci araç eklenmez.
        assertNull(SahneGrid.addCar(back, 9, 2))
        // Yer yoksa null: boş kalan orta 8×4 alanın içine iki 2×2 konunca (6. ve 7. sütun) 6×4 sığacak yer kalmaz.
        val crowded = SahneGrid.add(SahneGrid.add(g, WidgetType.DRIVE_MODE, 6, 0)!!, WidgetType.SCREEN_OFF, 6, 2)!!
        assertNull(SahneGrid.addCar(crowded, 9, 2))
    }

    @Test
    fun `oge yerine arac`() {
        val g = listOf(SahneGrid.CAR_ID, "split_screen", "cluster_mirror", "trunk").fold(default()) { l, id -> SahneGrid.remove(l, id) }
        // Ekolayzer (10,4) yerine araç: onun sol üst hücresini kapsayan ilk sığan 6×4 yer (6,2) olur.
        val car = SahneGrid.changeToCar(g, "equalizer")
        assertNotNull(car)
        assertNull(car!!.item("equalizer"))
        assertEquals(GridItem(SahneGrid.CAR_ID, null, 6, 2, 6, 4), car.car)
        noOverlaps(car)
    }

    @Test
    fun `uygulama sayisi boya gore`() {
        assertEquals(listOf(Span(2, 2), Span(4, 2), Span(4, 4)), SahneGrid.spansFor(WidgetType.APP))
        assertEquals(2, SahneGrid.appCount(Span(2, 2)))
        assertEquals(4, SahneGrid.appCount(Span(4, 2)))
        assertEquals(8, SahneGrid.appCount(Span(4, 4)))
        assertEquals(4, SahneGrid.appColumns(Span(4, 4)))
    }

    @Test
    fun `kosedeki surukleme en yakin sigan boyu secer`() {
        val g = SahneGrid.remove(SahneGrid.remove(default(), "trunk"), "equalizer")
        assertEquals(Span(4, 2), SahneGrid.nearestSpan(g, "cluster_mirror", 3.6f, 2.2f))
        assertEquals(Span(2, 2), SahneGrid.nearestSpan(g, "cluster_mirror", 2.4f, 1.6f))
        // Sığmayan boy seçilmez: bölünmüş ekranın sağı dolu.
        assertEquals(Span(2, 2), SahneGrid.nearestSpan(g, "split_screen", 4f, 2f))
    }

    @Test
    fun `ekleme dokunulan hucreyi kapsar, tekil tur ikinci kez eklenmez`() {
        val g = SahneGrid.remove(default(), "trunk")
        val added = SahneGrid.add(g, WidgetType.DRIVE_MODE, 9, 5)!!
        val item = added.items.first { it.type == WidgetType.DRIVE_MODE }
        assertTrue(item.contains(9, 5))
        assertEquals(Span(2, 2), item.span)
        noOverlaps(added)
        assertFalse(SahneGrid.canAdd(added, WidgetType.DRIVE_MODE))
        assertNull(SahneGrid.add(added, WidgetType.SCREEN_OFF, 9, 5))
        // Uygulama kısayolu birden çok olabilir.
        assertTrue(SahneGrid.canAdd(added, WidgetType.APP))
    }

    @Test
    fun `tur degisince yer korunur, boy yeni ture uyar`() {
        val g = default()
        val changed = SahneGrid.change(g, "trunk", WidgetType.SCREEN_OFF)!!
        val item = changed.items.first { it.type == WidgetType.SCREEN_OFF }
        assertEquals(8 to 4, item.x to item.y)
        assertEquals(Span(2, 2), item.span)
        assertNull(changed.item("trunk"))
        // Panel türü 2×2 yere sığmaz.
        assertNull(SahneGrid.change(g, "trunk", WidgetType.NAVIGATION))
        // Ekranda olan tür seçilemez.
        assertNull(SahneGrid.change(g, "trunk", WidgetType.EQUALIZER))
    }

    @Test
    fun `kayit gidip gelir`() {
        val g = SahneGrid.add(default().let { SahneGrid.remove(it, "trunk") }, WidgetType.APP, 8, 4, "a.b+c.d")!!
        assertEquals(g, SahneGrid.decode(SahneGrid.encode(g)))
    }

    @Test
    fun `bozuk ya da farkli boyutlu kayit null`() {
        assertNull(SahneGrid.decode(null))
        assertNull(SahneGrid.decode("v3|a|b|c"))
        assertNull(SahneGrid.decode("g1|12x6|car~car~0~0~8~4~"))
    }

    @Test
    fun `temizleme cakisan izinsiz ve yinelenenleri atar, araci eklemez`() {
        val raw = "g1|16x6|" + listOf(
            "media~media~0~0~4~4~",
            "trip~trip~2~0~4~4~", // medya ile çakışır
            "media~media2~12~0~4~4~", // ikinci medya
            "trunk~trunk~0~4~4~4~", // izinsiz boy
            "unknown~x~0~4~2~2~", // bilinmeyen tür
            "seat_driver~seat_driver~14~4~4~2~", // taşar
            "screen_off~screen_off~0~4~2~2~",
        ).joinToString(";")
        val g = SahneGrid.decode(raw)!!
        noOverlaps(g)
        assertEquals(setOf("media", "screen_off"), g.items.map { it.id }.toSet())
        assertNull(g.car)
    }

    @Test
    fun `ikinci arac ve araca binen oge atilir`() {
        val raw = "g1|16x6|nav_turn~nav_turn~4~0~4~4~;car~car~4~0~8~4~;car~car~0~0~6~4~"
        val g = SahneGrid.decode(raw)!!
        noOverlaps(g)
        assertEquals(GridItem(SahneGrid.CAR_ID, null, 4, 0, 8, 4), g.car)
        assertNull(g.item("nav_turn"))
    }

    // --- Tiggo 8 ve dikey ekran ---

    private fun quadDefault(spec: GridSpec): GridLayout =
        SahneGrid.fromSahne(SahneSlots.forTiggo8(SahneSlots.defaultsQuad(LayoutMode.PARK)), spec)

    @Test
    fun `tiggo 8 varsayilani dort panel, ortada buyuk arac, altta serit`() {
        val g = quadDefault(GridSpecs.TIGGO8)
        noOverlaps(g)
        assertEquals(GridItem(SahneGrid.CAR_ID, null, 4, 0, 8, 8), g.car)
        assertEquals(0 to 0, g.item("media")!!.let { it.x to it.y })
        assertEquals(12 to 0, g.item("trip")!!.let { it.x to it.y })
        assertEquals(0 to 4, g.items.first { it.type == WidgetType.NAVIGATION }.let { it.x to it.y })
        assertEquals(12 to 4, g.items.first { it.type == WidgetType.PHONE }.let { it.x to it.y })
        val bottom = g.items.filter { it.y == 8 }.sortedBy { it.x }
        assertEquals(6, bottom.size)
        assertEquals(16, bottom.sumOf { it.w })
    }

    @Test
    fun `dikey varsayilani ustte tam genislik arac, uc panel, alti serit, telefon paneli yok`() {
        val g = quadDefault(GridSpecs.PORTRAIT)
        noOverlaps(g)
        assertEquals(GridItem(SahneGrid.CAR_ID, null, 0, 0, 12, 8), g.car)
        assertEquals(listOf(WidgetType.MEDIA, WidgetType.NAVIGATION, WidgetType.TRIP),
            g.items.filter { it.y == 8 }.sortedBy { it.x }.map { it.type })
        assertNull(g.items.firstOrNull { it.type == WidgetType.PHONE })
        val bottom = g.items.filter { it.y == 12 }
        assertEquals(6, bottom.size)
        assertTrue(bottom.all { it.span == Span(2, 2) })
    }

    @Test
    fun `dort panelli ekranda telefon paneli secilebilir, tiggo 7de secilemez`() {
        assertTrue(WidgetType.PHONE in SahneGrid.offered(GridSpecs.TIGGO8))
        assertTrue(WidgetType.PHONE in SahneGrid.offered(GridSpecs.PORTRAIT))
        val pt = quadDefault(GridSpecs.PORTRAIT)
        val cleared = SahneGrid.remove(SahneGrid.remove(pt, "trip"), "nav_turn")
        assertNotNull(SahneGrid.add(cleared, WidgetType.PHONE, 4, 8))
    }

    @Test
    fun `arac boylari ekrana gore`() {
        val t8 = quadDefault(GridSpecs.TIGGO8)
        // 8×8 → 12×8: sağdaki iki panel dururken sığmaz, kalkınca sığar.
        assertNull(SahneGrid.resize(t8, SahneGrid.CAR_ID, Span(12, 8)))
        val noRight = listOf("trip", "phone").fold(t8) { l, id -> SahneGrid.remove(l, id) }
        assertEquals(Span(12, 8), SahneGrid.resize(noRight, SahneGrid.CAR_ID, Span(12, 8))!!.car!!.span)
        // Tiggo 7 boyu (8×4) Tiggo 8'de yok.
        assertNull(SahneGrid.resize(noRight, SahneGrid.CAR_ID, Span(8, 4)))
    }

    @Test
    fun `kayit ekranlar arasinda karismaz`() {
        val t8 = quadDefault(GridSpecs.TIGGO8)
        val raw = SahneGrid.encode(t8)
        assertEquals(t8, SahneGrid.decode(raw, GridSpecs.TIGGO8))
        assertNull(SahneGrid.decode(raw, GridSpecs.TIGGO7))
        assertNull(SahneGrid.decode(raw, GridSpecs.PORTRAIT))
    }

    @Test
    fun `tur boylari`() {
        assertEquals(listOf(Span(4, 2), Span(4, 4), Span(4, 6)), SahneGrid.spansFor(WidgetType.MEDIA))
        assertEquals(listOf(Span(2, 2), Span(4, 2)), SahneGrid.spansFor(WidgetType.TRUNK))
        assertEquals(listOf(Span(2, 2), Span(4, 2), Span(4, 4)), SahneGrid.spansFor(WidgetType.CONSUMPTION))
        assertTrue(SahneGrid.offered().all { SahneGrid.spansFor(it).isNotEmpty() })
        // Tiggo 7'de telefon paneli ve arka hoparlör sunulmaz.
        assertFalse(WidgetType.PHONE in SahneGrid.offered())
        assertFalse(WidgetType.REAR_SPEAKER in SahneGrid.offered())
    }

    @Test
    fun `kendi gorunumunu cizen kontrollerin boylari`() {
        assertEquals(listOf(Span(2, 2), Span(4, 2), Span(4, 4)), SahneGrid.spansFor(WidgetType.DRIVE_MODE))
        assertEquals(listOf(Span(2, 2), Span(4, 2), Span(4, 4)), SahneGrid.spansFor(WidgetType.EQUALIZER))
        assertEquals(listOf(Span(2, 2), Span(4, 2), Span(4, 4)), SahneGrid.spansFor(WidgetType.SEAT_DRIVER))
        // Diger kontroller degismedi.
        assertEquals(listOf(Span(2, 2), Span(4, 2)), SahneGrid.spansFor(WidgetType.TRUNK))
    }

    @Test
    fun `kendi gorunumu karari`() {
        fun item(t: WidgetType, w: Int, h: Int) = GridItem("x", t, 0, 0, w, h)
        assertFalse(SahneGrid.usesOwnView(item(WidgetType.DRIVE_MODE, 2, 2)))
        assertTrue(SahneGrid.usesOwnView(item(WidgetType.DRIVE_MODE, 4, 2)))
        assertTrue(SahneGrid.usesOwnView(item(WidgetType.SEAT_PASSENGER, 4, 4)))
        // Alçak geniş tasarımı yok: 4×2 şerit öğesi kalır.
        assertFalse(SahneGrid.usesOwnView(item(WidgetType.SEAT_PASSENGER, 4, 2)))
        assertFalse(SahneGrid.usesOwnView(item(WidgetType.EQUALIZER, 4, 2)))
        assertTrue(SahneGrid.usesOwnView(item(WidgetType.SPLIT_SCREEN, 4, 2)))
        assertFalse(SahneGrid.usesOwnView(item(WidgetType.TRUNK, 4, 2)))
        assertFalse(SahneGrid.usesOwnView(item(WidgetType.MEDIA, 4, 4)))
        assertFalse(SahneGrid.usesOwnView(GridItem(SahneGrid.CAR_ID, null, 0, 0, 8, 4)))
    }
}

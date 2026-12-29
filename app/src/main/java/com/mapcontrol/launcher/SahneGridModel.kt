package com.mapcontrol.launcher

/**
 * Ana ekran ızgara düzeninin modeli (saf, JVM'de sınanır). Orta alan (başlık ile klima alt çubuğu arası; alt çubuk ızgaraya
 * girmez) araç ekranına göre [GridSpec.cols] × [GridSpec.rows] hücredir ([GridSpecs]). Her öğe sol üst hücresi ([x], [y]) ve kapladığı hücre sayısıyla
 * ([w] × [h]) durur; öğeler üst üste binmez ve ızgaradan taşmaz. Araç sahnesi de bir öğedir ([type] null, [isCar]): taşınır,
 * boyutlanır, kaldırılıp seçiciden yeniden eklenebilir (en çok bir tane).
 */
data class GridItem(
    val id: String,
    /** Widget türü; null = 3D araç sahnesi. */
    val type: WidgetType?,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    /** Türe özel ayar (APP için "paketA+paketB"). */
    val extra: String? = null,
) {
    val isCar: Boolean get() = type == null
    val span: Span get() = Span(w, h)
    val right: Int get() = x + w
    val bottom: Int get() = y + h

    fun overlaps(o: GridItem): Boolean = x < o.right && o.x < right && y < o.bottom && o.y < bottom

    fun contains(col: Int, row: Int): Boolean = col in x until right && row in y until bottom

    fun at(x: Int, y: Int): GridItem = copy(x = x, y = y)
    fun sized(w: Int, h: Int): GridItem = copy(w = w, h = h)
}

/**
 * Bir araç ekranının ızgarası: boyut, aracın seçilebilen boyutları ve eski Sahne düzeninin ızgaradaki karşılığı ([SahneGrid.fromSahne]).
 */
data class GridSpec(
    /** Kayıtta ve testlerde ad. */
    val key: String,
    val cols: Int,
    val rows: Int,
    /** Sahne'nin dört panelli biçimi (Tiggo 8, dikey): telefon paneli ve yapılandırmaya bağlı türler buna göre ([SahneForm.available]). */
    val quad: Boolean,
    /** Aracın seçilebilen boyutları, alanı küçükten büyüğe (ekleme önce en küçüğü dener). */
    val carSpans: List<Span>,
    /** Varsayılan araç yeri ve boyu. */
    val car: GridItem,
    /** Sahne panel yuvalarının (0 sol/üst, 1 sağ, 2 sol alt, 3 sağ alt) ızgaradaki sol üstü; null = bu ekranda yeri yok. */
    val panels: List<Pair<Int, Int>?>,
    /** Sahne şeridinin satırı ve yuvaların sütun genişlikleri (soldan, [stripX] sütunundan başlayarak). */
    val stripY: Int,
    val stripWidths: List<Int>,
    val stripX: Int = 0,
)

object GridSpecs {
    private fun car(x: Int, y: Int, w: Int, h: Int) = GridItem(SahneGrid.CAR_ID, null, x, y, w, h)

    /**
     * Tiggo 7 (1920×720): 16 sütun (panel 4, araç 8) × 6 satır (panel 4, alt sıra 2). Bugünkü Sahne: medya | araç 8×4 | yolculuk,
     * şerit altta ([4, 2, 2, 2, 2, 4]).
     */
    val TIGGO7 = GridSpec(
        key = "tiggo7", cols = 16, rows = 6, quad = false,
        carSpans = listOf(Span(6, 4), Span(8, 4), Span(8, 6), Span(10, 6), Span(12, 6)),
        car = car(4, 0, 8, 4),
        panels = listOf(0 to 0, 12 to 0),
        stripY = 4, stripWidths = listOf(4, 2, 2, 2, 2, 4),
    )

    /**
     * Tiggo 8 (2560×1440, ~1920×1080 dp): 16 sütun × 10 satır. Bugünkü dört panelli Sahne: solda medya üstte, navigasyon altta;
     * sağda yolculuk üstte, telefon altta; ortada araç 8×8; şerit altta tam genişlik.
     */
    val TIGGO8 = GridSpec(
        key = "tiggo8", cols = 16, rows = 10, quad = true,
        carSpans = listOf(Span(6, 4), Span(8, 6), Span(8, 8), Span(10, 8), Span(12, 8), Span(12, 10)),
        car = car(4, 0, 8, 8),
        panels = listOf(0 to 0, 12 to 0, 0 to 4, 12 to 4),
        stripY = 8, stripWidths = listOf(4, 2, 2, 2, 2, 4),
    )

    /**
     * Dikey ekran (Jaecoo, 1440×1920, ~1273×1700 dp): 12 sütun × 14 satır, hücreler kareye yakın. Araç üstte tam genişlik
     * 12×8; altında üç panel yan yana (medya, navigasyon, yolculuk); en altta altı şerit öğesi 2×2. Dördüncü panelin (telefon)
     * yeri yok: telefon medya kartının arka yüzündedir (Tiggo 7'deki gibi), istenirse seçiciden eklenir.
     */
    val PORTRAIT = GridSpec(
        key = "portrait", cols = 12, rows = 14, quad = true,
        carSpans = listOf(Span(6, 6), Span(8, 6), Span(12, 6), Span(8, 8), Span(12, 8), Span(12, 10)),
        car = car(0, 0, 12, 8),
        panels = listOf(0 to 8, 8 to 8, 4 to 8, null),
        stripY = 12, stripWidths = listOf(2, 2, 2, 2, 2, 2),
    )

    fun forVehicle(vehicle: VehicleProfile): GridSpec = when (vehicle) {
        VehicleProfile.TIGGO7 -> TIGGO7
        VehicleProfile.TIGGO8 -> TIGGO8
        VehicleProfile.PORTRAIT -> PORTRAIT
    }
}

/** Izgara düzeni: ekranın ızgarası ve öğeler (çizim sırası listedeki sıradır; araç en çok bir kez, kaldırılmışsa hiç). */
data class GridLayout(val spec: GridSpec, val items: List<GridItem>) {
    val cols: Int get() = spec.cols
    val rows: Int get() = spec.rows

    val car: GridItem? get() = items.firstOrNull { it.isCar }

    fun item(id: String): GridItem? = items.firstOrNull { it.id == id }

    fun itemAt(col: Int, row: Int): GridItem? = items.firstOrNull { it.contains(col, row) }

    fun types(): Set<WidgetType> = items.mapNotNull { it.type }.toSet()

    fun inBounds(i: GridItem): Boolean = i.x >= 0 && i.y >= 0 && i.right <= cols && i.bottom <= rows

    /** [candidate] ızgaraya sığıyor ve [ignore] kimlikleri dışında kimseyle çakışmıyor mu. */
    fun fits(candidate: GridItem, ignore: Set<String> = setOf(candidate.id)): Boolean =
        inBounds(candidate) && items.none { it.id !in ignore && it.overlaps(candidate) }
}

object SahneGrid {
    const val CAR_ID = "car"
    private const val CAR_KEY = "car"

    private val SMALL = Span(2, 2)
    private val WIDE = Span(4, 2)
    private val LARGE = Span(4, 4)

    /**
     * Bu araç ekranında ızgaraya konabilen türler, seçicideki sırayla: önce büyük paneller, sonra küçük kontroller. Sahne'nin
     * iki seçkisinin birleşimi; bu ekranda gösterilemeyenler ([SahneForm.available]; Tiggo 7'de telefon paneli yok) yok.
     */
    fun offered(spec: GridSpec = GridSpecs.TIGGO7): List<WidgetType> =
        (SahneForm.PANEL_TYPES + SahneForm.STRIP_TYPES).distinct().filter { available(spec, it) }

    private fun available(spec: GridSpec, type: WidgetType) = SahneForm.available(type, spec.quad)

    /**
     * Türün ızgaradaki boyutları (küçükten büyüğe). Yalnız-panel türler (medya, yolculuk, navigasyon, telefon) kartın
     * desteklediği biçimlere ([CardFormSupport]) göre 4×2 / 4×4 / 4×6 sunar; kayıt yoksa yalnız 4×4 (tasarımları panel boyuna
     * göre çizildi, biçime duyarlı olmayan kart 4×2'de okunmaz kadar küçülür). Küçük kontroller 2×2 ve 4×2 (geniş şerit
     * öğesi). Tüketim hem şerit hem panel biçimine sahip: üç boy da.
     */
    fun spansFor(type: WidgetType): List<Span> = spansFor(type, CardFormSupport.forms(type))

    /** [spansFor]'un saf çekirdeği: [forms] türün desteklediği biçimler (sınamada kayıttan bağımsız denenir). */
    fun spansFor(type: WidgetType, forms: Set<CardForm>): List<Span> {
        val panel = SahneForm.fitsPanel(type)
        val strip = SahneForm.fitsStrip(type)
        return when {
            // Kendi görünümünü çizen küçük kontroller: tasarımı olan boylar ([OwnViewTiles]).
            !panel && strip && OwnViewTiles.has(type) -> OwnViewTiles.spans(type)
            panel && strip -> listOf(SMALL, WIDE, LARGE)
            panel -> CardForm.values().filter { it in forms || it == CardForm.STANDARD }.map { CardForms.spanOf(it) }
            // Uygulama kısayolu büyüdükçe daha çok uygulama gösterir ([appCount]); 4×4'te iki sıra.
            type == WidgetType.APP -> listOf(SMALL, WIDE, LARGE)
            strip -> listOf(SMALL, WIDE)
            else -> emptyList()
        }
    }

    /** Uygulama kısayolunun bu boyda gösterdiği uygulama sayısı: 2×2 → 2, 4×2 → 4, 4×4 → 8. */
    fun appCount(span: Span): Int = appColumns(span) * appRows(span)

    /** Uygulama kısayolunda bir sıradaki uygulama sayısı (2 sütunluk boyda 2, 4 sütunlukta 4). */
    fun appColumns(span: Span): Int = if (span.w >= 4) 4 else 2

    /** Uygulama kısayolundaki sıra sayısı (4 satırlık boyda 2). */
    fun appRows(span: Span): Int = if (span.h >= 4) 2 else 1

    fun spansFor(item: GridItem, spec: GridSpec): List<Span> = item.type?.let { spansFor(it) } ?: spec.carSpans

    /** Öğe widget'ın kendi görünümüyle mi çizilir (şerit öğesi değil; [OwnViewTiles]). */
    fun usesOwnView(item: GridItem): Boolean = item.type != null && OwnViewTiles.usesOwnView(item.type, item.span)

    /**
     * Öğe büyük panel biçiminde mi çizilir; değilse şerit öğesi biçiminde. Türün panel biçimi olmalı ve 4+ satır ya da
     * (2+ satır ve tür [CardForm.COMPACT] destekliyor, [CardFormSupport]) olmalı.
     */
    fun isPanelForm(item: GridItem): Boolean = item.type != null && isPanelForm(item, CardFormSupport.forms(item.type))

    /** [isPanelForm]'un saf çekirdeği ([forms]: türün desteklediği biçimler). */
    fun isPanelForm(item: GridItem, forms: Set<CardForm>): Boolean {
        val type = item.type ?: return false
        if (!SahneForm.fitsPanel(type)) return false
        return item.h >= 4 || (item.h >= 2 && CardForm.COMPACT in forms)
    }

    /** Yeni panel öğesinin varsayılan boyu: STANDARD (4×4) sunuluyorsa o. */
    private fun defaultPanelSpan(type: WidgetType): Span? = spansFor(type).let { it.firstOrNull { s -> s == LARGE } ?: it.lastOrNull() }

    // --- Düzenleme işlemleri (geçersizse null: çağıran öğeyi yerine geri koyar) ---

    /**
     * [id] öğesini sol üstü ([x], [y]) olacak şekilde taşır. Hedef boşsa taşınır; tek bir öğeyle çakışıyorsa ve o öğe taşınan
     * öğenin boşalttığı yere (aynı sol üst) sığıyorsa ikisi yer değiştirir. Diğer durumlar null.
     */
    fun move(layout: GridLayout, id: String, x: Int, y: Int): GridLayout? {
        val src = layout.item(id) ?: return null
        if (src.x == x && src.y == y) return null
        val moved = src.at(x, y)
        if (!layout.inBounds(moved)) return null
        val hits = layout.items.filter { it.id != id && it.overlaps(moved) }
        if (hits.isEmpty()) return replace(layout, moved)
        if (hits.size != 1) return null
        val other = hits[0]
        // Yer değiştirme: diğer öğe taşınanın eski sol üstüne gider (boyu aynı kalır).
        val swapped = other.at(src.x, src.y)
        if (!layout.inBounds(swapped)) return null
        val rest = layout.items.filter { it.id != id && it.id != other.id }
        if (swapped.overlaps(moved) || rest.any { it.overlaps(moved) || it.overlaps(swapped) }) return null
        return replace(replace(layout, moved), swapped)
    }

    /** [id] öğesini [span] boyuna getirir (sol üst sabit). Boy öğeye izinli olmalı, ızgaraya sığmalı ve çakışmamalı. */
    fun resize(layout: GridLayout, id: String, span: Span): GridLayout? {
        val src = layout.item(id) ?: return null
        if (src.span == span || span !in spansFor(src, layout.spec)) return null
        val sized = src.sized(span.w, span.h)
        return if (layout.fits(sized)) replace(layout, sized) else null
    }

    /**
     * Sürüklenen köşeye göre boy seçimi: izinli boylardan, istenen ([wantW] × [wantH] hücre, kesirli) ölçüye en yakın olan ve
     * sığan. Hiçbiri sığmazsa mevcut boy.
     */
    fun nearestSpan(layout: GridLayout, id: String, wantW: Float, wantH: Float): Span {
        val src = layout.item(id) ?: return Span(0, 0)
        return spansFor(src, layout.spec)
            .filter { it == src.span || layout.fits(src.sized(it.w, it.h)) }
            .minByOrNull { (it.w - wantW) * (it.w - wantW) + (it.h - wantH) * (it.h - wantH) } ?: src.span
    }

    fun remove(layout: GridLayout, id: String): GridLayout {
        if (layout.item(id) == null) return layout
        return layout.copy(items = layout.items.filter { it.id != id })
    }

    /**
     * Kaldırılmış aracı geri ekler: ([col], [row]) hücresini kapsayan ilk sığan yerde, küçükten büyüğe ilk sığan boyla
     * ([GridSpec.carSpans]). Araç zaten varsa ya da hiçbir boy sığmıyorsa null.
     */
    fun addCar(layout: GridLayout, col: Int, row: Int): GridLayout? {
        if (layout.car != null) return null
        val spot = layout.spec.carSpans.firstNotNullOfOrNull { s -> placeAt(layout, GridItem(CAR_ID, null, 0, 0, s.w, s.h), col, row) }
            ?: return null
        // Araç listenin başında: çizimde widget'ların altında kalır.
        return layout.copy(items = listOf(spot) + layout.items)
    }

    /** [id] öğesinin yerine araç: öğe kalkar, araç onun sol üstünü kapsayan ilk sığan yere ([addCar]). */
    fun changeToCar(layout: GridLayout, id: String): GridLayout? {
        val src = layout.item(id) ?: return null
        if (src.isCar) return null
        return addCar(remove(layout, id), src.x, src.y)
    }

    /**
     * [type] türünü düzende ([col], [row]) hücresine denk gelen yere koyabilir mi (APP hariç her tür bir kez). Yer seçimi
     * [placeAt]: önce en küçük boy; dokunulan hücreyi içeren ve sığan ilk konum.
     */
    fun canAdd(layout: GridLayout, type: WidgetType): Boolean =
        available(layout.spec, type) && spansFor(type).isNotEmpty() &&
            (type == WidgetType.APP || type !in layout.types())

    /**
     * Yeni öğe: [type], dokunulan ([col], [row]) hücresini içeren ve sığan ilk konumda, türün en küçük boyuyla (sığmazsa
     * sonraki boylar). Yer yoksa null.
     */
    fun add(layout: GridLayout, type: WidgetType, col: Int, row: Int, extra: String? = null): GridLayout? {
        if (!canAdd(layout, type)) return null
        val id = newId(layout, type)
        val spot = spansFor(type).firstNotNullOfOrNull { s -> placeAt(layout, GridItem(id, type, 0, 0, s.w, s.h, extra), col, row) }
            ?: return null
        return layout.copy(items = layout.items + spot)
    }

    /**
     * [item]'ı ([col], [row]) hücresini kapsayacak bir konuma yerleştirir: hücre sol üst köşeye en yakın olan adaylar önce
     * (dokunulan yer öğenin sol üstü olur, sığmıyorsa sola/yukarı kayar). Sığan yoksa null.
     */
    fun placeAt(layout: GridLayout, item: GridItem, col: Int, row: Int): GridItem? {
        val candidates = ArrayList<GridItem>()
        for (dy in 0 until item.h) for (dx in 0 until item.w) candidates += item.at(col - dx, row - dy)
        return candidates.firstOrNull { layout.fits(it) }
    }

    /**
     * Öğenin türünü değiştirir (yer aynı). Mevcut boy yeni türe izinliyse o; değilse aynı sol üstten başlayıp sığan izinli
     * boylardan mevcut alana en yakın olanı. Sığmazsa ya da tür başka bir öğede varsa (APP hariç) null.
     */
    fun change(layout: GridLayout, id: String, type: WidgetType, extra: String? = null): GridLayout? {
        val src = layout.item(id) ?: return null
        if (src.isCar || src.type == type) return null
        if (!available(layout.spec, type)) return null
        if (type != WidgetType.APP && layout.items.any { it.id != id && it.type == type }) return null
        val area = src.w * src.h
        val span = spansFor(type).filter { layout.fits(src.sized(it.w, it.h)) }
            .minByOrNull { if (it == src.span) -1 else Math.abs(it.w * it.h - area) } ?: return null
        val cleared = layout.copy(items = layout.items.filter { it.id != id })
        val next = GridItem(newId(cleared, type), type, src.x, src.y, span.w, span.h, extra)
        return layout.copy(items = layout.items.map { if (it.id == id) next else it })
    }

    private fun replace(layout: GridLayout, item: GridItem): GridLayout =
        layout.copy(items = layout.items.map { if (it.id == item.id) item else it })

    /** Yeni kimlik: tür anahtarı, gerekirse sıra eki (APP birden çok olabilir). */
    fun newId(layout: GridLayout, type: WidgetType): String {
        val used = layout.items.map { it.id }.toSet()
        if (type.key !in used) return type.key
        var i = 2
        while ("${type.key}_$i" in used) i++
        return "${type.key}_$i"
    }

    /** Boş hücre var mı (düzenlemede "+" ipucu ve ekleme için). */
    fun isFree(layout: GridLayout, col: Int, row: Int): Boolean = layout.itemAt(col, row) == null

    // --- Eski Sahne düzeninden geçiş ---

    /**
     * Sahne kaydının ([SahneLayout]) bu ekrandaki ızgara karşılığı, ekranda aynı görünsün diye ([GridSpec]): araç varsayılan
     * yerinde, panel yuvaları [GridSpec.panels]'teki yerlerinde 4×4 (yeri olmayan yuva düşer), şerit [GridSpec.stripY]
     * satırında soldan sağa [GridSpec.stripWidths] genişliklerle (tür o genişliği desteklemiyorsa 2×2, kalan boşluk boş).
     * Boş yuva boş kalır.
     */
    fun fromSahne(sahne: SahneLayout, spec: GridSpec = GridSpecs.TIGGO7): GridLayout {
        val items = ArrayList<GridItem>()
        items += spec.car
        val slots = listOf(sahne.left, sahne.right, sahne.leftLower, sahne.rightLower)
        slots.forEachIndexed { i, slot ->
            val s = slot ?: return@forEachIndexed
            val (x, y) = spec.panels.getOrNull(i) ?: return@forEachIndexed
            val span = defaultPanelSpan(s.type) ?: return@forEachIndexed
            items += GridItem(s.id, s.type, x, y, span.w, span.h, s.extra)
        }
        var x = spec.stripX
        sahne.strip.take(spec.stripWidths.size).forEachIndexed { i, s ->
            val want = spec.stripWidths[i]
            if (s != null) {
                val spans = spansFor(s.type)
                val span = spans.firstOrNull { it.w == want && it.h == 2 } ?: spans.firstOrNull { it.h == 2 }
                if (span != null) items += GridItem(s.id, s.type, x, spec.stripY, span.w, span.h, s.extra)
            }
            x += want
        }
        return sanitize(GridLayout(spec, items))
    }

    /**
     * Okunan düzeni temizler: bilinmeyen boyut/taşma, izinsiz boy, bu araçta gösterilemeyen tür, yinelenen kimlik, ikinci
     * araç ve tekil türün ikincisi atılır; çakışan öğelerden önce gelen kalır (araç önce: yerini korur). Araç yoksa eklenmez
     * (kullanıcı kaldırmış olabilir).
     */
    fun sanitize(layout: GridLayout): GridLayout {
        val kept = ArrayList<GridItem>()
        val ids = HashSet<String>()
        val types = HashSet<WidgetType>()
        val spec = layout.spec
        val grid = GridLayout(spec, emptyList())
        val ordered = layout.items.sortedBy { if (it.isCar) 0 else 1 }
        for (item in ordered) {
            if (!grid.inBounds(item) || item.span !in spansFor(item, spec)) continue
            if (item.isCar && kept.any { it.isCar }) continue
            val t = item.type
            if (t != null && (!available(spec, t) || (t != WidgetType.APP && t in types))) continue
            if (item.id in ids || kept.any { it.overlaps(item) }) continue
            ids += item.id
            kept += item
            if (t != null) types += t
        }
        return GridLayout(spec, kept)
    }

    /**
     * Bu araçta artık gösterilemeyen tür ([SahneForm.available] false; örn. yapılandırma "direksiyon ısıtma yok" dedi)
     * düzenden çıkar; yer boş kalır.
     */
    fun dropUnavailable(layout: GridLayout): GridLayout =
        layout.copy(items = layout.items.filter { it.type == null || available(layout.spec, it.type) })

    // --- Kayıt biçimi ---
    // "g1|<sütun>x<satır>|<öğe>;<öğe>;..." ; öğe: "tür~kimlik~x~y~w~h~ek" (araç türü "car"). Paket adları ve kimlikler ayraç
    // içermez (yalnızca harf, rakam, '.', '_'). Saf metin, JVM'de sınanır.

    private const val VERSION = "g1"

    fun encode(layout: GridLayout): String {
        fun item(i: GridItem) = listOf(i.type?.key ?: CAR_KEY, i.id, i.x, i.y, i.w, i.h, i.extra ?: "").joinToString("~")
        return listOf(VERSION, "${layout.cols}x${layout.rows}", layout.items.joinToString(";") { item(it) }).joinToString("|")
    }

    /**
     * Çözülemeyen kayıt ya da farklı ızgara boyutu null (çağıran eski Sahne kaydından ya da varsayılandan kurar). Bilinmeyen
     * tür yalnız o öğeyi düşürür; sonra [sanitize].
     */
    fun decode(raw: String?, spec: GridSpec = GridSpecs.TIGGO7): GridLayout? {
        if (raw.isNullOrEmpty()) return null
        val parts = raw.split("|")
        if (parts.size != 3 || parts[0] != VERSION || parts[1] != "${spec.cols}x${spec.rows}") return null
        val items = if (parts[2].isEmpty()) emptyList() else parts[2].split(";").mapNotNull { s ->
            val f = s.split("~")
            if (f.size < 6) return@mapNotNull null
            val type = if (f[0] == CAR_KEY) null else WidgetType.fromKey(f[0]) ?: return@mapNotNull null
            val nums = f.subList(2, 6).map { it.toIntOrNull() ?: return@mapNotNull null }
            val id = if (type == null) CAR_ID else f[1].ifEmpty { type.key }
            GridItem(id, type, nums[0], nums[1], nums[2], nums[3], f.getOrNull(6)?.ifEmpty { null })
        }
        return sanitize(GridLayout(spec, items))
    }
}

/**
 * Izgara düzeninin deposu: Sahne ile aynı profil ve araç ekranı dosyasında ([SahneStore.prefsName]), Park ve Sürüş için ayrı anahtar. Izgara kaydı yoksa
 * o modun Sahne kaydı ([SahneStore.load], kendi geçişleriyle) bir kez ızgaraya çevrilir; Sahne kaydına dokunulmaz.
 */
class SahneGridStore(context: android.content.Context, private val mode: LayoutMode) {
    private val sahne = SahneStore(context, mode)
    private val prefs = context.applicationContext.getSharedPreferences(
        SahneStore.prefsName(Profiles.current(context), sahne.vehicle), android.content.Context.MODE_PRIVATE)
    private val key = key(mode)

    /** Bu araç ekranının ızgarası. */
    val spec: GridSpec = GridSpecs.forVehicle(sahne.vehicle)

    fun load(): GridLayout {
        val decoded = SahneGrid.decode(prefs.getString(key, null), spec)
        if (decoded != null) return SahneGrid.dropUnavailable(decoded)
        val migrated = SahneGrid.fromSahne(sahne.load(), spec)
        save(migrated)
        return migrated
    }

    fun save(layout: GridLayout) = prefs.edit().putString(key, SahneGrid.encode(layout)).apply()

    /** İlk kurulum / sıfırlama: Sahne varsayılanının ızgara karşılığı. */
    fun defaults(): GridLayout {
        val d = sahne.defaults()
        return SahneGrid.fromSahne(if (spec.quad) SahneSlots.forTiggo8(d) else SahneSlots.forTiggo7(d), spec)
    }

    /** Sıfırlama: varsayılan yazılır (kayıt silinseydi bir sonraki yükleme eski Sahne kaydından geçerdi). */
    fun reset(): GridLayout = defaults().also { save(it) }

    companion object {
        const val PARK = "sahne_grid_park_v1"
        const val DRIVE = "sahne_grid_drive_v1"

        fun key(mode: LayoutMode): String = if (mode == LayoutMode.DRIVE) DRIVE else PARK

        /**
         * Izgara düzeni bu araç ekranında mı: üç ekranda da ([GridSpecs]). Klasik Sahne yerleşimi [SahneScreen]'de yedek olarak
         * duruyor; bir ekranı geri almak için burada false döndürmek yeter.
         */
        @Suppress("UNUSED_PARAMETER")
        fun enabledFor(vehicle: VehicleProfile): Boolean = true
    }
}

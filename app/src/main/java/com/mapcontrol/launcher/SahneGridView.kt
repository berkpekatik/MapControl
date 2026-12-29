package com.mapcontrol.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.mapcontrol.R
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Ana ekran ızgara düzeni ([SahneGrid]): orta alan (klima alt çubuğu hariç) araç ekranına göre [GridSpec] hücre; araç
 * sahnesi ve widget'lar hücrelere oturur. [SahneScreen] bu araçta yan panelleri ve şeridi kurmaz, yerine bunu koyar.
 *
 * Düzenleme modunda üstte tek bir örtü ([EditLayer]) tüm dokunuşları alır:
 *  - öğeyi sürükle → hücreye oturur; boş yere taşınır, tek bir öğenin üstüne bırakılırsa yer değiştirir, olmuyorsa geri döner;
 *  - sağ alt köşedeki tutamağı sürükle → izinli boylar (2×2 / 4×2 / 4×4; araçta 6×4 … 12×6) arasında en yakın sığan boy;
 *  - sol üstteki × → kaldır (araç da: seçicide "3D araç" ile geri gelir); öğeye dokun → tür değiştir; boş hücreye dokun → ekle.
 * Değişiklikler hemen etkin modun ([LayoutMode]) deposuna ([SahneGridStore]) yazılır.
 */
@SuppressLint("ViewConstructor")
internal class SahneGridView(
    private val activity: Activity,
    /** Araç sahnesi: [SahneScreen]'in; yaşam döngüsünü o yönetir ([onCarShown]), burada yalnız yerleştirilir. */
    private val stage: SahneStage,
    private val onSheet: (Dialog?) -> Unit,
    private val canEdit: () -> Boolean,
) : ViewGroup(activity) {

    /** Araç ızgaraya geldi ya da kalktı: [SahneScreen] sahneyi çalıştırır/durdurur (kaldırılmış araç boşuna çizilmesin). */
    var onCarShown: ((Boolean) -> Unit)? = null

    /** Araç sahnesi ızgarada mı. */
    val hasCar: Boolean get() = model.car != null

    private val parkStore = SahneGridStore(activity, LayoutMode.PARK)
    private val driveStore = SahneGridStore(activity, LayoutMode.DRIVE)
    private var mode = LayoutMode.PARK
    private val store get() = if (mode == LayoutMode.DRIVE) driveStore else parkStore
    private var model: GridLayout = parkStore.load()

    /** Ekrandaki öğe: görünümü ve çalışan widget'ları (araçta boş; sahneyi [SahneScreen] çalıştırır). */
    private class Hosted(val item: GridItem, val view: View, val widgets: List<LauncherWidget>) {
        /** Son ölçülen boy (px, "GxY") ve son günlüğe yazılan; yalnız değişince günlük ([logSizes]). */
        var lastSize: String? = null
        /** Widget'a en son bildirilen biçim ([FormAware.applyForm]); null = henüz bildirilmedi. */
        var form: CardForm? = null
        /** [FormAware.applyForm]'a gerçekten iletilen son biçim. */
        var applied: CardForm? = null

        fun carryFrom(o: Hosted): Hosted { lastSize = o.lastSize; form = o.form; applied = o.applied; return this }
    }

    private val hosted = LinkedHashMap<String, Hosted>()
    private val editLayer = EditLayer()

    /** Widget'lar çalışıyor mu (ekran görünür ve spor kapalı; [SahneScreen] bildirir). */
    private var running = false

    var editMode = false
        set(value) {
            if (field == value) return
            field = value
            editLayer.cancelGesture()
            editLayer.visibility = if (value) View.VISIBLE else View.GONE
        }

    init {
        clipChildren = false
        clipToPadding = false
        addView(editLayer)
        editLayer.visibility = View.GONE
        // Örtü her zaman en üstte (sürüklenen öğe de yükseltildiğinde).
        editLayer.translationZ = context.dpF(EDIT_Z_DP)
        rebuildAll()
    }

    // --- Yaşam döngüsü ---

    fun setRunning(on: Boolean) {
        if (on == running) return
        running = on
        hosted.values.forEach { h -> h.widgets.forEach { if (on) it.onVisible() else it.onHidden() } }
    }

    fun release() {
        hosted.keys.toList().forEach { drop(it) }
    }

    fun setMode(to: LayoutMode) {
        if (to == mode) return
        mode = to
        model = store.load()
        rebuildAll()
    }

    fun resetToDefaults() {
        model = store.reset()
        rebuildAll()
    }

    /** Karşılama için araç dışındaki öğelerin görünümleri. */
    fun itemViews(): List<View> = hosted.values.filter { !it.item.isCar }.map { it.view }

    // --- Alt çubuk telefon düğmesi ---

    fun hasPanel(type: WidgetType): Boolean = panelOf(type) != null

    private fun panelOf(type: WidgetType): Hosted? = hosted.values.firstOrNull { h ->
        (h.item.type == type && SahneGrid.isPanelForm(h.item)) ||
            (type == WidgetType.PHONE && (h.widgets.firstOrNull() as? MediaPhoneFlip)?.face == CardFace.PHONE)
    }

    fun flashPanel(type: WidgetType) {
        val h = panelOf(type) ?: return
        if ((h.widgets.firstOrNull() as? MediaPhoneFlip)?.moving == true) return
        val v = h.view
        v.animate().cancel()
        v.animate().scaleX(0.97f).scaleY(0.97f).setDuration(FLASH_MS).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(FLASH_MS).start()
        }.start()
    }

    // --- Öğeleri kurma ---

    private fun rebuildAll() {
        hosted.keys.toList().forEach { drop(it) }
        model.items.forEach { host(it) }
        requestLayout()
        editLayer.invalidate()
    }

    private fun host(item: GridItem) {
        val h = create(item)
        // Araç en alta (widget'lar ve sürüklenen öğe üstünde kalsın), diğerleri örtünün hemen altına.
        if (h.view === stage) addView(stage, 0) else addView(h.view, childCount - 1)
        hosted[item.id] = h
        if (running) h.widgets.forEach { it.onVisible() }
        if (h.view === stage) onCarShown?.invoke(true)
    }

    private fun drop(id: String) {
        val h = hosted.remove(id) ?: return
        h.view.animate().cancel()
        h.view.translationX = 0f
        h.view.translationY = 0f
        h.view.translationZ = 0f
        if (h.view === stage) {
            removeView(stage)
            onCarShown?.invoke(false)
            return
        }
        h.widgets.forEach { w ->
            if (running) w.onHidden()
            w.release()
        }
        removeView(h.view)
    }

    /**
     * Öğenin görünümü: araç sahnesinin kendisi; büyük panel biçimi (4 satır, [SahneGrid.isPanelForm]) Sahne paneliyle aynı
     * cam panel ve içerik (378 dp tasarım boyuna göre gerekirse küçültülür); diğerleri cam zeminde şerit öğesi.
     */
    private fun create(item: GridItem): Hosted {
        val type = item.type ?: return Hosted(item, stage, emptyList())
        val slot = SahneSlot(item.id, type, item.extra)
        val panel = GlassPanel(activity, glow = false)
        if (SahneGrid.isPanelForm(item)) {
            // Düzende ayrı telefon paneli varsa (Tiggo 8, dikey) medya kartı telefon sayfasını sunmaz.
            val w = SahnePanelFactory.create(activity, slot, calm = mode == LayoutMode.DRIVE, phonePanel = hasPhonePanel(model))
            val flip = w as? MediaPhoneFlip
            // Medya ışıması yalnız kartın medya yüzünde (telefon yüzü sakin cam).
            flip?.onFaceShown = { face -> panel.setGlow(face == CardFace.MEDIA) }
            panel.setGlow(type == WidgetType.MEDIA && flip?.face != CardFace.PHONE)
            panel.naturalHeightDp = CardForms.STANDARD_NATURAL_H_DP
            panel.host(w.view, SahnePanelFactory.panelPaddingDp(type), SahneArt.panelBackground(activity, type))
            return Hosted(item, panel, listOf(w))
        }
        if (SahneGrid.usesOwnView(item)) {
            // Küçük kontrolün kendi geniş/büyük tasarımı ([OwnViewTiles]): kutucuk kendi kart zeminini bırakır, cam panel görünür.
            val w = WidgetFactory.create(activity, PlacedWidget(item.id, type, item.span, item.extra))
            w.applySpan(item.span)
            panel.host(w.view, SahnePanelFactory.panelPaddingDp(type))
            // Uzun basış şerit öğesindekiyle aynı yere gider ([StripSource.stripLongPress]; ör. MapControl ayar sekmesi). Hem kart
            // görünümüne hem cam panele bağlanır: tıklanabilir kök dokunuşu kendisi alır, boş kenarlar paneli tetikler.
            (w as? StripSource)?.let { src ->
                val long = View.OnLongClickListener { src.stripLongPress() }
                w.view.setOnLongClickListener(long)
                panel.setOnLongClickListener(long)
            }
            return Hosted(item, panel, listOf(w))
        }
        val (view, widgets) = if (type == WidgetType.APP) appItem(slot, item.span) else buildStripItem(activity, slot)
        panel.host(view, 0)
        return Hosted(item, panel, widgets)
    }

    /**
     * Uygulama kısayolu: boya göre [SahneGrid.appCount] uygulama, [SahneGrid.appColumns] sütunlu sıralarda. Her yuvanın
     * kimliği "<öğe>_a", "_b", … (şeritteki iki yuvayla aynı: seçimler korunur, [AppShortcutTile] kendi tercihinde tutar).
     * Seçilmemiş yuvanın varsayılanı öğenin kayıtlı paketleri, sonra kurulu varsayılan uygulamalardan kullanılmayanlar.
     */
    private fun appItem(slot: SahneSlot, span: Span): Pair<View, List<LauncherWidget>> {
        val count = SahneGrid.appCount(span)
        val saved = slot.extra?.split(SahneSlots.APP_SEP)?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        val fill = DefaultApps.installedDefaults(activity, maxOf(DEFAULT_APP_SLOTS, count)).filter { it !in saved }
        val defaults = (saved + fill).distinct()
        val tiles = (0 until count).map { i ->
            AppShortcutTile(activity, defaults.getOrNull(i), slot.id + "_" + ('a' + i)).also { it.applySpan(Span(2, 2)) }
        }
        return AppPairStripView(activity, tiles, SahneGrid.appColumns(span)) to tiles
    }

    /** Düzende ayrı telefon paneli var mı (yalnız dört panelli ekranlarda konabilir). */
    private fun hasPhonePanel(l: GridLayout): Boolean = l.items.any { it.type == WidgetType.PHONE }

    /**
     * Yeni düzeni uygular: kalkan öğeler bırakılır, türü/ayarı ya da çizim biçimi (panel ↔ şerit) değişenler yeniden kurulur,
     * yalnız yeri/boyu değişenler aynı görünümle yeniden yerleşir (widget yeniden başlamaz).
     */
    private fun commit(next: GridLayout) {
        // Telefon paneli geldi ya da gitti: medya kartı telefon sayfasını sunup sunmayacağına göre yeniden kurulur.
        val phoneChanged = hasPhonePanel(model) != hasPhonePanel(next)
        model = next
        store.save(next)
        hosted.toList().forEach { (id, h) ->
            val n = next.item(id)
            when {
                n == null -> drop(id)
                n.type != h.item.type || n.extra != h.item.extra || SahneGrid.isPanelForm(n) != SahneGrid.isPanelForm(h.item) ||
                    // Şerit öğesi ↔ kendi görünümü (2×2 ↔ 4+ sütun).
                    SahneGrid.usesOwnView(n) != SahneGrid.usesOwnView(h.item) ||
                    // Uygulama kısayolu boyu değişince uygulama sayısı değişir.
                    (n.type == WidgetType.APP && SahneGrid.appCount(n.span) != SahneGrid.appCount(h.item.span)) ||
                    (phoneChanged && n.type == WidgetType.MEDIA) -> drop(id)
                else -> {
                    // Kendi görünümünde boy değişimi (4×2 ↔ 4×4): widget yeniden kurulmaz, yalnız biçimini değiştirir.
                    if (SahneGrid.usesOwnView(n) && n.span != h.item.span) (h.widgets.firstOrNull() as? SizedWidget)?.applySpan(n.span)
                    hosted[id] = Hosted(n, h.view, h.widgets).carryFrom(h)
                }
            }
        }
        next.items.forEach { if (it.id !in hosted) host(it) }
        requestLayout()
        editLayer.invalidate()
    }

    // --- Yerleşim ---

    private val gap get() = context.dpF(GAP_DP)
    private fun pitchX(w: Int = width): Float = (w + gap) / model.cols
    private fun pitchY(h: Int = height): Float = (h + gap) / model.rows

    /** Öğenin piksel dikdörtgeni (aralar hücrelerin arasında, dış kenarda boşluk yok). */
    private fun rectOf(i: GridItem, out: RectF, w: Int = width, h: Int = height): RectF {
        val px = pitchX(w)
        val py = pitchY(h)
        out.set(i.x * px, i.y * py, i.right * px - gap, i.bottom * py - gap)
        return out
    }

    private val tmp = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        hosted.values.forEach { hv ->
            rectOf(hv.item, tmp, w, h)
            val pw = tmp.right.roundToInt() - tmp.left.roundToInt()
            val ph = tmp.bottom.roundToInt() - tmp.top.roundToInt()
            syncForm(hv, pw, ph)
            hv.view.measure(exactly(pw), exactly(ph))
        }
        editLayer.measure(exactly(w), exactly(h))
    }

    /**
     * Panel biçimindeki kartın gerçek boyundan ([CardForms.of]) biçimi bulur: cam panelin tasarım yüksekliğini o biçiminkine
     * ayarlar (ölçmeden önce) ve widget [FormAware] ise biçim değişince bir kez [FormAware.applyForm] çağırır. Çağrı ölçüm
     * geçişinin dışında, ana iş parçacığında ([post]) yapılır; widget kendi yerleşimini isteyebilir.
     */
    private fun syncForm(hv: Hosted, wPx: Int, hPx: Int) {
        val panel = hv.view as? GlassPanel ?: return
        if (!SahneGrid.isPanelForm(hv.item)) return
        val type = hv.item.type ?: return
        val density = context.resources.displayMetrics.density
        var form = CardForms.of(wPx / density, hPx / density)
        if (!CardFormSupport.supports(type, form)) form = CardForm.STANDARD
        panel.naturalHeightDp = CardForms.naturalHeightDp(form)
        if (hv.form == form) return
        hv.form = form
        if (hv.widgets.none { it is FormAware }) return
        val id = hv.item.id
        post {
            // Bu arada kart bırakıldıysa atılır; yeniden kurulan öğede güncel kayıt ve biçim okunur, aynı biçim ikinci kez iletilmez.
            val cur = hosted[id]?.takeIf { it.widgets === hv.widgets } ?: return@post
            val now = cur.form ?: return@post
            if (cur.applied == now) return@post
            cur.applied = now
            cur.widgets.forEach { (it as? FormAware)?.applyForm(now) }
        }
    }

    /** Her kartın gerçek boyunu (dp) yalnız değişince günlüğe yazar: kart tasarımlarında boyut kararı için ölçüm. */
    private fun logSizes() {
        val density = context.resources.displayMetrics.density
        hosted.values.forEach { hv ->
            val pw = hv.view.width
            val ph = hv.view.height
            val sig = "${pw}x$ph"
            if (hv.lastSize == sig) return@forEach
            hv.lastSize = sig
            val wDp = pw / density
            val hDp = ph / density
            val form = CardForms.of(wDp, hDp)
            Log.i(
                "CardSize",
                "vehicle=${model.spec.key} type=${hv.item.type?.key ?: "car"} span=${hv.item.w}x${hv.item.h} " +
                    "dp=${wDp.roundToInt()}x${hDp.roundToInt()} form=$form",
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        hosted.values.forEach { hv ->
            rectOf(hv.item, tmp, r - l, b - t)
            hv.view.layout(tmp.left.roundToInt(), tmp.top.roundToInt(), tmp.right.roundToInt(), tmp.bottom.roundToInt())
        }
        editLayer.layout(0, 0, r - l, b - t)
        logSizes()
    }

    private fun exactly(px: Int) = MeasureSpec.makeMeasureSpec(maxOf(0, px), MeasureSpec.EXACTLY)

    // --- Seçici ---

    /**
     * Tür seçici: [target] null ise ([col], [row]) hücresine ekleme, değilse o öğenin türünü değiştirme. Konamayan türler
     * soluk, nedeni yazılı ("Zaten ekranda" / "Yer yok"). Dolu öğede başlıkta "Şu an: X" ve "Kaldır".
     */
    private fun openPicker(target: GridItem?, col: Int, row: Int) {
        if (!canEdit() || activity.isFinishing || activity.isDestroyed) return
        val title = if (target == null) R.string.launcher_sahne_add_here else R.string.launcher_sahne_change
        val current = target?.type
        val header: (LinearLayout.(Dialog) -> Unit)? = if (target == null || current == null) null else { dialog ->
            addView(text(context, LauncherTheme.LABEL_SP, LauncherTheme.TEXT_SECONDARY).apply {
                text = context.getString(R.string.launcher_sahne_in_slot, context.getString(current.label))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = context.dp(20)
            })
            addView(text(context, LauncherTheme.BODY_SP, LauncherTheme.TEXT, medium = true).apply {
                setText(R.string.launcher_edit_remove)
                gravity = Gravity.CENTER
                background = rounded(context, LauncherTheme.CONTROL, Sahne.CONTROL_RADIUS_DP)
                setPadding(context.dp(28), 0, context.dp(28), 0)
                isClickable = true
                setOnClickListener { dialog.dismiss(); commit(SahneGrid.remove(model, target.id)) }
                pressFeedback()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(LauncherTheme.TOUCH_MIN_DP)).apply {
                marginEnd = context.dp(16)
            })
        }
        val d = showLauncherSheet(activity, title, fullScreen = true, edgeToEdge = true, header = header) { dialog ->
            val grid = SahneScreen.PickerGridLayout(context)
            grid.addView(carTile(target, col, row) { dialog.dismiss() })
            SahneGrid.offered(model.spec).forEach { type -> grid.addView(pickerTile(type, target, col, row) { dialog.dismiss() }) }
            addView(android.widget.ScrollView(context).apply {
                isVerticalScrollBarEnabled = true
                overScrollMode = View.OVER_SCROLL_NEVER
                isFillViewport = true
                addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }, weightLp(1f, vertical = true))
        }
        d.setOnDismissListener { onSheet(null) }
        onSheet(d)
    }

    /** Seçicide 3D araç: kaldırılmışsa eklenebilir (boş hücreye ya da bir widget'ın yerine), ekrandaysa soluk. */
    private fun carTile(target: GridItem?, col: Int, row: Int, dismiss: () -> Unit): View {
        val next = when {
            model.car != null -> null
            target == null -> SahneGrid.addCar(model, col, row)
            else -> SahneGrid.changeToCar(model, target.id)
        }
        val sub = when {
            next != null -> ""
            model.car != null -> activity.getString(R.string.launcher_edit_on_screen)
            else -> activity.getString(R.string.launcher_grid_no_room)
        }
        return sahnePickerTile(activity, R.drawable.ic_sahne_car, R.string.launcher_grid_car, false, next != null, sub) {
            if (next == null) return@sahnePickerTile
            dismiss()
            commit(next)
        }
    }

    private fun pickerTile(type: WidgetType, target: GridItem?, col: Int, row: Int, dismiss: () -> Unit): View {
        val here = target?.type == type
        val extra = if (type == WidgetType.APP) SahneSlots.appExtra(DefaultApps.installedDefaults(activity, DEFAULT_APP_SLOTS)) else null
        val next = when {
            here -> null
            target == null -> SahneGrid.add(model, type, col, row, extra)
            else -> SahneGrid.change(model, target.id, type, extra)
        }
        val onScreen = type != WidgetType.APP && model.items.any { it.type == type && it.id != target?.id }
        val sub = when {
            here -> activity.getString(R.string.launcher_sahne_in_this_slot)
            next != null -> ""
            onScreen -> activity.getString(R.string.launcher_edit_on_screen)
            else -> activity.getString(R.string.launcher_grid_no_room)
        }
        return sahnePickerTile(activity, type, here, next != null, sub) {
            if (here) { dismiss(); return@sahnePickerTile }
            if (next == null) return@sahnePickerTile
            dismiss()
            commit(next)
        }
    }

    // --- Düzenleme örtüsü ---

    private enum class Gesture { NONE, PRESS_ITEM, PRESS_EMPTY, PRESS_REMOVE, PRESS_RESIZE, MOVE, RESIZE }

    /**
     * Düzenleme örtüsü: öğelerin çevresinde ince buz mavisi çerçeve, widget'larda hafif karartma ve ortada kalem; sol üstte
     * kaldır (×), sağ alt köşede boyut tutamağı. Boş hücrelerde sessiz nokta. Sürüklerken hedefin hayaleti çizilir (sığarsa
     * buz mavisi, sığmazsa uyarı rengi); yer değiştirecek öğenin hayaleti de.
     */
    private inner class EditLayer : View(activity) {
        private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dpF(1.5f) }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ghostStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dpF(2.5f) }
        private val ghostFill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        private val knob = Paint(Paint.ANTI_ALIAS_FLAG)
        private val knobRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = context.dpF(1.5f) }
        private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = context.dpF(2.5f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val pen: Drawable? = context.getDrawable(R.drawable.ic_sahne_pen)?.mutate()
        private val r = RectF()
        private val slop = ViewConfiguration.get(activity).scaledTouchSlop

        private var gesture = Gesture.NONE
        private var activeId: String? = null
        private var downX = 0f
        private var downY = 0f
        private var downCol = 0
        private var downRow = 0
        /** Sürükleme/boyutlamanın önizlemesi (geçerliyse yeni düzen) ve hedef dikdörtgen(ler). */
        private var preview: GridLayout? = null
        private var ghost: GridItem? = null

        init {
            isClickable = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        fun cancelGesture() {
            val id = activeId
            if (id != null) hosted[id]?.view?.let { settle(it) }
            gesture = Gesture.NONE
            activeId = null
            preview = null
            ghost = null
            invalidate()
        }

        private fun knobR() = context.dpF(KNOB_DP / 2f)
        private fun knobInset() = context.dpF(KNOB_INSET_DP)

        private fun removeCenter(rect: RectF): Pair<Float, Float> = rect.left + knobInset() + knobR() to rect.top + knobInset() + knobR()
        private fun resizeCenter(rect: RectF): Pair<Float, Float> = rect.right - knobInset() - knobR() to rect.bottom - knobInset() - knobR()

        private fun near(x: Float, y: Float, c: Pair<Float, Float>): Boolean = hypot(x - c.first, y - c.second) <= context.dpF(KNOB_HIT_DP)

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> onDown(e.x, e.y)
                MotionEvent.ACTION_MOVE -> onMove(e.x, e.y)
                MotionEvent.ACTION_UP -> onUp(e.x, e.y)
                MotionEvent.ACTION_CANCEL -> cancelGesture()
            }
            return true
        }

        private fun onDown(x: Float, y: Float) {
            cancelGesture()
            downX = x
            downY = y
            downCol = (x / pitchX()).toInt().coerceIn(0, model.cols - 1)
            downRow = (y / pitchY()).toInt().coerceIn(0, model.rows - 1)
            // Önce tutamaklar (öğenin içinde ama köşede), sonra öğe gövdesi, sonra boş hücre.
            for (item in model.items.asReversed()) {
                rectOf(item, r)
                if (near(x, y, removeCenter(r))) { start(Gesture.PRESS_REMOVE, item.id); return }
                if (near(x, y, resizeCenter(r))) { start(Gesture.PRESS_RESIZE, item.id); return }
            }
            val hit = model.items.asReversed().firstOrNull { rectOf(it, r).contains(x, y) }
            if (hit != null) start(Gesture.PRESS_ITEM, hit.id) else start(Gesture.PRESS_EMPTY, null)
        }

        private fun start(g: Gesture, id: String?) {
            gesture = g
            activeId = id
            invalidate()
        }

        private fun onMove(x: Float, y: Float) {
            val dx = x - downX
            val dy = y - downY
            val moved = hypot(dx, dy) > slop
            val id = activeId
            when (gesture) {
                Gesture.PRESS_ITEM -> if (moved && id != null) {
                    // Düzenleme yalnız araç dururken: sürüş başladıysa uyarı ve hareket yok.
                    if (!canEdit()) { cancelGesture(); return }
                    gesture = Gesture.MOVE
                    hosted[id]?.view?.translationZ = context.dpF(DRAG_Z_DP)
                }
                Gesture.PRESS_RESIZE -> if (moved) {
                    if (!canEdit()) { cancelGesture(); return }
                    gesture = Gesture.RESIZE
                }
                Gesture.PRESS_REMOVE, Gesture.PRESS_EMPTY -> if (moved) { gesture = Gesture.NONE; activeId = null }
                else -> {}
            }
            when (gesture) {
                Gesture.MOVE -> dragTo(id ?: return, dx, dy)
                Gesture.RESIZE -> resizeTo(id ?: return, dx, dy)
                else -> {}
            }
        }

        private fun dragTo(id: String, dx: Float, dy: Float) {
            val item = model.item(id) ?: return
            val v = hosted[id]?.view ?: return
            v.translationX = dx
            v.translationY = dy
            rectOf(item, r)
            val col = ((r.left + dx) / pitchX()).roundToInt().coerceIn(0, model.cols - item.w)
            val row = ((r.top + dy) / pitchY()).roundToInt().coerceIn(0, model.rows - item.h)
            // Kendi yerinin üstündeyken hayalet yok (bırakınca yerine döner; uyarı rengi yanıltır).
            ghost = if (col == item.x && row == item.y) null else item.at(col, row)
            preview = SahneGrid.move(model, id, col, row)
            invalidate()
        }

        private fun resizeTo(id: String, dx: Float, dy: Float) {
            val item = model.item(id) ?: return
            rectOf(item, r)
            val wantW = (r.width() + dx + gap) / pitchX()
            val wantH = (r.height() + dy + gap) / pitchY()
            val span = SahneGrid.nearestSpan(model, id, wantW, wantH)
            ghost = if (span == item.span) null else item.sized(span.w, span.h)
            preview = SahneGrid.resize(model, id, span)
            invalidate()
        }

        private fun onUp(x: Float, y: Float) {
            val id = activeId
            val g = gesture
            val next = preview
            gesture = Gesture.NONE
            activeId = null
            preview = null
            ghost = null
            when (g) {
                Gesture.MOVE -> if (id != null) drop(id, next)
                Gesture.RESIZE -> if (next != null && canEdit()) commit(next)
                Gesture.PRESS_REMOVE -> if (id != null && canEdit()) {
                    rectOf(model.item(id) ?: return, r)
                    if (near(x, y, removeCenter(r))) commit(SahneGrid.remove(model, id))
                }
                Gesture.PRESS_ITEM -> model.item(id ?: return)?.takeIf { !it.isCar }?.let { openPicker(it, downCol, downRow) }
                Gesture.PRESS_EMPTY -> openPicker(null, downCol, downRow)
                else -> {}
            }
            invalidate()
        }

        /**
         * Bırakma: geçerliyse yeni düzen uygulanır ve öğeler bıraktığı görsel yerden yeni hücrelerine kayar; değilse sürüklenen
         * öğe eski yerine döner.
         */
        private fun drop(id: String, next: GridLayout?) {
            val v = hosted[id]?.view ?: return
            if (next == null) { settle(v); return }
            // Kayma için eski görsel yerler (sürüklenen: parmağın bıraktığı yer).
            val before = model.items.associate { it.id to rectOf(it, RectF()) }
            val dragLeft = (before[id]?.left ?: 0f) + v.translationX
            val dragTop = (before[id]?.top ?: 0f) + v.translationY
            commit(next)
            next.items.forEach { n ->
                val old = before[n.id] ?: return@forEach
                val view = hosted[n.id]?.view ?: return@forEach
                rectOf(n, r)
                val fromX = if (n.id == id) dragLeft else old.left
                val fromY = if (n.id == id) dragTop else old.top
                if (fromX == r.left && fromY == r.top) return@forEach
                view.translationX = fromX - r.left
                view.translationY = fromY - r.top
                settle(view)
            }
        }

        private fun settle(v: View) {
            v.animate().cancel()
            v.animate().translationX(0f).translationY(0f).translationZ(0f).setDuration(SETTLE_MS).start()
        }

        override fun onDraw(canvas: Canvas) {
            val ice = Sahne.ICE
            frame.color = (ice and 0x00FFFFFF) or 0x8C000000.toInt()
            fill.color = (Sahne.GROUND and 0x00FFFFFF) or 0x73000000
            dot.color = (Sahne.INK_3 and 0x00FFFFFF) or 0x66000000
            // Boş hücreler: ortada sessiz nokta.
            val px = pitchX()
            val py = pitchY()
            val dr = context.dpF(2.5f)
            for (row in 0 until model.rows) for (col in 0 until model.cols) {
                if (model.itemAt(col, row) != null) continue
                canvas.drawCircle(col * px + (px - gap) / 2f, row * py + (py - gap) / 2f, dr, dot)
            }
            val radius = context.dpF(Sahne.PANEL_RADIUS_DP)
            val moving = if (gesture == Gesture.MOVE) activeId else null
            for (item in model.items) {
                rectOf(item, r)
                val v = hosted[item.id]?.view
                if (item.id == moving && v != null) r.offset(v.translationX, v.translationY)
                r.inset(context.dpF(1f), context.dpF(1f))
                if (!item.isCar) {
                    canvas.drawRoundRect(r, radius, radius, fill)
                    drawPen(canvas, r)
                }
                drawRemove(canvas, r)
                canvas.drawRoundRect(r, radius, radius, frame)
                drawResize(canvas, r)
            }
            drawGhosts(canvas, radius)
        }

        private fun drawGhosts(canvas: Canvas, radius: Float) {
            val g = ghost ?: return
            val ok = preview != null
            val tone = if (ok) Sahne.ICE else Sahne.WARN
            ghostStroke.color = tone
            ghostFill.color = (tone and 0x00FFFFFF) or 0x2E000000
            fun paint(i: GridItem) {
                rectOf(i, r)
                canvas.drawRoundRect(r, radius, radius, ghostFill)
                canvas.drawRoundRect(r, radius, radius, ghostStroke)
            }
            paint(g)
            // Yer değiştirecek öğe(ler): önizlemede yeri değişen diğerleri.
            preview?.items?.forEach { n ->
                if (n.id == g.id) return@forEach
                val old = model.item(n.id) ?: return@forEach
                if (old.x != n.x || old.y != n.y) paint(n)
            }
        }

        private fun drawPen(canvas: Canvas, rect: RectF) {
            val d = pen ?: return
            val s = context.dp(PEN_DP)
            val cx = rect.centerX().toInt()
            val cy = rect.centerY().toInt()
            d.setTint(Sahne.ICE)
            d.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
            d.draw(canvas)
        }

        private fun drawKnob(canvas: Canvas, c: Pair<Float, Float>) {
            knob.color = Sahne.GROUND
            knobRing.color = (Sahne.ICE and 0x00FFFFFF) or 0xB3000000.toInt()
            canvas.drawCircle(c.first, c.second, knobR(), knob)
            canvas.drawCircle(c.first, c.second, knobR(), knobRing)
        }

        private fun drawRemove(canvas: Canvas, rect: RectF) {
            val c = removeCenter(rect)
            drawKnob(canvas, c)
            mark.color = Sahne.INK
            val a = knobR() * 0.42f
            canvas.drawLine(c.first - a, c.second - a, c.first + a, c.second + a, mark)
            canvas.drawLine(c.first - a, c.second + a, c.first + a, c.second - a, mark)
        }

        /** Boy tutamağı: köşeye bakan iki kısa çizgi (sağ alt köşe işareti). */
        private fun drawResize(canvas: Canvas, rect: RectF) {
            val c = resizeCenter(rect)
            drawKnob(canvas, c)
            mark.color = Sahne.ICE
            val a = knobR() * 0.45f
            canvas.drawLine(c.first + a, c.second - a, c.first + a, c.second + a, mark)
            canvas.drawLine(c.first - a, c.second + a, c.first + a, c.second + a, mark)
            canvas.drawLine(c.first - a * 0.6f, c.second - a * 0.6f, c.first + a * 0.6f, c.second + a * 0.6f, mark)
        }
    }

    private companion object {
        /** Hücreler arası boşluk (Sahne'deki panel–sahne aralığı); [CardForms] boy tablosu bununla hesaplı. */
        const val GAP_DP = CardForms.GAP_DP
        const val FLASH_MS = 120L
        const val SETTLE_MS = 180L
        const val KNOB_DP = 30
        const val KNOB_INSET_DP = 6f
        const val KNOB_HIT_DP = 26f
        const val PEN_DP = 22
        const val DRAG_Z_DP = 12f
        const val EDIT_Z_DP = 40f
    }
}

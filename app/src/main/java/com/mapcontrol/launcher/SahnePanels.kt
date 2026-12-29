package com.mapcontrol.launcher

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.mapcontrol.R

/**
 * Sahne yan panelindeki widget'ı kurar. Medya (arka yüzü telefon), yolculuk ve navigasyon kendi özel düzenleriyle
 * ([MediaPhoneFlip]: [MediaCard] Sahne kipi + [PhonePanel], [SahneTripPanel], [NavigationPanel]); eski kayıtlardaki telefon
 * paneli için [PhonePanel] de kurulabilir; diğer her tür kendi kutucuğunun en büyük boyutuyla (büyük biçimi yoksa büyütülmüş kutucuk)
 * cam panelin içine konur, kart zemini kaldırılır ve renkler Sahne jetonlarından gelir.
 */
internal object SahnePanelFactory {
    /** [calm]: Sürüş düzeni; hareketli öğeler (canlı çubuk geçmişi) çizilmez, yalnızca büyük değer ve tek alt satır. */
    fun create(activity: Activity, slot: SahneSlot, calm: Boolean = false, phonePanel: Boolean = false): SizedWidget = when (slot.type) {
        // Medya kartının arka yüzü telefon ([MediaPhoneFlip]); düzende ayrı telefon paneli varsa ([phonePanel], yalnız
        // Tiggo 8'in dört panelli biçimi) kart yalnız medyadır: sayfa simgesi ve kaydırma yok.
        WidgetType.MEDIA -> MediaPhoneFlip(activity, phonePage = !phonePanel)
        WidgetType.TRIP -> SahneTripPanel(activity)
        WidgetType.TRIP_A -> SahneTripPanel(activity, fixed = TripPage.A)
        WidgetType.NAVIGATION -> NavigationPanel(activity)
        WidgetType.PHONE -> PhonePanel(activity)
        in VALUE_PANEL_TYPES -> {
            val tile = WidgetFactory.create(activity, PlacedWidget(slot.id, slot.type, SahneForm.panelSpan(slot.type), slot.extra))
            tile.applySpan(SahneForm.panelSpan(slot.type))
            SahneValuePanel(activity, slot.type, tile, calm)
        }
        else -> WidgetFactory.create(activity, PlacedWidget(slot.id, slot.type, SahneForm.panelSpan(slot.type), slot.extra)).also {
            it.applySpan(SahneForm.panelSpan(slot.type))
        }
    }

    /**
     * Büyük biçimi olmayan, yalnızca bilgi gösteren türler: panelde kutucuk büyütülmez, yolculuk paneliyle aynı dilde
     * başlık + büyük değer + alt satır olarak çizilir ([SahneValuePanel]; veri ve dokunuş kutucuğun kendisinden). Panelde
     * izinli türlerden ([SahneForm.PANEL_TYPES]) yalnız tüketim bu biçimdedir.
     */
    val VALUE_PANEL_TYPES = setOf(WidgetType.CONSUMPTION)

    /** Özel Sahne düzeni olan türler kendi iç boşluğunu verir; diğerlerine panel bir pay ekler. */
    fun panelPaddingDp(type: WidgetType): Int = when (type) {
        WidgetType.MEDIA, WidgetType.TRIP, WidgetType.TRIP_A, WidgetType.NAVIGATION, WidgetType.PHONE -> 0
        in VALUE_PANEL_TYPES -> 0
        else -> 12
    }
}

/**
 * Cam panel kabı: [GlassDrawable] zemin, içindeki widget görünümü panel boyutunda. Medya panelinde sol üstte sıcak
 * bir renk ışıması vardır (taslak). Gölge taşabilsin diye ebeveyn kırpmaz.
 */
internal class GlassPanel(context: Context, glow: Boolean) : FrameLayout(context) {
    private var glowing: Boolean? = null
    private var content: View? = null

    /**
     * İçeriğin tasarım yüksekliği (dp; 0 = kapalı). Panel bundan kısaysa (Tiggo 8'in üst üste iki paneli) içerik bu
     * yükseklikte, panelin en-boy oranında kurulur ve tek tip küçültülerek sığdırılır: panel tasarımları sıkışmadan kendi
     * doğal ölçüsünde çizilir. Cam zemin ve zemin görseli küçültülmez. Tiggo 7'de kapalıdır (davranış aynı).
     */
    var naturalHeightDp: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }
    var naturalWidthDp: Int = 0
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    /** Şu anki içerik ölçeği (1 = küçültme yok). */
    private var contentScale = 1f

    init {
        setGlow(glow)
        clipChildren = false
        clipToPadding = false
    }

    /** Medya paneli sol üst ışıması açık/kapalı (yalnızca değişince zemin yeniden kurulur). */
    fun setGlow(glow: Boolean) {
        if (glow == glowing) return
        glowing = glow
        background = if (glow) android.graphics.drawable.LayerDrawable(arrayOf(containerGlass(context), MediaGlow(context))) else containerGlass(context)
    }

    /** [art]: değiştirilebilir panel zemini görseli ([SahneArt]); camın üstünde, içeriğin altında, köşelere kırpılı. */
    fun host(content: View, paddingDp: Int, art: android.graphics.drawable.Drawable? = null) {
        removeAllViews()
        (content.parent as? ViewGroup)?.removeView(content)
        if (art != null) addView(ImageView(context).apply {
            setImageDrawable(art)
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) =
                    outline.setRoundRect(0, 0, v.width, v.height, context.dpF(Sahne.PANEL_RADIUS_DP))
            }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            // Zemin görseli panelin tamamını kaplar (iç boşluk payı dışarı taşınarak).
            val p = -context.dp(paddingDp); setMargins(p, p, p, p)
        })
        // Kutucuğun kendi kart zemini kaldırılır: panelin camı görünsün.
        content.background = null
        content.elevation = 0f
        val p = context.dp(paddingDp)
        setPadding(p, p, p, p)
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        this.content = content
    }

    override fun removeAllViews() {
        content?.let { it.scaleX = 1f; it.scaleY = 1f }
        content = null
        super.removeAllViews()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        val c = content ?: return
        val innerW = measuredWidth - paddingLeft - paddingRight
        val innerH = measuredHeight - paddingTop - paddingBottom
        contentScale = minOf(
            PanelFit.scale(innerH, context.dp(naturalHeightDp)),
            PanelFit.scale(innerW, context.dp(naturalWidthDp)),
        )
        if (contentScale >= 1f) return
        c.measure(MeasureSpec.makeMeasureSpec(Math.round(innerW / contentScale), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(Math.round(innerH / contentScale), MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val c = content ?: return
        if (contentScale >= 1f) {
            c.scaleX = 1f; c.scaleY = 1f
            return
        }
        c.layout(paddingLeft, paddingTop, paddingLeft + c.measuredWidth, paddingTop + c.measuredHeight)
        c.pivotX = 0f
        c.pivotY = 0f
        c.scaleX = contentScale
        c.scaleY = contentScale
    }

    /** Medya paneli ışıması: (60, 40) merkezli 360 × 240 eliptik, panelin yuvarlak köşelerine kırpılı. */
    private class MediaGlow(private val context: Context) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val rect = android.graphics.RectF()
        override fun onBoundsChange(b: android.graphics.Rect) {
            val d = context.resources.displayMetrics.density
            val color = if (LauncherTheme.night) 0x33B25C96 else 0x1AD0654A
            paint.shader = SahneGround.ellipse(b.left + 60f * d, b.top + 40f * d, 360f * d, 240f * d, color, 0.70f)
            rect.set(b)
        }
        override fun draw(canvas: android.graphics.Canvas) {
            val r = context.dpF(Sahne.PANEL_RADIUS_DP)
            canvas.drawRoundRect(rect, r, r, paint)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }
}

/** Panel içeriğinin sığdırma ölçeği (saf; JVM'de sınanır). */
internal object PanelFit {
    /** [innerPx] yüksekliğindeki panelde [naturalPx] tasarım yükseklikli içeriğin ölçeği; küçültme gerekmezse 1. */
    fun scale(innerPx: Int, naturalPx: Int): Float =
        if (naturalPx <= 0 || innerPx <= 0 || innerPx >= naturalPx) 1f else innerPx.toFloat() / naturalPx
}

/** Yolculuk öncü satırı: büyük değer, varsa birimi, alt satır ve rengi (ana ekran kartı ve mini gösterge, [TripHero]). */
internal data class TripHeroLine(val value: String, val unit: String?, val sub: String, val color: Int)

/** Sürüş süresi metni: "47 dk", "1 sa 12 dk". */
internal fun tripMinutesText(context: Context, min: Int): String =
    if (min >= 60) context.getString(R.string.launcher_break_hm, min / 60, min % 60) else context.getString(R.string.launcher_break_m, min)

/** Tek ondalık, yerel ayırıcıyla ("53,8"). */
internal fun tripOne(v: Double): String = String.format(java.util.Locale.getDefault(), "%,.1f", v)

/**
 * Sahne yolculuk paneli (taslak): başlık, büyük "sıfırlamadan beri" mesafe, iki sütunlu ortalama tüketim / ortalama
 * hız ve altında "Toplam" bölümü (toplam yol, toplam yakıt, sürüş süresi). Veri [TripSource]'tan, yolculuk
 * kutucuğuyla ([TripComputerTile]) aynı çevrimlerle; eksik satırlar düşer.
 *
 * Öncü sayı hep yolculuk mesafesidir (sürüşte de); anlık tüketim bu kartta gösterilmez, isteyen ayrı tüketim
 * kutucuğunu ekler (7 Kasım kararı; karar notu: [TripHero]).
 *
 * İki sayfa ([TripPage]): B sıfırlamadan beri (varsayılan, göstergenin TripB'si), A çalıştırmadan beri (TripA; doğrulanmadı).
 * [fixed] null ise kart kaydırmalıdır: yana kaydırınca ya da sağ üstteki sayfa simgesiyle ([PageButton]) öbür sayfaya geçer,
 * son sayfa kalıcıdır ([TripPageStore]). İki sayfanın düzeni aynı olduğundan tek içerik kayar: eski sayfa parmak yönünde
 * çıkar, veri değişir, yeni sayfa öbür yandan girer. [fixed] verilirse ("Yolculuk A" widget'ı) yalnız o sayfa, kaydırma yok.
 */
internal class SahneTripPanel(private val context: Context, private val fixed: TripPage? = null) : SizedWidget, StripSource, FormAware {

    private val swipeable = fixed == null
    private val store = if (swipeable) TripPageStore(context) else null
    private var page: TripPage = fixed ?: store!!.load()

    private var data = TripData()
    private val listener = TripSource.Listener {
        data = it
        bind()
    }

    private val headIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_sahne_route)
        imageTintList = ColorStateList.valueOf(Sahne.INK_2)
    }
    private val head = sahneText(context, SahneType.HEAD, Sahne.INK_2, 500).apply { setText(TripPages.title(page)) }
    private val big = sahneText(context, TRIP_HERO_SP, Sahne.NUMERAL, 300, -0.03f).apply { maxLines = 1 }
    private val bigUnit = sahneText(context, SahneType.HERO_UNIT.toFloat(), Sahne.INK_2, 400)
    private val sub = sahneText(context, SahneType.SUB, Sahne.INK_3, 400)
    private val stat1 = Stat()
    private val stat2 = Stat()
    private val statsRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(stat1.view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        addView(View(context).apply { setBackgroundColor(Sahne.HAIR_2) }, LinearLayout.LayoutParams(context.dp(1), LinearLayout.LayoutParams.MATCH_PARENT))
        addView(stat2.view, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(24) })
    }
    private val totals = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val totalsDivider = View(context).apply { setBackgroundColor(Sahne.HAIR_2) }
    /** EXPANDED: iki sayfanın (A/B) özet satırları. */
    private val pages = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val pagesDivider = View(context).apply { setBackgroundColor(Sahne.HAIR_2) }
    private val pageRowViews = ArrayList<Pair<TextView, TextView>>()
    private var form = CardForm.STANDARD

    /** Öncü sayı ve alt satırı. */
    private val heroBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // Satırın eksi kenar boşlukları kutunun dışına taşabilsin (ç/ş/y kuyrukları kesilmesin).
        clipChildren = false
        // Taslakta satır yüksekliği 1: doğal satırdan ~10dp kısa, üst ve alttan kırpılır.
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = true
            addView(big, LinearLayout.LayoutParams(WRAP, WRAP))
            addView(bigUnit, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = context.dp(8) })
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(8 - 10); bottomMargin = -context.dp(10) })
        addView(sub, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(6) })
    }

    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(30), context.dp(24), context.dp(30), context.dp(20))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(headIcon, LinearLayout.LayoutParams(context.dp(24), context.dp(24)))
            addView(head, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = context.dp(10) })
        })
        addView(heroBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, WRAP))
        addView(statsRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, WRAP).apply { topMargin = context.dp(14) })
        addView(totalsDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(1)).apply { topMargin = context.dp(12) })
        addView(totals, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, WRAP).apply { topMargin = context.dp(10) })
        addView(pagesDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(1)).apply { topMargin = context.dp(12) })
        addView(pages, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, WRAP).apply { topMargin = context.dp(10) })
    }

    /** Sayfa simgesi (yalnız kaydırmalı kartta): öbür sayfaya geçer. */
    private val button: PageButton? = if (!swipeable) null else PageButton(context).apply {
        contentDescription = context.getString(TripPages.flipLabel(page))
        setOnClickListener { flip(-1) }
    }

    private val root = SwipeFrame().apply {
        addView(content, FrameLayout.LayoutParams(MATCH, MATCH))
        button?.let { addView(it, FrameLayout.LayoutParams(context.dp(PageButton.TOUCH_DP), context.dp(PageButton.TOUCH_DP), Gravity.TOP or Gravity.END)) }
    }

    override val view: View get() = root

    override fun applySpan(span: Span) = Unit

    // --- Kart biçimi (4×2 / 4×4 / 4×6) ---
    override val supportedForms: Set<CardForm> = setOf(CardForm.COMPACT, CardForm.STANDARD, CardForm.EXPANDED)

    /** Yalnız görünürlük ve boşluk değişir; veri dinleyicisi yeniden kurulmaz, sayfa/kaydırma durumu korunur. */
    override fun applyForm(form: CardForm) {
        if (form == this.form) return
        this.form = form
        val l = TripFormLogic.layers(form)
        content.setPadding(context.dp(30), context.dp(l.topPadDp), context.dp(30), context.dp(l.bottomPadDp))
        shown = null
        bind()
    }

    override fun onVisible() {
        TripSource.add(context, listener)
        bind()
    }

    override fun onHidden() = stop()

    override fun release() = stop()

    private fun stop() {
        TripSource.remove(listener)
        root.abort()
        finishFlip()
    }

    // --- Sayfa geçişi ---

    /** Çıkış animasyonu sürerken geçilecek sayfa (bitince ya da kesilince uygulanır). */
    private var pendingPage: TripPage? = null
    private var flipAnim: ValueAnimator? = null

    /**
     * Öbür sayfaya geçer: içerik [dir] yönünde (−1 sola, +1 sağa) o anki konumdan çıkar, sayfa değişir, öbür yandan girer.
     * Görünmüyorsa, ölçülmemişse ya da animasyonlar kapalıysa anında.
     */
    private fun flip(dir: Int) {
        if (!swipeable) return
        if (pendingPage != null) return
        val target = TripPages.other(page)
        val w = root.width.toFloat()
        if (!root.isAttachedToWindow || w <= 0f || !ValueAnimator.areAnimatorsEnabled()) {
            setPage(target)
            setOffset(0f)
            return
        }
        pendingPage = target
        val from = content.translationX
        val out = dir * w
        flipAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FLIP_OUT_MS
            addUpdateListener { setOffset(from + (out - from) * it.animatedFraction) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled) return
                    pendingPage?.let { setPage(it) }
                    pendingPage = null
                    // Yeni sayfa öbür yandan, kısa bir mesafeden girer.
                    val enter = -dir * w * ENTER_FRACTION
                    flipAnim = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = FLIP_IN_MS
                        interpolator = DecelerateInterpolator(1.5f)
                        addUpdateListener { setOffset(enter * (1f - it.animatedFraction)) }
                        start()
                    }
                }
            })
            start()
        }
    }

    /** Süren geçiş kesilir: bekleyen sayfa uygulanır, içerik yerine oturur. */
    private fun finishFlip() {
        flipAnim?.cancel()
        flipAnim = null
        pendingPage?.let { setPage(it) }
        pendingPage = null
        setOffset(0f)
    }

    /** Parmak bıraktı, sayfa değişmiyor: içerik yerine kayar. */
    private fun snapBack() {
        val from = content.translationX
        if (from == 0f || !ValueAnimator.areAnimatorsEnabled()) { setOffset(0f); return }
        flipAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FLIP_IN_MS
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { setOffset(from * (1f - it.animatedFraction)) }
            start()
        }
    }

    /** İçeriğin yatay kayması; uzaklaştıkça söner. Köşe simgesi yerinde durur, kayarken söner. */
    private fun setOffset(x: Float) {
        content.translationX = x
        val w = root.width.toFloat()
        val f = if (w > 0f) kotlin.math.min(1f, kotlin.math.abs(x) / w) else 0f
        content.alpha = 1f - f * FADE
        button?.alpha = 1f - f
    }

    /** Sayfa değişti: kayda geçer, başlık ve içerik yeniden bağlanır. */
    private fun setPage(p: TripPage) {
        if (p == page) return
        page = p
        store?.save(p)
        head.setText(TripPages.title(p))
        button?.contentDescription = context.getString(TripPages.flipLabel(p))
        shown = null
        bind()
    }

    /**
     * Kart kabı: yatay sürüklemeyi yakalar ([MediaFlipLogic.SwipeGesture]; dikey dokunuş ve tıklama alttaki görünümlere gider).
     * İçerik parmağı izler; bırakınca [FLIP_FRACTION]'dan fazla sürüklendiyse ya da savrulduysa sayfa değişir, yoksa yerine döner.
     */
    private inner class SwipeFrame : FrameLayout(context) {
        private val gesture = MediaFlipLogic.SwipeGesture(ViewConfiguration.get(context).scaledTouchSlop.toFloat())
        private val flingPx = context.dpF(FLING_DP_S)
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var tracker: VelocityTracker? = null

        private fun down(ev: MotionEvent) {
            tracker?.recycle()
            tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
            downX = ev.x
            downY = ev.y
            dragging = false
            gesture.down(false)
        }

        private fun decide(ev: MotionEvent): Boolean {
            if (dragging) return true
            val enabled = swipeable && width > 0 && pendingPage == null
            if (gesture.move(ev.x - downX, ev.y - downY, enabled) != MediaFlipLogic.Swipe.DRAG) return false
            dragging = true
            flipAnim?.cancel()
            flipAnim = null
            // Yakalama anındaki konumdan sürer (yerine dönen içerik zıplamaz).
            downX = ev.x - content.translationX
            parent?.requestDisallowInterceptTouchEvent(true)
            return true
        }

        private fun drag(ev: MotionEvent) = setOffset(ev.x - downX)

        private fun release(cancelled: Boolean) {
            val t = tracker
            tracker = null
            if (dragging) {
                dragging = false
                var v = 0f
                if (t != null && !cancelled) {
                    t.computeCurrentVelocity(1000)
                    v = t.xVelocity
                }
                val dx = content.translationX
                val far = kotlin.math.abs(dx) > width * FLIP_FRACTION
                val fling = kotlin.math.abs(v) >= flingPx && kotlin.math.sign(v) == kotlin.math.sign(dx)
                if (!cancelled && (far || fling)) flip(if (dx < 0f) -1 else 1) else snapBack()
            }
            t?.recycle()
        }

        /** Görünmez olurken süren sürükleme kesilir (içerik [finishFlip] ile yerine oturur). */
        fun abort() {
            gesture.cancel()
            dragging = false
            tracker?.recycle()
            tracker = null
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> down(ev)
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(ev)
                    if (decide(ev)) { drag(ev); return true }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> release(cancelled = true)
            }
            return false
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                // Boş yere basış: kaydırma izlenebilsin diye alınır (tıklama davranışı yok).
                MotionEvent.ACTION_DOWN -> { down(ev); return swipeable }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(ev)
                    if (decide(ev)) drag(ev)
                }
                MotionEvent.ACTION_UP -> { tracker?.addMovement(ev); release(cancelled = false) }
                MotionEvent.ACTION_CANCEL -> release(cancelled = true)
            }
            return true
        }
    }

    // --- Şerit ---
    override var onStripChanged: (() -> Unit)? = null
    private var stripNow: StripState? = null
    override fun stripState(): StripState? = stripNow
    override fun stripTap(part: Int) = Unit

    private fun one(v: Double) = String.format(java.util.Locale.getDefault(), "%,.1f", v)

    /** Son çizilen içerik: yalnızca ekranda görünen metinler değişince yeniden bağlanır (hız, ışık vb. değişimi çizdirmez). */
    private var shown: Any? = null
    private var shownContent: TripHero.Content? = null
    /** "Toplam" satırları yerinde güncellenir; yalnızca satır sayısı değişince yeniden kurulur (her turda yerleşim zinciri olmasın). */
    private val totalRows = ArrayList<Pair<TextView, TextView>>()


    /** İlk çizim veri beklemeden: boş kart çizgisiz, sakin cümleyle. */
    init { bind() }

    private fun bind() {
        val fig = TripPages.figures(data, page)
        val km = fig.km
        val since = context.getString(TripPages.since(page))
        val title = context.getString(TripPages.title(page))
        val heroContent = TripHero.content(data.connected, km)
        if (heroContent == TripHero.Content.NO_DATA) {
            if (shown == NO_DATA) return
            shown = NO_DATA
            shownContent = heroContent
            // Veri yok: tire ve eksen çizgileri yerine tek sakin cümle (sahnedeki "Araç verisi bekleniyor" tekrarlanmaz).
            big.text = ""
            big.visibility = View.GONE
            bigUnit.visibility = View.GONE
            sub.maxLines = Int.MAX_VALUE
            sub.ellipsize = null
            sub.setText(R.string.launcher_trip_no_data)
            sub.textSize = 22f
            sub.setTextColor(Sahne.INK_3)
            statsRow.visibility = View.GONE
            totals.visibility = View.GONE
            totalsDivider.visibility = View.GONE
            pages.visibility = View.GONE
            pagesDivider.visibility = View.GONE
            root.contentDescription = context.getString(R.string.launcher_waiting_data)
            stripNow = StripState(title, context.getString(R.string.launcher_unavailable),
                R.drawable.ic_sahne_route, StripTone.MUTED)
            onStripChanged?.invoke()
            return
        }
        val stats = listOfNotNull(
            fig.avgL100?.let { context.getString(R.string.launcher_trip_avg_cons_label) to context.getString(R.string.launcher_l100_value, one(it)) },
            fig.avgSpeedKmh?.let { context.getString(R.string.launcher_trip_avg_speed_label) to context.getString(R.string.launcher_kmh_value, it) },
        )
        val rows = totalsRows()
        val layers = TripFormLogic.layers(form)
        val heroSub = if (form != CardForm.COMPACT) since else {
            val time = TripTotals.drivingMinutes(data.drivingRunMin, data.drivingResetMin, data.drivingAltMin, data.engineOnMin)
            when (TripFormLogic.compactSub(fig.avgL100, time)) {
                TripFormLogic.CompactSub.AVG_CONSUMPTION -> "${context.getString(R.string.launcher_trip_avg_cons_label)} ${context.getString(R.string.launcher_l100_value, one(fig.avgL100!!))}"
                TripFormLogic.CompactSub.DRIVING_TIME -> "${context.getString(R.string.launcher_totals_short_time)} ${tripMinutesText(context, time!!)}"
                TripFormLogic.CompactSub.SINCE -> since
            }
        }
        val hero = TripHeroLine(one(km!!), context.getString(R.string.launcher_sahne_km), heroSub, Sahne.NUMERAL)
        val pageRows = if (layers.showPages) pageSummaryRows() else emptyList()
        val key = listOf(hero, stats, rows, pageRows, form)
        if (key == shown) return
        val from = shownContent
        shown = key
        shownContent = heroContent
        if (from == null || from == TripHero.Content.NO_DATA) {
            big.visibility = View.VISIBLE
            sub.textSize = SahneType.SUB
        }
        applyHero(hero)
        stat1.bind(stats.getOrNull(0))
        stat2.bind(stats.getOrNull(1))
        statsRow.visibility = if (stats.isEmpty() || !layers.showStats) View.GONE else View.VISIBLE
        bindTotals(rows)
        totals.visibility = if (rows.isEmpty() || !layers.showTotals) View.GONE else View.VISIBLE
        totalsDivider.visibility = totals.visibility
        bindPages(pageRows)
        pages.visibility = if (pageRows.isEmpty()) View.GONE else View.VISIBLE
        pagesDivider.visibility = pages.visibility
        val distance = km?.let { context.getString(R.string.launcher_km_value, one(it)) }
        val heroSpoken = listOf(title, since, distance!!)
        root.contentDescription = (heroSpoken + stats.map { "${it.first} ${it.second}" } + rows.map { "${it.first} ${it.second}" }).joinToString(", ")
        // Şerit yolculuk özetini gösterir (anlık tüketimin kendi kutucuğu/paneli var).
        stripNow = if (distance != null) StripState(title, distance, R.drawable.ic_sahne_route, detail = since)
        else StripState(title, context.getString(R.string.launcher_unavailable),
            R.drawable.ic_sahne_route, StripTone.MUTED)
        onStripChanged?.invoke()
    }

    private fun applyHero(h: TripHeroLine) {
        big.setTextColor(h.color)
        big.setTextSmooth(h.value, animate = false)
        if (h.unit != null) bigUnit.text = h.unit
        bigUnit.visibility = if (h.unit == null) View.GONE else View.VISIBLE
        sub.setTextColor(Sahne.INK_3)
        // Öncü alt satırı hep tek satır: uzun dil/4 haneli km satırı kaydırıp ortalamaları aşağı itmesin.
        sub.maxLines = 1
        sub.ellipsize = TextUtils.TruncateAt.END
        sub.setTextSmooth(h.sub, animate = false)
    }

    private fun bindTotals(rows: List<Pair<String, String>>) {
        if (rows.size != totalRows.size) {
            totals.removeAllViews()
            totalRows.clear()
            if (rows.isNotEmpty()) {
                // "Toplam" sessiz: başlık ve satırlar ikincil renkte, aynı küçük ölçekte (kartın tek öncü sayısı mesafe kalır).
                totals.addView(sahneText(context, TOTALS_SP, Sahne.INK_3, 600).apply { setText(R.string.launcher_widget_trip_totals) })
                repeat(rows.size) {
                    val label = sahneText(context, TOTALS_SP, Sahne.INK_3, 400)
                    val value = sahneText(context, TOTALS_SP, Sahne.INK_3, 500)
                    totals.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(label, LinearLayout.LayoutParams(0, WRAP, 1f))
                        addView(value)
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(TOTALS_ROW_DP)))
                    totalRows += label to value
                }
            }
        }
        rows.forEachIndexed { i, (label, value) ->
            totalRows[i].first.setTextSmooth(label, animate = false)
            totalRows[i].second.setTextSmooth(value, animate = false)
        }
    }

    /** EXPANDED sayfa özeti: "A" → "53,8 km · 7,9 L/100 km · 45 km/sa" (okunamayan değer düşer). */
    private fun pageSummaryRows(): List<Pair<String, String>> =
        TripFormLogic.pageRows(TripPages.figures(data, TripPage.A), TripPages.figures(data, TripPage.B)).map { (p, f) ->
            val label = context.getString(if (p == TripPage.A) R.string.launcher_trip_form_page_a else R.string.launcher_trip_form_page_b)
            val parts = listOfNotNull(
                f.km?.let { context.getString(R.string.launcher_km_value, one(it)) },
                f.avgL100?.let { context.getString(R.string.launcher_l100_value, one(it)) },
                f.avgSpeedKmh?.let { context.getString(R.string.launcher_kmh_value, it) },
            )
            label to parts.joinToString(" · ")
        }

    private fun bindPages(rows: List<Pair<String, String>>) {
        if (rows.size != pageRowViews.size) {
            pages.removeAllViews()
            pageRowViews.clear()
            if (rows.isNotEmpty()) {
                pages.addView(sahneText(context, TOTALS_SP, Sahne.INK_3, 600).apply { setText(R.string.launcher_trip_form_pages) })
                repeat(rows.size) {
                    val label = sahneText(context, TOTALS_SP, Sahne.INK_3, 600)
                    val value = sahneText(context, TOTALS_SP, Sahne.INK_3, 500).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        gravity = Gravity.END
                    }
                    pages.addView(LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(label, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginEnd = context.dp(12) })
                        addView(value, LinearLayout.LayoutParams(0, WRAP, 1f))
                    }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(TOTALS_ROW_DP)))
                    pageRowViews += label to value
                }
            }
        }
        rows.forEachIndexed { i, (label, value) ->
            pageRowViews[i].first.setTextSmooth(label, animate = false)
            pageRowViews[i].second.setTextSmooth(value, animate = false)
        }
    }

    private fun totalsRows(): List<Pair<String, String>> {
        val d = data
        val time = TripTotals.drivingMinutes(d.drivingRunMin, d.drivingResetMin, d.drivingAltMin, d.engineOnMin)
        return TripTotals.rows(d.totalKm, d.totalFuelL, time).map { (kind, value) ->
            when (kind) {
                TripTotals.Kind.ODOMETER -> context.getString(R.string.launcher_totals_short_km) to
                    context.getString(R.string.launcher_km_value, String.format(java.util.Locale.getDefault(), "%,d", value as Int))
                TripTotals.Kind.FUEL -> context.getString(R.string.launcher_totals_short_fuel) to
                    context.getString(R.string.launcher_liter_value, one(value as Double))
                TripTotals.Kind.TIME -> context.getString(R.string.launcher_totals_short_time) to tripMinutesText(context, value as Int)
            }
        }
    }

    /** Etiket üstte, değer altta; birim küçük ve ikincil tonda ("7,9 L/100 km"). */
    private inner class Stat {
        private val label = sahneText(context, 20f, Sahne.INK_3, 400)
        private val value = sahneText(context, 28f, Sahne.INK, 500, -0.01f)
        /** Taslaktaki gibi değerin solunda ince çizgi ve 24dp girinti. */
        val view = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(View(context).apply { setBackgroundColor(Sahne.HAIR_2) }, LinearLayout.LayoutParams(context.dp(1), LinearLayout.LayoutParams.MATCH_PARENT))
                addView(value, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = context.dp(23) })
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(2) })
        }

        fun bind(entry: Pair<String, String>?) {
            view.visibility = if (entry == null) View.INVISIBLE else View.VISIBLE
            if (entry == null) return
            label.setTextSmooth(entry.first, animate = false)
            value.setTextSmooth(withUnit(context, entry.second), animate = false)
        }
    }

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        /** Öncü mesafe 40sp: ekranın tek kahramanı sahnedeki menzil kalır. */
        const val TRIP_HERO_SP = 40f
        const val TOTALS_SP = 20f
        const val TOTALS_ROW_DP = 28
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        /** Sayfa geçişi: eski sayfa çıkar (hızlanmadan), yenisi [ENTER_FRACTION] genişlikten yavaşlayarak girer. */
        const val FLIP_OUT_MS = 120L
        const val FLIP_IN_MS = 180L
        const val ENTER_FRACTION = 0.25f
        /** Sayfa değişimi için sürükleme payı (genişlik oranı) ve savurma eşiği (dp/s). */
        const val FLIP_FRACTION = 0.3f
        const val FLING_DP_S = 800f
        /** Kaydıkça içeriğin sönme oranı (tam genişlikte). */
        const val FADE = 0.7f
        /** Yolculuk ↔ canlı tüketim çapraz geçişinin her yarısı (toplam ~200 ms). */
        val NO_DATA = Any()
    }
}

/**
 * Sahne panellerinin ortak tip ölçeği (sp): başlık, büyük değer (sayı / sözcük), alt satır, satır etiketi ve satır değeri.
 * Yolculuk, değer ve koltuk panelleri aynı ölçeği kullanır.
 */
internal object SahneType {
    const val HEAD = 20f
    const val HERO = 58f
    const val HERO_UNIT = 24
    const val WORD = 40f
    const val SUB = 20f
    const val ROW_LABEL = 20f
    const val ROW_VALUE = 20f
    const val ROW_H_DP = 30
}

/**
 * Bilgi kutucuğunun panel biçimi: ekrana konmayan kutucuğun [StripSource] özeti, yolculuk paneliyle aynı tipografiyle
 * (başlık, büyük ince değer, alt satır, varsa küçük çubuk geçmişi ya da ilerleme çubuğu, ek satırlar). Dokunuş kutucuğunkiyle
 * aynı ([StripSource.stripTap]).
 */
internal class SahneValuePanel(
    private val context: Context,
    private val type: WidgetType,
    private val tile: SizedWidget,
    /** Sürüş düzeni: çubuk geçmişi yok; tüketimde ortalama tek alt satırda ("Ort. 7,9 L/100 km"). */
    private val calm: Boolean = false,
) : SizedWidget, StripSource {
    private val source = tile as? StripSource

    private val headIcon = ImageView(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
    private val head = sahneText(context, SahneType.HEAD, Sahne.INK_2, 500)
    private val value = sahneText(context, SahneType.HERO, Sahne.NUMERAL, 300, -0.03f).apply { maxLines = 1 }
    private val detail = sahneText(context, SahneType.SUB, Sahne.INK_3, 400).apply { maxLines = 2 }
    private val chartLabel = sahneText(context, 20f, Sahne.INK_3, 400).apply { setText(R.string.launcher_consumption_recent) }
    private val chart = HistoryBars(context)
    private val chartBox = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        addView(chartLabel)
        addView(chart, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(CHART_DP)).apply { topMargin = context.dp(6) })
    }
    private val rowsBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val rowsDivider = View(context).apply { setBackgroundColor(Sahne.HAIR_2) }
    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(30), context.dp(24), context.dp(30), context.dp(22))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(headIcon, LinearLayout.LayoutParams(context.dp(24), context.dp(24)))
            addView(head, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(10) })
        })
        addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
        addView(value, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addView(detail, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(6) })
        addView(chartBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(16) })
        addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
        addView(rowsDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(1)))
        addView(rowsBox, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(8) })
        isClickable = true
        setOnClickListener { source?.stripTap(0) ?: tile.view.performClick() }
    }

    init {
        source?.onStripChanged = { bind() }
        bind()
    }

    private fun bind() {
        val s = source?.stripState() ?: StripState(context.getString(type.label), "", type.icon)
        headIcon.setImageResource(sahneIconFor(s.icon))
        headIcon.imageTintList = ColorStateList.valueOf(if (s.tone == StripTone.ALERT) Sahne.AMBER else Sahne.INK_2)
        head.text = s.title
        // Sayısal değer büyük ve ince (birimi küçük); sözcük değer ("Araç duruyor") bir kademe küçük, tek parça.
        val numeric = s.value.any { it.isDigit() }
        value.text = if (numeric) withUnit(context, s.value, SahneType.HERO_UNIT) else s.value
        value.setTextColor(stripToneColor(s.tone, if (numeric) Sahne.NUMERAL else Sahne.INK))
        // Sürüşte tüketim: ortalama ayrı satır yerine büyük değerin altında tek satır.
        val foldRows = calm && type == WidgetType.CONSUMPTION
        val sub = if (foldRows && s.rows.isNotEmpty()) context.getString(R.string.launcher_consumption_avg_short, s.rows[0].second)
        else s.detail
        detail.text = sub ?: ""
        detail.visibility = if (sub.isNullOrEmpty()) View.GONE else View.VISIBLE
        val hasChart = !calm && s.history.size >= 2
        chartBox.visibility = if (hasChart) View.VISIBLE else View.GONE
        if (hasChart) chart.setValues(s.history)
        // Ek satırlar (tüketim: ortalama): yolculuk panelindeki "Toplam" satırlarıyla aynı dil.
        rowsBox.removeAllViews()
        val rows = if (foldRows) emptyList() else s.rows
        rows.take(MAX_ROWS).forEachIndexed { i, (label, v) ->
            rowsBox.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(sahneText(context, SahneType.ROW_LABEL, Sahne.INK_3, 400).apply { text = label }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(sahneText(context, SahneType.ROW_VALUE, if (i in s.alertRows) Sahne.AMBER else Sahne.INK, 500).apply { text = v })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, context.dp(SahneType.ROW_H_DP)))
        }
        val hasRows = rows.isNotEmpty()
        rowsBox.visibility = if (hasRows) View.VISIBLE else View.GONE
        rowsDivider.visibility = rowsBox.visibility
        val size = if (numeric) SahneType.HERO else SahneType.WORD
        // Çok satırlı (sağlık) ya da grafikli panelde değer bir kademe küçülür ki her şey sığsın.
        value.textSize = when {
            rows.size > 2 -> minOf(size, ROWS_VALUE_SP)
            hasChart -> minOf(size, CHART_VALUE_SP)
            else -> size
        }
        root.contentDescription = listOfNotNull(s.title, s.value, s.detail).joinToString(", ")
        onStripChanged?.invoke()
    }

    override val view: View get() = root
    override fun applySpan(span: Span) = Unit
    override fun onVisible() = tile.onVisible()
    override fun onHidden() = tile.onHidden()
    override fun release() = tile.release()

    override var onStripChanged: (() -> Unit)? = null
    override fun stripState(): StripState? = source?.stripState()
    override fun stripTap(part: Int) { source?.stripTap(part) }

    private companion object {
        /** Ek satır çokken (sağlık) ve grafik varken değer küçülür ki her şey sığsın. */
        const val ROWS_VALUE_SP = 36f
        const val CHART_VALUE_SP = 48f
        const val MAX_ROWS = 4
        const val CHART_DP = 84
    }
}

/**
 * Küçük çubuk geçmişi (eskiden yeniye, soldan sağa): çubuklar en büyük değere göre ölçeklenir, en sondaki (şimdiki) vurgulu.
 * Eksen ve sayı yok; tek bakışta "son dakikalarda nasıl gitti" der. Çizimde ayrılma yok.
 */
internal class HistoryBars(context: Context) : View(context) {
    private var values: List<Float> = emptyList()
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val rect = android.graphics.RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun setValues(v: List<Float>) {
        if (v == values) return
        values = v
        invalidate()
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        val n = values.size
        if (n == 0 || width == 0) return
        val gap = context.dpF(4f)
        val barW = ((width - gap * (n - 1)) / n).coerceAtLeast(1f)
        val max = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val r = minOf(barW / 2f, context.dpF(4f))
        values.forEachIndexed { i, v ->
            val h = (v / max).coerceIn(0.06f, 1f) * height
            val l = i * (barW + gap)
            rect.set(l, height - h, l + barW, height.toFloat())
            paint.color = if (i == n - 1) Sahne.ICE else Sahne.TRACK
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}

/**
 * "7,9 L/100 km" → sayı olduğu gibi, birim [unitSp] boyunda ve ikincil renkte. Yalnızca rakamdan oluşan sözcükler büyük kalır,
 * harf içeren sözcükler birimdir: "1 sa 12 dk" → "1" ve "12" büyük, "sa" ve "dk" küçük.
 */
internal fun withUnit(context: Context, value: String, unitSp: Int = 16): CharSequence {
    if (value.indexOf(' ') < 0) return value
    val out = SpannableStringBuilder(value)
    var start = 0
    var first = true
    for (word in value.split(' ')) {
        val end = start + word.length
        val number = word.isNotEmpty() && word.all { it.isDigit() || it == ',' || it == '.' || it == '+' }
        if (!first && !number && word.isNotEmpty()) {
            // Birimi önündeki boşlukla birlikte küçült (boşluk da küçük kalsın).
            val from = start - 1
            out.setSpan(AbsoluteSizeSpan(unitSp, true), from, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(ForegroundColorSpan(Sahne.INK_2), from, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(SahneTypefaceSpan(SahneFonts.get(context, Sahne.weight(400))), from, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        first = false
        start = end + 1
    }
    return out
}

/** Yazı tipi aralığı (API 28+ TypefaceSpan(Typeface) yerine; minSdk 29'da da çalışır). */
internal class SahneTypefaceSpan(private val tf: android.graphics.Typeface) : android.text.style.MetricAffectingSpan() {
    override fun updateDrawState(tp: android.text.TextPaint) { tp.typeface = tf }
    override fun updateMeasureState(tp: android.text.TextPaint) { tp.typeface = tf }
}

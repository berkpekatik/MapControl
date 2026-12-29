package com.mapcontrol.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.view.View
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/** Çizimin arka planı olduğu görünüm; katmanlı çizimde (LayerDrawable, TransitionDrawable) dıştaki çizim üzerinden bulunur. */
internal fun Drawable.hostView(): View? {
    var cb: Any? = callback
    while (cb is Drawable) cb = cb.callback
    return cb as? View
}

/**
 * Ana ekran zemininin bulanık kopyası (Cam kart stili). Android 10/11'de `RenderEffect` olmadığından gerçek arka plan
 * bulanıklığı yapılamaz; bunun yerine zemin ([SahneGround]) her kurulduğunda bir kez 1/8 boyuta çizilir ve
 * bulanıklaştırılır. Zemin statik olduğundan kare başına bulanıklık hesabı yoktur.
 *
 * Kopya yalnız ana ekranın kök zemini tarafından yayımlanır; kartlar kökün zemini o zeminse ya da o zemine geçiliyorsa
 * (karşılama, Spor'dan çıkış) kullanır, yoksa (Spor zemini) klasik görünüme düşerler. Kartların çizim listesi kendiliğinden
 * yenilenmediğinden, zemin her çizildiğinde geçerli kopyayla çizilmemiş kartlar yeniden çizdirilir.
 */
internal object GlassBackdrop {
    private var bitmap: Bitmap? = null
    private var owner: WeakReference<Drawable>? = null
    private var root: WeakReference<View>? = null
    private var rootW = 0
    private var rootH = 0
    /** Yaşayan cam yüzeyler (zayıf): kopya değişince ya da zemin geri gelince yeniden çizdirilir. */
    private val surfaces: MutableSet<FrostedGlassDrawable> = Collections.newSetFromMap(WeakHashMap())
    private var refreshPosted = false
    /** Zemin küçük kopyaya çizilirken renk doygunluğu artırılır: bulanık renkler camın arkasında soluk kalmasın. */
    private val saturate = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.35f) })
    }

    /**
     * [ground] kökün ([rootView]) zemini olarak [w]x[h] boyutta çiziliyor: kopya yoksa ya da boyut değiştiyse kurulur.
     * [drawGround] zemini (0,0)-(w,h) alanına çizer. Eski bitmap geri dönüştürülmez: donanım çizim listeleri onu bir
     * kare daha tutabilir; küçük olduğundan çöp toplayıcıya bırakılır.
     */
    fun publish(ground: Drawable, rootView: View, w: Int, h: Int, drawGround: (Canvas) -> Unit) {
        refreshStale(rootView)
        if (owner?.get() === ground && root?.get() === rootView && bitmap != null && rootW == w && rootH == h) return
        val bw = maxOf(1, w / GlassMath.DOWNSCALE)
        val bh = maxOf(1, h / GlassMath.DOWNSCALE)
        val full = try {
            Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            clear(); return
        }
        // Zemin önce aynı küçük boyutta ara bitmap'e, sonra doygunluk süzgeciyle asıl bitmap'e çizilir.
        val plain = try {
            Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            clear(); return
        }
        Canvas(plain).apply {
            scale(bw / w.toFloat(), bh / h.toFloat())
            drawGround(this)
        }
        Canvas(full).drawBitmap(plain, 0f, 0f, saturate)
        val px = IntArray(bw * bh)
        full.getPixels(px, 0, bw, 0, 0, bw, bh)
        GlassMath.boxBlur(px, bw, bh, GlassMath.BLUR_RADIUS)
        full.setPixels(px, 0, bw, 0, 0, bw, bh)
        bitmap = full
        owner = WeakReference(ground)
        root = WeakReference(rootView)
        rootW = w
        rootH = h
    }

    fun register(surface: FrostedGlassDrawable) { surfaces.add(surface) }

    /** Geçerli kopyayla çizilmemiş kartları bu çizim bittikten sonra yeniden çizdirir (çizim sırasında invalidate yutulur). */
    private fun refreshStale(rootView: View) {
        if (refreshPosted) return
        refreshPosted = rootView.post {
            refreshPosted = false
            for (s in surfaces.toList()) {
                val host = s.hostView() ?: continue
                if (s.drawnCopy !== copyFor(host)) s.invalidateSelf()
            }
        }
    }

    /** [host] için şu an geçerli bulanık kopya; yoksa null (kart klasik çizilir). */
    fun copyFor(host: View): Bitmap? = bitmap?.takeIf { locate(host) }

    fun clear() {
        bitmap = null
        owner = null
        root = null
        rootW = 0
        rootH = 0
    }

    /**
     * [host] görünümünde [dst] (host koordinatı) alanının arkasına düşen bulanık zemin: kopyayı döndürür ve [out]'a
     * kopyayı [dst]'ye oturtan matrisi yazar. Konum yerleşimden (left/top zinciri) hesaplanır, öteleme ve ölçek
     * animasyonları yok sayılır: animasyon bitince cam doğru yere oturur. Kopya yoksa, kökün zemini değiştiyse (Spor),
     * host kökün altında değilse ya da kart tamamen ekran dışındaysa null.
     */
    fun backdropFor(host: View, dst: RectF, out: Matrix): Bitmap? {
        val bmp = bitmap ?: return null
        if (!locate(host)) return null
        val x = offset[0]
        val y = offset[1]
        val r = GlassMath.sourceRect(x + dst.left, y + dst.top, x + dst.right, y + dst.bottom, rootW, rootH, bmp.width, bmp.height)
        if (r[2] <= r[0] || r[3] <= r[1]) return null
        src.set(r[0], r[1], r[2], r[3])
        out.setRectToRect(src, dst, Matrix.ScaleToFit.FILL)
        return bmp
    }

    private val src = RectF()

    private val offset = FloatArray(2)

    /** Kökün zemini kopyanın sahibi mi, ya da ona mı geçiliyor (geçişin son katmanı). */
    private fun showsOwner(background: Drawable?): Boolean {
        val ground = owner?.get() ?: return false
        return background === ground ||
            (background is TransitionDrawable && background.getDrawable(background.numberOfLayers - 1) === ground)
    }

    /** [host]'un kök zemin koordinatındaki sol üst köşesi [offset]'e yazılır; kopya geçersizse ya da host kökün altında değilse false. */
    private fun locate(host: View): Boolean {
        val rootView = root?.get() ?: return false
        if (!showsOwner(rootView.background)) return false
        var x = 0f
        var y = 0f
        var v: View = host
        while (v !== rootView) {
            val parent = v.parent as? View ?: return false
            x += v.left - parent.scrollX
            y += v.top - parent.scrollY
            v = parent
        }
        offset[0] = x
        offset[1] = y
        return true
    }
}

/**
 * Buzlu cam yüzey: arkasındaki zeminin bulanık kopyası ([GlassBackdrop]), üstünde yarı saydam cam tonu, çapraz hafif
 * parıltı, belirgin kenar ve üst kenar parıltısı. Biçim ve gölge [GlassDrawable] ile aynıdır. Bulanık kopya
 * kullanılamıyorsa birebir klasik cam çizilir.
 */
internal class FrostedGlassDrawable(
    private val context: Context,
    private val radiusDp: Float = Sahne.PANEL_RADIUS_DP,
    private val shadow: Float = 1f,
    private val control: Boolean = false,
) : Drawable() {
    private val classic = GlassDrawable(context, radiusDp, shadow = shadow, control = control)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Bulanık zemin dolgusu: kartın yuvarlak biçimine gölgelendiriciyle dökülür (kırpma yolu donanımda kenar yumuşatmaz). */
    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val backdropMatrix = Matrix()
    private var shaderBitmap: Bitmap? = null
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val highlight = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val inner = RectF()
    private var radius = 0f
    private var shadowOn = false
    private var watchedHost: WeakReference<View>? = null
    /** Son çizimde geçerli olan bulanık kopya (klasik çizildiyse null); bkz. [GlassBackdrop.publish]. */
    var drawnCopy: Bitmap? = null
        private set

    init {
        refresh()
        GlassBackdrop.register(this)
    }

    fun refresh() {
        classic.refresh()
        val d = context.resources.displayMetrics.density
        val night = LauncherTheme.night
        stroke.strokeWidth = d
        stroke.color = if (night) 0x29FFFFFF else 0xBFFFFFFF.toInt()
        highlight.strokeWidth = d
        shadowPaint.color = Sahne.GLASS_BOTTOM
        tightPaint.color = Sahne.GLASS_BOTTOM
        shadowOn = shadow > 0f && !night
        if (shadowOn) {
            shadowPaint.setShadowLayer(22f * d * shadow, 0f, 14f * d * shadow, Sahne.SHADOW)
            tightPaint.setShadowLayer(4f * d * shadow, 0f, 2f * d * shadow, Sahne.SHADOW_TIGHT)
        } else {
            shadowPaint.clearShadowLayer()
            tightPaint.clearShadowLayer()
        }
        if (!bounds.isEmpty) onBoundsChange(bounds)
        invalidateSelf()
    }

    override fun onBoundsChange(b: Rect) {
        classic.bounds = b
        val d = context.resources.displayMetrics.density
        val night = LauncherTheme.night
        rect.set(b)
        radius = minOf(context.dpF(radiusDp), rect.height() / 2f, rect.width() / 2f)
        inner.set(rect.left + d / 2, rect.top + d / 2, rect.right - d / 2, rect.bottom - d / 2)

        val (topA, bottomA) = GlassMath.tintStops(CardStylePrefs.level, night)
        val top = if (control) Sahne.CONTROL_TOP else Sahne.GLASS_TOP
        val bottom = if (control) Sahne.CONTROL_BOTTOM else Sahne.GLASS_BOTTOM
        tint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom,
            GlassMath.withAlpha(top, topA), GlassMath.withAlpha(bottom, bottomA), Shader.TileMode.CLAMP)
        val sheenColor = if (night) 0x12FFFFFF else 0x59FFFFFF
        sheen.shader = LinearGradient(rect.left, rect.top, rect.left + rect.width() * 0.6f, rect.top + rect.height() * 0.6f,
            sheenColor, sheenColor and 0x00FFFFFF, Shader.TileMode.CLAMP)

        val hl = if (night) 0x47FFFFFF else 0xF2FFFFFF.toInt()
        val fadeTo = rect.top + (if (control) minOf(radius * 0.45f, 10f * d) else radius * 0.9f) + d
        highlight.shader = LinearGradient(0f, rect.top, 0f, fadeTo, intArrayOf(hl, hl, hl and 0x00FFFFFF),
            floatArrayOf(0f, if (control) 0.35f else 0f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val host = hostView()
        if (host != null && watchedHost?.get() !== host) {
            host.addOnLayoutChangeListener(MOVE_WATCHER)
            watchedHost = WeakReference(host)
        }
        // Bulanık kopya yoksa (Spor zemini, geçiş, ilk kare) birebir klasik cam.
        drawnCopy = host?.let { GlassBackdrop.copyFor(it) }
        val bmp = if (host != null) GlassBackdrop.backdropFor(host, rect, backdropMatrix) else null
        if (bmp == null) {
            classic.draw(canvas)
            return
        }
        if (bmp !== shaderBitmap) {
            backdropPaint.shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shaderBitmap = bmp
        }
        backdropPaint.shader.setLocalMatrix(backdropMatrix)
        // Gölge opak bulanık zeminin altında kalır; yalnız kartın dışına taşan kısmı görünür.
        if (shadowOn) {
            canvas.drawRoundRect(rect, radius, radius, shadowPaint)
            canvas.drawRoundRect(rect, radius, radius, tightPaint)
        }
        canvas.drawRoundRect(rect, radius, radius, backdropPaint)
        canvas.drawRoundRect(rect, radius, radius, tint)
        canvas.drawRoundRect(rect, radius, radius, sheen)
        canvas.drawRoundRect(inner, radius, radius, highlight)
        canvas.drawRoundRect(inner, radius, radius, stroke)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        /**
         * Kart yerleşimde yer değiştirirse (düzenleme modu) çizim listesi eski kırpıntıyı tutmasın diye yeniden çizilir.
         * Tek ortak dinleyici: görünüm aynı dinleyiciyi ikinci kez eklemez, arka planı değişen görünümde eski çizim tutulmaz.
         */
        val MOVE_WATCHER = View.OnLayoutChangeListener { v, l, t, _, _, ol, ot, _, _ ->
            if (l != ol || t != ot) v.invalidate()
        }
    }
}

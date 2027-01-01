package com.mapcontrol.nav

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.mapcontrol.R
import com.mapcontrol.nav.ClusterNavOverlayOffsets.Provider
import com.mapcontrol.nav.ClusterNavOverlayOffsets.Style
import com.mapcontrol.ui.theme.UiStyles
import com.mapcontrol.util.AppLaunchHelper
import com.mapcontrol.util.ClusterLayoutProfile
import com.mapcontrol.util.ClusterMapPlacer
import com.mapcontrol.util.ClusterMapWindow
import com.mapcontrol.util.ClusterMapWindow.Handle
import com.mapcontrol.util.SplitScreenLauncher
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Kart gösterge dp, harita penceresi gerçek piksel, sabit kadran açıklığı 1920×720 referansındadır. */
internal class ClusterLayoutPreview(
    ctx: Context, private val provider: Provider, private val pkg: String, private val profile: ClusterLayoutProfile
) : View(ctx) {
    private val cardMetrics = ClusterNavOverlayOffsets.getClusterDisplayMetrics(ctx)
    private val cluster = ClusterMapPlacer.metrics(ctx, AppLaunchHelper.getClusterDisplayId(ctx))
    private val metrics = cluster ?: cardMetrics
    private val screenW = metrics.widthPixels / metrics.density
    private val screenH = metrics.heightPixels / metrics.density
    private val density = resources.displayMetrics.density
    private val opening = profile.opening()
    private val automatic = profile.box(pkg, metrics)
    val adjustable = cluster != null && automatic != null &&
        AppLaunchHelper.hasOwnClusterScreen(ctx, pkg) && SplitScreenLauncher.probe(ctx).usable()
    private val initial = ClusterMapPlacer.temporaryBox(pkg, profile, metrics) ?: automatic
    var windowBox = initial
        private set
    val mapChanged get() = !initial.contentEquals(windowBox)
    val isAutomatic get() = automatic.contentEquals(windowBox)
    val fullWidth get() = windowBox?.let { it[2] - it[0] == metrics.widthPixels } == true
    val arrowOutside get() = mapMode && !aperture.isEmpty && !aperture.contains(arrowX, arrowY)
    private val minSize = (220 * metrics.density).roundToInt().coerceAtLeast(1)
    var cardChanged = false
        private set
    var style: Style = ClusterNavOverlayOffsets.styleFor(ctx, provider, profile)
        private set
    var card = ClusterNavOverlayOffsets.getCardLayout(ctx, provider, profile)
        private set
    var mapMode = false
        private set
    var blocked = false
        private set
    var changed: () -> Unit = {}
    private var sample = sampleCard()
    private var bounds = bounds()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = UiStyles.color(ctx, R.color.oemAccent)
    private val surface = UiStyles.color(ctx, R.color.surfaceCardElevated)
    private val inner = UiStyles.color(ctx, R.color.surfaceCardInner)
    private val frame = RectF()
    private val cardRect = RectF()
    private val aperture = RectF()
    private val windowRect = RectF()
    private val dashed = DashPathEffect(floatArrayOf(10 * density, 6 * density), 0f)
    private val outline = UiStyles.color(ctx, R.color.textPrimary)
    private val arrow = Path()
    private var fit = 1f
    private var arrowX = 0f
    private var arrowY = 0f
    private val cardWidth get() = ClusterNavCardStyle.widthDp(style)
    private val baseX get() = (cardMetrics.widthPixels / cardMetrics.density - cardWidth) / 2
    private val baseY = ClusterNavCardStyle.topMarginDp(provider)
    private val handle = 17f * density
    private val grab = 26f * density

    private fun sampleCard() = ClusterNavStylePreview.sample(context, style).apply {
        val gauge = style == Style.THEME
        val width = MeasureSpec.makeMeasureSpec(((if (gauge) 150 else cardWidth) * density).roundToInt(), MeasureSpec.EXACTLY)
        measure(width, if (gauge) width else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun bounds() = ClusterNavOverlayOffsets.getBounds(context, provider, style, card.scalePercent)

    fun reset() {
        if (mapMode) {
            windowBox = automatic
        } else {
            card = ClusterNavOverlayOffsets.defaultCardLayout()
            bounds = bounds()
            cardChanged = true
        }
        update()
    }

    fun applyWindow(result: (Boolean) -> Unit) {
        ClusterMapPlacer.applyWindow(context, pkg, profile, metrics.widthPixels, metrics.heightPixels,
            if (isAutomatic) null else windowBox, result)
    }

    fun changeStyle(next: Style) {
        if (next == style) return
        val switchingCards = style != Style.THEME && next != Style.THEME
        val previousLeft = baseX + card.offsetXDp
        style = next
        if (switchingCards) card.offsetXDp = (previousLeft - baseX).roundToInt()
        sample = sampleCard()
        resize(card.scalePercent)
    }

    fun resize(value: Int) {
        cardChanged = true
        card.scalePercent = ClusterNavOverlayOffsets.clampScale(value)
        bounds = bounds()
        update()
    }

    fun toggleMap() {
        if (!adjustable) return
        mapMode = !mapMode
        update()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        fit = min((w - 2 * grab) / screenW, (h - 2 * grab) / screenH).coerceAtLeast(.01f)
        frame.set(-screenW * fit / 2, -screenH * fit / 2, screenW * fit / 2, screenH * fit / 2)
        frame.offset(w / 2f, h / 2f)
        opening?.let {
            aperture.set(frame.left + it[0] * frame.width() / 1920, frame.top + it[1] * frame.height() / 720,
                frame.left + it[2] * frame.width() / 1920, frame.top + it[3] * frame.height() / 720)
        }
        update()
    }

    private fun update() {
        // Kadrandaki sabit ok, gizlenen kartın konumunu değiştirmesin.
        if (style != Style.THEME) {
            card.offsetXDp = card.offsetXDp.coerceIn(bounds.minX, bounds.maxX)
            card.offsetYDp = card.offsetYDp.coerceIn(bounds.minY, bounds.maxY)
        }
        val factor = fit * card.scalePercent / (100 * density)
        val left = frame.left + (baseX + card.offsetXDp) * fit
        val top = frame.top + (baseY + card.offsetYDp) * fit
        cardRect.set(left, top, left + sample.width * factor, top + sample.height * factor)
        val box = windowBox
        if (adjustable && box != null && automatic != null) {
            val px = fit / metrics.density
            windowRect.set(frame.left + box[0] * px, frame.top + box[1] * px,
                frame.left + box[2] * px, frame.top + box[3] * px)
            arrowX = windowRect.centerX()
            // Örnek ok, ilk konumunun pencere yüksekliğine oranını korur.
            val fromBottom = aperture.height() * .32f / ((automatic[3] - automatic[1]) * px)
            arrowY = windowRect.bottom - fromBottom * windowRect.height()
            blocked = style != Style.THEME && cardChanged && aperture.contains(arrowX, arrowY) &&
                cardRect.intersects(arrowX - handle, arrowY - handle, arrowX + handle, arrowY + handle)
        }
        invalidate()
        changed()
    }

    override fun onDraw(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = surface
        canvas.drawRoundRect(frame, handle, handle, paint)
        if (!aperture.isEmpty) drawMap(canvas)
        if (mapMode) {
            drawGrip(canvas, windowRect.left, windowRect.top, true)
            drawGrip(canvas, windowRect.right, windowRect.top, false)
            drawGrip(canvas, windowRect.left, windowRect.bottom, false)
            drawGrip(canvas, windowRect.right, windowRect.bottom, true)
        } else if (style == Style.THEME) {
            // Kadrandaki örnek göstergeyi harita açıklığının daha geniş olan yanında çiz.
            val left = !aperture.isEmpty && aperture.left - frame.left > frame.right - aperture.right
            val space = when {
                aperture.isEmpty -> frame.width()
                left -> aperture.left - frame.left
                else -> frame.right - aperture.right
            }
            val size = min(frame.height() * .62f, space * .85f).coerceAtLeast(frame.height() * .25f)
            val x = if (aperture.isEmpty) frame.centerX() else if (left) frame.left + space / 2 else frame.right - space / 2
            canvas.save()
            canvas.translate(x.coerceIn(frame.left + size / 2, frame.right - size / 2) - size / 2, frame.centerY() - size / 2)
            canvas.scale(size / sample.width, size / sample.height)
            sample.draw(canvas)
            canvas.restore()
        } else {
            canvas.save()
            canvas.translate(cardRect.left, cardRect.top)
            val scale = cardRect.width() / sample.width
            canvas.scale(scale, scale)
            sample.draw(canvas)
            canvas.restore()
            paint.color = if (blocked) UiStyles.color(context, R.color.statusError) else accent
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            canvas.drawRoundRect(cardRect, 6 * density, 6 * density, paint)
            drawGrip(canvas, cardRect.right, cardRect.bottom, true)
        }
    }

    private fun drawMap(canvas: Canvas) {
        paint.color = inner
        canvas.drawRect(aperture, paint)
        val area = if (adjustable) windowRect else aperture
        canvas.save()
        if (!mapMode) canvas.clipRect(aperture)
        canvas.clipRect(area)
        paint.color = accent
        paint.alpha = 28
        canvas.drawRect(area, paint)
        paint.alpha = 50
        paint.strokeWidth = 2 * density
        val step = maxOf(24 * density, area.height() / 5)
        var x = area.left
        while (x < area.right + step) {
            canvas.drawLine(x, area.top, x - step, area.bottom, paint)
            x += step
        }
        var y = area.top - step
        while (y < area.bottom) {
            canvas.drawLine(area.left, y, area.right, y + step, paint)
            y += step
        }
        if (adjustable) {
            paint.color = accent
            arrow.reset()
            arrow.moveTo(arrowX, arrowY - handle)
            arrow.lineTo(arrowX + handle * .8f, arrowY + handle)
            arrow.lineTo(arrowX, arrowY + handle * .6f)
            arrow.lineTo(arrowX - handle * .8f, arrowY + handle)
            arrow.close()
            canvas.drawPath(arrow, paint)
        }
        canvas.restore()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * density
        paint.color = when {
            arrowOutside -> UiStyles.color(context, R.color.statusWarning)
            mapMode -> outline
            else -> accent
        }
        if (mapMode) paint.pathEffect = dashed
        canvas.drawRect(aperture, paint)
        paint.pathEffect = null
        if (mapMode) {
            paint.color = accent
            paint.strokeWidth = 3 * density
            canvas.drawRect(windowRect, paint)
        }
    }

    private fun drawGrip(canvas: Canvas, x: Float, y: Float, descending: Boolean) {
        paint.style = Paint.Style.FILL
        paint.color = accent
        canvas.drawCircle(x, y, handle, paint)
        paint.color = UiStyles.textOnColor(accent)
        paint.strokeWidth = 2 * density
        val d = handle * .45f
        val v = if (descending) d else -d
        canvas.drawLine(x - d, y - v, x + d, y + v, paint)
        canvas.drawLine(x + d, y + v, x + d, y, paint)
        canvas.drawLine(x, y + v, x + d, y + v, paint)
        canvas.drawLine(x - d, y - v, x - d, y, paint)
        canvas.drawLine(x, y - v, x - d, y - v, paint)
    }

    private fun hitWindow(x: Float, y: Float): Handle? {
        val left = abs(x - windowRect.left) < min(grab, windowRect.width() * .4f)
        val right = abs(x - windowRect.right) < min(grab, windowRect.width() * .4f)
        val top = abs(y - windowRect.top) < min(grab, windowRect.height() * .4f)
        val bottom = abs(y - windowRect.bottom) < min(grab, windowRect.height() * .4f)
        return when {
            left && top -> Handle.TOP_LEFT
            right && top -> Handle.TOP_RIGHT
            left && bottom -> Handle.BOTTOM_LEFT
            right && bottom -> Handle.BOTTOM_RIGHT
            windowRect.contains(x, y) -> Handle.MOVE
            else -> null
        }
    }

    private var grip: Handle? = null
    private var originalBox: IntArray? = null
    private var startX = 0f
    private var startY = 0f
    private var originalX = 0
    private var originalY = 0
    private var originalScale = 100

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                grip = when {
                    mapMode -> hitWindow(startX, startY) ?: return false
                    style == Style.THEME -> return false
                    abs(startX - cardRect.right) < grab && abs(startY - cardRect.bottom) < grab -> Handle.BOTTOM_RIGHT
                    cardRect.contains(startX, startY) -> Handle.MOVE
                    else -> return false
                }
                originalBox = windowBox
                originalX = card.offsetXDp
                originalY = card.offsetYDp
                originalScale = card.scalePercent
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val active = grip ?: return false
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    grip = null
                }
                val dx = (event.x - startX) / fit
                val dy = (event.y - startY) / fit
                if (mapMode) {
                    windowBox = ClusterMapWindow.adjust(originalBox, metrics.widthPixels, metrics.heightPixels,
                        minSize, active, (dx * metrics.density).roundToInt(), (dy * metrics.density).roundToInt())
                } else if (active == Handle.MOVE) {
                    card.offsetXDp = originalX + dx.roundToInt()
                    card.offsetYDp = originalY + dy.roundToInt()
                    cardChanged = true
                } else {
                    val w = cardWidth.toFloat()
                    val h = sample.height / density
                    resize(originalScale + ((dx * w + dy * h) * 100 / (w*w + h*h)).roundToInt())
                    return true
                }
                update()
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                grip = null
                if (mapMode) {
                    windowBox = originalBox
                    update()
                }
            }
        }
        return true
    }
}

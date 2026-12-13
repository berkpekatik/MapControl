package com.mapcontrol.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import com.mapcontrol.vehicle.VehicleMetricsRepository
import com.mapcontrol.vehicle.VehicleMetricsSnapshot
import kotlin.math.sin

/** Kar efekti açık mı (Ayarlar > "Kar efekti"); varsayılan açık. Sezon [SnowSeason] ayrıca denetlenir. */
object SnowPrefs {
    const val PREFS_NAME = "launcher_settings"
    const val KEY = "snow_effect"

    @JvmStatic fun enabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY, true)

    @JvmStatic fun setEnabled(context: Context, on: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}

/**
 * Sahnenin üstünde hafif kar katmanı. Dokunuşu almaz; Filament'a dokunmaz (talep üzerine çizen 3D'yi uyandırmaz).
 * Kareler yalnızca: sezon + ayar açık + görünür pencere + sahne görünür + araç duruyorken akar; aksi halde kare
 * isteği hiç yoktur. Çizim ~25 FPS, diziler önceden ayrılmış, tek Paint.
 */
internal class SnowView(context: Context) : View(context), Choreographer.FrameCallback {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val x = FloatArray(MAX)
    private val y = FloatArray(MAX)
    private val r = FloatArray(MAX)
    private val vy = FloatArray(MAX)
    private val phase = FloatArray(MAX)
    private val a = IntArray(MAX)
    private var count = 0
    private var seeded = false
    private var rnd = 0x2545F491

    private var hostVisible = false
    private var moving = false
    private var wanted = false
    private var running = false
    private var fade = 0f
    private var lastNanos = 0L
    private var seasonOk = false
    private var enabledPref = true

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(SnowPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == SnowPrefs.KEY) post { evaluate() }
    }
    private val metricsListener = VehicleMetricsRepository.Listener { snap -> onSnapshot(snap) }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = INVISIBLE
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean = false

    override fun hasOverlappingRendering(): Boolean = false

    fun setHostVisible(v: Boolean) {
        hostVisible = v
        evaluate()
    }

    private fun onSnapshot(snap: VehicleMetricsSnapshot) {
        val m = LauncherSafeArea.isMoving(snap)
        post { if (m != moving) { moving = m; evaluate() } }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        val repo = VehicleMetricsRepository.getInstance(context.applicationContext)
        moving = LauncherSafeArea.isMoving(repo.currentSnapshot())
        repo.addListener(metricsListener)
        evaluate()
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        VehicleMetricsRepository.getInstance(context.applicationContext).removeListener(metricsListener)
        stopFrames()
        fade = 0f
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        evaluate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        seeded = false
        count = if (w <= 0 || h <= 0) 0 else (BASE_COUNT * (w.toLong() * h) / BASE_AREA).toInt().coerceIn(30, MAX)
        if (running && count > 0) seed()
        evaluate()
    }

    private fun evaluate() {
        seasonOk = SnowSeason.isActiveNow()
        enabledPref = SnowPrefs.enabled(context)
        wanted = seasonOk && enabledPref && hostVisible && !moving && isAttachedToWindow &&
            windowVisibility == VISIBLE && width > 0 && height > 0 && count > 0
        if (wanted || fade > 0f) startFrames() else stopFrames()
        if (!wanted && fade <= 0f && visibility != INVISIBLE) visibility = INVISIBLE
    }

    private fun startFrames() {
        if (running) return
        if (!seeded) seed()
        visibility = VISIBLE
        running = true
        lastNanos = 0L
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stopFrames() {
        if (!running) return
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dtNs = if (lastNanos == 0L) FRAME_NS else frameTimeNanos - lastNanos
        if (dtNs < FRAME_NS - SLACK_NS) {
            Choreographer.getInstance().postFrameCallback(this)
            return
        }
        lastNanos = frameTimeNanos
        val dt = (dtNs / 1_000_000_000f).coerceAtMost(0.1f)
        fade = if (wanted) minOf(1f, fade + dt / FADE_S) else maxOf(0f, fade - dt / FADE_OUT_S)
        if (!wanted && fade <= 0f) {
            running = false
            visibility = INVISIBLE
            return
        }
        step(dt, frameTimeNanos / 1_000_000_000f)
        invalidate()
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun next(): Float {
        rnd = rnd xor (rnd shl 13); rnd = rnd xor (rnd ushr 17); rnd = rnd xor (rnd shl 5)
        return (rnd ushr 8) / 16777216f
    }

    private fun seed() {
        val w = width.toFloat()
        val h = height.toFloat()
        for (i in 0 until count) {
            x[i] = next() * w
            y[i] = next() * h
            respawnShape(i)
        }
        seeded = true
    }

    private fun respawnShape(i: Int) {
        val d = resources.displayMetrics.density
        val depth = next()
        r[i] = (1.2f + depth * 2.6f) * d
        vy[i] = (22f + depth * 40f) * d
        phase[i] = next() * 6.2831855f
        a[i] = (110 + depth * 120).toInt()
    }

    private fun step(dt: Float, t: Float) {
        val h = height.toFloat()
        val w = width.toFloat()
        for (i in 0 until count) {
            y[i] += vy[i] * dt
            x[i] += sin(t * 0.8f + phase[i]) * 14f * dt * (r[i] / 3f)
            if (y[i] - r[i] > h) {
                y[i] = -r[i]
                x[i] = next() * w
                respawnShape(i)
            }
            if (x[i] < -r[i]) x[i] = w + r[i] else if (x[i] > w + r[i]) x[i] = -r[i]
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (fade <= 0f) return
        for (i in 0 until count) {
            paint.alpha = (a[i] * fade).toInt()
            canvas.drawCircle(x[i], y[i], r[i], paint)
        }
    }

    private companion object {
        const val MAX = 140
        const val BASE_COUNT = 80
        const val BASE_AREA = 1920L * 720L
        const val FRAME_NS = 40_000_000L
        const val SLACK_NS = 6_000_000L
        const val FADE_S = 1.2f
        const val FADE_OUT_S = 0.35f
    }
}

package com.mapcontrol.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import com.mapcontrol.R
import com.mapcontrol.util.DiagJournal

/**
 * 3D araçta cama ya da tavana dokununca açılan düğme balonu. Hiçbir şey düğmeye basılmadan araca gitmez. Açıkken araç
 * durumu düzenli okunur (perde açılınca aynı balon tavan düğmelerine döner); basışta koşullar yeniden okunup denetlenir.
 * Dışarı dokununca ya da bir şey hareket etmiyorken [IDLE_CLOSE_MS] sonra kapanır.
 */
internal class GlassMenu(private val activity: Activity) {

    private val main = Handler(Looper.getMainLooper())
    private val io = LauncherIo.serial()
    private var open: Session? = null

    /** [outline] dokunulan camın pencere koordinatındaki köşeleri; [tapX] / [tapY] dokunuş yeri (pencere). */
    fun show(target: GlassTarget, outline: List<FloatArray>, tapX: Float, tapY: Float, anchor: View, onClosed: () -> Unit) {
        dismiss()
        if (activity.isFinishing || activity.isDestroyed || !anchor.isAttachedToWindow) { onClosed(); return }
        open = Session(target, outline, tapX, tapY, onClosed).also { it.start(anchor) }
    }

    fun dismiss() {
        open?.popup?.dismiss()
    }

    private inner class Session(
        private val target: GlassTarget,
        outline: List<FloatArray>,
        private val tapX: Float,
        private val tapY: Float,
        private val onClosed: () -> Unit,
    ) {
        private val car = GlassCar.create(activity)
        private var allWindows = false
        private var readings: GlassReadings? = null
        private var shown: Pair<String, GlassMenuState?>? = null
        /** Komuttan sonra araç durumu güncellenene kadar düğmeler gizli: ikinci basış hareketi ters çevirmesin. */
        private var busyUntil = 0L
        private var lastActivity = SystemClock.uptimeMillis()

        private val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GlassDrawable(activity, Sahne.PANEL_RADIUS_DP, shadow = 0.6f)
            val p = activity.dp(PAD_DP)
            setPadding(p, p, p, p)
            isClickable = true
        }
        private val scrim = FrameLayout(activity).apply {
            clipChildren = false
            isClickable = true
            setOnClickListener { popup?.dismiss() }
            addView(Highlight(activity, outline), FrameLayout.LayoutParams(MATCH, MATCH))
            addView(card, FrameLayout.LayoutParams(activity.dp(WIDTH_DP), WRAP))
        }
        var popup: PopupWindow? = null
        /** Önceki okuma bitmeden yenisi kuyruğa girmez (yavaş araç servisinde birikip düğmeyi bekletmesin). */
        private var reading = false
        private var noDataLogged = false

        private val tick = object : Runnable {
            override fun run() {
                if (popup == null) return
                refresh()
                val r = readings
                if (r != null && GlassLogic.moving(r)) lastActivity = SystemClock.uptimeMillis()
                if (SystemClock.uptimeMillis() - lastActivity > IDLE_CLOSE_MS) popup?.dismiss()
                else main.postDelayed(this, POLL_MS)
            }
        }

        fun start(anchor: View) {
            val decor = activity.window.decorView
            popup = PopupWindow(scrim, decor.width, decor.height, false).apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                isTouchable = true
                isClippingEnabled = false
                setOnDismissListener {
                    popup = null
                    main.removeCallbacks(tick)
                    if (open === this@Session) open = null
                    onClosed()
                }
            }
            render()
            popup?.showAtLocation(anchor, Gravity.NO_GRAVITY, 0, 0)
            main.post(tick)
        }

        private fun refresh() {
            if (reading) return
            reading = true
            io.runSafely {
                val r = try {
                    car.read()
                } catch (t: Throwable) {
                    DiagJournal.event("Cam", "okuma hatası: $t")
                    null
                }
                main.post {
                    reading = false
                    if (r != null) { readings = r; render() }
                }
            }
        }

        /** "Veri okunamadı" araçta teşhis edilebilsin: balon başına bir kez ham okumalar günlüğe. */
        private fun logNoData(r: GlassReadings, state: GlassMenuState) {
            if (state.note != GlassNote.NO_DATA || noDataLogged) return
            noDataLogged = true
            DiagJournal.event("Cam", "veri yok hedef=${title()} $r")
        }

        private fun title(): String = activity.getString(
            when {
                target == GlassTarget.Roof -> R.string.launcher_glass_roof
                allWindows -> R.string.launcher_glass_all
                else -> WINDOWS[(target as GlassTarget.Window).index].label
            },
        )

        private fun render() {
            if (popup == null) return
            val r = readings
            val busy = SystemClock.uptimeMillis() < busyUntil
            val state = when {
                r == null -> null
                busy -> GlassMenuState()
                else -> menu(r, allWindows)
            }
            if (r != null && state != null) logNoData(r, state)
            val key = title() to state
            if (key == shown) return
            if (shown != null) lastActivity = SystemClock.uptimeMillis()
            shown = key
            card.removeAllViews()
            card.addView(sahneText(activity, 18f, Sahne.INK, 600).apply { text = key.first })
            val note = when {
                r == null -> R.string.launcher_glass_reading
                busy -> R.string.launcher_glass_sent
                else -> state?.note?.let(::noteText)
            }
            if (note != null) card.addView(sahneText(activity, 15f, Sahne.INK_3, 400).apply { setText(note) },
                LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = activity.dp(6) })
            state?.actions?.forEach { a ->
                card.addView(button(a), LinearLayout.LayoutParams(MATCH, activity.dp(BUTTON_DP)).apply { topMargin = activity.dp(8) })
            }
            place()
        }

        private fun menu(r: GlassReadings, all: Boolean): GlassMenuState {
            if (target != GlassTarget.Roof || CarModel.active != CarModel.OMODA5) return GlassLogic.menu(r, target, all)
            val state = GlassLogic.roofMenu(r.copy(shade = RoofDecode.SHADE_UNSUPPORTED))
            return state.copy(actions = state.actions.filter { it.allowedOnCompactRoof() })
        }

        /** Kart dokunuşun üstünde (yer yoksa altında), ekranın kenar payı içinde. */
        private fun place() {
            val decor = activity.window.decorView
            val w = activity.dp(WIDTH_DP)
            card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val h = card.measuredHeight
            val g = activity.dp(GUTTER_DP)
            val lp = card.layoutParams as FrameLayout.LayoutParams
            lp.leftMargin = (tapX.toInt() - w / 2).coerceIn(g, maxOf(g, decor.width - w - g))
            val above = tapY.toInt() - h - activity.dp(GAP_DP)
            lp.topMargin = if (above >= g) above
            else (tapY.toInt() + activity.dp(GAP_DP)).coerceAtMost(maxOf(g, decor.height - h - g))
            card.layoutParams = lp
        }

        private fun button(a: GlassAction) = sahneText(activity, 17f, Sahne.INK, 500).apply {
            setText(actionText(a))
            gravity = Gravity.CENTER
            background = GlassDrawable(activity, Sahne.PILL_RADIUS_DP, shadow = 0.3f, control = true)
            isClickable = true
            isFocusable = true
            setOnClickListener { press(a) }
            pressFeedback()
        }

        private fun press(a: GlassAction) {
            lastActivity = SystemClock.uptimeMillis()
            if (a == GlassAction.ALL_MENU) {
                allWindows = true
                render()
                return
            }
            if (SystemClock.uptimeMillis() < busyUntil) return
            busyUntil = SystemClock.uptimeMillis() + BUSY_MS
            render()
            val all = allWindows
            io.runSafely {
                val r = car.read()
                val allowed = a in menu(r, all).actions
                val sent = allowed && car.send(a, target, r)
                main.post {
                    readings = r
                    if (!sent) busyUntil = 0L
                    // Cam komutu tek seferlik: balon kapanır. Perde / tavan: açık kalır, sıradaki düğmeler gelir.
                    if (sent && target is GlassTarget.Window) popup?.dismiss() else render()
                }
            }
        }
    }

    /** Dokunulan camın ince vurgusu. */
    @SuppressLint("ViewConstructor")
    private class Highlight(context: Context, private val outline: List<FloatArray>) : View(context) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (Sahne.ICE and 0x00FFFFFF) or 0x30000000 }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = context.dpF(2f)
            strokeJoin = Paint.Join.ROUND
            color = Sahne.ICE
        }
        private val path = Path()
        private val at = IntArray(2)

        override fun onDraw(canvas: Canvas) {
            if (outline.isEmpty()) return
            getLocationInWindow(at)
            path.reset()
            outline.forEachIndexed { i, p ->
                if (i == 0) path.moveTo(p[0] - at[0], p[1] - at[1]) else path.lineTo(p[0] - at[0], p[1] - at[1])
            }
            path.close()
            canvas.drawPath(path, fill)
            canvas.drawPath(path, line)
        }
    }

    private fun actionText(a: GlassAction): Int = when (a) {
        GlassAction.WINDOW_OPEN -> R.string.launcher_glass_open
        GlassAction.WINDOW_CLOSE -> R.string.launcher_glass_close
        GlassAction.ALL_MENU -> R.string.launcher_glass_all
        GlassAction.ALL_OPEN -> R.string.launcher_glass_all_open
        GlassAction.ALL_VENT -> R.string.launcher_glass_all_vent
        GlassAction.ALL_CLOSE -> R.string.launcher_glass_all_close
        GlassAction.SHADE_OPEN -> R.string.launcher_glass_shade_open
        GlassAction.SHADE_CLOSE -> R.string.launcher_glass_shade_close
        GlassAction.ROOF_TILT -> R.string.launcher_glass_tilt
        GlassAction.ROOF_HALF -> R.string.launcher_glass_half
        GlassAction.ROOF_FULL -> R.string.launcher_glass_full
        GlassAction.ROOF_CLOSE -> R.string.launcher_glass_roof_close
    }

    private fun noteText(n: GlassNote): Int = when (n) {
        GlassNote.NO_DATA -> R.string.launcher_glass_no_data
        GlassNote.UNSUPPORTED -> R.string.launcher_glass_unsupported
        GlassNote.ACCESSORY_POWER -> R.string.launcher_glass_accessory
        GlassNote.CAR_LOCKED -> R.string.launcher_glass_locked
        GlassNote.WINDOW_LOCK -> R.string.launcher_glass_window_lock
        GlassNote.DOOR_OPEN -> R.string.launcher_glass_door_open
        GlassNote.SHADE_OPENING -> R.string.launcher_glass_shade_opening
        GlassNote.SHADE_CLOSING -> R.string.launcher_glass_shade_closing
        GlassNote.ROOF_MOVING -> R.string.launcher_glass_roof_moving
    }

    private companion object {
        val WINDOWS = listOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RF, BodyPart.WINDOW_LR, BodyPart.WINDOW_RR)
        const val WIDTH_DP = 260
        const val BUTTON_DP = 56
        const val PAD_DP = 16
        const val GUTTER_DP = 24
        const val GAP_DP = 36
        const val POLL_MS = 600L
        const val BUSY_MS = 1_500L
        const val IDLE_CLOSE_MS = 8_000L
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        const val WRAP = FrameLayout.LayoutParams.WRAP_CONTENT
    }
}

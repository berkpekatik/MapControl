package com.mapcontrol.ui.setup

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.core.graphics.ColorUtils
import com.mapcontrol.R
import com.mapcontrol.ui.theme.UiStyles
import kotlin.math.roundToInt

/** A single, responsive setup sheet. On a wide dashboard the actions stay visible as the two columns scroll. */
internal class SetupPage(val ctx: Activity, step: Step?, back: (() -> Unit)?) {
    private val config = ctx.resources.configuration
    private val wide = config.screenWidthDp >= 940 && config.screenWidthDp > config.screenHeightDp
    private val compact = config.screenHeightDp < 620
    private val inset = if (compact) 20 else 36
    // Account for the keyboard and OEM bars even when screenHeightDp stays unchanged.
    val root = object : FrameLayout(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val params = sheet.layoutParams
            params.width = minOf(dp(maxWidth), MeasureSpec.getSize(widthMeasureSpec))
            params.height = minOf(dp(maxHeight), MeasureSpec.getSize(heightMeasureSpec))
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }
    private val gap = if (compact) 10 else 28
    private val maxWidth = minOf(config.screenWidthDp - gap * 2, if (wide) 1440 else 780)
    private val maxHeight = minOf(config.screenHeightDp - gap * 2, if (wide) 780 else 1100)
    private val sheet = column()
    private val intro = column()
    val choices = column()
    private val footer = column()
    val accent = color(R.color.textAccent)
    val ink = color(R.color.textPrimary)
    val muted = color(R.color.textSecondaryCool)
    val line = color(R.color.outlineSubtle)
    private val panel = color(R.color.glassFill)
    private val track = color(R.color.surfaceCardInner)
    fun color(id: Int) = UiStyles.color(ctx, id)
    fun dp(n: Int) = (n * ctx.resources.displayMetrics.density).roundToInt()
    fun str(id: Int) = ctx.getString(id)
    fun column() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    fun row() = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
    fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    fun weighted() = LinearLayout.LayoutParams(0, -2, 1f)
    fun shape(fill: Int, radius: Int, stroke: Int = 0) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(fill)
        if (stroke != 0) setStroke(dp(2), stroke)
    }
    fun text(value: CharSequence, size: Int = 19, tint: Int = ink, bold: Boolean = false) = TextView(ctx).apply {
        text = value
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat())
        setTextColor(tint)
        UiStyles.setFontStyle(this, if (bold) Typeface.BOLD else Typeface.NORMAL)
        includeFontPadding = false
        setLineSpacing(dp(2).toFloat(), 1f)
    }
    fun icon(res: Int, tint: Int = accent) = ImageView(ctx).apply {
        setImageResource(res)
        setColorFilter(tint)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    fun clickable(v: View, action: () -> Unit) {
        v.isFocusable = true
        v.foreground = RippleDrawable(ColorStateList.valueOf(ColorUtils.setAlphaComponent(accent, 36)), null, shape(Color.WHITE, 18))
        v.setOnClickListener { if (v.isAttachedToWindow) action() }
    }

    init {
        UiStyles.setRootBackground(root)
        root.addView(sheet, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        sheet.background = shape(panel, 36)
        sheet.elevation = dp(5).toFloat()
        sheet.setPadding(dp(inset), dp(inset / 2), dp(inset), dp(inset))
        val header = FrameLayout(ctx)
        val dots = row()
        val smallHeader = maxWidth - inset * 2 < 440
        if (step != null) for (i in 0..Step.FINISH.section) {
            val active = i == step.section
            dots.addView(View(ctx).apply { background = shape(if (active) accent else line, 8) },
                LinearLayout.LayoutParams(dp(if (active) 26 else if (smallHeader) 6 else 9), dp(9)).apply {
                    marginStart = dp(if (smallHeader) 4 else 6)
                })
        }
        header.addView(dots, FrameLayout.LayoutParams(-2, -2, if (smallHeader) Gravity.END or Gravity.CENTER_VERTICAL else Gravity.CENTER))
        if (back != null) {
            val previous = row()
            previous.addView(icon(R.drawable.ic_mdi_arrow_left), LinearLayout.LayoutParams(dp(25), dp(25)))
            previous.addView(text(str(R.string.menu_setup_back), 18, accent, true).apply { setPadding(dp(8), 0, dp(12), 0) })
            clickable(previous, back)
            header.addView(previous, FrameLayout.LayoutParams(-2, -1, Gravity.START))
        }
        if (step != null || back != null) sheet.addView(header, LinearLayout.LayoutParams(-1, dp(50)))
        val body = if (wide) row() else column()
        val right = column()
        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val contents = column().apply {
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        intro.gravity = Gravity.CENTER
        if (wide) {
            intro.setPadding(dp(20), 0, dp(36), 0)
            body.addView(ScrollView(ctx).apply {
                isFillViewport = true
                addView(intro, ViewGroup.LayoutParams(-1, -2))
            }, LinearLayout.LayoutParams(0, -1, .88f))
            body.addView(right, LinearLayout.LayoutParams(0, -1, 1.12f))
        } else {
            contents.addView(intro, lp())
            body.addView(right, LinearLayout.LayoutParams(-1, -1))
        }
        contents.addView(choices, lp(if (wide) 0 else 22))
        scroll.addView(contents, ViewGroup.LayoutParams(-1, -2))
        right.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        right.addView(footer, lp(6))
        sheet.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    fun heading(symbol: Int, title: String, subtitle: String) {
        val size = if (compact) 84 else 136
        val hero = icon(symbol).apply {
            val pad = dp(size / 4)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                ColorUtils.blendARGB(panel, accent, .18f), ColorUtils.blendARGB(panel, accent, .045f)
            )).apply { shape = GradientDrawable.OVAL }
            if (symbol == R.mipmap.ic_launcher) {
                clearColorFilter()
                setImageDrawable(resources.getDrawableForDensity(R.mipmap.ic_launcher_foreground,
                    DisplayMetrics.DENSITY_XXXHIGH, ctx.theme))
                setPadding(0, 0, 0, 0)
                background = shape(Color.BLACK, 30)
                clipToOutline = true
            }
        }
        heading(hero, title, subtitle, dp(size), dp(size))
    }

    fun heading(art: View, title: String, subtitle: String, width: Int = -1, height: Int = -2) {
        intro.addView(art, LinearLayout.LayoutParams(width, height))
        intro.addView(text(title, if (compact) 31 else 39, ink, true).apply {
            isAccessibilityHeading = true
            letterSpacing = -.025f
            breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED
        }, lp(if (compact) 14 else 26))
        intro.addView(text(subtitle, if (compact) 17 else 20, muted).apply { setLineSpacing(dp(5).toFloat(), 1f) }, lp(14))
    }
    fun heading(symbol: Int, title: Int, subtitle: Int) = heading(symbol, str(title), str(subtitle))

    fun introNote(label: String, detail: String) {
        val card = column().apply {
            background = tile(false)
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }
        val caption = row().apply { gravity = Gravity.CENTER }
        caption.addView(icon(R.drawable.ic_mdi_lock), LinearLayout.LayoutParams(dp(20), dp(20)))
        caption.addView(text(label, 17, accent, true).apply { setPadding(dp(8), 0, 0, 0) })
        card.addView(caption, lp())
        card.addView(text(detail, 16, muted).apply { setLineSpacing(dp(4).toFloat(), 1f) }, lp(8))
        intro.addView(card, lp(24))
    }

    fun group(title: Int, items: List<View>) {
        if (items.isEmpty()) return
        choices.addView(text(str(title), 17, muted, true).apply {
            gravity = Gravity.START
            isAccessibilityHeading = true
            setPadding(dp(10), 0, 0, 0)
        }, lp(if (choices.childCount == 0) 0 else 14))
        val columns = if (config.screenWidthDp < 660 || (wide && config.screenWidthDp < 1150)) 1 else 2
        items.chunked(columns).forEach { cells ->
            val line = row()
            cells.forEach { cell ->
                line.addView(cell, weighted().apply {
                    height = -1
                    setMargins(dp(4), 0, dp(4), 0)
                })
            }
            choices.addView(line, lp(6))
        }
    }

    /** The whole row is tappable. A pending confirmation never changes the visible state. */
    fun toggle(label: String, image: Int, selected: Boolean, request: (Boolean, () -> Unit) -> Unit): View {
        val item = row().apply {
            minimumHeight = dp(if (compact) 56 else 59)
            setPadding(dp(15), dp(10), dp(15), dp(10))
        }
        val glyph = icon(image)
        item.addView(glyph, LinearLayout.LayoutParams(dp(26), dp(26)))
        item.addView(text(label, 17, ink, true).apply {
            gravity = Gravity.START
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(dp(10), 0, dp(8), 0)
        }, weighted())
        val control = FrameLayout(ctx)
        val thumb = View(ctx).apply {
            background = shape(Color.WHITE, 12)
            elevation = dp(1).toFloat()
        }
        control.addView(thumb, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER_VERTICAL))
        control.setPadding(dp(3), 0, dp(3), 0)
        item.addView(control, LinearLayout.LayoutParams(dp(48), dp(28)))
        var checked = selected
        fun display(on: Boolean) {
            checked = on
            item.background = tile(on)
            glyph.setColorFilter(if (on) accent else muted)
            control.background = shape(if (on) accent else ColorUtils.blendARGB(track, muted, .43f), 14)
            thumb.translationX = if (on) dp(20).toFloat() else 0f
        }
        display(selected)
        item.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: android.view.accessibility.AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Switch::class.java.name
                info.isCheckable = true
                info.isChecked = checked
                info.text = label
            }
        }
        clickable(item) {
            val next = !checked
            request(next) { display(next) }
        }
        return item
    }

    fun note(message: CharSequence, tint: Int = muted) {
        choices.addView(text(message, 17, tint), lp(12))
    }
    fun tile(selected: Boolean) = shape(if (selected) ColorUtils.blendARGB(panel, accent, .09f) else track,
        19, if (selected) accent else 0)

    fun option(label: String, detail: String = "", selected: Boolean = false, symbol: Int = 0,
               trailing: String = "", action: (() -> Unit)? = null): LinearLayout {
        val item = row()
        item.background = tile(selected)
        item.isSelected = selected
        item.minimumHeight = dp(if (compact) 60 else 76)
        item.setPadding(dp(20), dp(14), dp(20), dp(14))
        if (symbol != 0) item.addView(icon(symbol), LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(16) })
        val labels = column()
        labels.addView(text(label, 20, ink, true).apply { gravity = Gravity.START }, lp())
        if (detail.isNotEmpty()) labels.addView(text(detail, 16, muted).apply { gravity = Gravity.START }, lp(5))
        item.addView(labels, weighted())
        if (trailing.isNotEmpty()) {
            item.addView(text(trailing, 17, accent, true).apply { maxWidth = dp(175); setPadding(dp(10), 0, 0, 0) })
        } else if (action != null || selected) {
            item.addView(icon(if (selected) R.drawable.ic_mdi_check else R.drawable.ic_mdi_chevron_right,
                if (selected) accent else muted), LinearLayout.LayoutParams(dp(26), dp(26)))
        }
        if (action != null) clickable(item, action)
        choices.addView(item, lp(10))
        return item
    }

    fun summaryRow(label: String, detail: String, symbol: Int = 0) {
        val item = row().apply {
            background = tile(false)
            minimumHeight = dp(54)
            setPadding(dp(16), dp(9), dp(16), dp(9))
        }
        if (symbol != 0) {
            item.addView(icon(symbol), LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(12) })
        }
        item.addView(text(label, 18, ink, true).apply { gravity = Gravity.START }, weighted())
        item.addView(text(detail, 17, muted).apply {
            gravity = Gravity.END
            setPadding(dp(8), 0, 0, 0)
        }, weighted())
        choices.addView(item, lp(6))
    }

    fun primary(label: Int = R.string.menu_setup_continue, action: () -> Unit): TextView {
        val button = text(str(label), 20, Color.WHITE, true).apply {
            background = shape(color(R.color.buttonPrimary), 18)
            minimumHeight = dp(if (compact) 54 else 66)
        }
        clickable(button, action)
        footer.addView(button, lp(6))
        return button
    }
    fun secondary(label: Int, action: () -> Unit) {
        val button = text(str(label), 18, accent, true).apply { minimumHeight = dp(54) }
        clickable(button, action)
        footer.addView(button, lp(5))
    }

    fun input(hint: String, type: Int, initial: String = "") = EditText(ctx).apply {
        inputType = type
        setSingleLine()
        setHint(hint)
        setText(initial)
        setSelection(initial.length)
        setTextColor(ink)
        setHintTextColor(muted)
        textSize = 21f
        background = shape(track, 18, line)
        setPadding(dp(22), dp(16), dp(22), dp(16))
        choices.addView(this, lp(12))
    }
}

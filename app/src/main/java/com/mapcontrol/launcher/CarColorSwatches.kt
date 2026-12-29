package com.mapcontrol.launcher

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * "Araç rengi" seçicisi: modele özel renk örnekleri ve altında adları; seçili olanın çevresinde vurgu halkası. Launcher'ın
 * Görünüm paneli ve MapControl'ın "Ana ekran" sekmesi aynı satırı kullanır (renkleri çağıran verir). Seçim
 * [CarColorPrefs]'e yazılır; açık Sahne aracı tercih dinleyicisiyle hemen yeni renge geçer.
 */
object CarColorSwatches {

    /**
     * @param ring seçili örneğin halka rengi (vurgu), [label] ad rengi, [outline] örneklerin ince kenarı (açık renkler
     * açık zeminde kaybolmasın), [labelSp] ad yazı boyu, [swatchDp] örnek çapı.
     */
    @JvmStatic
    fun build(
        context: Context,
        ring: Int,
        label: Int,
        outline: Int,
        labelSp: Float,
        swatchDp: Int,
        onPick: Runnable?,
    ): LinearLayout {
        return picker(context, ring, label, outline, labelSp, swatchDp, CarModel.compute(context),
            HomeScreenPrefs.is3dActive(context), CarColorPrefs.get(context)) { color ->
            if (color != CarColorPrefs.get(context)) CarColorPrefs.set(context, color)
            onPick?.run()
        }
    }

    internal fun picker(
        context: Context, ring: Int, label: Int, outline: Int, labelSp: Float, swatchDp: Int,
        model: CarModel, supports3DPaint: Boolean, current: CarColor, pick: (CarColor) -> Unit,
    ): LinearLayout {
        val paintModel = if (model == CarModel.JAECOO7 && !supports3DPaint) null else model
        val palette = CarPaintPalette.colors(model, supports3DPaint)
        fun labelFor(color: CarColor) = paintModel?.let { CarPaintPalette.label(it, color) } ?: color.label
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val rows = if (palette.size > 6 || model.usesTiggo7Rig || model == CarModel.OMODA5 || model == CarModel.JAECOO7) palette.chunked(4) else listOf(palette)
        for (colors in rows) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            colors.forEach { color ->
                val selected = color == current
                val dot = View(context).apply {
                    background = swatch(context, model, color, if (selected) ring else 0, outline, supports3DPaint)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val name = TextView(context).apply {
                    setText(labelFor(color))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, labelSp)
                    setTextColor(label)
                    gravity = Gravity.CENTER
                    maxLines = 2
                    if (selected) setTypeface(typeface, android.graphics.Typeface.BOLD)
                }
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    val p = context.dp(6)
                    setPadding(p, p, p, p)
                    addView(dot, LinearLayout.LayoutParams(context.dp(swatchDp), context.dp(swatchDp)))
                    addView(name, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = context.dp(8)
                    })
                    isClickable = true
                    isFocusable = true
                    isSelected = selected
                    contentDescription = context.getString(com.mapcontrol.R.string.launcher_car_color) + ": " + context.getString(labelFor(color))
                    setOnClickListener { pick(color) }
                    pressFeedback()
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }
            group.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        return group
    }

    /** Dolu daire; seçiliyse 3dp boşluklu vurgu halkası. */
    private fun swatch(context: Context, model: CarModel, color: CarColor, ring: Int, outline: Int, threeD: Boolean): LayerDrawable {
        val ringD = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0)
            if (ring != 0) setStroke(context.dp(3), ring)
        }
        val base = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (model == CarModel.JAECOO7 && !threeD) color.swatch else CarPaintPalette.bodyColor(model, color))
            setStroke(context.dp(1), outline)
        }
        val dot = if ((model != CarModel.JAECOO7 || threeD) && CarPaintPalette.isTwoTone(model, color)) {
            val roofColor = when (model) {
                CarModel.OMODA5 -> OmodaPaint.roofBlack
                CarModel.TIGGO7_PM -> CarPaintPalette.tiggo7ProMaxRoofColor
                else -> 0xFF111318.toInt()
            }
            val roof = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(roofColor) }
            LayerDrawable(arrayOf(base, ClipDrawable(roof, Gravity.TOP, ClipDrawable.VERTICAL).apply { level = 5000 }))
        } else base
        return LayerDrawable(arrayOf(ringD, dot)).apply {
            val i = context.dp(7)
            setLayerInset(1, i, i, i, i)
        }
    }
}

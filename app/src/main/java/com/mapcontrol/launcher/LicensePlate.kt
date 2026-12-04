package com.mapcontrol.launcher

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.util.TypedValue
import android.widget.*
import com.mapcontrol.R
import java.util.Locale

/** User-owned TR license plate artwork, shared by front and rear plate surfaces. */
internal object LicensePlate {
    private const val NUMBER = "license_plate_number"
    private const val DEFAULT_NUMBER = ""
    private const val HINT_EXAMPLE = "34 ABC 123"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    fun currentNumber(c: Context): String =
        prefs(c).getString(NUMBER, DEFAULT_NUMBER)?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    fun bitmap(c: Context, number: String? = null): Bitmap {
        val b = Bitmap.createBitmap(2048, 512, Bitmap.Config.ARGB_8888)
        draw(b, number ?: currentNumber(c))
        return b
    }

    private fun draw(b: Bitmap, number: String) {
        val canvas = Canvas(b).apply { scale(b.width / 1024f, b.height / 256f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Full-height face with a thin holder and no unused name strip.
        canvas.drawColor(Color.rgb(22, 24, 28))
        paint.color = Color.rgb(250, 250, 248)
        canvas.drawRoundRect(9f, 9f, 1015f, 247f, 12f, 12f, paint)
        paint.color = Color.rgb(0, 59, 158)
        canvas.drawRect(12f, 12f, 92f, 244f, paint)
        paint.color = Color.WHITE
        paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        paint.textSize = 46f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("TR", 52f, 226f, paint)

        val plateText = number.trim().replace(Regex("\\s+"), " ").uppercase(Locale.ROOT)
        if (plateText.isNotEmpty()) {
            paint.color = Color.rgb(12, 12, 12)
            paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = 200f
            val bounds = Rect()
            paint.getTextBounds(plateText, 0, plateText.length, bounds)
            // Actual ink height keeps the large lettering inside the frame; clamp against tiny punctuation.
            paint.textSize = (paint.textSize * (198f / bounds.height().coerceAtLeast(24))).coerceIn(60f, 260f)
            paint.getTextBounds(plateText, 0, plateText.length, bounds)
            val baseline = 128f - (bounds.top + bounds.bottom) / 2f
            val glyphs = plateText.codePoints().toArray().map { String(Character.toChars(it)) }
            val widths = glyphs.map { paint.measureText(it) }
            val tracking = 8f
            val naturalWidth = (widths.sum() + tracking * (glyphs.size - 1)).coerceAtLeast(1f)
            val scaleX = minOf(1.1f, 892f / naturalWidth)
            val drawnWidth = naturalWidth * scaleX
            val startX = 108f + (892f - drawnWidth) / 2f
            canvas.save()
            canvas.translate(startX, 0f)
            canvas.scale(scaleX, 1f)
            var x = 0f
            glyphs.forEachIndexed { index, glyph ->
                canvas.drawText(glyph, x, baseline, paint)
                x += widths[index] + tracking
            }
            canvas.restore()
        }
    }

    fun showEditor(c: Context, onSaved: (() -> Unit)? = null): AlertDialog {
        val density = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(12))
            setBackgroundColor(LauncherTheme.CARD)
        }

        val preview = ImageView(c).apply {
            adjustViewBounds = true
            setPadding(0, 0, 0, dp(14))
        }

        fun makeInput(hintText: String, maxLen: Int, initial: String): EditText {
            return EditText(c).apply {
                setSingleLine()
                hint = hintText
                setTextColor(LauncherTheme.TEXT)
                setHintTextColor(LauncherTheme.TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = GradientDrawable().apply {
                    setColor(LauncherTheme.CONTROL)
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), LauncherTheme.TRACK)
                }
                filters = arrayOf(InputFilter.LengthFilter(maxLen), InputFilter.AllCaps())
                setText(initial)
            }
        }

        fun makeLabel(t: String) = TextView(c).apply {
            text = t
            setTextColor(LauncherTheme.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(2), dp(10), 0, dp(4))
        }

        val number = makeInput(HINT_EXAMPLE, 15, currentNumber(c))

        val titleView = TextView(c).apply {
            setText(R.string.home_screen_plate_title)
            setTextColor(LauncherTheme.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(12))
        }

        box.addView(titleView)
        box.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        box.addView(makeLabel(c.getString(R.string.plate_editor_number)))
        box.addView(number)

        // Reuse a single preview instead of allocating a 4 MiB texture per keystroke.
        val previewBitmap = Bitmap.createBitmap(1024, 256, Bitmap.Config.ARGB_8888)
        draw(previewBitmap, currentNumber(c))
        preview.setImageBitmap(previewBitmap)
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                draw(previewBitmap, number.text.toString())
                preview.invalidate()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        }
        number.addTextChangedListener(watcher)

        val dialog = AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setView(box)
            .setNegativeButton(R.string.plate_editor_cancel, null)
            .setNeutralButton(R.string.plate_editor_reset, null)
            .setPositiveButton(R.string.plate_editor_save, null)
            .create()

        dialog.setOnDismissListener {
            number.removeTextChangedListener(watcher)
            preview.setImageDrawable(null)
            previewBitmap.recycle()
        }

        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(LauncherTheme.CARD)
                cornerRadius = dp(16).toFloat()
            })
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(LauncherTheme.TEXT_SECONDARY)
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
                setTextColor(LauncherTheme.TEXT_SECONDARY)
                setOnClickListener { number.setText(DEFAULT_NUMBER) }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                setTextColor(LauncherTheme.ACCENT)
                setOnClickListener {
                    val value = number.text.toString().trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
                    val changed = value != currentNumber(c)
                    if (changed) {
                        prefs(c).edit().putString(NUMBER, value).apply()
                    }
                    dialog.dismiss()
                    if (changed) onSaved?.invoke()
                }
            }
        }
        dialog.show()
        return dialog
    }

    internal fun embed(model: GlbModelData, plateBitmap: Bitmap) {
        val doc = model.document
        val materials = doc.getJSONArray("materials")
        val index = (0 until materials.length()).first { materials.getJSONObject(it).optString("name") == "NumberPlate" }
        val tex = materials.getJSONObject(index).getJSONObject("pbrMetallicRoughness").getJSONObject("baseColorTexture").getInt("index")
        val textures = doc.getJSONArray("textures")
        val images = doc.getJSONArray("images")
        val image = images.length()
        images.put(org.json.JSONObject())
        materials.getJSONObject(index).getJSONObject("pbrMetallicRoughness").getJSONObject("baseColorTexture").put("index", textures.length())
        textures.put(org.json.JSONObject(textures.getJSONObject(tex).toString()).put("source", image))
        // The GLB loader owns the sole plate texture and generates its mip chain.
        val samplers = doc.optJSONArray("samplers") ?: org.json.JSONArray().also { doc.put("samplers", it) }
        textures.getJSONObject(textures.length() - 1).put("sampler", samplers.length())
        samplers.put(org.json.JSONObject().put("minFilter", 9987).put("magFilter", 9729)
            .put("wrapS", 33071).put("wrapT", 33071))
        val plateMaterial = materials.getJSONObject(index)
        plateMaterial.getJSONObject("pbrMetallicRoughness")
            .put("baseColorFactor", org.json.JSONArray("[1,1,1,1]"))
            .put("metallicFactor", 0).put("roughnessFactor", 1)
        plateMaterial.put("extensions", org.json.JSONObject().put("KHR_materials_unlit", org.json.JSONObject()))
        val used = doc.optJSONArray("extensionsUsed") ?: org.json.JSONArray().also { doc.put("extensionsUsed", it) }
        if ((0 until used.length()).none { used.getString(it) == "KHR_materials_unlit" }) used.put("KHR_materials_unlit")
        val png = java.io.ByteArrayOutputStream()
        plateBitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
        val bin = java.io.ByteArrayOutputStream()
        bin.write(model.binary)
        while (bin.size() % 4 != 0) bin.write(0)
        val views = doc.getJSONArray("bufferViews")
        doc.getJSONArray("images").getJSONObject(image).put("bufferView", views.length()).put("mimeType", "image/png")
        views.put(org.json.JSONObject().put("buffer", 0).put("byteOffset", bin.size()).put("byteLength", png.size()))
        bin.write(png.toByteArray())
        while (bin.size() % 4 != 0) bin.write(0)
        doc.getJSONArray("buffers").getJSONObject(0).put("byteLength", bin.size())
        model.binary = bin.toByteArray()
    }
}

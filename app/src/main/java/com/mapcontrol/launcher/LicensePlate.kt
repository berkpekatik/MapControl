package com.mapcontrol.launcher

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.util.TypedValue
import android.widget.*
import com.mapcontrol.R
import java.util.Locale

/** User-owned TR license plate artwork, shared by front and rear plate surfaces. */
internal object LicensePlate {
    const val KEY = "license_plate_number"
    private const val DEFAULT_NUMBER = ""
    private const val HINT_EXAMPLE = "01ABC01"

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)

    fun currentNumber(c: Context): String =
        TurkishPlateFormat.normalizeOrNull(prefs(c).getString(KEY, DEFAULT_NUMBER).orEmpty()).orEmpty()

    fun setNumber(c: Context, raw: String): Boolean {
        val number = if (raw.isBlank()) DEFAULT_NUMBER else TurkishPlateFormat.normalizeOrNull(raw) ?: return false
        if (number == prefs(c).getString(KEY, DEFAULT_NUMBER)) return false
        prefs(c).edit().putString(KEY, number).apply()
        return true
    }

    fun bitmap(c: Context, number: String? = null, model: CarModel = CarModel.active): Bitmap {
        val width = if (model == CarModel.TIGGO8) 1024 else 512
        val b = Bitmap.createBitmap(width, width / 4, Bitmap.Config.ARGB_8888)
        draw(b, number ?: currentNumber(c))
        return b
    }

    private fun draw(b: Bitmap, number: String) {
        val canvas = Canvas(b).apply { scale(b.width / 1024f, b.height / 256f) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Full-height face with a thin holder and no unused name strip.
        canvas.drawColor(Color.rgb(18, 20, 24))
        paint.color = Color.rgb(255, 255, 253)
        canvas.drawRoundRect(9f, 9f, 1015f, 247f, 12f, 12f, paint)
        paint.color = Color.rgb(0, 59, 166)
        canvas.drawRect(12f, 12f, 92f, 244f, paint)
        paint.color = Color.WHITE
        paint.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        paint.textSize = 46f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("TR", 52f, 226f, paint)

        val plateText = number.trim().replace(Regex("\\s+"), " ").uppercase(Locale.ROOT)
        if (plateText.isNotEmpty()) {
            paint.color = Color.rgb(5, 5, 5)
            paint.style = Paint.Style.FILL_AND_STROKE
            paint.strokeWidth = 5.5f
            paint.strokeJoin = Paint.Join.ROUND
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
            val tracking = 9f
            val naturalWidth = (widths.sum() + tracking * (glyphs.size - 1)).coerceAtLeast(1f)
            val scaleX = minOf(1.1f, 886f / naturalWidth)
            val drawnWidth = naturalWidth * scaleX
            val startX = 110f + (886f - drawnWidth) / 2f
            canvas.save()
            canvas.translate(startX, 0f)
            canvas.scale(scaleX, 1f)
            var x = 0f
            glyphs.forEachIndexed { index, glyph ->
                canvas.drawText(glyph, x, baseline, paint)
                x += widths[index] + tracking
            }
            canvas.restore()
            paint.style = Paint.Style.FILL
            paint.strokeWidth = 0f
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

        fun makeInput(hintText: String, initial: String): EditText {
            return EditText(c).apply {
                setSingleLine()
                hint = hintText
                setTextColor(LauncherTheme.TEXT)
                setHintTextColor(LauncherTheme.TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                minimumHeight = dp(56)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = GradientDrawable().apply {
                    setColor(LauncherTheme.CONTROL)
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), LauncherTheme.TRACK)
                }
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                imeOptions = EditorInfo.IME_ACTION_DONE
                contentDescription = c.getString(R.string.plate_editor_number)
                setText(initial)
            }
        }

        fun makeLabel(t: String) = TextView(c).apply {
            text = t
            setTextColor(LauncherTheme.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(2), dp(10), 0, dp(4))
        }

        val number = makeInput(HINT_EXAMPLE, currentNumber(c))
        val help = makeLabel(c.getString(R.string.plate_editor_format_help)).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        val status = makeLabel("").apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        val titleView = TextView(c).apply {
            setText(R.string.home_screen_plate_title)
            setTextColor(LauncherTheme.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(12))
        }

        box.addView(titleView)
        box.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(120)))
        box.addView(makeLabel(c.getString(R.string.plate_editor_number)))
        box.addView(number)
        box.addView(help)
        box.addView(status)

        // Reuse a single preview while editing the number.
        val previewBitmap = bitmap(c, model = CarModel.compute(c))
        preview.setImageBitmap(previewBitmap)
        var saveButton: Button? = null
        fun updatePreview() {
            val result = TurkishPlateFormat.parse(number.text.toString())
            draw(previewBitmap, result.number.orEmpty())
            preview.invalidate()
            saveButton?.isEnabled = result.number != null
            status.setTextColor(when (result.error) {
                null -> LauncherTheme.ACCENT
                TurkishPlateFormat.Error.EMPTY -> LauncherTheme.TEXT_SECONDARY
                else -> LauncherTheme.ALERT
            })
            status.text = when (result.error) {
                null -> c.getString(R.string.plate_editor_valid, result.number)
                TurkishPlateFormat.Error.EMPTY -> c.getString(R.string.plate_editor_error_empty)
                TurkishPlateFormat.Error.PROVINCE -> c.getString(R.string.plate_editor_error_province)
                TurkishPlateFormat.Error.LENGTH -> c.getString(R.string.plate_editor_error_length)
                TurkishPlateFormat.Error.FORMAT -> c.getString(R.string.plate_editor_error_format)
            }
        }
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updatePreview()
            }
            override fun afterTextChanged(s: android.text.Editable?) {
                val formatted = TurkishPlateFormat.normalizeOrNull(s.toString()) ?: return
                if (formatted == s.toString()) return
                // Keep the caret next to the same character when the two group spaces are inserted.
                val charactersBefore = s.toString().take(number.selectionStart.coerceAtLeast(0)).count { it != ' ' }
                var seen = 0
                val caret = formatted.indexOfFirst { it != ' ' && ++seen == charactersBefore }
                number.removeTextChangedListener(this)
                number.setText(formatted)
                number.setSelection(if (charactersBefore == 0) 0 else (caret + 1).coerceAtLeast(0))
                number.addTextChangedListener(this)
                updatePreview()
            }
        }
        number.addTextChangedListener(watcher)

        val dialog = AlertDialog.Builder(c, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setView(ScrollView(c).apply { addView(box) })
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
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(LauncherTheme.CARD)
                cornerRadius = dp(16).toFloat()
            })
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(LauncherTheme.TEXT_SECONDARY)
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.apply {
                setTextColor(LauncherTheme.TEXT_SECONDARY)
                setOnClickListener {
                    val changed = setNumber(c, DEFAULT_NUMBER)
                    dialog.dismiss()
                    if (changed) onSaved?.invoke()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
                saveButton = this
                setTextColor(android.content.res.ColorStateList(
                    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                    intArrayOf(LauncherTheme.TEXT_SECONDARY, LauncherTheme.ACCENT)))
                setOnClickListener {
                    val formatted = TurkishPlateFormat.normalizeOrNull(number.text.toString())
                    if (formatted == null) { updatePreview(); return@setOnClickListener }
                    val changed = setNumber(c, formatted)
                    dialog.dismiss()
                    if (changed) onSaved?.invoke()
                }
            }
            number.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_DONE) {
                    saveButton?.let { if (it.isEnabled) it.performClick() }
                    true
                } else false
            }
            updatePreview()
        }
        dialog.show()
        return dialog
    }

    internal fun embed(model: GlbModelData, plateBitmap: Bitmap) {
        val doc = model.document
        val materials = doc.getJSONArray("materials")
        val index = (0 until materials.length()).first { materials.getJSONObject(it).optString("name") == "NumberPlate" }
        val plateMaterial = materials.getJSONObject(index)
        val pbr = plateMaterial.getJSONObject("pbrMetallicRoughness")
        // GLB optimizers may replace a solid placeholder texture with a colour.
        // The user-owned plate still needs its own texture in that valid case.
        val tex = pbr.optJSONObject("baseColorTexture")?.optInt("index", -1) ?: -1
        val textures = doc.optJSONArray("textures") ?: org.json.JSONArray().also { doc.put("textures", it) }
        val images = doc.optJSONArray("images") ?: org.json.JSONArray().also { doc.put("images", it) }
        val image = images.length()
        images.put(org.json.JSONObject())
        pbr.put("baseColorTexture", org.json.JSONObject().put("index", textures.length()))
        val texture = if (tex in 0 until textures.length()) org.json.JSONObject(textures.getJSONObject(tex).toString())
            else org.json.JSONObject()
        textures.put(texture.put("source", image))
        // The GLB loader owns the sole plate texture and generates its mip chain.
        val samplers = doc.optJSONArray("samplers") ?: org.json.JSONArray().also { doc.put("samplers", it) }
        textures.getJSONObject(textures.length() - 1).put("sampler", samplers.length())
        samplers.put(org.json.JSONObject().put("minFilter", 9987).put("magFilter", 9729)
            .put("wrapS", 33071).put("wrapT", 33071))
        plateMaterial.getJSONObject("pbrMetallicRoughness")
            .put("baseColorFactor", org.json.JSONArray("[1,1,1,1]"))
            .put("metallicFactor", 0).put("roughnessFactor", 1)
        plateMaterial.put("extensions", org.json.JSONObject().put("KHR_materials_unlit", org.json.JSONObject()))
        val used = doc.optJSONArray("extensionsUsed") ?: org.json.JSONArray().also { doc.put("extensionsUsed", it) }
        if ((0 until used.length()).none { used.getString(it) == "KHR_materials_unlit" }) used.put("KHR_materials_unlit")
        val png = java.io.ByteArrayOutputStream()
        plateBitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
        // Avoid doubling a 32 MiB vehicle buffer just to append a small plate PNG.
        val pngBytes = png.toByteArray()
        val imageOffset = (model.binary.size + 3) and -4
        val binaryLength = (imageOffset + pngBytes.size + 3) and -4
        val binary = model.binary.copyOf(binaryLength)
        pngBytes.copyInto(binary, imageOffset)
        val views = doc.getJSONArray("bufferViews")
        doc.getJSONArray("images").getJSONObject(image).put("bufferView", views.length()).put("mimeType", "image/png")
        views.put(org.json.JSONObject().put("buffer", 0).put("byteOffset", imageOffset).put("byteLength", pngBytes.size))
        doc.getJSONArray("buffers").getJSONObject(0).put("byteLength", binaryLength)
        model.binary = binary
    }
}

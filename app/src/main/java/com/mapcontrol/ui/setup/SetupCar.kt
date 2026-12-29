package com.mapcontrol.ui.setup

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.view.View
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import com.mapcontrol.R
import com.mapcontrol.launcher.*

/** A draft until Finish. Never initialize a Filament scene in setup. */
internal class SetupCar(private val ctx: Activity, saved: Bundle?) {
    private val suggestions = SetupVehicles.suggestions(listOf(Build.DISPLAY, Build.PRODUCT, Build.MODEL, Build.DEVICE).joinToString(" "))
    private val models = listOf(1, 5, 3, 4, 2, 6)
    private val labels = mapOf(
        1 to R.string.home_screen_car_model_tiggo, 2 to R.string.home_screen_car_model_jaecoo7,
        3 to R.string.home_screen_car_model_tiggo8, 4 to R.string.home_screen_car_model_tiggo8_pm,
        5 to R.string.home_screen_car_model_tiggo7_pm, 6 to R.string.home_screen_car_model_omoda5,
    )
    private val thumbnails = mapOf(
        1 to R.drawable.car_beyaz_base, 2 to R.drawable.car_j7_beyaz_base,
        3 to R.drawable.car_t8_beyaz_base, 4 to R.drawable.car_t8_grafit_base,
        5 to R.drawable.car_grafit_base, 6 to R.drawable.car_o5_white_black_base,
    )
    var selected = saved?.getInt("vehicle", -1)?.takeIf { it >= 0 } ?: HomeScreenPrefs.carModelIndex(ctx)
        private set
    private var plate = saved?.getString("plate") ?: LicensePlate.currentNumber(ctx)
    private var paint = saved?.getString("paint")?.let { CarColor.fromKey(it) }
    private val profile = VehicleProfile.compute(ctx)
    private val model get() = CarModel.choose(selected, profile)
    val name get() = ctx.getString(labels[selected] ?: R.string.setup_auto)

    fun save(bundle: Bundle) {
        bundle.putInt("vehicle", selected)
        bundle.putString("plate", plate)
        bundle.putString("paint", paint?.key)
    }

    fun handoff(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor.putInt("vehicle", selected).putString("plate", plate).putString("paint", paint?.key)

    /** Use only the selected model's base layer, without loading animated parts or a 3D scene. */
    fun heading(page: SetupPage, title: String, hint: Int): () -> Unit = with(page) {
        val car = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val number = ImageView(ctx)
        val artwork = column()
        val compact = ctx.resources.configuration.screenHeightDp < 620
        artwork.addView(car, LinearLayout.LayoutParams(-1, dp(if (compact) 138 else 210)))
        artwork.addView(number, LinearLayout.LayoutParams(dp(168), dp(42)).apply { topMargin = dp(12) })
        heading(artwork, title, str(hint))
        fun update() {
            val color = currentPaint()
            val key = if (model == CarModel.OMODA5) OmodaPaint.option(color).variant else color.rasterColor.key
            val res = ctx.resources
            val id = res.getIdentifier(model.prefix + key + "_base", "drawable",
                res.getResourcePackageName(R.drawable.car_grafit_base))
                .takeIf { it != 0 } ?: thumbnails.getValue(selected.takeIf { it in thumbnails } ?: 1)
            if (car.tag != id) {
                car.tag = id
                car.setImageBitmap(BitmapFactory.decodeResource(res, id, BitmapFactory.Options().apply {
                    inScaled = false
                    inSampleSize = 2
                }))
            }
            car.contentDescription = name + " · " + summary()
            val normalized = TurkishPlateFormat.normalizeOrNull(plate)
            number.visibility = if (normalized == null) View.GONE else View.VISIBLE
            if (normalized != null && number.tag != normalized) {
                number.tag = normalized
                number.setImageBitmap(LicensePlate.bitmap(ctx, normalized, model))
            }
        }
        update()
        ::update
    }

    fun choose(page: SetupPage, next: () -> Unit) = with(page) {
        val previewCar = heading(page, str(R.string.setup_vehicle), R.string.setup_vehicle_hint)
        val columns = if (ctx.resources.configuration.screenWidthDp < 650) 2 else 3
        val cards = mutableMapOf<Int, LinearLayout>()
        val order = (suggestions + models).distinct()
        val auto = text(str(R.string.setup_auto), 18, accent, true)
        fun select(id: Int) {
            if (selected != id) paint = null
            selected = id
            previewCar()
            cards.forEach { (key, view) ->
                view.background = tile(key == id)
                view.isSelected = key == id
            }
            auto.isSelected = id == 0
            auto.background = tile(id == 0)
        }
        order.chunked(columns).forEach { ids ->
            val line = row()
            ids.forEach { id ->
                val card = column()
                cards[id] = card
                card.setPadding(dp(4), dp(12), dp(4), dp(12))
                val preview = ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setImageBitmap(BitmapFactory.decodeResource(resources, thumbnails.getValue(id),
                        BitmapFactory.Options().apply { inSampleSize = 4 }))
                }
                card.addView(preview, LinearLayout.LayoutParams(-1, dp(78)))
                card.addView(text(str(labels.getValue(id)), 17, ink, true), lp(8))
                if (id in suggestions) card.addView(text(str(R.string.setup_suggested), 14, accent), lp(3))
                clickable(card) { select(id) }
                line.addView(card, weighted().apply { setMargins(dp(5), 0, dp(5), 0); height = -1 })
            }
            choices.addView(line, lp(10))
        }
        auto.minimumHeight = dp(56)
        clickable(auto) { select(0) }
        choices.addView(auto, lp(12))
        select(selected)
        primary(action = next)
    }

    private fun use3d() = HomeScreenPrefs.model3d(ctx, model) ||
        (plate.isNotBlank() && (model != CarModel.JAECOO7 || JaecooModelAssets.isAvailable(ctx)))

    private fun currentPaint() = CarPaintPalette.normalize(model, paint ?: CarColorPrefs.get(ctx, model), use3d())

    fun summary(): String {
        val color = currentPaint()
        val label = if (model == CarModel.JAECOO7 && !use3d()) color.label else CarPaintPalette.label(model, color)
        return listOfNotNull(ctx.getString(label), TurkishPlateFormat.normalizeOrNull(plate)).joinToString(" · ")
    }

    fun personalize(page: SetupPage, next: () -> Unit) = with(page) {
        val previewCar = heading(page, name, R.string.setup_paint_hint)
        choices.addView(text(str(R.string.plate_editor_number), 20, ink, true), lp())
        val input = input("34 ABC 123", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS, plate)
        input.gravity = Gravity.CENTER
        input.filters = arrayOf(InputFilter.LengthFilter(12))
        note(str(R.string.setup_plate_hint))
        choices.addView(text(str(R.string.launcher_car_color), 20, ink, true), lp(22))
        val palette = column()
        choices.addView(palette, lp(8))
        var threeD = use3d()
        fun refreshPaint() {
            threeD = use3d()
            previewCar()
            val current = currentPaint()
            palette.removeAllViews()
            palette.addView(CarColorSwatches.picker(ctx, accent, ink, line, 15f, 54, model, threeD, current) {
                paint = it
                refreshPaint()
            }, lp())
        }
        refreshPaint()
        input.doAfterTextChanged {
            plate = it.toString()
            if (threeD != use3d()) refreshPaint() else previewCar()
        }
        primary {
            val error = TurkishPlateFormat.parse(plate).error
            if (plate.isBlank() || error == null) next()
            else input.error = str(when (error) {
                TurkishPlateFormat.Error.PROVINCE -> R.string.plate_editor_error_province
                TurkishPlateFormat.Error.LENGTH -> R.string.plate_editor_error_length
                else -> R.string.plate_editor_error_format
            })
        }
    }

    fun apply(launcher: Boolean) {
        HomeScreenPrefs.setCarModelIndex(ctx, selected)
        if (launcher) HomeScreenPrefs.setBottomBarIndex(ctx, BottomBarMode.OURS.ordinal)
        if (plate.isNotBlank() && use3d()) HomeScreenPrefs.setModel3d(ctx, true)
        paint?.let { CarColorPrefs.set(ctx, it) }
        LicensePlate.setNumber(ctx, plate)
    }
}

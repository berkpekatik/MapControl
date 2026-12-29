package com.mapcontrol.ui.setup

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.drawable.InsetDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import com.desaysv.ivi.extra.project.carinfo.HvacID
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo
import com.mapcontrol.R
import com.mapcontrol.launcher.ClimateMath
import com.mapcontrol.launcher.ClimateTempScale
import com.mapcontrol.launcher.HomeScreenPrefs
import com.mapcontrol.launcher.LauncherIo
import java.text.NumberFormat

/** Both previews use the same driver setpoint. Only a confirmed choice can leave setup. */
internal class ClimatePreview(whole: Boolean) {
    var scale = if (whole) ClimateTempScale.WHOLE else ClimateTempScale.HALF
        private set
    val other get() = if (scale == ClimateTempScale.HALF) ClimateTempScale.WHOLE else ClimateTempScale.HALF
    var raw: Int? = null
        private set
    val temperature get() = raw?.let { ClimateMath.decodeTemp(it, scale) }
    val ambiguous get() = raw?.let { temperature == ClimateMath.decodeTemp(it, other) } ?: false
    val canConfirm get() = temperature != null && !ambiguous

    fun update(value: Int?): Boolean {
        val valid = value?.takeIf { it in ClimateMath.RAW_LO..ClimateMath.RAW_HI }
        if (raw == valid) return false
        raw = valid
        return true
    }

    fun swap() { scale = other }
}

internal class SetupClimate(
    private val activity: Activity,
    saved: Bundle?,
    private val redraw: () -> Unit,
) {
    private val preview = ClimatePreview(saved?.takeIf { it.containsKey("climateWhole") }
        ?.getBoolean("climateWhole") ?: HomeScreenPrefs.climateWholeDegree(activity))
    private var confirmed = saved?.getBoolean("climateConfirmed") == true
    private val ClimateTempScale.label get() = if (this == ClimateTempScale.WHOLE)
        R.string.home_screen_climate_scale_whole else R.string.home_screen_climate_scale_half
    val confirmedLabel get() = preview.scale.label.takeIf { confirmed }

    fun save(state: Bundle) {
        state.putBoolean("climateWhole", preview.scale == ClimateTempScale.WHOLE)
        state.putBoolean("climateConfirmed", confirmed)
    }

    fun apply() {
        if (confirmed) HomeScreenPrefs.setClimateWholeDegree(activity, preview.scale == ClimateTempScale.WHOLE)
    }

    private val main = Handler(Looper.getMainLooper())
    private val worker = LauncherIo.serial()
    private var listening = false
    private var generation = 0

    fun start() {
        if (listening) return
        listening = true
        update(null)
        poll(++generation, connect = true)
    }

    fun stop() {
        listening = false
        generation++
        main.removeCallbacksAndMessages(null)
    }

    // Match the launcher bottom bar's HVAC 10 read. Never send a command to the vehicle.
    private fun poll(request: Int, connect: Boolean = false) {
        worker.execute {
            val raw = try {
                val proxy = CarInfoProxy.getInstance()
                if (connect && !proxy.isServiceConnnected) proxy.init(activity.applicationContext)
                if (proxy.isServiceConnnected) {
                    proxy.getItemValues(VDEventCarInfo.MODULE_HVAC, HvacID.ID_AC_TEMPERATURE_DRIVER)?.firstOrNull()
                } else null
            } catch (_: RuntimeException) { null }
            main.post {
                if (request != generation) return@post
                update(raw)
                main.postDelayed({ poll(request) }, 1200L)
            }
        }
    }

    fun update(raw: Int?) {
        if (preview.update(raw)) redraw()
    }

    fun show(page: SetupPage, next: () -> Unit) = with(page) {
        val temperature = preview.temperature
        val value = when {
            temperature == null -> "—"
            ClimateMath.isLo(temperature) -> str(R.string.launcher_climate_lo)
            ClimateMath.isHi(temperature) -> str(R.string.launcher_climate_hi)
            else -> NumberFormat.getInstance(ctx.resources.configuration.locales[0]).apply {
                minimumFractionDigits = if (preview.scale == ClimateTempScale.HALF) 1 else 0
            }.format(temperature) + " °C"
        }
        val reading = column()
        reading.addView(text(str(R.string.launcher_climate_driver), 18, muted), lp())
        reading.addView(text(value, 70, ink, true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }, lp(4))
        reading.addView(text(str(preview.scale.label), 19, accent, true), lp(4))
        val question = if (preview.canConfirm) R.string.setup_climate_question else R.string.home_screen_climate_scale
        heading(reading, str(question), str(R.string.setup_climate_hint))

        when {
            preview.raw == null -> option(str(R.string.setup_climate_reading), str(R.string.setup_climate_wait),
                symbol = R.drawable.ic_mdi_thermometer)
            preview.ambiguous -> note(str(R.string.setup_climate_same))
            temperature == null -> {
                note(str(R.string.setup_climate_invalid))
                option(str(preview.other.label), symbol = R.drawable.ic_mdi_thermometer) { swap() }
            }
            else -> {
                val answers = RadioGroup(ctx)
                choices.addView(answers, lp())
                fun answer(label: String) = RadioButton(ctx).apply {
                    id = View.generateViewId()
                    text = label
                    textSize = 20f
                    setTextColor(ink)
                    buttonDrawable = InsetDrawable(buttonDrawable, dp(16), 0, 0, 0)
                    buttonTintList = ColorStateList.valueOf(accent)
                    background = tile(false)
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = dp(76)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    answers.addView(this, RadioGroup.LayoutParams(-1, -2).apply { topMargin = dp(12) })
                }
                val yes = answer(str(R.string.setup_climate_yes))
                val no = answer(str(if (preview.other == ClimateTempScale.WHOLE)
                    R.string.setup_climate_try_whole else R.string.setup_climate_try_half))
                val save = primary(R.string.setup_climate_save) {
                    if (yes.isChecked && preview.canConfirm) {
                        confirmed = true
                        next()
                    }
                }
                save.isEnabled = false
                save.alpha = .45f
                yes.setOnClickListener {
                    yes.background = tile(true)
                    save.isEnabled = true
                    save.alpha = 1f
                }
                no.setOnClickListener { swap() }
            }
        }
        secondary(R.string.setup_skip) {
            confirmed = false
            next()
        }
    }

    private fun swap() {
        confirmed = false
        preview.swap()
        redraw()
    }
}

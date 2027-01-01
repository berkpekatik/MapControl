package com.mapcontrol.nav

import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.mapcontrol.R
import com.mapcontrol.api.KadranGauge
import com.mapcontrol.api.KadranInstallCheck
import com.mapcontrol.manager.ClusterDisplayManager
import com.mapcontrol.manager.ClusterDisplayManager.DisplayArea
import com.mapcontrol.nav.ClusterNavOverlayOffsets.Provider
import com.mapcontrol.nav.ClusterNavOverlayOffsets.Style
import com.mapcontrol.ui.theme.UiStyles
import com.mapcontrol.util.AppLaunchHelper
import com.mapcontrol.util.ClusterLayoutProfile
import com.mapcontrol.util.ClusterMapPlacer
import com.mapcontrol.util.ClusterNavigationState
import com.mapcontrol.util.TargetPackageStore
import kotlin.math.roundToInt

/** Kart tercihleri kaydedilir, pencere değişiklikleri yalnız geçerli yerleşime uygulanır. */
internal class ClusterLayoutEditor private constructor(
    private val ctx: Context, private val provider: Provider, private val startWithMap: Boolean
) {
    companion object {
        @JvmStatic @JvmOverloads fun show(context: Context, provider: Provider, startWithMap: Boolean = false) {
            ClusterLayoutEditor(context, provider, startWithMap).open()
        }
    }

    private val dialog = Dialog(ctx)
    private val root = LinearLayout(ctx)
    private val google = provider == Provider.GOOGLE
    private val pkg = if (google) AppLaunchHelper.GOOGLE_MAPS_PACKAGE else AppLaunchHelper.YANDEX_MAPS_PACKAGE
    private fun dp(value: Int) = (value * ctx.resources.displayMetrics.density).roundToInt()
    private fun color(id: Int) = UiStyles.color(ctx, id)

    private fun open() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(12), dp(20), dp(12))
        UiStyles.applySolidRoundedBackgroundDp(root, color(R.color.surfaceCard), 24f)
        root.addView(label(R.string.projection_layout_loading))
        dialog.setContentView(root)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        val m = ctx.resources.displayMetrics
        dialog.window?.setLayout(minOf(dp(1520), (m.widthPixels * .94f).toInt()),
            minOf(dp(820), (m.heightPixels * .92f).toInt()))
        val current = ClusterNavigationState.getArea()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == KadranGauge.ACTION_CHANGED || !KadranInstallCheck.isLoaderActive(context))
                    dialog.dismiss()
            }
        }
        ctx.registerReceiver(receiver, IntentFilter(KadranGauge.ACTION_CHANGED), KadranGauge.PERMISSION, null)
        ctx.registerReceiver(receiver, KadranInstallCheck.loaderChanges())
        dialog.setOnDismissListener { ctx.unregisterReceiver(receiver) }
        ClusterMapPlacer.preview(ctx, current) { profile ->
            if (!dialog.isShowing) return@preview
            if (profile.area != current || !valid(profile)) dialog.dismiss()
            else build(profile)
        }
    }

    private fun valid(profile: ClusterLayoutProfile) = ClusterNavigationState.getArea() == profile.area &&
        ClusterDisplayManager.availableArea(ctx, profile.area) == profile.area

    private fun selected() = ClusterNavigationState.getLastKnownOpen() && pkg == TargetPackageStore.read(ctx)

    private fun label(res: Int) = TextView(ctx).apply {
        setText(res)
        setTextColor(color(R.color.textPrimary))
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL
    }

    private fun row() = LinearLayout(ctx).apply {
        gravity = Gravity.CENTER_VERTICAL
        root.addView(this, MATCH_PARENT, WRAP_CONTENT)
    }

    private fun LinearLayout.button(res: Int, action: () -> Unit) = Button(ctx).also {
        UiStyles.styleOemButton(it, color(R.color.surfaceCardInner))
        it.setText(res)
        it.setSingleLine()
        it.setAutoSizeTextTypeUniformWithConfiguration(11, 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        it.setOnClickListener { action() }
        addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), dp(4), dp(3), dp(4))
        })
    }

    private fun build(profile: ClusterLayoutProfile) {
        root.removeAllViews()
        val stage = ClusterLayoutPreview(ctx, provider, pkg, profile)
        val canEditMap = stage.adjustable && selected()
        if (canEditMap && startWithMap) stage.toggleMap()
        val areaName = if (profile.area == DisplayArea.MINI_MAP) R.string.projection_send_9 else R.string.projection_open
        val header = row()
        val title = label(areaName).apply {
            text = ctx.getString(R.string.projection_layout_title, if (google) "Google Maps" else "Yandex", text)
            textSize = 20f
            UiStyles.setFontStyle(this, android.graphics.Typeface.BOLD)
        }
        header.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 2f))
        val map = header.button(R.string.projection_layout_map) { stage.toggleMap() }
        map.visibility = if (canEditMap) View.VISIBLE else View.GONE
        root.addView(stage, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val dimensions = label(R.string.projection_layout_map).apply {
            gravity = Gravity.CENTER
            textSize = 18f
            UiStyles.setFontStyle(this, android.graphics.Typeface.BOLD)
        }
        root.addView(dimensions, MATCH_PARENT, WRAP_CONTENT)
        val hint = label(R.string.projection_layout_card)
        hint.gravity = Gravity.CENTER
        hint.setPadding(dp(4), dp(4), dp(4), 0)
        root.addView(hint, MATCH_PARENT, WRAP_CONTENT)
        val styles = row()
        val choices = listOf(Style.DETAIL to R.string.projection_cluster_style_detail,
            Style.SLIM to R.string.projection_cluster_style_slim, Style.GLASS to R.string.projection_cluster_style_glass,
            Style.THEME to R.string.projection_cluster_style_theme)
        val buttons = choices.map { (style, res) -> styles.button(res) { stage.changeStyle(style) } }
        val controls = row()
        val size = label(R.string.projection_cluster_offset_scale)
        controls.addView(size, dp(125), WRAP_CONTENT)
        val bar = SeekBar(ctx).apply {
            min = ClusterNavOverlayOffsets.SCALE_MIN_PERCENT
            max = ClusterNavOverlayOffsets.SCALE_MAX_PERCENT
            contentDescription = ctx.getString(R.string.projection_cluster_offset_scale)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                    if (user) stage.resize(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        controls.addView(bar, LinearLayout.LayoutParams(0, dp(46), 1f))
        val actions = row()
        val reset = actions.button(R.string.projection_cluster_layout_reset) { stage.reset() }
        actions.button(R.string.plate_editor_cancel) { dialog.dismiss() }
        val save = actions.button(R.string.plate_editor_save) {
            if (valid(profile) && stage.cardChanged) {
                val edit = TargetPackageStore.prefs(ctx).edit()
                ClusterNavOverlayOffsets.save(edit, ctx, provider, profile, stage.style, stage.card)
                edit.apply()
                if (google) GoogleMapsClusterNavOverlay.getInstance(ctx).restyle()
                else YandexClusterNavOverlay.getInstance(ctx).restyle()
            }
            if (valid(profile) && stage.mapChanged && selected()) {
                stage.applyWindow { applied ->
                    val message = when {
                        !applied -> R.string.projection_layout_failed
                        !google -> R.string.projection_layout_yandex
                        else -> return@applyWindow
                    }
                    Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
                }
            }
            dialog.dismiss()
        }
        UiStyles.styleOemButton(save, color(R.color.buttonPrimary))
        var selected: Style? = null
        stage.changed = {
            if (selected != stage.style) {
                selected = stage.style
                buttons.forEachIndexed { i, button ->
                    button.isSelected = choices[i].first == stage.style
                    UiStyles.styleOemButton(button, color(if (button.isSelected) R.color.buttonPrimary else R.color.surfaceCardInner))
                }
            }
            styles.visibility = if (stage.mapMode) View.GONE else View.VISIBLE
            val theme = stage.style == Style.THEME
            controls.visibility = if (theme) View.GONE else styles.visibility
            reset.visibility = if (theme && !stage.mapMode) View.GONE else View.VISIBLE
            dimensions.visibility = if (stage.mapMode) View.VISIBLE else View.GONE
            if (stage.mapMode) stage.windowBox?.let {
                dimensions.text = ctx.getString(R.string.projection_layout_dimensions, it[2] - it[0], it[3] - it[1],
                    ctx.getString(if (stage.isAutomatic) R.string.split_axis_auto else R.string.projection_layout_temporary))
            }
            reset.setText(if (stage.mapMode) R.string.split_axis_auto else R.string.projection_cluster_layout_reset)
            save.setText(if (stage.mapMode || stage.mapChanged) R.string.wallpaper_cloud_apply else R.string.plate_editor_save)
            size.text = ctx.getString(R.string.projection_cluster_offset_scale) + " " +
                ctx.getString(R.string.projection_cluster_offset_scale_value, stage.card.scalePercent)
            bar.progress = stage.card.scalePercent
            save.isEnabled = !stage.blocked
            save.alpha = if (save.isEnabled) 1f else .4f
            map.setText(if (stage.mapMode) R.string.projection_layout_card_mode else R.string.projection_layout_map)
            hint.setTextColor(color(when {
                stage.blocked -> R.color.statusError
                stage.arrowOutside -> R.color.statusWarning
                else -> R.color.textHint
            }))
            hint.setText(when {
                stage.blocked -> R.string.projection_layout_overlap
                stage.arrowOutside -> R.string.projection_layout_outside
                stage.mapMode && stage.fullWidth -> R.string.projection_layout_full_width
                stage.mapMode -> R.string.projection_layout_align
                theme -> R.string.projection_cluster_style_theme_help
                startWithMap && !canEditMap -> R.string.projection_layout_card_only
                else -> R.string.projection_layout_card
            })
        }
        stage.changed()
    }
}

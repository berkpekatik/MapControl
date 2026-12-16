package com.mapcontrol.launcher

import android.app.AlertDialog
import android.content.Context
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.widget.ScrollView
import android.widget.TextView
import com.mapcontrol.R

/** Packaged attribution stays available with the model, including offline. */
internal object VehicleModelCredits {
    fun show(context: Context) {
        val attribution = when (CarModel.compute(context)) {
            CarModel.JAECOO7 -> JaecooModelAssets.ATTRIBUTION
            CarModel.OMODA5 -> "models/omoda_5_model_attribution.txt"
            CarModel.TIGGO7_PM -> "models/tiggo7_pro_max_model_attribution.txt"
            CarModel.TIGGO8_PM -> "models/tiggo8_pro_max_model_attribution.txt"
            else -> "models/tiggo7_model_attribution.txt"
        }
        val content = context.assets.open(attribution)
            .bufferedReader().use { it.readText() }
        val padding = (20 * context.resources.displayMetrics.density).toInt()
        val text = TextView(context).apply {
            this.text = content
            textSize = 16f
            setPadding(padding, padding, padding, padding)
            setTextIsSelectable(true)
            Linkify.addLinks(this, Linkify.WEB_URLS)
            movementMethod = LinkMovementMethod.getInstance()
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.home_screen_model_credits)
            .setView(ScrollView(context).apply { addView(text) })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}

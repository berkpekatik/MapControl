package com.mapcontrol.ui.setup

import android.content.SharedPreferences
import android.os.Bundle
import com.mapcontrol.R
import com.mapcontrol.ui.builder.StartupFeature
import com.mapcontrol.util.DialogHelper

/** The setup draft does not send vehicle commands or change unrelated preferences. */
internal class SetupAssists(prefs: SharedPreferences, saved: Bundle?) {
    private val features = StartupFeature.values()
    private val initial = features.filterTo(mutableSetOf()) { it.isSelected(prefs) }
    private val selected = saved?.getStringArrayList("startupFeatures")?.let { keys ->
        features.filterTo(mutableSetOf()) { it.key in keys }
    } ?: initial.toMutableSet()

    fun save(bundle: Bundle) {
        bundle.putStringArrayList("startupFeatures", ArrayList(selected.map { it.key }))
    }

    fun apply(editor: SharedPreferences.Editor) {
        for (feature in features) {
            if ((feature in initial) != (feature in selected)) feature.write(editor, feature in selected)
        }
    }

    fun summary(page: SetupPage): String = features.filter { it in selected }
        .joinToString(" · ") { feature ->
            page.str(if (feature == StartupFeature.CHILD_LOCK) R.string.setup_lock_active else feature.statusText(true))
        }
        .ifEmpty { page.str(R.string.setup_drive_default) }

    fun show(page: SetupPage, car: SetupCar, next: () -> Unit) = with(page) {
        car.heading(page, str(R.string.assist_title), R.string.setup_assists_hint)
        fun choice(feature: StartupFeature) = toggle(str(feature.title), feature.icon, feature in selected) { enable, display ->
            val accept = Runnable {
                if (enable) selected.add(feature) else selected.remove(feature)
                display()
            }
            if (feature.needsConfirmation(enable)) {
                DialogHelper.showSafetyWarningDialog(ctx, feature.key, feature.value(enable), accept)
            } else accept.run()
        }
        group(R.string.setup_disable, features.filter { it != StartupFeature.CHILD_LOCK }.map(::choice))
        group(R.string.setup_lock, listOf(choice(StartupFeature.CHILD_LOCK)))
        primary(action = next)
    }
}

package com.mapcontrol.ui.setup

import android.content.SharedPreferences
import android.os.Bundle
import com.mapcontrol.R
import com.mapcontrol.launcher.CarFeatures
import com.mapcontrol.launcher.DriveMode
import com.mapcontrol.launcher.DriveModes
import com.mapcontrol.vehicle.DriveAutomationStore
import com.mapcontrol.vehicle.DriveModeMemory

/** Only edit the restart preference here. The normal drive tab also sends a live command. */
internal class SetupDrive(prefs: SharedPreferences, saved: Bundle?) {
    private var mode = DriveModes.fromRead(saved?.getInt("drive", -1)
        ?: DriveModeMemory.forRestart(prefs))
    private var picked = saved?.getBoolean("drivePicked") ?: false
    private var expanded = saved?.getBoolean("driveExpanded") ?: prefs.getBoolean("driveMode4x4Expanded", false)

    val label get() = mode?.label ?: R.string.setup_drive_default

    fun save(bundle: Bundle) {
        bundle.putInt("drive", mode?.value ?: -1)
        bundle.putBoolean("drivePicked", picked)
        bundle.putBoolean("driveExpanded", expanded)
    }

    fun apply(edit: SharedPreferences.Editor) {
        if (picked) {
            DriveModeMemory.select(edit, mode?.value ?: -1)
                .putBoolean("driveMode4x4Expanded", expanded)
        }
    }

    fun show(page: SetupPage, car: SetupCar, redraw: () -> Unit, next: () -> Unit) = with(page) {
        car.heading(page, str(R.string.drive_modes_title), R.string.setup_drive_hint)
        val config = CarFeatures.config109
        val modes = DriveModes.available(config)
        fun select(value: DriveMode?) {
            mode = value
            picked = true
            if (value != null && value !in DriveModes.TIGGO7_DEFAULT) expanded = true
            redraw()
        }
        if (DriveAutomationStore.isEnabled(ctx)) note(str(R.string.setup_drive_automation), accent)
        option(str(R.string.setup_drive_default), str(R.string.setup_drive_default_hint), mode == null) { select(null) }
        fun buttons(values: List<DriveMode>) {
            if (values.isEmpty()) return
            val bar = row()
            for (value in values) {
                val active = value == mode
                val button = text(str(value.label), 19, if (active) accent else ink, true).apply {
                    isSelected = active
                    background = tile(active)
                    minimumHeight = dp(84)
                }
                clickable(button) { select(value) }
                bar.addView(button, weighted().apply { setMargins(dp(4), 0, dp(4), 0) })
            }
            choices.addView(bar, lp(14))
        }
        buttons(modes.filter { it in DriveModes.TIGGO7_DEFAULT })
        val extra = (if (config == null) DriveMode.values().toList() else modes) - DriveModes.TIGGO7_DEFAULT.toSet()
        if (extra.isNotEmpty()) {
            if (config == null && !expanded && mode !in extra) {
                option(str(R.string.drive_modes_4x4), str(R.string.setup_drive_extra)) { expanded = true; redraw() }
            } else {
                note(str(R.string.drive_modes_4x4))
                buttons(extra)
            }
        }
        primary(action = next)
    }
}

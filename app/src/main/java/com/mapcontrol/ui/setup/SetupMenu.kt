package com.mapcontrol.ui.setup

import android.app.Activity
import android.app.Dialog
import android.content.SharedPreferences
import android.os.Bundle
import com.mapcontrol.R
import com.mapcontrol.ext.DevExtensionsLoader
import com.mapcontrol.ui.menu.MenuCard
import com.mapcontrol.ui.menu.MenuProfile
import com.mapcontrol.ui.menu.MenuTabs
import com.mapcontrol.util.DialogHelper
import com.mapcontrol.wallpaper.WallpaperThemeCatalog

/** One menu editor for setup and Settings. Changing visibility never starts a feature. */
class SetupMenu internal constructor(ctx: Activity, saved: Bundle?, fresh: Boolean) {
    private val extraTitle = DevExtensionsLoader.get()?.extraTabTitle(ctx)
    private val available = MenuProfile.optionalCards.filter {
        when (it) {
            MenuCard.WALLPAPER -> WallpaperThemeCatalog.isSupportedScreen(ctx)
            MenuCard.EXTRA -> extraTitle != null
            else -> true
        }
    }
    private val selected = saved?.getStringArrayList("setupMenu")?.let { names ->
        MenuCard.values().filterTo(linkedSetOf()) { it.name in names }
    } ?: (MenuProfile.cards(ctx) ?: if (fresh) MenuProfile.fixedCards else MenuCard.values().toSet()).toMutableSet()

    internal fun save(bundle: Bundle) {
        bundle.putStringArrayList("setupMenu", ArrayList(MenuProfile.encode(selected)))
    }

    internal fun apply(editor: SharedPreferences.Editor) {
        MenuProfile.write(editor, selected)
    }

    internal fun summary(page: SetupPage): String {
        val count = available.count { it in selected }
        return if (count == 0) page.str(R.string.menu_setup_done_none)
        else page.ctx.getString(R.string.setup_menu_count, count)
    }

    internal fun show(page: SetupPage, standalone: Boolean = false, next: () -> Unit) = with(page) {
        heading(R.drawable.ic_mdi_view_grid, R.string.menu_setup_title, R.string.setup_menu_hint)
        introNote(str(R.string.setup_menu_fixed), MenuProfile.ALWAYS.joinToString("  ·  ") {
            str(fixedLabels.getValue(it)).replace(' ', '\u00a0')
        })
        fun choice(card: MenuCard, title: String, icon: Int) = toggle(title, icon, card in selected) { enable, display ->
            val accept = Runnable {
                if (enable) selected.add(card) else selected.remove(card)
                display()
            }
            if (card == MenuCard.CAMERA && enable) {
                DialogHelper.showConfirm(ctx, title, str(R.string.setup_camera_title),
                    str(R.string.setup_camera_warning), R.string.setup_camera_add, accept)
            } else accept.run()
        }
        group(R.string.setup_menu_media, listOfNotNull(
            choice(MenuCard.MAP, str(R.string.side_rail_split_screen), R.drawable.ic_mdi_view_split),
            choice(MenuCard.SOUND, str(R.string.side_rail_equalizer), R.drawable.ic_mdi_equalizer),
            choice(MenuCard.WELCOME, str(R.string.side_rail_welcome_sound), R.drawable.ic_mdi_volume_high),
            if (MenuCard.WALLPAPER in available)
                choice(MenuCard.WALLPAPER, str(R.string.side_rail_wallpaper_themes), R.drawable.ic_mdi_wallpaper) else null,
        ))
        group(R.string.setup_menu_vehicle, listOf(
            choice(MenuCard.TECH, str(R.string.side_rail_vehicle_info), R.drawable.ic_mdi_speedometer),
            choice(MenuCard.AUTOMATION, str(R.string.setup_climate), R.drawable.ic_mdi_thermometer),
            choice(MenuCard.SUNROOF, str(R.string.side_rail_sunroof_automation), R.drawable.ic_mdi_car_sunroof),
            choice(MenuCard.DRIVE_AUTOMATION, str(R.string.side_rail_drive_automation), R.drawable.ic_mdi_steering),
        ))
        group(R.string.setup_menu_more, listOfNotNull(
            choice(MenuCard.CAMERA, str(R.string.camera360_title), R.drawable.ic_mdi_camera),
            choice(MenuCard.FACE, str(R.string.dms_recognition_title), R.drawable.ic_mdi_account),
            choice(MenuCard.FILES, str(R.string.side_rail_file_browser), R.drawable.ic_mdi_folder),
            choice(MenuCard.ABOUT, str(R.string.side_rail_about), R.drawable.ic_mdi_information_outline),
            extraTitle?.let { choice(MenuCard.EXTRA, it, R.drawable.ic_mdi_cog) },
        ))
        primary(if (standalone) R.string.setup_menu_save else R.string.menu_setup_continue, next)
    }

    companion object {
        private val fixedLabels = mapOf(
            MenuTabs.WIFI to R.string.side_rail_wifi, MenuTabs.APPS to R.string.side_rail_apps,
            MenuTabs.FILE to R.string.side_rail_web, MenuTabs.PROJECTION to R.string.side_rail_projection,
            MenuTabs.DRIVE_MODE to R.string.side_rail_drive_mode, MenuTabs.HOME_SCREEN to R.string.side_rail_home_screen,
            MenuTabs.SETTINGS to R.string.side_rail_settings,
        )

        @JvmStatic fun edit(activity: Activity, onSaved: Runnable) {
            val dialog = Dialog(activity, android.R.style.Theme_Material_NoActionBar_Fullscreen)
            val draft = SetupMenu(activity, null, false)
            val page = SetupPage(activity, null, dialog::dismiss)
            draft.show(page, standalone = true) {
                MenuProfile.save(activity, draft.selected)
                dialog.dismiss()
                onSaved.run()
            }
            dialog.setContentView(page.root)
            dialog.show()
        }
    }
}

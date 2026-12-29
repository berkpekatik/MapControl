package com.mapcontrol.ui.setup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.mapcontrol.R
import com.mapcontrol.manager.CarSystemGestureController
import com.mapcontrol.manager.MapControlVDBusKeyBridge
import com.mapcontrol.media.LauncherMediaController
import com.mapcontrol.nav.*
import com.mapcontrol.net.IflytekLoopGuard
import com.mapcontrol.service.GlobalBackService
import com.mapcontrol.util.GestureConflicts
import com.mapcontrol.util.TargetPackageStore
import com.mapcontrol.util.UsageAccessHelper

/** Mirrors the access and conflict checks on the Projection tab. */
internal object SetupProjection {
    private fun swipe(ctx: Context) = GestureConflicts.findMapSwipeConflict(ctx) == 0 && UsageAccessHelper.hasPackageUsageAccess(ctx)
    private fun cards(ctx: Context) = LauncherMediaController.isNotificationAccessEnabled(ctx)
    private fun yandex(ctx: Context) = Settings.canDrawOverlays(ctx) && GlobalBackService.isRegisteredInSystemAccessibilitySettings(ctx)
    fun includesIflytek(ctx: Context) = IflytekLoopGuard.isAvailable(ctx)
    fun ready(ctx: Context) = swipe(ctx) && cards(ctx) && yandex(ctx)

    fun access(page: SetupPage, next: () -> Unit) = with(page) {
        heading(R.drawable.ic_mdi_shield_car, R.string.setup_access, R.string.setup_access_hint)
        val conflict = GestureConflicts.findMapSwipeConflict(ctx)
        if (conflict != 0) note(ctx.getString(R.string.gesture_conflict_message, str(conflict)))
        else if (!swipe(ctx)) option(str(R.string.projection_map_swipe_title), str(R.string.setup_usage)) {
            UsageAccessHelper.openUsageAccessSettings(ctx)
        }
        if (!cards(ctx)) option(str(R.string.projection_google_maps_cluster_cards_title), str(R.string.setup_notifications)) {
            LauncherMediaController(ctx).openNotificationAccessSettings()
        }
        if (!Settings.canDrawOverlays(ctx)) option(str(R.string.yandex_cluster_nav_section_title), str(R.string.setup_overlay)) {
            runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) }
        }
        if (!GlobalBackService.isRegisteredInSystemAccessibilitySettings(ctx)) {
            option(str(R.string.yandex_cluster_nav_section_title), str(R.string.setup_accessibility)) {
                YandexClusterNavCoordinator.openAccessibilitySettings(ctx)
            }
        }
        val granted = ready(ctx)
        if (granted) note(str(R.string.setup_granted), accent)
        primary(if (granted) R.string.menu_setup_continue else R.string.setup_available, next)
    }

    fun apply(ctx: Context) {
        val edit = TargetPackageStore.prefs(ctx).edit()
            .putInt("powerModeSetting", 2)
            .putBoolean("autoCloseOnPowerOff", true)
            .putBoolean("mapControlKeyEnabled", true)
        if (swipe(ctx)) edit.putBoolean(CarSystemGestureController.PREF_ENABLED, true)
        edit.apply()
        if (includesIflytek(ctx)) IflytekLoopGuard.setEnabled(ctx, true)
        MapControlVDBusKeyBridge.start()
        for (provider in listOf(ClusterNavOverlayOffsets.Provider.GOOGLE, ClusterNavOverlayOffsets.Provider.YANDEX)) {
            ClusterNavOverlayOffsets.setStyle(ctx, provider, ClusterNavOverlayOffsets.Style.GLASS)
        }
        if (cards(ctx)) {
            GoogleMapsNavNotificationCoordinator.setClusterOverlayEnabled(ctx, true)
            GoogleMapsClusterNavOverlay.getInstance(ctx).applyStoredOffsets()
        }
        if (yandex(ctx)) {
            YandexClusterNavCoordinator.activate(ctx)
            YandexClusterNavOverlay.getInstance(ctx).applyStoredOffsets()
        }
    }
}

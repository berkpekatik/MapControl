package com.mapcontrol.nav

import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavParse
import com.mapcontrol.launcher.NavigationSource
import com.mapcontrol.launcher.NavigationState
import com.mapcontrol.launcher.latestNavigation

/**
 * HUD ile aynı kaynaklardan (bildirimler + Yandex ekranı) göstergeye gidecek kareyi seçer. Ana iş parçacığından
 * çağrılır. Ok, mesafe ve yol adı yalnız o anki veriden gelir: bilinmeyen dönüşte önceki ok tutulmaz.
 */
internal class ThemeNavSession(
    private val sender: ThemeNavSender,
    clock: () -> Long,
) {
    /** Yalnız kalan süre ve varış saati için kısa boşlukları örter. */
    private val lastKnown = HudLastKnown(clock)
    private var enabled = false
    private var routes: Map<String, NavigationState> = emptyMap()
    private var yandex = NavigationState.NONE

    /** Kapalıyken kaynaklar yok sayılır; daha önce yazılan bir şey varsa silinir. */
    fun setEnabled(value: Boolean) {
        enabled = value
        if (value) return
        routes = emptyMap()
        yandex = NavigationState.NONE
        lastKnown.reset()
        sender.clear()
    }

    /** Gösterge, yansıtma açılmadan gelen iletileri yazmamış olabilir: o anki kare baştan gönderilir. */
    fun resend() {
        if (!enabled) return
        sender.forget()
        render()
    }

    fun onRoutes(value: Map<String, NavigationState>) {
        if (!enabled) return
        routes = value
        render()
    }

    /** [frame] varsa ok, yayınla ekran aynı adımı gösterdiğinde ondan gelir. */
    fun onYandex(snapshot: YandexNavSnapshot, frame: YandexClusterFeed.Frame?) {
        if (!enabled) return
        yandex = if (snapshot.guidanceActive) NavigationState(
            active = true,
            maneuver = frame?.let { GlassTurn.fromFeed(snapshot, it, null) } ?: NavManeuver.UNKNOWN,
            distance = NavParse.parseDistanceOnly(snapshot.formatManeuverLine()),
            street = snapshot.nextStreet?.takeIf { it.isNotBlank() } ?: snapshot.statusPanel,
            arrivalTime = snapshot.etaArrival,
            remainingMinutes = NavParse.parseMinutes(snapshot.etaTime),
            sourcePackage = NavigationSource.YANDEX_MAPS,
        ) else NavigationState.NONE
        render()
    }

    private fun render() {
        val route = hudRoute(latestNavigation(routes, routes.keys), yandex, "auto")
        if (!route.active) lastKnown.reset()
        val held = lastKnown.merge(route)
        val content = ThemeNavFormat.content(
            route.copy(remainingMinutes = held.remainingMinutes, arrivalTime = held.arrivalTime),
        )
        if (content == null) sender.clear() else sender.show(content)
    }
}

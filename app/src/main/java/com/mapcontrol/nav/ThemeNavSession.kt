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
    private var google = false
    private var yandex = false
    private val enabled get() = google || yandex
    private var approach = false
    private var routes: Map<String, NavigationState> = emptyMap()
    private var yandexScreen = NavigationState.NONE

    /**
     * Hangi uygulamaların yol tarifi gönderilecek. Hiçbiri seçili değilken kaynaklar yok sayılır;
     * daha önce yazılan bir şey varsa silinir.
     * [approach]: kurulu tema yaklaşma basamağını okuyor.
     */
    fun setSources(google: Boolean, yandex: Boolean, approach: Boolean = false) {
        val wasEnabled = enabled
        this.google = google
        this.yandex = yandex
        this.approach = approach
        if (!yandex) yandexScreen = NavigationState.NONE
        if (!enabled) {
            routes = emptyMap()
            lastKnown.reset()
            sender.clear()
        } else if (wasEnabled) {
            // Kapalıdan açılırken dinleyici son durumu kendisi verir.
            render()
        }
    }

    /** Gösterge, yansıtma açılmadan gelen iletileri yazmamış olabilir: o anki kare baştan gönderilir. */
    fun resend() {
        if (!enabled) return
        sender.forget()
        render()
    }

    /** Harita göstergeye açıldı: silinmemiş kalıntı beklemeden silinir. Kaynaklar kapalıyken de geçerlidir. */
    fun onProjectionOpened() = sender.retryClear()

    fun onRoutes(value: Map<String, NavigationState>) {
        if (!enabled) return
        routes = value
        render()
    }

    /** [frame] varsa ok, yayınla ekran aynı adımı gösterdiğinde ondan gelir. */
    fun onYandex(snapshot: YandexNavSnapshot, frame: YandexClusterFeed.Frame?) {
        if (!yandex) return
        yandexScreen = if (snapshot.guidanceActive) NavigationState(
            active = true,
            maneuver = yandexTurn(snapshot, frame),
            distance = NavParse.parseDistanceOnly(snapshot.formatManeuverLine()),
            street = snapshot.nextStreet?.takeIf { it.isNotBlank() } ?: snapshot.statusPanel,
            arrivalTime = snapshot.etaArrival,
            remainingMinutes = NavParse.parseMinutes(snapshot.etaTime),
            sourcePackage = NavigationSource.YANDEX_MAPS,
        ) else NavigationState.NONE
        render()
    }

    /** Yayın göbeğin türünü çevirmez; çıkış numarası yalnız göbekte vardır. Yayın varsa numara da ondan alınır. */
    private fun yandexTurn(snapshot: YandexNavSnapshot, frame: YandexClusterFeed.Frame?): NavManeuver {
        val step = frame?.snapshot ?: snapshot
        if (step.exitNumber != null && snapshot.statusPanel.isNullOrBlank()) return NavManeuver.ROUNDABOUT_ENTER
        return frame?.let { GlassTurn.fromFeed(snapshot, it, null) } ?: NavManeuver.UNKNOWN
    }

    private fun render() {
        val selected = routes.keys.filterTo(HashSet()) {
            when (it) {
                NavigationSource.GOOGLE_MAPS -> google
                NavigationSource.YANDEX_MAPS, NavigationSource.YANDEX_NAVI -> yandex
                else -> false
            }
        }
        val route = hudRoute(latestNavigation(routes, selected), yandexScreen, "auto")
        if (!route.active) lastKnown.reset()
        val held = lastKnown.merge(route)
        val content = ThemeNavFormat.content(
            route.copy(remainingMinutes = held.remainingMinutes, arrivalTime = held.arrivalTime),
            approach,
        )
        if (content == null) sender.clear() else sender.show(content)
    }
}

package com.mapcontrol.nav

import android.os.SystemClock
import android.view.View
import com.mapcontrol.launcher.ManeuverArrowView
import com.mapcontrol.launcher.NavManeuver
import com.mapcontrol.launcher.NavParse
import com.mapcontrol.launcher.NavigationSource

/** Yalnız ekrandaki canlı cam kart dinler. Ayarlar önizlemesi bildirimlere abone olmaz. */
internal class GlassTurnBinding(private val arrow: ManeuverArrowView) : View.OnAttachStateChangeListener {
    private var google: GoogleMapsNavSnapshot? = null
    private var yandex: YandexNavSnapshot? = null
    private var feed: YandexClusterFeed.Frame? = null
    private var routes: Map<String, GlassTurn> = emptyMap()
    private val listener: (Map<String, GlassTurn>) -> Unit = {
        routes = it
        render()
    }
    private val stability = GlassTurnStability()
    private val expire = Runnable { render() }

    init {
        arrow.addOnAttachStateChangeListener(this)
    }

    override fun onViewAttachedToWindow(v: View) {
        NavigationSource.addGlassListener(listener)
        render()
    }

    override fun onViewDetachedFromWindow(v: View) {
        NavigationSource.removeGlassListener(listener)
        arrow.removeCallbacks(expire)
        arrow.visibility = View.GONE
        routes = emptyMap()
        stability.clear()
    }

    fun bind(card: GoogleMapsNavSnapshot) {
        google = card
        feed = null
        yandex = null
        render()
    }

    fun bind(card: YandexNavSnapshot?, frame: YandexClusterFeed.Frame?) {
        google = null
        feed = frame
        yandex = card
        render()
    }

    private fun render() {
        arrow.removeCallbacks(expire)
        val now = SystemClock.elapsedRealtime()
        val wall = System.currentTimeMillis()
        val maps = google
        val ya = yandex
        val frame = feed
        val display = when {
            maps != null -> {
                val key = maps.notificationKey
                val route = key?.let(routes::get)
                val meters = NavParse.parseDistanceOnly(maps.formatManeuverDistanceLine())?.meters
                val step = if (maps.active && key != null && meters != null) {
                    GlassTurnStability.Step(key, maps.formatManeuverDirectionLine(), meters)
                } else null
                // Metin ve ikon ayrı kuyruklardan gelir. Arada eski resmi yeni adıma bağlama.
                val pending = route != null && route.pkg == NavigationSource.GOOGLE_MAPS &&
                    route.postedAt < maps.postedAt && maps.postedAt <= wall
                stability.update(now, step, GlassTurn.forGoogle(maps, routes)?.maneuver,
                    route?.remainingMs(wall) ?: 0L, pending)
            }
            ya != null -> {
                val route = GlassTurn.forYandex(ya, routes)?.takeIf { it.remainingMs(wall) > 0 }
                val turn = if (frame != null) GlassTurn.fromFeed(ya, frame, route) else route?.maneuver
                val remaining = when {
                    frame == null -> route?.remainingMs(wall) ?: 0L
                    frame.turn == NavManeuver.UNKNOWN && route != null ->
                        minOf(frame.remainingMs(now), route.remainingMs(wall))
                    else -> frame.remainingMs(now)
                }
                val step = NavParse.parseDistanceOnly(ya.formatManeuverLine())?.let {
                    GlassTurnStability.Step(if (frame != null) "feed" else "screen", ya.nextStreet, it.meters)
                }
                stability.update(now, step, turn, remaining)
            }
            else -> { stability.clear(); null }
        }
        if (display == null) {
            arrow.visibility = View.GONE
            return
        }
        arrow.set(display.turn, null)
        arrow.visibility = View.VISIBLE
        arrow.postDelayed(expire, display.until - now)
    }
}

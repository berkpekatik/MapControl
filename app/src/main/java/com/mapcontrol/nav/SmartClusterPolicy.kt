package com.mapcontrol.nav

/** "Akıllı gösterge": yansıtmanın ne zaman açılıp kapanacağının saf kararı (tek iş parçacığı, JVM'de sınanır). */
internal class SmartClusterPolicy {

    enum class Action { NONE, OPEN, CLOSE }

    /** Zaman aşımı için bir sonraki değerlendirme anı; gerek yoksa null. */
    var wakeAtMs: Long? = null
        private set

    private var wasOpen = false
    private var ours = false
    private var requestAt: Long? = null
    private var attempts = 0
    private var closing = false
    private var driverClosed = false
    /** Sahiplenildi ama henüz rota görülmedi: anahtarı açmak haritayı kapatmasın. */
    private var adoptedIdle = false
    /** Yeniden rota hesaplama titremesi rotayı bitirmez: yalnız [HOLD_MS] boyunca yoksa biter. */
    private var routeLive = false
    private var falseSince: Long? = null

    /** Sürücü anahtarı açtığında zaten açık olan yansıtma bizim sayılır. */
    fun adoptOpen() {
        wasOpen = true
        ours = true
        adoptedIdle = true
    }

    /** Açılış sürerken verilen kapatma durum değişikliği olarak görülmez; ayrıca bildirilir. */
    fun driverClose() {
        if (!routeLive) return
        driverClosed = true
        requestAt = null
    }

    fun evaluate(nowMs: Long, applies: Boolean, ready: Boolean, route: Boolean?, open: Boolean): Action {
        if (!applies) {
            reset()
            return Action.NONE
        }
        if (!ready) {
            requestAt = null
            attempts = 0
            closing = false
            driverClosed = false
            routeLive = false
        }
        if (requestAt?.let { nowMs - it >= RETRY_MS } == true) requestAt = null

        if (route == true && ready) {
            routeLive = true
            adoptedIdle = false
        }
        falseSince = if (ready && route == false) falseSince ?: nowMs else null
        val ended = falseSince?.let { nowMs - it >= HOLD_MS } == true
        if (ended) {
            routeLive = false
            driverClosed = false
            attempts = 0
        }

        if (open && !wasOpen) {
            ours = requestAt != null
            adoptedIdle = false
            requestAt = null
        } else if (!open && wasOpen) {
            if (!closing && routeLive) driverClosed = true
            ours = false
            closing = false
        }
        wasOpen = open

        var action = Action.NONE
        if (ended && !closing && ((ours && open && !adoptedIdle) || requestAt != null)) {
            action = Action.CLOSE
            // Henüz açılmadıysa görülecek bir kapanma yok: istek burada biter.
            if (open) closing = true else requestAt = null
        } else if (ready && route == true && !open && !driverClosed && requestAt == null && attempts < MAX_ATTEMPTS) {
            action = Action.OPEN
            requestAt = nowMs
            attempts++
        }

        val holdEnd = falseSince?.takeUnless { ended }?.plus(HOLD_MS)
        val retryAt = requestAt?.plus(RETRY_MS)
        wakeAtMs = listOfNotNull(holdEnd, retryAt).minOrNull()
        return action
    }

    private fun reset() {
        wasOpen = false
        ours = false
        requestAt = null
        attempts = 0
        closing = false
        driverClosed = false
        adoptedIdle = false
        routeLive = false
        falseSince = null
        wakeAtMs = null
    }

    companion object {
        const val HOLD_MS = 5_000L
        const val RETRY_MS = 10_000L
        const val MAX_ATTEMPTS = 3
    }
}

package com.mapcontrol.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.desaysv.ivi.extra.project.carinfo.ReadOnlyID
import com.desaysv.ivi.extra.project.carinfo.proxy.CarInfoProxy
import com.desaysv.ivi.extra.project.carinfo.proxy.Constants
import com.desaysv.ivi.vdb.IVDBusNotify
import com.desaysv.ivi.vdb.event.VDEvent
import com.desaysv.ivi.vdb.event.id.carinfo.VDEventCarInfo
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Per-field cache: a brake event never waits for a full telemetry round or resets indicator phase. */
internal class CarLightSamples {
    private val values = HashMap<Int, Int>()
    private val receivedAt = HashMap<Int, Long>()
    private val leftPhase = LampPhaseEvidence()
    private val rightPhase = LampPhaseEvidence()
    var last = CarLights.OFF
        private set
    @Synchronized fun update(id: Int, value: Int, now: Long): CarLights {
        values[id] = value
        receivedAt[id] = now
        return resolve(now)
    }
    /** Called even when the vehicle stops sending lamp packets. */
    @Synchronized fun expire(now: Long): CarLights = resolve(now)

    private fun resolve(now: Long): CarLights {
        var next = CarLightSignals.read { values[it] }
        val changedTurn = next.blinkLeft != last.blinkLeft || next.blinkRight != last.blinkRight
        fun phaseValue(id: Int): Int? = receivedAt[id]?.takeIf {
            now - it in 0..LampPhaseEvidence.STALE_MS
        }?.let { values[id] }
        val left = leftPhase.sample(phaseValue(ReadOnlyID.ID_LH_TURN_LIGHT_STS), next.blinkLeft, now)
        val right = rightPhase.sample(phaseValue(ReadOnlyID.ID_RH_TURN_LIGHT_STS), next.blinkRight, now)
        val rising = left == true && last.leftLampOn != true || right == true && last.rightLampOn != true
        val epoch = if (changedTurn || rising && now - last.turnEpochMs > 80L) now else last.turnEpochMs
        next = next.copy(turnEpochMs = epoch, leftLampOn = left, rightLampOn = right)
        last = next
        return next
    }
    @Synchronized fun reset() { values.clear(); receivedAt.clear(); leftPhase.reset(); rightPhase.reset(); last = CarLights.OFF }
}

/** Do not trust an unsupported constant zero as the actual flasher phase. */
internal class LampPhaseEvidence {
    companion object { const val STALE_MS = 1_500L }
    private var sawOn = false
    private var sawOff = false
    private var lastRaw: Int? = null
    private var lastEdgeAt = 0L
    fun reset() { sawOn = false; sawOff = false; lastRaw = null; lastEdgeAt = 0L }
    fun sample(raw: Int?, requested: Boolean, now: Long = 0L): Boolean? {
        if (!requested || raw !in 0..1) { reset(); return null }
        // A poll may keep returning a cached constant value: only real edges prove a live phase.
        if (lastRaw != null && now - lastEdgeAt > STALE_MS) reset()
        if (raw != lastRaw) { lastRaw = raw; lastEdgeAt = now }
        if (raw == 1) sawOn = true else if (sawOn) sawOff = true
        return if (sawOn && sawOff) raw == 1 else null
    }
}

/** Event-driven lights, with a small fallback poll for units without notifications.
 * No reads run on the UI thread or behind slow trip/consumption queries. */
internal object CarLightSource {
    fun interface Listener { fun onLights(lights: CarLights) }
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "CarLightSource").apply { isDaemon = true } }
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val samples = CarLightSamples()
    private val ids = intArrayOf(ReadOnlyID.ID_BRAKE_PEDAL, ReadOnlyID.ID_DIRECTION_IND_LEFT,
        ReadOnlyID.ID_DIRECTION_IND_RIGHT, ReadOnlyID.ID_HAZARD_LIGHT,
        ReadOnlyID.ID_PARKING_LAMP_STATE, ReadOnlyID.ID_HIGH_BEAM_STS,
        ReadOnlyID.ID_FRONT_FOG_LIGHT_STS, ReadOnlyID.ID_GEARBOX_STATE,
        ReadOnlyID.ID_LH_TURN_LIGHT_STS, ReadOnlyID.ID_RH_TURN_LIGHT_STS)
    private var task: ScheduledFuture<*>? = null
    private val eventVersions = HashMap<Int, Long>()
    private var subscribed = false
    private var lastInitAt = 0L
    @Volatile private var generation = 0L
    @Volatile private var running = false
    @Volatile var last = CarLights.OFF
        private set
    private val callback = object : IVDBusNotify.Stub() {
        override fun onVDBusNotify(event: VDEvent?) {
            if (!running || event?.id != VDEventCarInfo.MODULE_READONLY_INFO) return
            val payload = event.payload ?: return
            val id = payload.getInt(Constants.CMD_ID, -1)
            if (id !in ids) return
            val value = payload.getIntArray(Constants.VALUE)?.firstOrNull() ?: return
            accept(id, value)
        }
    }
    @Synchronized private fun accept(id: Int, value: Int, expectedVersion: Long? = null, expectedGen: Long = generation) {
        if (!running || generation != expectedGen) return
        if (expectedVersion != null && (eventVersions[id] ?: 0L) != expectedVersion) return
        if (expectedVersion == null) eventVersions[id] = (eventVersions[id] ?: 0L) + 1L
        publish(samples.update(id, value, SystemClock.uptimeMillis()), expectedGen)
    }
    private fun publish(next: CarLights, gen: Long) {
        main.post {
            if (!running || generation != gen || LauncherDemo.enabled || next == last) return@post
            last = next
            listeners.forEach { it.onLights(next) }
        }
    }
    @Synchronized fun add(context: Context, listener: Listener) {
        listeners += listener
        if (running) return
        running = true
        val gen = ++generation
        val app = context.applicationContext
        task = io.scheduleWithFixedDelay({
            try {
                if (!running || generation != gen || LauncherDemo.enabled) return@scheduleWithFixedDelay
                val proxy = CarInfoProxy.getInstance()
                if (!proxy.isServiceConnnected) {
                    if (subscribed) {
                        try { proxy.unRegCallBack(VDEventCarInfo.MODULE_READONLY_INFO, callback) } catch (_: Throwable) {}
                        subscribed = false
                    }
                    synchronized(this) {
                        samples.reset()
                        eventVersions.clear()
                    }
                    main.post {
                        if (running && generation == gen && !LauncherDemo.enabled && last != CarLights.OFF) {
                            last = CarLights.OFF
                            listeners.forEach { it.onLights(last) }
                        }
                    }
                    val now = SystemClock.uptimeMillis()
                    if (now - lastInitAt >= 3_000L) {
                        lastInitAt = now
                        proxy.init(app)
                    }
                    return@scheduleWithFixedDelay
                }
                if (!subscribed) {
                    proxy.regCallBack(VDEventCarInfo.MODULE_READONLY_INFO, callback, ids)
                    subscribed = true
                }
                for (id in ids) {
                    val version = synchronized(this) { eventVersions[id] ?: 0L }
                    CarSignals.readInt(VDEventCarInfo.MODULE_READONLY_INFO, id)?.let { accept(id, it, version, gen) }
                }
                publish(samples.expire(SystemClock.uptimeMillis()), gen)
            } catch (error: Throwable) { android.util.Log.w("CarLightSource", "Light read failed", error) }
        }, 0, 250, TimeUnit.MILLISECONDS)
    }
    @Synchronized fun remove(listener: Listener) {
        listeners -= listener
        if (listeners.isNotEmpty()) return
        running = false
        generation++
        task?.cancel(false); task = null
        samples.reset(); eventVersions.clear(); last = CarLights.OFF
        io.execute {
            if (subscribed) try { CarInfoProxy.getInstance().unRegCallBack(VDEventCarInfo.MODULE_READONLY_INFO, callback) } catch (_: Throwable) {}
            subscribed = false
        }
    }
}

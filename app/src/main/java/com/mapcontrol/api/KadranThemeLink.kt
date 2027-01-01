package com.mapcontrol.api

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.mapcontrol.BuildConfig

/**
 * Kurulu kadran teması yaklaşma basamağını okuyor mu: Kadran'ın sağlayıcısına sorulur, tema değişince yeniden.
 * Tüm yöntemler ana iş parçacığından çağrılır.
 */
class KadranThemeLink(context: Context, private val onReadsApproach: (Boolean) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val uri = Uri.parse("content://" + KadranInstallCheck.LOADER + ".tema/ozellikler")
    private val observer = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = ask()
    }
    private var started = false
    private var watching = false
    /** Yalnız en son sorunun yanıtı iletilir. */
    private var latest = 0

    fun start() {
        if (started) return
        started = true
        ask()
    }

    fun stop() {
        if (!started) return
        started = false
        latest++
        if (watching) app.contentResolver.unregisterContentObserver(observer)
        watching = false
    }

    fun ask() {
        if (!started) return
        watch()
        val request = ++latest
        // Kadran süreci soğuk başlayabilir: ana iş parçacığı beklemez.
        Thread {
            val reads = query()
            if (BuildConfig.DEBUG) Log.d("KadranThemeLink", "yaklasma=$reads")
            main.post { if (request == latest) onReadsApproach(reads) }
        }.start()
    }

    private fun watch() {
        if (watching) return
        try {
            app.contentResolver.registerContentObserver(uri, false, observer)
            watching = true
        } catch (ignored: SecurityException) {
            // Kadran kurulu değil: sonraki soruda yeniden denenir.
        }
    }

    private fun query(): Boolean = try {
        app.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val name = cursor.getColumnIndex("ad")
            val value = cursor.getColumnIndex("deger")
            val rows = mutableListOf<Pair<String?, String?>>()
            if (name >= 0 && value >= 0) {
                while (cursor.moveToNext()) rows.add(cursor.getString(name) to cursor.getString(value))
            }
            readsApproach(rows)
        } ?: false
    } catch (e: Exception) {
        false
    }
}

internal fun readsApproach(rows: List<Pair<String?, String?>>): Boolean =
    rows.any { (name, value) -> name == "yaklasma" && value == "1" }

package com.mapcontrol.util

import org.json.JSONArray
import org.json.JSONException

/**
 * Hakkında sayfasındaki GitHub katkıcı listesi: JSON ayrıştırma, bot süzme ve önbellek tazeliği.
 * Android'e bağlı değildir (JVM testlenebilir). Ağ ve SharedPreferences işi [com.mapcontrol.ui.builder.AboutTabBuilder]'dadır.
 */
object GithubContributors {

    const val CONTRIBUTORS_URL = "https://api.github.com/repos/berkpekatik/MapControl/contributors?per_page=100"

    /** Önbellek en fazla bu kadar eskiyse yeniden çekilmez. */
    const val REFRESH_INTERVAL_MS = 24L * 60 * 60 * 1000

    data class Contributor(val login: String, val contributions: Int)

    /**
     * GitHub `contributors` yanıtını ayrıştırır. Bot hesapları (`type == "Bot"` ya da `[bot]` ile biten ad) atılır,
     * login'i boş girdiler atlanır; sıra korunur (GitHub katkıya göre sıralı verir).
     * Geçersiz JSON ya da dizi olmayan yanıt için null döner (önbelleğe yazılmamalı).
     */
    @JvmStatic
    fun parse(json: String?): List<Contributor>? {
        if (json.isNullOrBlank()) return null
        val array = try {
            JSONArray(json)
        } catch (e: JSONException) {
            return null
        }
        val out = ArrayList<Contributor>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val login = obj.optString("login", "")
            if (login.isEmpty() || isBot(login, obj.optString("type", ""))) continue
            out.add(Contributor(login, obj.optInt("contributions", 0)))
        }
        return out
    }

    @JvmStatic
    fun isBot(login: String, type: String?): Boolean =
        type.equals("Bot", ignoreCase = true) || login.endsWith("[bot]", ignoreCase = true)

    /**
     * Önbellek taze mi? [fetchedAtMs] <= 0 (hiç çekilmedi) ya da gelecekte (saat geri alınmış) ise taze sayılmaz.
     * Araç saati sık sapar; geleceğe düşen zaman damgası yüzünden liste sonsuza dek "taze" kalmasın.
     */
    @JvmStatic
    @JvmOverloads
    fun isFresh(fetchedAtMs: Long, nowMs: Long, maxAgeMs: Long = REFRESH_INTERVAL_MS): Boolean {
        if (fetchedAtMs <= 0L || fetchedAtMs > nowMs) return false
        return nowMs - fetchedAtMs < maxAgeMs
    }
}

package com.mapcontrol.nav

/**
 * Rota sürüyor mu: duran rehberlik bildirimlerinden. `true` sürüyor, `false` bitti, `null` bilinmiyor.
 * Metin bir süre okunamayabilir (tünel, yeniden hesaplama); bildirim durdukça rota bitmiş sayılmaz.
 */
class GuidanceTracker {

    data class Note(val key: String, val guidance: Boolean, val readable: Boolean, val navigation: Boolean)

    /** Duran rota bildirimleri: anahtar → metni okunuyor mu. */
    private val standing = HashMap<String, Boolean>()
    /** İlk rota bildiriminden ya da taramadan önce boş küme "bitti" demek değildir. */
    private var known = false

    fun posted(key: String, guidance: Boolean, readable: Boolean, navigation: Boolean = false): Boolean? {
        apply(Note(key, guidance, readable, navigation))
        return result()
    }

    fun removed(key: String): Boolean? {
        standing.remove(key)
        return result()
    }

    /** Tam tarama: [notes] duran bütün bildirimlerdir. */
    fun scanned(notes: List<Note>): Boolean? {
        standing.keys.retainAll(notes.mapTo(HashSet()) { it.key })
        notes.forEach(::apply)
        known = true
        return result()
    }

    /** Dinleyici yokken bitiş görülemez: duranlar yeniden taranana kadar okunmuyor sayılır. */
    fun disconnected(): Boolean? {
        standing.entries.forEach { it.setValue(false) }
        return result()
    }

    private fun apply(note: Note) {
        when {
            !note.guidance -> standing.remove(note.key)
            // Hiç okunmamış, yalnız "süren" yabancı bildirim (ör. konum paylaşımı) rota sayılmaz.
            note.readable || note.navigation || note.key in standing -> {
                standing[note.key] = note.readable
                known = true
            }
        }
    }

    private fun result(): Boolean? = when {
        true in standing.values -> true
        standing.isNotEmpty() -> null
        known -> false
        else -> null
    }
}

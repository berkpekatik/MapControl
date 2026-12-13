package com.mapcontrol.launcher

/**
 * Cam komutundan sonra gösterilen hal. Araç kapanan camı ancak yol bitince "kapalı" bildirir; 3D araç camla birlikte
 * hareket etsin diye beklenen hal hemen gösterilir. Okuma hedefe varınca ya da [HOLD_MS] dolunca gerçek okumaya dönülür.
 * Okunamayan cam için hiçbir hal uydurulmaz. Tek iş parçacığından kullanılır.
 */
internal class WindowExpectation {
    private val pending = HashMap<BodyPart, Pair<Boolean, Long>>()

    fun expect(targets: Map<BodyPart, Boolean>, now: Long) {
        targets.forEach { (part, open) -> pending[part] = open to now + HOLD_MS }
    }

    fun apply(read: Map<BodyPart, Boolean>, now: Long): Map<BodyPart, Boolean> {
        if (pending.isEmpty()) return read
        val shown = LinkedHashMap(read)
        val entries = pending.entries.iterator()
        while (entries.hasNext()) {
            val (part, wanted) = entries.next()
            val (open, until) = wanted
            val actual = read[part]
            if (actual == null || actual == open || now >= until) entries.remove() else shown[part] = open
        }
        return shown
    }

    fun clear() = pending.clear()

    companion object {
        const val HOLD_MS = 8_000L
    }
}

package com.mapcontrol.launcher

import java.util.Locale

/**
 * Standard Turkish passenger-car plate groups; leading zeroes stay intact.
 *
 * @author Eray Burak CAKIR
 */
object TurkishPlateFormat {
    enum class Error { EMPTY, FORMAT, PROVINCE, LENGTH }
    data class Result(val number: String? = null, val error: Error? = null)

    private val groups = Regex("^([0-9]{2}) *([A-PR-VYZ]{1,3}) *([0-9]{2,5})$")
    private val input = Regex("[0-9A-Za-z ]+")

    fun parse(raw: String): Result {
        val text = raw.trim()
        if (text.isEmpty()) return Result(error = Error.EMPTY)
        if (!input.matches(text)) return Result(error = Error.FORMAT)
        val match = groups.matchEntire(text.uppercase(Locale.ROOT)) ?: return Result(error = Error.FORMAT)
        val (province, letters, digits) = match.destructured
        if (province.toInt() !in 1..81) return Result(error = Error.PROVINCE)
        val lengths = when (letters.length) { 1 -> 4..5; 2 -> 2..4; else -> 2..3 }
        if (digits.length !in lengths) return Result(error = Error.LENGTH)
        return Result(number = "$province $letters $digits")
    }

    @JvmStatic fun normalizeOrNull(raw: String): String? = parse(raw).number
}

package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class TurkishPlateFormatTest {
    @Test fun compactInputBecomesThreeGroupsWithoutLosingZeroes() {
        assertEquals("01 ABC 01", TurkishPlateFormat.normalizeOrNull("01ABC01"))
        assertEquals("06 ABC 001", TurkishPlateFormat.normalizeOrNull(" 06abc001 "))
        assertEquals("34 AB 1234", TurkishPlateFormat.normalizeOrNull("34  AB   1234"))
    }

    @Test fun allSupportedGroupLengthsAreAccepted() {
        for (plate in listOf("01 A 0001", "81 Z 00001", "01 AB 01", "01 AB 052", "01 AB 5252", "06 ABC 01", "06 ABC 001", "01 ABC 1234")) {
            assertEquals(plate, TurkishPlateFormat.normalizeOrNull(plate))
        }
    }

    @Test fun twoLetterPlatesAcceptTwoThreeOrFourFinalDigits() {
        for ((input, expected) in listOf(
            "01AB01" to "01 AB 01",
            "01AB052" to "01 AB 052",
            "01AB5252" to "01 AB 5252"
        )) {
            assertEquals(input, expected, TurkishPlateFormat.normalizeOrNull(input))
            assertEquals(expected, expected, TurkishPlateFormat.normalizeOrNull(expected))
        }
    }

    @Test fun invalidProvinceCodesCannotBeSaved() {
        for (plate in listOf("00ABC123", "82ABC123", "99AB1234")) {
            assertEquals(TurkishPlateFormat.Error.PROVINCE, TurkishPlateFormat.parse(plate).error)
        }
    }

    @Test fun threeLetterPlatesAcceptFourFinalDigitsWithoutLosingZeroes() {
        for ((input, expected) in listOf(
            "01ABC1234" to "01 ABC 1234",
            "01abc0001" to "01 ABC 0001",
            "34 ABC 0123" to "34 ABC 0123"
        )) {
            assertEquals(input, expected, TurkishPlateFormat.normalizeOrNull(input))
        }
    }

    @Test fun incorrectGroupLengthsCannotBeSaved() {
        for (plate in listOf("34A123", "34AB12345", "34ABC12345")) {
            assertEquals(TurkishPlateFormat.Error.LENGTH, TurkishPlateFormat.parse(plate).error)
        }
    }

    @Test fun malformedInputIsRejectedInsteadOfSilentlyTruncatedOrRepaired() {
        for (plate in listOf("34ABCD123", "34ABC1", "34ABC123456", "34-ABC-123", "TR34ABC123", "3 4ABC123", "34A BC123", "34ABC12A", "34ABC123🚗", "３４ABC123")) {
            assertNull(plate, TurkishPlateFormat.normalizeOrNull(plate))
        }
    }

    @Test fun unsupportedLettersCannotBecomeValidThroughUppercasing() {
        for (letters in listOf("Q", "W", "X", "Ç", "Ğ", "İ", "Ö", "Ş", "Ü", "ı", "ß")) {
            assertNull(letters, TurkishPlateFormat.normalizeOrNull("34${letters}1234"))
        }
        assertEquals("34 I 1234", TurkishPlateFormat.normalizeOrNull("34i1234"))
    }

    @Test fun emptyInputNeedsAnExplicitReset() {
        assertEquals(TurkishPlateFormat.Error.EMPTY, TurkishPlateFormat.parse("   ").error)
    }
}

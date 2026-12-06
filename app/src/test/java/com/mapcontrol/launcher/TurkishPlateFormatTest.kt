package com.mapcontrol.launcher

import org.junit.Assert.*
import org.junit.Test

class TurkishPlateFormatTest {
    @Test fun compactInputBecomesThreeGroupsWithoutLosingZeroes() {
        assertEquals("01 ABC 01", TurkishPlateFormat.normalizeOrNull("01ABC01"))
        assertEquals("06 ABC 001", TurkishPlateFormat.normalizeOrNull(" 06abc001 "))
        assertEquals("34 AB 1234", TurkishPlateFormat.normalizeOrNull("34  AB   1234"))
    }

    @Test fun allSixStandardGroupLengthsAreSupported() {
        for (plate in listOf("01 A 0001", "81 Z 00001", "52 AE 052", "34 AB 1234", "06 ABC 01", "01 ABC 01")) {
            assertEquals(plate, TurkishPlateFormat.normalizeOrNull(plate))
        }
    }

    @Test fun invalidProvinceCodesCannotBeSaved() {
        for (plate in listOf("00ABC123", "82ABC123", "99AB1234")) {
            assertEquals(TurkishPlateFormat.Error.PROVINCE, TurkishPlateFormat.parse(plate).error)
        }
    }

    @Test fun incorrectGroupLengthsCannotBeSaved() {
        for (plate in listOf("34A123", "34AB12", "34AB12345", "34ABC1234")) {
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

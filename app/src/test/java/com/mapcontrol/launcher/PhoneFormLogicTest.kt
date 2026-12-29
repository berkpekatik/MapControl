package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneFormLogicTest {
    private fun r(n: String, t: Long) = PhoneRecent(RecentType.INCOMING, n, "555$t", t)

    @Test fun supportsAllForms() {
        assertEquals(setOf(CardForm.COMPACT, CardForm.STANDARD, CardForm.EXPANDED), PhoneFormLogic.SUPPORTED)
    }

    @Test fun miniRowOnlyForCompactContent() {
        assertTrue(PhoneFormLogic.usesMiniRow(CardForm.COMPACT, PhoneUiLogic.PanelState.CONTENT))
        assertFalse(PhoneFormLogic.usesMiniRow(CardForm.COMPACT, PhoneUiLogic.PanelState.NO_PHONE))
        assertFalse(PhoneFormLogic.usesMiniRow(CardForm.STANDARD, PhoneUiLogic.PanelState.CONTENT))
        assertFalse(PhoneFormLogic.usesMiniRow(CardForm.EXPANDED, PhoneUiLogic.PanelState.CONTENT))
    }

    @Test fun assistantStripAndButton() {
        assertFalse(PhoneFormLogic.showAssistantStrip(CardForm.COMPACT, true))
        assertTrue(PhoneFormLogic.showAssistantStrip(CardForm.STANDARD, true))
        assertTrue(PhoneFormLogic.showAssistantStrip(CardForm.EXPANDED, true))
        assertFalse(PhoneFormLogic.showAssistantStrip(CardForm.STANDARD, false))
        assertTrue(PhoneFormLogic.showMiniAssistant(CardForm.COMPACT, true))
        assertFalse(PhoneFormLogic.showMiniAssistant(CardForm.COMPACT, false))
        assertFalse(PhoneFormLogic.showMiniAssistant(CardForm.STANDARD, true))
    }

    @Test fun miniFavoritesShrinkWithOtherItems() {
        assertEquals(1, PhoneFormLogic.miniFavoriteCount(true, true))
        assertEquals(2, PhoneFormLogic.miniFavoriteCount(true, false))
        assertEquals(2, PhoneFormLogic.miniFavoriteCount(false, true))
        assertEquals(3, PhoneFormLogic.miniFavoriteCount(false, false))
        assertFalse(PhoneFormLogic.miniShowAll(true, true))
        assertTrue(PhoneFormLogic.miniShowAll(true, false))
    }

    @Test fun extraRecentsOnlyExpandedAndSkipLast() {
        val list = listOf(r("A", 3), r("B", 2), r("C", 1), r("D", 0))
        assertTrue(PhoneFormLogic.extraRecents(CardForm.STANDARD, list, list[0]).isEmpty())
        assertTrue(PhoneFormLogic.extraRecents(CardForm.COMPACT, list, list[0]).isEmpty())
        val rows = PhoneFormLogic.extraRecents(CardForm.EXPANDED, list, list[0])
        assertEquals(listOf("B", "C"), rows.map { it.label })
        assertEquals(2, PhoneFormLogic.extraRecents(CardForm.EXPANDED, list, null).size)
        assertTrue(PhoneFormLogic.extraRecents(CardForm.EXPANDED, emptyList(), null).isEmpty())
    }
}

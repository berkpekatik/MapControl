package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFormLogicTest {
    @Test fun standardIsTodaysDesign() {
        val f = CardForm.STANDARD
        assertEquals(156, MediaFormLogic.artDp(f))
        assertTrue(MediaFormLogic.showProgress(f))
        assertFalse(MediaFormLogic.stacked(f))
        assertFalse(MediaFormLogic.controlsBesideText(f))
        assertTrue(MediaFormLogic.showPrev(f, 100f))
        assertEquals(2, MediaFormLogic.titleMaxLines(f))
        assertEquals(76, MediaFormLogic.sideButtonDp(f))
        assertEquals(100, MediaFormLogic.playButtonDp(f))
    }

    @Test fun compactDropsProgressAndShrinks() {
        val f = CardForm.COMPACT
        assertFalse(MediaFormLogic.showProgress(f))
        assertTrue(MediaFormLogic.controlsBesideText(f))
        assertEquals(1, MediaFormLogic.titleMaxLines(f))
        assertTrue(MediaFormLogic.artDp(f) < MediaFormLogic.artDp(CardForm.STANDARD))
        assertTrue(MediaFormLogic.playButtonDp(f) < MediaFormLogic.playButtonDp(CardForm.STANDARD))
    }

    @Test fun compactPrevNeedsWidth() {
        assertFalse(MediaFormLogic.showPrev(CardForm.COMPACT, 398f))
        assertTrue(MediaFormLogic.showPrev(CardForm.COMPACT, 456f))
    }

    @Test fun compactHidesArtworkOnlyWithoutAccess() {
        assertFalse(MediaFormLogic.showArtwork(CardForm.COMPACT, true))
        assertTrue(MediaFormLogic.showArtwork(CardForm.COMPACT, false))
        assertTrue(MediaFormLogic.showArtwork(CardForm.STANDARD, true))
        assertTrue(MediaFormLogic.showArtwork(CardForm.EXPANDED, true))
    }

    @Test fun expandedStacksWithBiggerArt() {
        val f = CardForm.EXPANDED
        assertTrue(MediaFormLogic.stacked(f))
        assertTrue(MediaFormLogic.showProgress(f))
        assertTrue(MediaFormLogic.artDp(f) > MediaFormLogic.artDp(CardForm.STANDARD))
    }
}

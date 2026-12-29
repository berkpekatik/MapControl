package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sürüş modu kutucuğu: biçim seçimi, tek sıraya sığan modlar ve düğme vurgusu. */
class DriveModeTileLogicTest {
    private val all7 = DriveModes.available(10)

    @Test
    fun `bicim aralikla secilir`() {
        assertEquals(DriveTileForm.COMPACT, DriveModeTileLogic.formFor(Span(2, 2)))
        assertEquals(DriveTileForm.COMPACT, DriveModeTileLogic.formFor(Span(3, 4)))
        assertEquals(DriveTileForm.ROW, DriveModeTileLogic.formFor(Span(4, 2)))
        assertEquals(DriveTileForm.ROW, DriveModeTileLogic.formFor(Span(4, 3)))
        assertEquals(DriveTileForm.GRID, DriveModeTileLogic.formFor(Span(4, 4)))
        assertEquals(DriveTileForm.GRID, DriveModeTileLogic.formFor(Span(4, 6)))
    }

    @Test
    fun `gercek genisliklerde sigan sayi`() {
        assertEquals(5, DriveModeTileLogic.maxFit(456f))
        assertEquals(4, DriveModeTileLogic.maxFit(398f))
        assertEquals(1, DriveModeTileLogic.maxFit(10f))
    }

    @Test
    fun `her duzenek en az 64dp`() {
        assertTrue(DriveModeTileLogic.MIN_BUTTON_DP >= 64)
    }

    @Test
    fun `sigarsa hepsi aynen`() {
        val three = DriveModes.TIGGO7_DEFAULT
        assertEquals(three, DriveModeTileLogic.rowModes(three, DriveMode.ECO, 4))
    }

    @Test
    fun `sigmazsa onemliler kalir sira korunur`() {
        val r = DriveModeTileLogic.rowModes(all7, DriveMode.NORMAL, 5)
        assertEquals(5, r.size)
        assertEquals(listOf(DriveMode.ECO, DriveMode.NORMAL, DriveMode.SPORT, DriveMode.SNOW, DriveMode.OFFROAD), r)
    }

    @Test
    fun `mevcut mod her zaman gorunur`() {
        val r = DriveModeTileLogic.rowModes(all7, DriveMode.MUD, 4)
        assertEquals(4, r.size)
        assertTrue(DriveMode.MUD in r)
        assertEquals(all7.filter { it in r }, r)
    }

    @Test
    fun `aracta olmayan mod onerilmez`() {
        val av = DriveModes.available(9)
        assertTrue(DriveMode.SAND !in DriveModeTileLogic.rowModes(av, DriveMode.NORMAL, 4))
        assertEquals(emptyList<DriveMode>(), DriveModeTileLogic.rowModes(emptyList(), null, 4))
    }

    @Test
    fun `mevcut mod listede yoksa eklenmez`() {
        val r = DriveModeTileLogic.rowModes(DriveModes.available(10), DriveMode.NORMAL, 3)
        assertEquals(3, r.size)
        assertTrue(DriveMode.NORMAL in r)
    }

    @Test
    fun `izgara sutunlari`() {
        assertEquals(listOf(1, 2, 3, 2, 3, 3, 3), (1..7).map { DriveModeTileLogic.gridColumns(it) })
    }

    @Test
    fun `vurgu secili bekleyen soluk`() {
        val m = DriveModeTileLogic::buttonState
        assertEquals(DriveButtonState.SELECTED, m(DriveMode.ECO, DriveMode.ECO, null, true))
        assertEquals(DriveButtonState.IDLE, m(DriveMode.SPORT, DriveMode.ECO, null, true))
        // Bekleme varken eski seçili artık vurgulu değil, hedef bekleyen.
        assertEquals(DriveButtonState.IDLE, m(DriveMode.ECO, DriveMode.ECO, DriveMode.SPORT, true))
        assertEquals(DriveButtonState.PENDING, m(DriveMode.SPORT, DriveMode.ECO, DriveMode.SPORT, true))
        assertEquals(DriveButtonState.DISABLED, m(DriveMode.ECO, null, null, false))
    }

    @Test
    fun `her modun ikonu var`() {
        DriveMode.values().forEach { assertTrue(DriveModeTileLogic.iconFor(it) != 0) }
    }
}

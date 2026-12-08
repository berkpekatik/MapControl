package com.mapcontrol.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GlassLogicTest {

    private val ok = GlassReadings(
        powerControl = true, roofType = 2, accessoryPower = 0, gear = 1, carLock = 2, windowLock = 0,
        openings = List(6) { 0 }, windows = List(4) { 2 }, shade = 1, roofPosi = 1, roofSimple = null, roofOperate = 2,
    )

    private fun roof(r: GlassReadings) = GlassLogic.roofMenu(r).actions

    @Test fun windowCodesFollowTapOrder() {
        // Sol ön, sağ ön, sol arka, sağ arka.
        assertEquals(listOf(1, 3, 5, 7), (0..3).map { GlassLogic.windowCode(GlassAction.WINDOW_OPEN, it) })
        assertEquals(listOf(2, 4, 6, 8), (0..3).map { GlassLogic.windowCode(GlassAction.WINDOW_CLOSE, it) })
        assertEquals(13, GlassLogic.windowCode(GlassAction.ALL_OPEN))
        assertEquals(14, GlassLogic.windowCode(GlassAction.ALL_CLOSE))
        assertEquals(15, GlassLogic.windowCode(GlassAction.ALL_VENT))
        assertNull(GlassLogic.windowCode(GlassAction.WINDOW_OPEN, 4))
        assertNull(GlassLogic.windowCode(GlassAction.ROOF_FULL))
    }

    @Test fun windowButtonsFollowPosition() {
        assertEquals(listOf(GlassAction.WINDOW_OPEN, GlassAction.ALL_MENU), GlassLogic.windowMenu(ok, 0).actions)
        assertEquals(listOf(GlassAction.WINDOW_CLOSE, GlassAction.ALL_MENU),
            GlassLogic.windowMenu(ok.copy(windows = listOf(3, 2, 2, 2)), 0).actions)
        assertEquals(listOf(GlassAction.WINDOW_OPEN, GlassAction.WINDOW_CLOSE, GlassAction.ALL_MENU),
            GlassLogic.windowMenu(ok.copy(windows = listOf(2, 7, 2, 2)), 1).actions)
        assertEquals(GlassNote.NO_DATA, GlassLogic.windowMenu(ok.copy(windows = listOf(null, 2, 2, 2)), 0).note)
    }

    @Test fun windowPreconditions() {
        assertNull(GlassLogic.windowBlock(ok, true))
        assertEquals(GlassNote.NO_DATA, GlassLogic.windowBlock(ok.copy(powerControl = null), true))
        assertEquals(GlassNote.UNSUPPORTED, GlassLogic.windowBlock(ok.copy(powerControl = false), true))
        assertEquals(GlassNote.ACCESSORY_POWER, GlassLogic.windowBlock(ok.copy(accessoryPower = 1), false))
        assertEquals(GlassNote.WINDOW_LOCK, GlassLogic.windowBlock(ok.copy(windowLock = 1), false))
        assertEquals(GlassNote.DOOR_OPEN, GlassLogic.windowBlock(ok.copy(openings = listOf(0, 0, 0, 0, 1, 0)), false))
        assertEquals(GlassNote.NO_DATA, GlassLogic.windowBlock(ok.copy(openings = listOf(0, 0, null, 0, 0, 0)), false))
        assertEquals(GlassNote.NO_DATA, GlassLogic.windowBlock(ok.copy(gear = null), true))
    }

    @Test fun parkedAndLockedBlocksOpeningOnly() {
        val locked = ok.copy(gear = 1, carLock = 0, windows = listOf(7, 2, 2, 2))
        val menu = GlassLogic.windowMenu(locked, 0)
        assertEquals(listOf(GlassAction.WINDOW_CLOSE, GlassAction.ALL_MENU), menu.actions)
        assertEquals(GlassNote.CAR_LOCKED, menu.note)
        assertEquals(listOf(GlassAction.ALL_CLOSE), GlassLogic.allWindowsMenu(locked).actions)
        // Hareket halinde kilit açmayı engellemez.
        assertNull(GlassLogic.windowBlock(locked.copy(gear = 4), true))
    }

    @Test fun blockedWindowShowsOnlyReason() {
        val menu = GlassLogic.windowMenu(ok.copy(windowLock = 1), 0)
        assertEquals(emptyList<GlassAction>(), menu.actions)
        assertEquals(GlassNote.WINDOW_LOCK, menu.note)
    }

    @Test fun closedShadeOffersOnlyShade() {
        assertEquals(listOf(GlassAction.SHADE_OPEN), roof(ok))
        assertEquals(listOf(GlassAction.SHADE_OPEN, GlassAction.SHADE_CLOSE), roof(ok.copy(shade = 3)))
    }

    @Test fun movingShadeHasNoButtons() {
        val menu = GlassLogic.roofMenu(ok.copy(shade = 2))
        assertEquals(emptyList<GlassAction>(), menu.actions)
        assertEquals(GlassNote.SHADE_OPENING, menu.note)
        assertEquals(GlassNote.SHADE_CLOSING, GlassLogic.roofMenu(ok.copy(shade = 4)).note)
    }

    @Test fun openShadeOffersRoof() {
        assertEquals(
            listOf(GlassAction.ROOF_TILT, GlassAction.ROOF_HALF, GlassAction.ROOF_FULL, GlassAction.SHADE_CLOSE),
            roof(ok.copy(shade = 5)))
        // Basit tavanda yarım yok.
        assertEquals(listOf(GlassAction.ROOF_TILT, GlassAction.ROOF_FULL, GlassAction.SHADE_CLOSE),
            roof(ok.copy(roofType = 1, shade = 5, roofPosi = null, roofSimple = 2)))
    }

    @Test fun openRoofButtons() {
        val open = ok.copy(shade = 5)
        assertEquals(listOf(GlassAction.ROOF_CLOSE, GlassAction.ROOF_HALF, GlassAction.ROOF_FULL), roof(open.copy(roofPosi = 12)))
        assertEquals(listOf(GlassAction.ROOF_CLOSE, GlassAction.ROOF_FULL), roof(open.copy(roofPosi = 6)))
        assertEquals(listOf(GlassAction.ROOF_CLOSE, GlassAction.ROOF_HALF), roof(open.copy(roofPosi = 11)))
        assertEquals(listOf(GlassAction.ROOF_CLOSE), roof(open.copy(shade = 1, roofPosi = 11)))
        assertEquals(listOf(GlassAction.ROOF_CLOSE), roof(open.copy(roofOperate = 3)))
        assertEquals(emptyList<GlassAction>(), roof(open.copy(roofOperate = 5)))
    }

    @Test fun unknownRoofSendsNothing() {
        for (r in listOf(ok.copy(roofType = null), ok.copy(shade = 5, roofPosi = null), ok.copy(shade = null),
            ok.copy(accessoryPower = null))) {
            assertEquals(emptyList<GlassAction>(), roof(r))
            assertEquals(GlassNote.NO_DATA, GlassLogic.roofMenu(r).note)
        }
        assertEquals(GlassNote.UNSUPPORTED, GlassLogic.roofMenu(ok.copy(roofType = 0)).note)
        assertEquals(GlassNote.UNSUPPORTED, GlassLogic.roofMenu(ok.copy(roofType = 3)).note)
        assertEquals(GlassNote.ACCESSORY_POWER, GlassLogic.roofMenu(ok.copy(accessoryPower = 1)).note)
    }

    @Test fun roofCommands() {
        assertEquals(124 to 1, GlassLogic.roofCommand(GlassAction.SHADE_OPEN, 2))
        assertEquals(124 to 2, GlassLogic.roofCommand(GlassAction.SHADE_CLOSE, 1))
        assertEquals(listOf(123 to 1, 123 to 6, 123 to 11, 123 to 12),
            listOf(GlassAction.ROOF_CLOSE, GlassAction.ROOF_HALF, GlassAction.ROOF_FULL, GlassAction.ROOF_TILT)
                .map { GlassLogic.roofCommand(it, 2) })
        assertEquals(listOf(122 to 2, null, 122 to 1, 122 to 3),
            listOf(GlassAction.ROOF_CLOSE, GlassAction.ROOF_HALF, GlassAction.ROOF_FULL, GlassAction.ROOF_TILT)
                .map { GlassLogic.roofCommand(it, 1) })
        assertNull(GlassLogic.roofCommand(GlassAction.ROOF_FULL, null))
    }

    @Test fun configBytes() {
        val c = IntArray(8)
        c[4] = 0b10
        c[6] = 0b10
        assertEquals(true, GlassLogic.powerControl(c))
        assertEquals(2, GlassLogic.roofType(c))
        assertNull(GlassLogic.powerControl(IntArray(4)))
        assertNull(GlassLogic.roofType(null))
    }

    @Test fun localConfigHexDecodesPowerWindowsAndPercentRoof() {
        val config = GlassLogic.parseConfigHex("509acce002104a82\n")
        assertEquals(true, GlassLogic.powerControl(config))
        assertEquals(2, GlassLogic.roofType(config))
    }

    @Test fun malformedLocalConfigIsRejected() {
        listOf(null, "", "509acce002104a", "509acce002104a8200", "509acce002104a8g").forEach {
            assertNull(GlassLogic.parseConfigHex(it))
        }
    }
}

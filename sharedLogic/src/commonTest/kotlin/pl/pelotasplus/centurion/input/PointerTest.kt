package pl.pelotasplus.centurion.input

import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PointerTest {
    // Shipped DS defaults (OVL0 file 0xB4B2..0xB4C3): driver present, range 0..319 x 0..199.
    private fun ds() = DsImage().apply {
        w16(0xB6, 0x63); w16(0xBA, 0xFFFF); w16(0xC0, 0x13F); w16(0xC2, 0xC7)
    }

    private fun mouse(d: DsImage = ds()) = MouseDriver(d)

    @Test
    fun detectReflectsHostPointer() {
        val m = mouse()
        assertEquals(0xFFFF, m.detect())
        m.hostPresent = false
        assertEquals(0, m.detect())
    }

    @Test
    fun pollWithoutDriverZeroesButtonsOnly() {
        val d = ds().apply { w16(0xBA, 0); w16(0xB2, 7); w16(0xB6, 5); w16(0xB8, 6) }
        val m = mouse(d)
        m.hostMove(10, 10); m.hostButton(0, true)
        m.poll()
        assertEquals(listOf(0, 5, 6), listOf(d.u16(0xB2), d.u16(0xB6), d.u16(0xB8)))
    }

    @Test
    fun hostMoveClampsToDsRangeAndButtonsAreBits() {
        val d = ds()
        val m = mouse(d)
        m.hostMove(400, -5); m.hostButton(0, true); m.hostButton(1, true)
        m.poll()
        assertEquals(listOf(3, 319, 0), listOf(d.u16(0xB2), d.u16(0xB6), d.u16(0xB8)))
        m.hostButton(0, false); m.poll()
        assertEquals(2, d.u16(0xB2))
        assertEquals(2, m.buttons)
    }

    @Test
    fun setRangeWritesDsAndClampsHost() {
        val d = ds()
        val m = mouse(d)
        m.hostMove(319, 199)
        m.setRangeX(0, 311); m.setRangeY(8, 150)
        assertEquals(listOf(0, 8, 311, 150), listOf(d.u16(0xBC), d.u16(0xBE), d.u16(0xC0), d.u16(0xC2)))
        m.poll()
        assertEquals(311 to 150, d.u16(0xB6) to d.u16(0xB8))
        m.hostMove(320, 0); m.poll()
        assertEquals(311 to 8, d.u16(0xB6) to d.u16(0xB8))
    }

    @Test
    fun setPositionMovesHostAndPolls() {
        val d = ds()
        val m = mouse(d)
        m.setPosition(160, 100)
        assertEquals(160 to 100, d.u16(0xB6) to d.u16(0xB8))
        m.poll()
        assertEquals(160 to 100, d.u16(0xB6) to d.u16(0xB8))
        val n = ds().apply { w16(0xBA, 0) }
        MouseDriver(n).setPosition(160, 100)
        assertEquals(listOf(0, 160, 100), listOf(n.u16(0xB2), n.u16(0xB6), n.u16(0xB8)))
    }

    @Test
    fun setRangeClampsOnlyItsAxis() {
        val d = ds()
        val m = mouse(d)
        m.hostMove(319, 199)
        d.w16(0xC2, 50)
        m.setRangeX(0, 200)
        assertEquals(200 to 199, m.x to m.y)
    }

    @Test
    fun invertedRangeIsSwappedLikeInt33() {
        val m = mouse()
        m.setRangeX(311, 8)
        m.hostMove(400, 0)
        assertEquals(311, m.x)
        m.hostMove(-5, 0)
        assertEquals(8, m.x)
    }

    @Test
    fun hostButtonIgnoresUnknownButtons() {
        val m = mouse()
        m.hostButton(2, true)
        m.hostButton(3, true); m.hostButton(-1, true); m.hostButton(31, true)
        assertEquals(4, m.buttons)
    }

    @Test
    fun pressCountTracksEdgesAndClears() {
        val d = ds()
        val m = mouse(d)
        m.hostButton(0, true); m.hostButton(0, false)
        m.hostButton(0, true); m.hostButton(0, false)
        assertEquals(2, m.pressCount(0))
        assertEquals(2, d.u16(MouseDriver.PRESS_COUNT))
        assertEquals(0, d.u16(MouseDriver.BUTTONS))
        assertEquals(0, m.pressCount(0))
        assertEquals(0, d.u16(MouseDriver.PRESS_COUNT))

        // Repeated down while already held does not double-count; right button tracked separately.
        m.hostButton(0, true); m.hostButton(0, true)
        m.hostButton(1, true)
        assertEquals(1, m.pressCount(0))
        assertEquals(1, d.u16(MouseDriver.PRESS_COUNT))
        assertEquals(3, d.u16(MouseDriver.BUTTONS))
        assertEquals(1, m.pressCount(1))
        assertEquals(1, d.u16(MouseDriver.PRESS_COUNT))

        // Without driver (DS:00BA == 0), 0692 returns 0 without writing DS:00B4.
        val noDriver = ds().apply { w16(MouseDriver.PRESENT, 0); w16(MouseDriver.PRESS_COUNT, 0x55) }
        val nm = mouse(noDriver)
        nm.hostButton(0, true); nm.hostButton(0, false)
        assertEquals(0, nm.pressCount(0))
        assertEquals(0x55, noDriver.u16(MouseDriver.PRESS_COUNT))
    }

    // Cursor: 3x2 sprite, key nibble D at (1,1), table 0 = identity.
    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })
    private val arrow = Picture(3, 2, 0, 0, 0xD, 0, byteArrayOf(1, 2, 3, 4, 0xD, 6), true)

    private class Rig(val ds: DsImage, val display: Display, val gfx: Gfx, val cursor: SoftwareCursor) {
        val screen get() = display.screen
        val background: ByteArray = ByteArray(64000) { (it * 7 + it / 320).toByte() }
        init { background.copyInto(screen.pixels) }
    }

    private fun rig(x: Int = 50, y: Int = 40): Rig {
        val d = DsImage().apply { w16(0x680, x); w16(0x682, y) }
        val display = Display()
        val gfx = Gfx(d, display, tables)
        val c = SoftwareCursor(d, gfx).apply { setSprite(arrow, 0xCDFE); gfx.cursor = this }
        return Rig(d, display, gfx, c)
    }

    private fun Rig.assertDrawnAt(x: Int, y: Int) {
        assertEquals(listOf(1, 2, 3, 4, background[(y + 1) * 320 + x + 1].toInt() and 0xFF, 6),
            listOf(screen.get(x, y), screen.get(x + 1, y), screen.get(x + 2, y),
                screen.get(x, y + 1), screen.get(x + 1, y + 1), screen.get(x + 2, y + 1)))
    }

    @Test
    fun showDrawsAndHideRestores() {
        val r = rig()
        assertEquals(0xCDFE, r.ds.u16(0x684))
        r.cursor.show()
        assertEquals(0xFFFF, r.ds.u16(0x686))
        r.assertDrawnAt(50, 40)
        r.cursor.hide()
        assertEquals(0, r.ds.u16(0x686))
        assertContentEquals(r.background, r.screen.pixels)
    }

    @Test
    fun moveRestoresOldBackgroundAndStoresPosition() {
        val r = rig()
        r.cursor.show()
        r.cursor.move(52, 41)
        assertEquals(52 to 41, r.ds.u16(0x680) to r.ds.u16(0x682))
        r.assertDrawnAt(52, 41)
        assertEquals(r.background[40 * 320 + 50].toInt() and 0xFF, r.screen.get(50, 40))
        r.cursor.hide()
        assertContentEquals(r.background, r.screen.pixels)
    }

    @Test
    fun qBoot11MoveWhileHiddenIsIgnored() {
        val r = rig()
        r.cursor.show(); r.cursor.hide()
        r.cursor.move(10, 10)
        assertEquals(50 to 40, r.ds.u16(0x680) to r.ds.u16(0x682))
        assertContentEquals(r.background, r.screen.pixels)
        r.cursor.show()
        r.assertDrawnAt(50, 40)
    }

    @Test
    fun saveUnderIs24x16() {
        val r = rig()
        r.cursor.show()
        r.screen.set(50 + 23, 40 + 15, 0xEE)
        r.screen.set(50 + 24, 40, 0xEE)
        r.screen.set(50, 40 + 16, 0xEE)
        r.cursor.hide()
        assertEquals(r.background[55 * 320 + 73].toInt() and 0xFF, r.screen.get(73, 55))
        assertEquals(0xEE, r.screen.get(74, 40))
        assertEquals(0xEE, r.screen.get(50, 56))
    }

    @Test
    fun saveUnderClipsAtScreenEdge() {
        val r = rig(318, 199)
        r.cursor.show()
        assertEquals(1, r.screen.get(318, 199))
        r.cursor.hide()
        assertContentEquals(r.background, r.screen.pixels)
    }

    @Test
    fun pushHidesAndPopRestoresVisibility() {
        val r = rig()
        r.cursor.show()
        r.cursor.push(false)
        assertEquals(listOf(0, 1, 0xFF), listOf(r.ds.u16(0x686), r.ds.u8(0x68A), r.ds.u8(0xA674)))
        assertContentEquals(r.background, r.screen.pixels)
        r.cursor.pop()
        assertEquals(0xFFFF to 0, r.ds.u16(0x686) to r.ds.u8(0x68A))
        r.assertDrawnAt(50, 40)
        r.cursor.push(null)
        assertEquals(0xFFFF to 1, r.ds.u16(0x686) to r.ds.u8(0x68A))
        r.cursor.pop()
        r.cursor.pop()
        assertEquals(0xFFFF to 0, r.ds.u16(0x686) to r.ds.u8(0x68A))
        r.cursor.hide()
        assertContentEquals(r.background, r.screen.pixels)
    }

    @Test
    fun stackCeilingIs30() {
        val r = rig()
        repeat(30) { r.cursor.push(false) }
        assertEquals(0x1E, r.ds.u8(0x68A))
        r.cursor.push(true)
        assertEquals(0x1E to 0, r.ds.u8(0x68A) to r.ds.u16(0x686))
        assertTrue(r.background.contentEquals(r.screen.pixels))
    }

    @Test
    fun copyBackHidesCursorAndRedrawsOverNewBackground() {
        val r = rig()
        r.display.back.clear(7)
        r.cursor.show()
        r.gfx.copyBack(0, 0, 319, 199)
        r.assertDrawnAtOver(50, 40, 7)
        r.cursor.hide()
        assertTrue(r.screen.pixels.all { it == 7.toByte() })
    }

    private fun Rig.assertDrawnAtOver(x: Int, y: Int, bg: Int) {
        assertEquals(listOf(1, 2, 3, 4, bg, 6),
            listOf(screen.get(x, y), screen.get(x + 1, y), screen.get(x + 2, y),
                screen.get(x, y + 1), screen.get(x + 1, y + 1), screen.get(x + 2, y + 1)))
    }

    @Test
    fun hotSpotOffsetsAndClipsLeftTop() {
        val r = rig(0, 0)
        r.cursor.setSprite(Picture(3, 2, 1, 1, 0xD, 0, byteArrayOf(1, 2, 3, 4, 0xD, 6), true), 0)
        r.cursor.show()
        assertEquals(6, r.screen.get(1, 0))
        assertEquals(r.background[0].toInt() and 0xFF, r.screen.get(0, 0))
        r.cursor.hide()
        assertContentEquals(r.background, r.screen.pixels)
    }

    @Test
    fun moveToSamePositionIsNoOp() {
        val r = rig()
        r.cursor.show()
        r.screen.set(60, 45, 0xEE)
        r.cursor.move(50, 40)
        assertEquals(0xEE, r.screen.get(60, 45))
    }

    @Test
    fun copyBackWhileHiddenKeepsCursorHidden() {
        val r = rig()
        r.display.back.clear(7)
        r.gfx.copyBack(0, 0, 319, 199)
        assertEquals(0, r.ds.u16(0x686))
        assertTrue(r.screen.pixels.all { it == 7.toByte() })
    }
}

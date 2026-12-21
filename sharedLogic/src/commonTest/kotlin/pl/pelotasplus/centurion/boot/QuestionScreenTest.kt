package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuestionScreenTest {
    private class Run(val m: GameMachine, val buf: StringBuilder) {
        var result: Boolean? = null
        val fb get() = m.display.screen
        fun post(vararg a: GameAction) = a.forEach { m.post(it); m.tick() }
    }

    /** Synthetic font 0 (4x6 blocks, extra 1) selected as ov1:B18A does; [width] overrides every glyph. */
    private fun run(width: Int? = null, buf: StringBuilder = StringBuilder()): Run {
        val ds = SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        ds.bytes.copyInto(ds.bytes, 0x9B56, SyntheticBoot.FONT0_DS, SyntheticBoot.FONT0_DS + 10)
        if (width != null) repeat(96) { ds.w8(0x2000 + it, width) }
        val m = GameMachine(ds, SyntheticBoot.assets())
        return Run(m, buf).also { r -> m.start { r.result = question(m, buf) } }
    }

    private fun Run.assertRect(x1: Int, y1: Int, x2: Int, y2: Int, c: Int) {
        for (y in y1..y2) for (x in x1..x2) assertEquals(c, fb.get(x, y), "($x,$y)")
    }

    @Test
    fun screenAfterStart() {
        val r = run()
        assertEquals(15, r.fb.get(70, 70))
        assertEquals(8, r.fb.get(70, 129))
        assertEquals(0, r.fb.get(70, 130))
        assertEquals(8, r.fb.get(240, 100))
        assertEquals(7, r.fb.get(100, 100))
        assertEquals(8, r.fb.get(150, 115))
        r.assertRect(95, 110, 96, 120, 8)
        r.assertRect(97, 112, 101, 119, 15)
        r.assertRect(102, 112, 215, 119, 8)
        assertEquals(7, r.fb.get(95, 121))
        assertEquals(7, r.fb.get(216, 115))
        // Record 65: "Name the East Burg of" (105 px incl. the last extra column) centred on 155 in colour 0 (DS:9B69 = 0).
        assertEquals(7, r.fb.get(102, 80))
        assertEquals(0, r.fb.get(103, 80))
        assertEquals(0, r.fb.get(206, 80))
        assertEquals(7, r.fb.get(207, 80))
        assertEquals(0x0F, r.m.ds.u16(0x9B69))
        assertEquals(InputContext.CopyProtection, r.m.context)
        assertNull(r.result)
    }

    @Test
    fun typingDrawsGlyphsAndMovesCursor() {
        val r = run()
        r.post(GameAction.Char('A'.code), GameAction.Char('b'.code))
        assertEquals("Ab", r.buf.toString())
        r.assertRect(97, 112, 100, 117, 15)
        r.assertRect(101, 112, 101, 119, 8)
        r.assertRect(102, 112, 105, 117, 15)
        r.assertRect(97, 118, 106, 119, 8)
        r.assertRect(107, 112, 111, 119, 15)
        assertEquals(8, r.fb.get(112, 112))
    }

    @Test
    fun backspaceRestoresBarAndStopsAtZero() {
        val r = run()
        r.post(GameAction.Char('A'.code), GameAction.Char('b'.code))
        repeat(3) { r.post(GameAction.Backspace) }
        assertEquals("", r.buf.toString())
        r.assertRect(97, 112, 101, 119, 15)
        r.assertRect(102, 112, 215, 119, 8)
        r.post(GameAction.Char('c'.code))
        assertEquals("c", r.buf.toString())
        r.assertRect(102, 112, 106, 119, 15)
    }

    @Test
    fun capsAtTwentyChars() {
        val r = run()
        repeat(21) { r.post(GameAction.Char('a'.code + it)) }
        assertEquals(20, r.buf.length)
        r.assertRect(197, 112, 201, 119, 15)
    }

    @Test
    fun widthCapStopsBeforeTwentyWithWideGlyphs() {
        // mW 12, advance 13: append while 120 - 12 + 97 - 1 = 204 > cx = 97 + 13n -> 9 chars.
        val r = run(width = 12)
        repeat(12) { r.post(GameAction.Char('a'.code)) }
        assertEquals(9, r.buf.length)
        r.assertRect(214, 112, 215, 119, 15)
    }

    @Test
    fun lineInputExposesTheBufferWhileReading() {
        val r = run()
        assertEquals("", r.m.lineInput)
        r.post(GameAction.Char('A'.code), GameAction.Char('b'.code))
        assertEquals("Ab", r.m.lineInput)
        r.post(GameAction.Confirm)
        assertNull(r.m.lineInput)
    }

    @Test
    fun inputIdleOnceQueuedActionsReachTheField() {
        val r = run()
        assertTrue(r.m.inputIdle)
        r.m.post(GameAction.Char('a'.code)); r.m.post(GameAction.Char('b'.code))
        assertFalse(r.m.inputIdle)
        r.m.tick()
        assertFalse(r.m.inputIdle)
        r.m.tick()
        assertTrue(r.m.inputIdle)
        assertEquals("ab", r.m.lineInput)
    }

    @Test
    fun nonPrintablesAreStoredButNotDrawn() {
        val r = run()
        r.post(GameAction.Char('A'.code), GameAction.Key(0x1E, 0x01, true, 0x04), GameAction.Key(0x1E, 0, false))
        assertEquals("A\u0001", r.buf.toString())
        r.assertRect(102, 112, 106, 119, 15)
    }

    @Test
    fun qBoot02EmptyEnterAcceptedAndRitualRan() {
        val r = run()
        r.post(GameAction.Confirm)
        assertEquals(true, r.result)
        assertTrue(r.m.scheduler.isFinished)
        assertRitualRan(r.m.ds)
    }

    @Test
    fun qBoot02EscapeAcceptsImmediately() {
        val r = run()
        r.post(GameAction.Char('x'.code), GameAction.Cancel)
        assertEquals(true, r.result)
        assertNull(r.m.lineInput)
        assertTrue(r.m.scheduler.isFinished)
        assertRitualRan(r.m.ds)
    }

    @Test
    fun qBoot02AnyAnswerAccepted() {
        val r = run()
        "XYZZY".forEach { r.post(GameAction.Char(it.code)) }
        r.post(GameAction.Confirm)
        assertEquals(true, r.result)
        assertEquals("XYZZY", r.buf.toString())
    }

    @Test
    fun rngAdvancedExactlyOnce() {
        val r = run()
        r.post(GameAction.Char('a'.code), GameAction.Confirm)
        val expected = Rng(DsImage()).apply { seed(0, 4); next(66) }.state()
        assertEquals(expected, r.m.rng.state())
    }

    @Test
    fun questionStartsWithEmptyField() {
        val r = run(buf = StringBuilder("stale"))
        assertEquals("", r.m.lineInput)
        r.post(GameAction.Char('a'.code), GameAction.Confirm)
        assertEquals("a", r.buf.toString())
    }

    private fun machine(): GameMachine {
        val ds = SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        return GameMachine(ds, SyntheticBoot.assets())
    }

    @Test
    fun readLineReturnsZeroOnEscapeAndMinusOneOnEnter() {
        for ((action, expected) in listOf(GameAction.Cancel to 0, GameAction.Confirm to -1)) {
            val m = machine()
            var got: Int? = null
            m.start { got = readLine(m, StringBuilder(), 97, 112, 20, 120) }
            m.post(action); m.tick()
            assertEquals(expected, got)
        }
    }

    @Test
    fun lineMaxCharsIs20DuringQuestionAndZeroAfter() {
        val r = run()
        assertEquals(20, r.m.lineMaxChars)
        r.post(GameAction.Confirm)
        assertEquals(0, r.m.lineMaxChars)

        val rEsc = run()
        assertEquals(20, rEsc.m.lineMaxChars)
        rEsc.post(GameAction.Cancel)
        assertEquals(0, rEsc.m.lineMaxChars)
    }

    @Test
    fun readLineWithDsAddrSyncsLiveAndStopsAtMaxChars() {
        val m = machine()
        val ds = m.ds
        ds.bytes.copyInto(ds.bytes, 0x9B56, SyntheticBoot.FONT0_DS, SyntheticBoot.FONT0_DS + 10)
        val dsAddr = 0xA8F0
        ds.w8(dsAddr + 4, 0x55)

        val buf = StringBuilder()
        var got: Int? = null
        m.start { got = readLine(m, buf, 97, 112, maxChars = 4, maxWidth = 120, dsAddr = dsAddr) }
        assertEquals(4, m.lineMaxChars)

        for (ch in 'a'..'e') {
            m.post(GameAction.Char(ch.code))
            m.tick()
        }
        assertEquals("abcd", buf.toString())
        assertEquals(listOf('a', 'b', 'c', 'd').map { it.code }, List(4) { ds.u8(dsAddr + it) })
        assertEquals(0x55, ds.u8(dsAddr + 4))

        m.post(GameAction.Backspace); m.tick()
        assertEquals("abc", buf.toString())
        assertEquals(listOf('a'.code, 'b'.code, 'c'.code, 0), List(4) { ds.u8(dsAddr + it) })
        assertEquals(0x55, ds.u8(dsAddr + 4))

        m.post(GameAction.Confirm); m.tick()
        assertEquals(-1, got)
        assertEquals(0, m.lineMaxChars)
        assertNull(m.lineInput)
    }

    @Test
    fun waitKeyIdlesPerTickAndSkipsExtendedAnd13() {
        val m = machine()
        var got: Int? = null
        m.start { got = waitKey(m) }
        repeat(3) { m.tick() }
        assertNull(got)
        assertFalse(m.scheduler.isFinished)
        m.post(GameAction.Direction(0x08, true)); m.tick()
        m.post(GameAction.Key(0x1F, 0x13, true)); m.tick()
        assertNull(got)
        m.post(GameAction.Char('q'.code)); m.tick()
        assertEquals('q'.code, got)
    }

    private fun assertRitualRan(ds: DsImage) {
        assertEquals(List(5) { 0xEA }, (0 until 5).map { ds.u8(SyntheticBoot.KEY_DS + it) })
        assertEquals('m'.code, ds.u8(ds.u16(SyntheticBoot.NAMES_DS)))
    }
}

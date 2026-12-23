package pl.pelotasplus.centurion.input

import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ActionInjectorTest {
    private val ds = DsImage().apply {
        listOf(0x0A, 0x08, 0x09, 0x04, 0x02, 0x80, 0x01, 0x01, 0x06, 0x04, 0x05)
            .forEachIndexed { i, b -> w8(0xA6 + i, b) }
        w16(MouseDriver.PRESENT, 0xFFFF); w16(MouseDriver.MAX_X, 319); w16(MouseDriver.MAX_Y, 199)
    }
    private val kb = PcKeyboard(ds)
    private val mouse = MouseDriver(ds)
    private val inj = ActionInjector(kb, mouse)

    private fun reads() = generateSequence { kb.read().takeIf { it != 0 } }.toList()

    @Test
    fun confirmIsEnterAndLeavesHeldBits() {
        inj.apply(GameAction.Confirm)
        assertEquals(0, ds.u8(0xA2))
        assertEquals(listOf(0x0D), reads())
    }

    @Test
    fun semanticEdgesMapToOriginalKeys() {
        listOf(GameAction.Cancel, GameAction.Backspace, GameAction.Skip, GameAction.Hotkey('q'))
            .forEach(inj::apply)
        assertEquals(listOf(0x1B, 0x08, 0x0D, 'Q'.code), reads())
    }

    @Test
    fun charIsPrintableOnly() {
        inj.apply(GameAction.Char(0x09))
        inj.apply(GameAction.Char(0x7F))
        inj.apply(GameAction.Char('a'.code))
        inj.apply(GameAction.Char('~'.code))
        assertEquals(listOf('a'.code, '~'.code), reads())
    }

    @Test
    fun rawKeyPassesThrough() {
        inj.apply(GameAction.Key(ScanCodes.KP8_UP, 0, true))
        assertEquals(0x08, ds.u8(0xA2))
        inj.apply(GameAction.Key(ScanCodes.KP8_UP, 0, false))
        assertEquals(0, ds.u8(0xA2))
        inj.apply(GameAction.Key(ScanCodes.A, 'a'.code, true))
        assertEquals(listOf('a'.code), reads())
    }

    @Test
    fun toggleSoundFlipsFlagAndIsNotReadable() {
        ds.w8(0x3EE9, 0xFF)
        inj.apply(GameAction.ToggleSound)
        assertEquals(0, ds.u8(0x3EE9))
        assertEquals(emptyList(), reads())
    }

    @Test
    fun directionUsesKeypadScanFromDsTable() {
        inj.apply(GameAction.Direction(0x0A, true))
        assertEquals(0x0A, ds.u8(0xA2))
        inj.apply(GameAction.Direction(0x0A, false))
        assertEquals(0, ds.u8(0xA2))
        inj.apply(GameAction.Direction(0x80, true))
        assertEquals(0x80, ds.u8(0xA2))
        inj.apply(GameAction.Direction(0x80, false))
        inj.apply(GameAction.Direction(0x04, true))
        assertEquals(0x04, ds.u8(0xA2))
    }

    @Test
    fun everyDirectionMapsToItsKeypadKey() {
        for (bits in listOf(0x0A, 0x08, 0x09, 0x04, 0x02, 0x80, 0x01, 0x06, 0x05)) {
            inj.apply(GameAction.Direction(bits, true))
            assertEquals(bits, ds.u8(0xA2), "bits $bits")
            inj.apply(GameAction.Direction(bits, false))
            assertEquals(0, ds.u8(0xA2))
        }
    }

    @Test
    fun unknownDirectionIsIgnored() {
        val zeroTable = PcKeyboard(DsImage())
        assertEquals(null, zeroTable.keypadScanFor(0))
        inj.apply(GameAction.Direction(0x40, true))
        assertEquals(0 to 0, ds.u8(0xA2) to ds.u8(0xA5))
    }

    @Test
    fun tapsLeaveA4Clear() {
        inj.apply(GameAction.ToggleSound)
        assertEquals(0, ds.u8(0xA4))
        inj.apply(GameAction.Char('A'.code))
        assertEquals(0, ds.u8(0xA4))
        assertEquals(listOf('A'.code), reads())
    }

    @Test
    fun hotkeyIsLettersOnly() {
        listOf('1', '!', ' ', 'z').forEach { inj.apply(GameAction.Hotkey(it)) }
        assertEquals(listOf('Z'.code), reads())
    }

    @Test
    fun rightButtonIsBit1AndUnknownButtonsAreIgnored() {
        inj.context = InputContext.Attract
        inj.apply(GameAction.PointerButton(0, true))
        inj.apply(GameAction.PointerButton(4, true))
        assertEquals(0, kb.pending())
        inj.context = InputContext.CopyProtection
        inj.apply(GameAction.PointerButton(2, true))
        mouse.poll()
        assertEquals(2, ds.u16(0xB2))
    }

    @Test
    fun pointerReachesDriver() {
        inj.apply(GameAction.PointerMove(10, 20))
        inj.apply(GameAction.PointerButton(1, true))
        mouse.poll()
        assertEquals(listOf(1, 10, 20), listOf(ds.u16(0xB2), ds.u16(0xB6), ds.u16(0xB8)))
        inj.apply(GameAction.PointerButton(1, false))
        mouse.poll()
        assertEquals(0, ds.u16(0xB2))
        assertEquals(0, kb.pending())
    }

    @Test
    fun qBoot05ClickSkipsInAttract() {
        inj.context = InputContext.Attract
        inj.apply(GameAction.PointerButton(1, true))
        inj.apply(GameAction.PointerButton(1, false))
        inj.apply(GameAction.PointerButton(2, true))
        assertEquals(listOf(0x0D, 0x0D), reads())
    }

    @Test
    fun qBoot05ArrowDoesNotSkipInAttract() {
        inj.context = InputContext.Attract
        inj.apply(GameAction.Key(ScanCodes.KP8_UP, 0, true))
        inj.apply(GameAction.Key(ScanCodes.F1, 0, true))
        assertEquals(emptyList(), reads())
    }

    @Test
    fun qBoot05ClickIsPlainButtonOutsideAttract() {
        for (c in listOf(InputContext.CopyProtection, InputContext.StrategicMap)) {
            inj.context = c
            inj.apply(GameAction.PointerButton(1, true))
            assertEquals(0, kb.pending())
            mouse.poll()
            assertEquals(1, ds.u16(0xB2))
            inj.apply(GameAction.PointerButton(1, false))
        }
    }

    @Test
    fun bindingsCoverEveryContextAndShellNeverStealsOriginalKeys() {
        InputContext.entries.forEach { assertTrue(Bindings.forContext(it).isNotEmpty(), "$it") }
        val stolen = Regex("""(^|[ ,/])([A-Za-z0-9]|Space|Enter|Esc)($|[ ,/])""")
        Bindings.shell.forEach { assertFalse(stolen.containsMatchIn(it.keys), it.keys) }
        assertEquals(listOf("Ctrl+S"), Bindings.everywhere.map { it.keys }, "the original's own, so not the shell's")
        assertTrue(Bindings.forContext(InputContext.Attract).any { "click" in it.keys })
        assertTrue(Bindings.forContext(InputContext.CopyProtection).any { it.keys == "Esc" && "accept" in it.action })
    }
}

package pl.pelotasplus.centurion.input

import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals

class PcKeyboardTest {
    private val ds = DsImage().apply {
        listOf(0x0A, 0x08, 0x09, 0x04, 0x02, 0x80, 0x01, 0x01, 0x06, 0x04, 0x05)
            .forEachIndexed { i, b -> w8(0xA6 + i, b) }
    }
    private val kb = PcKeyboard(ds)

    private fun held() = listOf(ds.u8(0xA2), ds.u8(0xA3), ds.u8(0xA5))

    @Test
    fun keypadMakeAndBreakUpdateHeldBitsAndCounter() {
        kb.press(ScanCodes.KP8_UP, 0, 0)
        assertEquals(listOf(0x08, 0x08, 0x01), held())
        kb.press(ScanCodes.KP4_LEFT, 0, 0)
        assertEquals(listOf(0x0A, 0x02, 0x02), held())
        kb.release(ScanCodes.KP8_UP, 0)
        assertEquals(listOf(0x02, 0x08, 0xFF), held())
        kb.press(ScanCodes.KP6_RIGHT, 0, 0)
        assertEquals(0x00, ds.u8(0xA5))
        assertEquals(0x03, ds.u8(0xA2))
    }

    @Test
    fun keypadCentreIs80() {
        kb.press(ScanCodes.KP5, 0, 0)
        assertEquals(0x80, ds.u8(0xA2))
    }

    @Test
    fun keypadTableIsReadFromDs() {
        ds.w8(0xA6 + 1, 0x40)
        kb.press(ScanCodes.KP8_UP, 0, 0)
        assertEquals(0x40, ds.u8(0xA2))
    }

    @Test
    fun flagsAreCopiedToA4() {
        kb.press(ScanCodes.A, 'a'.code, 0x20)
        assertEquals(0x20, ds.u8(0xA4))
        assertEquals(listOf(0, 0, 0), held())
        kb.release(ScanCodes.A, 0x01)
        assertEquals(0x01, ds.u8(0xA4))
    }

    @Test
    fun keypadPlusOutsideContext6IsIgnoredButBuffered() {
        kb.press(ScanCodes.KP_PLUS, '+'.code, 0)
        kb.press(ScanCodes.KP_MINUS, '-'.code, 0)
        assertEquals(listOf(0, 0, 0), held())
        assertEquals('+'.code, kb.read())
        assertEquals('-'.code, kb.read())
    }

    @Test
    fun context6UsesKeypadPlusMinusAndRemapsGraveBackslash() {
        ds.w16(0x9AB2, 6)
        kb.press(ScanCodes.KP_PLUS, '+'.code, 0)
        assertEquals(listOf(0x01, 0x01, 0x01), held())
        kb.press(ScanCodes.GRAVE, '`'.code, 0)
        assertEquals(0x09, ds.u8(0xA2))
        kb.press(ScanCodes.BACKSLASH, '\\'.code, 0)
        assertEquals(0x0B, ds.u8(0xA2))
        assertEquals(0x02, ds.u8(0xA3))
    }

    @Test
    fun graveIsNotRemappedOutsideContext6() {
        ds.w16(0x9AB2, 0x0106)
        kb.press(ScanCodes.GRAVE, '`'.code, 0)
        assertEquals(listOf(0, 0, 0), held())
    }

    @Test
    fun ctrlSTogglesSoundOnMakeOnlyAndIsNotReadable() {
        ds.w8(0x3EE9, 0xFF)
        kb.press(ScanCodes.S, 0x13, PcKeyboard.FLAG_CTRL)
        assertEquals(0x00, ds.u8(0x3EE9))
        kb.release(ScanCodes.S, PcKeyboard.FLAG_CTRL)
        assertEquals(0x00, ds.u8(0x3EE9))
        assertEquals(1, kb.pending())
        assertEquals(0, kb.read())
        assertEquals(0, kb.pending())
    }

    @Test
    fun plainSDoesNotToggle() {
        kb.press(ScanCodes.S, 's'.code, 0)
        assertEquals(0x00, ds.u8(0x3EE9))
        assertEquals('s'.code, kb.read())
    }

    @Test
    fun arrowIsBufferedAsExtendedWordAndSkippedByRead() {
        kb.press(ScanCodes.KP8_UP, 0, 0)
        kb.press(ScanCodes.A, 'a'.code, 0)
        assertEquals(2, kb.pending())
        assertEquals('a'.code, kb.read())
        assertEquals(0, kb.pending())
    }

    @Test
    fun insertReadsAs10() {
        kb.press(ScanCodes.INSERT, 0, 0)
        assertEquals(0x10, kb.read())
    }

    @Test
    fun modifiersAndReleasesAreNotBuffered() {
        kb.press(ScanCodes.LSHIFT, 0, 0x02)
        kb.press(ScanCodes.CTRL, 0, 0x04)
        kb.press(ScanCodes.ALT, 0, 0x08)
        kb.release(ScanCodes.A, 0)
        assertEquals(0, kb.pending())
        assertEquals(0, kb.read())
    }

    @Test
    fun typematicRepeatsAreBuffered() {
        repeat(3) { kb.press(ScanCodes.A, 'a'.code, 0) }
        assertEquals(3, kb.pending())
    }

    @Test
    fun qBoot06BufferKeeps15AndDropsOverflow() {
        repeat(16) { kb.press(ScanCodes.A + it % 9, 'a'.code + it, 0) }
        assertEquals(15, kb.pending())
        assertEquals(List(15) { 'a'.code + it }, List(15) { kb.read() })
        assertEquals(0, kb.read())
    }

    @Test
    fun keysReadInOrder() {
        kb.press(ScanCodes.A, 'a'.code, 0)
        kb.press(ScanCodes.ENTER, '\r'.code, 0)
        assertEquals('a'.code, kb.read())
        assertEquals('\r'.code, kb.read())
        assertEquals(0, kb.read())
    }

    @Test
    fun scanCodesForUsChars() {
        assertEquals(0x1E, ScanCodes.of('a'))
        assertEquals(0x1E, ScanCodes.of('A'))
        assertEquals(0x0B, ScanCodes.of('0'))
        assertEquals(0x02, ScanCodes.of('!'))
        assertEquals(0x39, ScanCodes.of(' '))
        assertEquals(0x35, ScanCodes.of('/'))
        assertEquals(null, ScanCodes.of('é'))
    }

    @Test
    fun scan9BReadsAs10() {
        kb.press(0x9B, 0, 0)
        assertEquals(0x10, kb.read())
    }

    @Test
    fun readSkipsAscii13AndContinues() {
        kb.press(ScanCodes.A, 0x13, 0)
        kb.press(ScanCodes.of('b')!!, 'b'.code, 0)
        assertEquals('b'.code, kb.read())
    }

    @Test
    fun releasingUnheldKeypadKeyKeepsBitClear() {
        kb.release(ScanCodes.KP8_UP, 0)
        assertEquals(listOf(0x00, 0x08, 0xFF), held())
    }

    @Test
    fun overlappingKeypadReleaseClearsSharedBits() {
        kb.press(ScanCodes.KP7_HOME, 0, 0)
        kb.press(ScanCodes.KP8_UP, 0, 0)
        assertEquals(0x0A, ds.u8(0xA2))
        kb.release(ScanCodes.KP8_UP, 0)
        assertEquals(0x02, ds.u8(0xA2))
    }

    @Test
    fun context6KeypadMinusAndRemappedReleases() {
        ds.w16(0x9AB2, 6)
        kb.press(ScanCodes.KP_MINUS, '-'.code, 0)
        assertEquals(0x04, ds.u8(0xA2))
        kb.press(ScanCodes.GRAVE, '`'.code, 0)
        kb.press(ScanCodes.BACKSLASH, '\\'.code, 0)
        kb.release(ScanCodes.GRAVE, 0)
        kb.release(ScanCodes.BACKSLASH, 0)
        kb.release(ScanCodes.KP_MINUS, 0)
        assertEquals(0x00, ds.u8(0xA2))
    }

    @Test
    fun keypadTypematicIncrementsCounter() {
        repeat(3) { kb.press(ScanCodes.KP8_UP, 0, 0) }
        assertEquals(listOf(0x08, 0x08, 0x03), held())
    }

    @Test
    fun releaseMasksScanToSevenBits() {
        kb.press(ScanCodes.KP8_UP, 0, 0)
        kb.release(0x100 or ScanCodes.KP8_UP, 0)
        assertEquals(0x00, ds.u8(0xA2))
    }
}

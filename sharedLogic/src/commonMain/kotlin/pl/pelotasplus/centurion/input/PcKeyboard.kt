package pl.pelotasplus.centurion.input

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage

/** Int 9 handler `017f:0400` (held bits `DS:00A2..A5`), the BIOS type-ahead ring and the `017f:03AA` read. */
class PcKeyboard(private val ds: DsImage, val bufferCapacity: Int = 15) {
    private val buffer = ArrayDeque<Int>()

    fun press(scan: Int, ascii: Int, biosFlags: Int) {
        isr(scan and 0x7F, biosFlags)
        if (scan !in ScanCodes.MODIFIERS && buffer.size < bufferCapacity) {
            buffer.addLast(((scan and 0xFF) shl 8) or (ascii and 0xFF))
        }
    }

    fun release(scan: Int, biosFlags: Int) = isr((scan and 0x7F) or 0x80, biosFlags)

    /** `017f:03AA`: 0 when empty; Insert -> 0x10; drops 0x13 and ASCII 0. */
    fun read(): Int {
        while (true) {
            val w = buffer.removeFirstOrNull() ?: return 0
            val ah = w shr 8
            var al = w and 0xFF
            if (ah == 0x52 || ah == 0x9B) al = 0x10
            if (al == 0x13) al = 0
            if (al != 0) return al
        }
    }

    fun pending(): Int = buffer.size

    /** `017f:04ED`: drain the BIOS type-ahead ring. */
    fun flush() = buffer.clear()

    /** Keypad make code whose `DS:00A6` table bit is [bits] (KP-/KP+ excluded), or null. */
    fun keypadScanFor(bits: Int): Int? = if (bits == 0) null else (ScanCodes.KP7_HOME..ScanCodes.KP3_PGDN).firstOrNull {
        it != ScanCodes.KP_MINUS && it != ScanCodes.KP_PLUS && ds.u8(TABLE + it - ScanCodes.KP7_HOME) == bits
    }

    /** The `DS:00A2` bits [scan] holds down, by the `DS:00A6` table; 0 for other keys and KP-/KP+. */
    fun keypadBits(scan: Int): Int = if (
        scan !in ScanCodes.KP7_HOME..ScanCodes.KP3_PGDN || scan == ScanCodes.KP_MINUS || scan == ScanCodes.KP_PLUS
    ) 0 else ds.u8(TABLE + scan - ScanCodes.KP7_HOME)

    private fun isr(raw: Int, flags: Int) {
        ds.w8(FLAGS, flags)
        if (raw == ScanCodes.S && flags and FLAG_CTRL != 0) {
            ds.w8(GameMachine.SOUND_ON_DS, ds.u8(GameMachine.SOUND_ON_DS) xor 0xFF)
            return
        }
        var al = raw and 0x7F
        if (ds.u16(VIDEO_WORD) == 6) {
            if (al == ScanCodes.GRAVE) al = ScanCodes.KP8_UP
            if (al == ScanCodes.BACKSLASH) al = ScanCodes.KP4_LEFT
        } else if (al == ScanCodes.KP_PLUS || al == ScanCodes.KP_MINUS) {
            return
        }
        if (al !in ScanCodes.KP7_HOME..ScanCodes.KP3_PGDN) return
        val bit = ds.u8(TABLE + al - ScanCodes.KP7_HOME)
        ds.w8(LAST, bit)
        var bl = ds.u8(HELD) or bit
        if (raw and 0x80 != 0) {
            ds.w8(COUNTER, 0xFE)
            bl = bl xor bit
        }
        ds.w8(COUNTER, ds.u8(COUNTER) + 1)
        ds.w8(HELD, bl)
    }

    companion object {
        const val FLAG_CTRL = 0x04
        private const val HELD = 0xA2
        private const val LAST = 0xA3
        private const val FLAGS = 0xA4
        private const val COUNTER = 0xA5
        private const val TABLE = 0xA6
        private const val VIDEO_WORD = 0x9AB2 // 6 = Tandy (exe_code:0431)
    }
}

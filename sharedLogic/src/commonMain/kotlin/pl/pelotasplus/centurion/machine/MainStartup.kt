package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.FLOPPY_FLAG

/** [biosTicks]: INT 1Ah tick count since midnight (host local time, or a CLI/debug pin; Q-BOOT-12). */
data class BootOptions(val biosTicks: Long, val noMouse: Boolean = false)

/** MAIN `017f:079E` up to the `ov1:B18A` call (`017f:07C2`), VGA path. */
object MainStartup {
    /** BIOS ticks per day (`0x1800B0`, the INT 1Ah midnight rollover). */
    const val TICKS_PER_DAY = 0x1800B0L

    /** Local time since midnight as the BIOS tick count. */
    fun biosTicks(millisSinceMidnight: Long): Long =
        (millisSinceMidnight.mod(86_400_000L)) * TICKS_PER_DAY / 86_400_000L

    fun apply(ds: DsImage, o: BootOptions) {
        // 075A: INT 1Ah CX -> DS:00C8, DX -> DS:00CA.
        ds.w16(0xC8, (o.biosTicks shr 16).toInt())
        ds.w16(0xCA, o.biosTicks.toInt())
        // 80D6: DCC BL=08 (VGA colour) -> accepted internal 8.
        ds.w16(0x9AB2, 8)
        ds.w16(0x9AB4, 0)
        // ov1:B0E0 command line: "k" = no mouse.
        if (o.noMouse) ds.w16(MouseDriver.PRESENT, 0)
        ds.w8(0x9AF8, 0xFF)
        // 7DAA: display words -> DS:C0D0, mode word 2 (VGA), screen segment, 843A row table.
        ds.bytes.copyInto(ds.bytes, 0xC0D0, 0x9AB6, 0x9AB6 + 18)
        ds.w16(0x9B26, 2)
        ds.w16(0x9ABA, 0xA000)
        val rows = ds.u16(0xC0D0)
        var v = ds.u16(0xC0D2)
        repeat(200) { ds.w16(rows + 2 * it, v); v += 0x140 }
        // 1E02: not a floppy boot.
        ds.w16(FLOPPY_FLAG, 0)
        ds.w16(0x0696, 0)
    }
}

package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr

/**
 * MNEGO `TEXT?.LZW` / `SCOUT.LZW` decoded (chani L2183–2193): u16 offsets, `offset[0] / 2` of them (the last is the
 * block's length), then NUL-ended latin-1 strings; '~' separates variants.
 */
class NegoText(val bytes: ByteArray) {
    val count: Int = u16(0) / 2 - 1

    private fun u16(i: Int) = (bytes[i].toInt() and 0xFF) or ((bytes[i + 1].toInt() and 0xFF) shl 8)

    /** `04B8`'s string [n] up to its NUL, '~' kept; "" for [n] ≥ [count] (Q-NEGO-03). */
    fun raw(n: Int): String {
        if (n !in 0 until count) return ""
        val end = u16(2 * n + 2)
        return buildString {
            for (i in u16(2 * n) until end) {
                val b = bytes[i].toInt() and 0xFF
                if (b == 0) break
                append(b.toChar())
            }
        }
    }
}

/** `04B8(AC60, n, block)`: string [n] into `MESSAGE`; no draw (scouts `7B89`). */
fun NegoText.copy(ds: DsImage, n: Int): String = raw(n).also { ds.strcpy(MESSAGE, it) }

/**
 * `04B8` then `6501`: r = rand(3) + 1 passes of `strchr('~')` (`9FF8`), each cutting at the '~' found; returns the
 * segment the last pass started at, i.e. variant `min(r, k) − 1` of k. Always one draw.
 */
fun NegoText.pick(ds: DsImage, rng: Rng, n: Int): String {
    copy(ds, n)
    val r = (rng.next(3) + 1) and 0xFF
    var start = MESSAGE
    var last = start
    repeat(r) {
        last = start
        var p = start
        while (ds.u8(p) != 0 && ds.u8(p) != '~'.code) p++
        if (ds.u8(p) == '~'.code) {
            ds.w8(p, 0)
            start = p + 1
        }
    }
    return ds.cstr(last)
}

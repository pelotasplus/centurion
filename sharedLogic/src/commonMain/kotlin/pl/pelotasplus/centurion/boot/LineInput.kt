package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler

private const val COLOR = 0x9AFA

/** `017f:358A`: poll `017f:03AA` once per tick until a key arrives. */
suspend fun GameScheduler.waitKey(m: GameMachine): Int {
    while (true) {
        m.keyboard.read().let { if (it != 0) return it }
        nextTick()
    }
}

/**
 * `017f:36ED`: one-line field with a 'M'-wide cursor bar (colour 15) over the field colour saved from DS:9AFA.
 * Returns 0 on Escape, -1 on Enter. Non-printables are stored but not drawn. The original never NUL-terminates
 * a full buffer (measure then reads past the end); the port stops at [maxChars]. When [dsAddr] is non-null,
 * bytes are mirrored live to `DS:[dsAddr]` (`37A2` append, `37F4` backspace) without writing past `dsAddr + maxChars - 1`.
 */
suspend fun GameScheduler.readLine(
    m: GameMachine,
    buf: StringBuilder,
    x: Int,
    y: Int,
    maxChars: Int,
    maxWidth: Int,
    dsAddr: Int? = null,
): Int {
    val ds = m.ds
    val g = m.gfx
    val font = g.font()
    val y2 = font.height + y + 1
    val mW = font.widths['M'.code - 32]
    val saved = ds.u16(COLOR)
    fun end() = TextLayout.measure(font, buf.toString()) + x
    fun bar(c: Int, l: Int, r: Int) { ds.w16(COLOR, c); g.fill(l, y, r, y2) }

    m.lineBuffer = buf
    m.lineMaxChars = maxChars
    try {
        g.text(buf.toString(), x, y)
        var cx = end()
        bar(0x0F, cx, mW + cx)
        while (true) {
            when (val ch = waitKey(m)) {
                0x1B -> return 0
                0x0D -> return -1
                0x08 -> {
                    val old = end()
                    buf.setLength(maxOf(buf.length - 1, 0))
                    if (dsAddr != null) ds.w8(dsAddr + buf.length, 0)
                    cx = end()
                    bar(saved, cx, mW + old)
                }
                else -> {
                    bar(saved, cx, mW + cx)
                    if (buf.length < maxChars && ((maxWidth - mW + x - 1) and 0xFFFF) > (cx and 0xFFFF)) {
                        buf.append(ch.toChar())
                        if (dsAddr != null) ds.w8(dsAddr + buf.length - 1, ch)
                    }
                    g.text(buf.toString(), x, y)
                    cx = end()
                }
            }
            bar(0x0F, cx, mW + cx)
        }
    } finally {
        m.lineBuffer = null
        m.lineMaxChars = 0
    }
}

package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.render.Gfx

/** Pixels written and peak ring occupancy of one [floodFill] (test aid). */
data class FloodStats(val written: Int, val maxRing: Int)

private const val RING = 500

/**
 * 017f:22EA: scanline fill of the run under (x, y) with [colour] (DS:9AFA). The original's 500-point ring is at
 * DS:A69A, never checked for overflow; the port uses a local IntArray (never observed in DS). A pop scans left
 * to the first other pixel, then fills right from the next one
 * until another colour or x >= 319; runs above and below are pushed on alternate matching pixels. Pops with
 * x >= 319 or y >= 199 are dropped (Q-MAP-01).
 */
fun Gfx.floodFill(x: Int, y: Int, colour: Int): FloodStats {
    ds.w16(FILL_COLOUR, colour)
    val old = getPixel(x, y)
    if (old == colour) return FloodStats(0, 0)
    val ringX = IntArray(RING); val ringY = IntArray(RING)
    ringX[0] = x; ringY[0] = y
    var head = 0; var tail = 1
    var written = 0; var maxRing = 1
    fun push(px: Int, py: Int) {
        ringX[tail] = px; ringY[tail] = py
        tail = (tail + 1) % RING
        maxRing = maxOf(maxRing, (tail - head + RING) % RING)
    }
    while (tail != head) {
        var cx = ringX[head]; val cy = ringY[head]
        head = (head + 1) % RING
        if (cx >= 319 || cy >= 199) continue
        // 2366: x is a signed word; wrapping past -32768 ends the scan at the x >= 319 test.
        while (getPixel(cx, cy) == old) {
            if (cx >= 319) break
            cx = (cx - 1).toShort().toInt()
        }
        var up = true; var down = true
        var si = cx
        while (true) {
            si = (si + 1).toShort().toInt()
            if (getPixel(si, cy) != old || si >= 319) break
            putPixel(si, cy); written++
            if (getPixel(si, cy - 1) == old && up) { up = false; push(si, cy - 1) } else up = true
            if (getPixel(si, cy + 1) == old && down) { down = false; push(si, cy + 1) } else down = true
        }
    }
    return FloodStats(written, maxRing)
}

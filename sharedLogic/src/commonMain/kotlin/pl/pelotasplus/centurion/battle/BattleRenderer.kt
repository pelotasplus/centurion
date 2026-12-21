package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.COURAGE_NAMES
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.FONT_H
import pl.pelotasplus.centurion.strategic.FONT_L
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.romanNumeral
import pl.pelotasplus.centurion.strategic.s8
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.text.TextLayout
import kotlin.math.abs

// ov2:DC72 unit-panel DS string/pointer addresses (verified against centurion-listing.txt & OVL0 DGROUP).
private const val COHORT_SUFFIX_PTR = 0x74BA   // u16 ptr -> " Cohort"
private const val UNIT_SUFFIX_STR = 0x751A     // direct cstr " Unit"
private const val PANICKED_STR = 0x7520        // direct cstr "Panicked"
private const val CHARISMA_STR = 0x7529        // direct cstr "\nCharisma:"
private const val VOICE_STR = 0x7534           // direct cstr "\nVoice:"
private const val UNIT_TYPE_PTRS = 0x753C      // u16[4] ptrs -> " Cavalry", " Elephants", " Infantry", "General"
private const val GENERAL_TITLE_PTR = 0x7542   // u16 ptr -> "General"
private const val MORALE_COLOURS = 0x7544      // u16[4] colours: 4, 12, 15, 9

// ------------------------------------------------------------------ projection

/** `ov2:C7B0`: projects signed-byte battlefield grid cell `(x, y)` to 320×200 screen coordinates. */
fun battleScreenXY(x: Int, y: Int): Pair<Int, Int> {
    val bx = s8(x)
    val by = s8(y)
    return ((bx - by) * 8 + 0xA4) to ((bx + by) * 4 - 0x4A)
}

/**
 * `ov2:C752`: inverts screen coordinates `(sx, sy)` to battlefield grid cell bytes `(gx, gy)`.
 * `gx` truncates `(a + b) / 16` toward zero; `gy` floors `(b - a) / 16` via `diff - 15` when negative, `+ 20`.
 */
fun screenToBattleCell(sx: Int, sy: Int): Pair<Int, Int> {
    val a = sx - 4
    val b = (sy - 2) * 2
    val gx = ((a + b) / 16) and 0xFF
    val diff = b - a
    val gy = (((if (diff < 0) diff - 15 else diff) / 16) + 20) and 0xFF
    return gx to gy
}

// ------------------------------------------------------------------ draw list & men

/** `ov2:BA2C`: resets `DS:A928 = 0` and zeroes offsets `+0..+1, +4, +5` across all 36 draw records. */
fun clearDrawList(ds: DsImage) {
    ds.w16(DRAW_COUNT, 0)
    for (k in 0 until 36) {
        val rec = DRAW_RECORDS + 6 * k
        ds.w16(rec + 0, 0)
        ds.w8(rec + 4, 0)
        ds.w8(rec + 5, 0)
    }
}

/**
 * `ov2:BA4F` + `ov2:BD67`: initializes `DS:AA02[0 until n] = 0 until n` and sorts indices by signed
 * 16-bit key `ds.s16(DRAW_RECORDS + 6 * idx)` using the exact `BD67` quicksort partition and tie-breaking.
 */
fun sortDrawList(ds: DsImage) {
    val n = ds.u16(DRAW_COUNT)
    for (i in 0 until n) {
        ds.w16(DRAW_ORDER + 2 * i, i)
    }
    if (n > 1) {
        quickSortDrawOrder(ds, 0, n - 1)
    }
}

private fun quickSortDrawOrder(ds: DsImage, lo: Int, hi: Int) {
    var i = lo
    var j = hi
    val midIdx = ds.u16(DRAW_ORDER + 2 * ((lo + hi) shr 1))
    val pivot = ds.s16(DRAW_RECORDS + 6 * midIdx)
    do {
        while (ds.s16(DRAW_RECORDS + 6 * ds.u16(DRAW_ORDER + 2 * i)) < pivot && i < hi) i++
        while (ds.s16(DRAW_RECORDS + 6 * ds.u16(DRAW_ORDER + 2 * j)) > pivot && j > lo) j--
        if (i <= j) {
            val a = ds.u16(DRAW_ORDER + 2 * i)
            val b = ds.u16(DRAW_ORDER + 2 * j)
            ds.w16(DRAW_ORDER + 2 * i, b)
            ds.w16(DRAW_ORDER + 2 * j, a)
            i++
            j--
        }
    } while (i <= j)
    if (lo < j) quickSortDrawOrder(ds, lo, j)
    if (i < hi) quickSortDrawOrder(ds, i, hi)
}

/** `ov2:BB7E`: copies the composited 320×200 terrain framebuffer into the active render target. */
fun drawField(gfx: Gfx, assets: BattleAssets) {
    assets.field.pixels.copyInto(gfx.display.target.pixels)
}

/** `ov2:BA72`: draws every unit sprite in `DS:AA02[0 until DS:A928]` painter's order. */
fun drawMen(gfx: Gfx, assets: BattleAssets) {
    val ds = gfx.ds
    val count = ds.u16(DRAW_COUNT)
    for (i in 0 until count) {
        val entry = ds.u16(DRAW_ORDER + 2 * i)
        val r = DRAW_RECORDS + 6 * entry
        val (sx, sy) = battleScreenXY(ds.u8(r), ds.u8(r + 1))
        val pic = ds.u16(r + 2)
        val pose = ds.u8(r + 4)
        val kind = ds.u8(r + 5)
        val offs = ds.u16(POSE_OFFSET_PTR + 2 * kind)
        val dx = ds.s8((offs + 2 * pose) and 0xFFFF)
        val dy = ds.s8((offs + 2 * pose + 1) and 0xFFFF)
        val sprite = assets.spriteFor(pic) ?: continue
        gfx.sprite(sprite, sx + dx, sy + dy - 4)
    }
}

/** `ov2:BB4D`: rebuilds the draw list without advancing frames, sorts it, and draws all standing units. */
fun drawAllUnitsStatic(sim: BattleSim, gfx: Gfx, assets: BattleAssets) {
    clearDrawList(sim.ds)
    val count = sim.ds.battleUnitCount()
    for (i in 1 until count) {
        if (sim.ds.unitState(i) != STATE_GONE) {
            sim.recordDrawAndAdvanceFrame(i, advance = false)
        }
    }
    sortDrawList(sim.ds)
    drawMen(gfx, assets)
}

// ------------------------------------------------------------------ overlays

/** `017f:0524`: draws a 3×3 square in `DS:9AFA` via three clipped `017f:7ECA` horizontal spans. */
fun drawDot(gfx: Gfx, x: Int, y: Int) {
    gfx.hline(x - 1, y - 1, x + 1)
    gfx.hline(x - 1, y, x + 1)
    gfx.hline(x - 1, y + 1, x + 1)
}

/**
 * `017f:97B6`: Bresenham line walker visiting both `(x1, y1)` and `(x2, y2)`.
 * Strictly `|dx| > |dy|` steps `x`; ties (`|dx| == |dy|`) and steeper lines step `y`.
 */
fun walkLine(x1: Int, y1: Int, x2: Int, y2: Int, emit: (Int, Int) -> Unit) {
    val sx = if (x2 >= x1) 1 else -1
    val sy = if (y2 >= y1) 1 else -1
    val dx = abs(x2 - x1)
    val dy = abs(y2 - y1)
    var x = x1
    var y = y1
    when {
        dx == 0 -> repeat(dy) {
            emit(x, y)
            y += sy
        }
        dy == 0 -> repeat(dx) {
            emit(x, y)
            x += sx
        }
        dx > dy -> {
            var e = 2 * dy - dx
            repeat(dx) {
                emit(x, y)
                x += sx
                if (e < 0) {
                    e += 2 * dy
                } else {
                    y += sy
                    e += 2 * dy - 2 * dx
                }
            }
        }
        else -> {
            var e = 2 * dx - dy
            repeat(dy) {
                emit(x, y)
                y += sy
                if (e < 0) {
                    e += 2 * dx
                } else {
                    x += sx
                    e += 2 * dx - 2 * dy
                }
            }
        }
    }
    emit(x, y)
}

/**
 * `017f:98BC` → `98DA` → `993E`: midpoint circle walker (`d = 3 - 2*r`), 8 octants with axis
 * deduplication (`a == 0` / `c == 0`) and final `x == y` pass.
 */
fun walkCircle(cx: Int, cy: Int, r: Int, emit: (Int, Int) -> Unit) {
    val xs = IntArray(8)
    val ys = IntArray(8)

    fun eight(a0: Int, c0: Int) {
        var count = 0
        var a = a0
        var c = c0
        repeat(2) { pass ->
            xs[count] = cx + a; ys[count] = cy + c; count++
            if (c != 0) {
                xs[count] = cx + a; ys[count] = cy - c; count++
                if (a != 0) {
                    xs[count] = cx - a; ys[count] = cy - c; count++
                    xs[count] = cx - a; ys[count] = cy + c; count++
                }
            } else if (a != 0) {
                xs[count] = cx - a; ys[count] = cy - c; count++
            }
            if (pass == 0) {
                val t = a; a = c; c = t
            }
        }
        for (k in count - 1 downTo 0) {
            emit(xs[k], ys[k])
        }
    }

    var x = 0
    var y = r
    var d = 3 - 2 * r
    while (true) {
        eight(x, y)
        if (d < 0) {
            d += 4 * x + 5
            x++
        } else {
            d += 4 * (x - y) + 10
            y--
            x++
        }
        if (x >= y) break
    }
    if (x == y) {
        eight(x, y)
    }
}

/**
 * `ov2:DBEB`: screen centre of a unit footprint at `(x, y)` with [kind] and [facing].
 * Swaps `W`/`D` when `facing == 0 || facing == 2`, averages `C7B0(x, y)` and `C7B0(x + w, y + d)`,
 * with `y = (y1 + y2 - 8) / 2` truncated toward zero.
 */
fun unitCentre(ds: DsImage, kind: Int, facing: Int, x: Int, y: Int): Pair<Int, Int> {
    var w = ds.unitWidth(kind)
    var d = ds.unitDepth(kind)
    if (facing == 0 || facing == 2) {
        val t = w; w = d; d = t
    }
    val (x1, y1) = battleScreenXY(x, y)
    val (x2, y2) = battleScreenXY((x + w) and 0xFF, (y + d) and 0xFF)
    return ((x1 + x2) / 2) to ((y1 + y2 - 8) / 2)
}

/**
 * `ov2:DA35` + `ov2:DB8A`: draws a unit's order path in colour 1 (`DS:9AFA = 1`) and, for a general
 * (`type == GEN`), its commander voice circle around `(x, y)`. Skips `STATE_GONE` units.
 */
fun drawUnitOrders(gfx: Gfx, unitIndex: Int) {
    val ds = gfx.ds
    val p = ds.unitAddr(unitIndex)
    if (ds.u8(p + U_STATE) == STATE_GONE) return

    ds.w16(FILL_COLOUR, 1)
    gfx.cursor?.push(false)

    val kind = ds.u8(p + U_TYPE)
    val startFacing = ds.u8(p + U_FACING)
    var gx = ds.u8(p + U_X)
    var gy = ds.u8(p + U_Y)

    val pts = arrayOfNulls<Pair<Int, Int>>(4)
    val start = unitCentre(ds, kind, startFacing, gx, gy)
    pts[0] = start

    for (k in 0 until 3) {
        val b = ds.u8(p + U_ORDER1 + k)
        if (b == 0x80) {
            drawDot(gfx, start.first, start.second)
            continue
        }
        val dir = (b ushr 6) and 3
        val steps = b and 0x3F
        when (dir) {
            0 -> gx = (gx + steps) and 0xFF
            1 -> gy = (gy + steps) and 0xFF
            2 -> gx = (gx - steps) and 0xFF
            3 -> gy = (gy - steps) and 0xFF
        }
        pts[k + 1] = unitCentre(ds, kind, dir, gx, gy)
    }

    for (k in 1..3) {
        val a = pts[k - 1]
        val b = pts[k]
        if (a != null && b != null) {
            walkLine(a.first, a.second, b.first, b.second) { lx, ly -> drawDot(gfx, lx, ly) }
        }
    }

    if (kind == GEN) {
        val radius = ds.u8(GameState.COMMANDERS + 6 * ds.u8(BATTLE_COMMANDER) + 3)
        walkCircle(ds.s8(p + U_X), ds.s8(p + U_Y), radius) { cx, cy ->
            val (sx, sy) = battleScreenXY(cx, cy)
            drawDot(gfx, sx, sy)
        }
    }

    gfx.cursor?.pop()
}

/** `ov2:DA00..DA1F`: draws order paths (and general voice circle) for every Roman unit (`side == 0`). */
fun drawAllRomanOrders(gfx: Gfx) {
    val ds = gfx.ds
    val count = ds.battleUnitCount()
    for (i in 1 until count) {
        if (ds.unitSide(i) == 0) {
            drawUnitOrders(gfx, i)
        }
    }
}

/** `ov2:D92D`: draws the 4 bevelled command-bar buttons (`DS:748E`) with labels (`DS:74AE`) in colour `0x0F`. */
fun drawCommandBar(gfx: Gfx) {
    val ds = gfx.ds
    gfx.cursor?.push(false)
    ds.w16(TEXT_COLOUR, 0x0F)
    val panelColour = ds.u16(PANEL_COLOUR)
    for (k in 0 until 4) {
        val base = BAR_RECTS + 8 * k
        val x1 = ds.s16(base)
        val y1 = ds.s16(base + 2)
        val x2 = ds.s16(base + 4)
        val y2 = ds.s16(base + 6)
        gfx.bevel(x1, y1, x2, y2, panelColour)
        gfx.text(ds.cstr(ds.u16(BAR_LABELS + 2 * k)), x1 + 5, y1 + 5)
    }
    gfx.cursor?.pop()
}

/**
 * `ov2:DC72`: draws the info panel for unit [unitIndex] on the opposite side of the screen from the unit
 * (`ux >= 0x9F` -> left at `x = 2`; else right at `x = 0xF7` / flush `0x13D`). Does nothing if `men == 0`
 * and does not push/pop the cursor.
 */
fun drawUnitPanel(gfx: Gfx, unitIndex: Int) {
    val ds = gfx.ds
    val step = ds.u8(FONT_H) + ds.u8(FONT_L)
    val p = ds.unitAddr(unitIndex)
    val men = ds.u16(p + U_MEN)
    if (men == 0) return

    val (ux, _) = battleScreenXY(ds.u8(p + U_X), ds.u8(p + U_Y))
    val left = ux >= 0x9F
    val type = ds.u8(p + U_TYPE)
    val enemy = ds.u8(p + U_SIDE) == 1
    val panelColour = ds.u16(PANEL_COLOUR)

    if (type != GEN) {
        val x = if (left) 2 else 0xF7
        gfx.bevel(x, 0x18, x + 0x46, 0x40, panelColour)

        val title = romanNumeral(ds, unitIndex) +
            if (enemy) ds.cstr(UNIT_SUFFIX_STR) else ds.cstr(ds.u16(COHORT_SUFFIX_PTR))
        ds.strcpy(MESSAGE, title)
        ds.w16(TEXT_COLOUR, 0x0F)
        gfx.text(title, x + 5, 0x1D)

        val menLine = ds.s16(p + U_MEN).toString() + ds.cstr(ds.u16(UNIT_TYPE_PTRS + 2 * type))
        ds.strcpy(MESSAGE, menLine)
        gfx.text(menLine, x + 5, step + 0x1D)

        if (ds.u8(p + U_STATE) == STATE_PANICKED) {
            ds.w16(TEXT_COLOUR, 4)
            gfx.text(ds.cstr(PANICKED_STR), x + 5, 2 * step + 0x1D)
        } else {
            val m = ds.s8(p + U_MORALE) / 25
            ds.w16(TEXT_COLOUR, ds.u16(MORALE_COLOURS + 2 * m))
            gfx.text(ds.cstr(ds.u16(COURAGE_NAMES + 2 * m)), x + 5, 2 * step + 0x1D)
        }
        return
    }

    val txt = if (enemy) {
        ds.cstr(ds.u16(GENERAL_TITLE_PTR))
    } else {
        val c = GameState.COMMANDERS + 6 * ds.u8(BATTLE_COMMANDER)
        ds.cstr(ds.u16(c)) +
            ds.cstr(CHARISMA_STR) + ds.u8(c + 2) +
            ds.cstr(VOICE_STR) + ds.u8(c + 3)
    }
    ds.strcpy(MESSAGE, txt)

    val r = TextLayout.rect(gfx.font(), txt, 0, 0, 0, 0)
    val w = (r[2] + 7) - (r[0] - 7)
    val h = (r[3] + 7) - (r[1] - 7)
    val x1: Int
    val x2: Int
    if (left) {
        x1 = 2
        x2 = w + 2
    } else {
        x1 = 0x13D - w
        x2 = 0x13D
    }
    val y1 = 0x18
    val y2 = h + 0x18
    gfx.bevel(x1, y1, x2, y2, panelColour)
    ds.w16(TEXT_COLOUR, 0x0F)
    gfx.textCentred(txt, (x1 + x2) / 2, y1 + 7)
}

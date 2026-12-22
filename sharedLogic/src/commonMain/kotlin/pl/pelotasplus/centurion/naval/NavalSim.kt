package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.CAREER_ENEMY_LOST
import pl.pelotasplus.centurion.strategic.CAREER_ROMAN_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_SUNK
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHIP_KINDS

/** Outcome of one sea-duel combat pass (`ov5:B248..B375`). */
data class NavalPassResult(
    /** Return value of `ov5:C366` (`readPlayerInput`): `0` or `4` (`'r'` retreat). */
    val keyResult: Int,
    /** Arena edge bitmask (`ov5:D242`): `0`, `4` (Rome outward), `8` (enemy outward), or `12` (both). */
    val edge: Int,
    /** Boarding trigger bits (`SI` at `ov5:B2CB..B356`): `0`, `1` (enemy), `2` (Rome), or `3` (both). */
    val boardBits: Int,
    /** True when the `elapsed(0) > 2` redraw-side state pass ran during this call. */
    val redrew: Boolean,
)

/**
 * Pure, headless simulation core for Overlay 5 sea duels (`ov5:B248..B375`, `B6A0..DF79`).
 *
 * All live state lives in [ds] (`DS:C36E..C40F`, `DS:98BE`, `DS:98E0`, `DS:3EEE`, fleets/legions/armies/career).
 * Side index convention throughout `ov5`: `0` = enemy/AI, `1` = Rome/player.
 */
class NavalSim(
    val ds: DsImage,
    val rng: Rng,
    val timer: PcTimer,
    val collide: CollideTable,
    val hullBounds: List<List<HullBounds>>,
    val arrowBounds: List<HullBounds>,
    val player: Int,
    val ai: Int,
    val onPlaySong: (Int) -> Unit = {},
    val onStopSong: () -> Unit = {},
) {
    init {
        require(arrowBounds.size == CollideTable.HEADINGS) {
            "arrowBounds must have ${CollideTable.HEADINGS} entries (one per heading), got ${arrowBounds.size}"
        }
    }

    private val gs = GameState(ds)

    // --------------------------------------------------------- Resident helpers

    /** `017f:050F`: 16-bit signed `max(s16(a - b), s16(lo))`, returned as u16. */
    private fun subFloor(a: Int, b: Int, lo: Int = 0): Int {
        val v = (a - b).toShort().toInt()
        val floor = lo.toShort().toInt()
        return (if (v < floor) floor else v) and 0xFFFF
    }

    /** `017f:054A`: true iff bit 15 of `(a xor b)` is clear. */
    fun sameSign(a: Int, b: Int): Boolean = ((a xor b) and 0x8000) == 0

    /** Exact x86 16-bit `cwd; xor ax, dx; sub ax, dx` (note `-32768` stays `-32768`). */
    private fun abs16(v: Int): Int {
        val s = v.toShort().toInt()
        val dx = if (s < 0) -1 else 0
        return ((s xor dx) - dx).toShort().toInt()
    }

    /** Exact x86 `abs16` followed by `cwd` viewed as an unsigned 32-bit value (`0x8000 -> 0xFFFF8000`). */
    private fun abs16ToU32(v: Int): Long = abs16(v).toLong() and 0xFFFFFFFFL

    /** Exact x86 `cwd; xor ax, dx; sub ax, dx; sar ax, 8; xor ax, dx; sub ax, dx`. */
    private fun shr8TowardZero(v: Int): Int {
        val s = v.toShort().toInt()
        val dx = if (s < 0) -1 else 0
        val a = ((s xor dx) - dx).toShort().toInt()
        return (((a shr 8) xor dx) - dx).toShort().toInt()
    }

    private fun sin(h: Int): Int = ds.s16(NAVAL_SIN + 2 * h)
    private fun cos(h: Int): Int = ds.s16(NAVAL_COS + 2 * h)

    /**
     * Exact fractional accumulator step (`ov5:B858..B895`, `B89C..B8D4`, `C9FF..CA68`, `CC6F..CCD6`):
     * `v = s16(delta + acc)`, `acc = -(v & 0xFF)` when `v < 0` else `(v & 0xFF)`, `pos += shr8TowardZero(v)`.
     */
    private fun accAdd(accAddr: Int, posAddr: Int, delta: Int) {
        val v = (delta.toShort().toInt() + ds.s16(accAddr)).toShort().toInt()
        val low = v and 0xFF
        ds.w16(accAddr, if (v < 0) -low else low)
        ds.w16(posAddr, ds.s16(posAddr) + shr8TowardZero(v))
    }

    /** `017f:05B0`: unsigned 16-bit low-word circle point test. */
    private fun pointInCircle(cx: Int, cy: Int, cr: Int, x: Int, y: Int): Boolean {
        val dx = abs16(cx - x) and 0xFFFF
        val dy = abs16(cy - y) and 0xFFFF
        val d2 = (dx * dx + dy * dy) and 0xFFFF
        val r = cr and 0xFFFF
        val r2 = (r * r) and 0xFFFF
        return d2 <= r2
    }

    /** `017f:05ED`: unsigned 16-bit low-word circle-circle test. */
    private fun circleHit(x1: Int, y1: Int, r1: Int, x2: Int, y2: Int, r2: Int): Boolean {
        val dx = abs16(x1 - x2) and 0xFFFF
        val dy = abs16(y1 - y2) and 0xFFFF
        val d2 = (dx * dx + dy * dy) and 0xFFFF
        val r = (r1 + r2) and 0xFFFF
        val rr = (r * r) and 0xFFFF
        return d2 <= rr
    }

    /** `017f:817C`: signed 16-bit inclusive rectangle intersection. */
    private fun rectMeet(
        ax0: Int, ay0: Int, ax1: Int, ay1: Int,
        bx0: Int, by0: Int, bx1: Int, by1: Int,
    ): Boolean {
        val x0 = maxOf(ax0.toShort().toInt(), bx0.toShort().toInt())
        val y0 = maxOf(ay0.toShort().toInt(), by0.toShort().toInt())
        val x1 = minOf(ax1.toShort().toInt(), bx1.toShort().toInt())
        val y1 = minOf(ay1.toShort().toInt(), by1.toShort().toInt())
        return y1 >= y0 && x1 >= x0
    }

    /** `017f:8238`: signed 16-bit inclusive point-in-rectangle test. */
    private fun inRect(rx0: Int, ry0: Int, rx1: Int, ry1: Int, x: Int, y: Int): Boolean {
        val sx = x.toShort().toInt()
        val sy = y.toShort().toInt()
        return sx >= rx0.toShort().toInt() && sx <= rx1.toShort().toInt() &&
            sy >= ry0.toShort().toInt() && sy <= ry1.toShort().toInt()
    }

    private fun addU32(addr: Int, delta: Int) {
        val cur = ds.u16(addr).toLong() or (ds.u16(addr + 2).toLong() shl 16)
        val next = (cur + (delta and 0xFFFF).toLong()) and 0xFFFFFFFFL
        ds.w16(addr, (next and 0xFFFFL).toInt())
        ds.w16(addr + 2, ((next ushr 16) and 0xFFFFL).toInt())
    }

    /** `017f:5D29`: deduplicates against `DS:3EEE` before invoking [onPlaySong]. */
    private fun playSong(song: Int) {
        val s = song and 0xFF
        if (ds.u8(GameMachine.CURRENT_SONG_DS) == s) return
        onPlaySong(s)
        ds.w8(GameMachine.CURRENT_SONG_DS, s)
    }

    /** `017f:5D20`: resets `DS:3EEE` to `0xFF` and invokes [onStopSong]. */
    private fun stopSong() {
        ds.w8(GameMachine.CURRENT_SONG_DS, 0xFF)
        onStopSong()
    }

    // --------------------------------------------------------- Geometry helpers

    /**
     * `ov5:C558..C640`: Newton integer square root seeded at `x = 0x8C` (140), max 20 iterations,
     * error computed on 16-bit low words only, stopping strictly on `e == err` (NOT `e >= err`),
     * then refining against `x + 1` and `x - 1`.
     */
    fun isqrt(n: Long): Int {
        val u = n and 0xFFFFFFFFL
        if (u == 0L) return 0
        val lo = (u and 0xFFFFL).toInt()
        var x = 0x8CL
        var err = abs16ToU32(lo - 0x4C90)
        var steps = 0
        while (true) {
            val nx = ((u / x + x) and 0xFFFFFFFFL) ushr 1
            val e = abs16ToU32(lo - ((nx * nx) and 0xFFFFL).toInt())
            if (e == err) break
            x = nx
            err = e
            steps++
            if (steps == 20) break
        }
        val up = (x + 1L) and 0xFFFFFFFFL
        if (abs16ToU32(lo - ((up * up) and 0xFFFFL).toInt()) < err) {
            return (up and 0xFFFFL).toInt()
        }
        val dn = (x - 1L) and 0xFFFFFFFFL
        if (abs16ToU32(lo - ((dn * dn) and 0xFFFFL).toInt()) < err) {
            return (dn and 0xFFFFL).toInt()
        }
        return (x and 0xFFFFL).toInt()
    }

    /** `ov5:C4F8..C555`: 32-bit squared distance + [isqrt] (`0` when `dx*dx + dy*dy == 0`). */
    fun dist(x1: Int, y1: Int, x2: Int, y2: Int): Int {
        val dx = abs16ToU32(x2.toShort().toInt() - x1.toShort().toInt())
        val dy = abs16ToU32(y2.toShort().toInt() - y1.toShort().toInt())
        val n = ((dx * dx) + (dy * dy)) and 0xFFFFFFFFL
        return if (n == 0L) 0 else isqrt(n)
    }

    /**
     * `ov5:C641..C718`: 16-sector compass bearing `0..15` (`0 = N, 4 = E, 8 = S, 12 = W`) from `(x1, y1)`
     * toward `(x2, y2)`, minimizing `(|(x2 - x1) - sx|^2 + |(y2 - y1) - cy|^2)` using `DS:987A`/`989A`.
     */
    fun bearing(x1: Int, y1: Int, x2: Int, y2: Int, dist: Int): Int {
        val d = dist and 0xFFFF
        val r = if (d > 100) d ushr 2 else d
        val dx = (x2.toShort().toInt() - x1.toShort().toInt()).toShort().toInt()
        val dy = (y2.toShort().toInt() - y1.toShort().toInt()).toShort().toInt()
        var best = 0x249F0L
        var bestH = 0
        for (h in 0 until 16) {
            val sx = shr8TowardZero((sin(h) * r).toShort().toInt())
            val cy = shr8TowardZero((cos(h) * r).toShort().toInt())
            val ex = abs16ToU32(dx - sx)
            val ey = abs16ToU32(dy - cy)
            val e = ((ex * ex) + (ey * ey)) and 0xFFFFFFFFL
            if (e < best) {
                best = e
                bestH = h
            }
        }
        return bestH
    }

    /** `ov5:CF7F`: updates `DS:C3F0 + 8*i` by delegating to [updateShipRect]. */
    fun shipRect(i: Int) = updateShipRect(ds, i, hullBounds)

    /** `ov5:D070..D118`: point-vs-ship rect pre-check + 5 collision circles from [collide]. */
    fun pointHitsShip(target: Int, x: Int, y: Int): Boolean {
        val rBase = NAVAL_SHIP_RECTS + 8 * target
        if (!inRect(ds.s16(rBase), ds.s16(rBase + 2), ds.s16(rBase + 4), ds.s16(rBase + 6), x, y)) {
            return false
        }
        val kind = ds.navalKind(target)
        val heading = ds.navalHeading(target)
        val sx = ds.navalShipX(target)
        val sy = ds.navalShipY(target)
        for (c in 0 until CollideTable.CIRCLES) {
            val cx = (collide.circleDx(kind, heading, c) + sx).toShort().toInt()
            val cy = (collide.circleDy(kind, heading, c) + sy).toShort().toInt()
            val cr = collide.circleR(kind, heading, c)
            if (pointInCircle(cx, cy, cr, x, y)) return true
        }
        return false
    }

    /** `ov5:CE7E..CF7E`: ship-vs-ship rect overlap + 5×5 [CollideTable] circles. */
    fun touching(): Boolean {
        val r0 = NAVAL_SHIP_RECTS
        val r1 = NAVAL_SHIP_RECTS + 8
        if (!rectMeet(
                ds.s16(r1), ds.s16(r1 + 2), ds.s16(r1 + 4), ds.s16(r1 + 6),
                ds.s16(r0), ds.s16(r0 + 2), ds.s16(r0 + 4), ds.s16(r0 + 6),
            )
        ) {
            return false
        }
        val k1 = ds.navalKind(1)
        val h1 = ds.navalHeading(1)
        val x1 = ds.navalShipX(1)
        val y1 = ds.navalShipY(1)
        val k0 = ds.navalKind(0)
        val h0 = ds.navalHeading(0)
        val x0 = ds.navalShipX(0)
        val y0 = ds.navalShipY(0)
        for (c1 in 0 until CollideTable.CIRCLES) {
            val cx1 = (collide.circleDx(k1, h1, c1) + x1).toShort().toInt()
            val cy1 = (collide.circleDy(k1, h1, c1) + y1).toShort().toInt()
            val cr1 = collide.circleR(k1, h1, c1)
            for (c0 in 0 until CollideTable.CIRCLES) {
                val cx0 = (collide.circleDx(k0, h0, c0) + x0).toShort().toInt()
                val cy0 = (collide.circleDy(k0, h0, c0) + y0).toShort().toInt()
                val cr0 = collide.circleR(k0, h0, c0)
                if (circleHit(cx1, cy1, cr1, cx0, cy0, cr0)) return true
            }
        }
        return false
    }

    /**
     * `ov5:D11B..D240`: tests arrow of `target xor 1` against [target] using `BOMBS[32 + heading]`
     * rect pre-check (`exe_code:817C`) + arrow circle (`DS:98F6`/`9906`/`9916`) vs 5 ship circles.
     */
    fun hitArrow(target: Int): Boolean {
        val shooter = target xor 1
        val h = ds.u8(NAVAL_AHEAD + shooter)
        val ax = ds.s16(NAVAL_AX + 4 * shooter)
        val ay = ds.s16(NAVAL_AY + 4 * shooter)
        val b = arrowBounds[h]
        val rx0 = (ax - b.hotspotX).toShort().toInt()
        val rx1 = (rx0 + b.width).toShort().toInt()
        val ry0 = (ay - b.hotspotY).toShort().toInt()
        val ry1 = (ry0 + b.height).toShort().toInt()
        val sr = NAVAL_SHIP_RECTS + 8 * target
        if (!rectMeet(
                ds.s16(sr), ds.s16(sr + 2), ds.s16(sr + 4), ds.s16(sr + 6),
                rx0, ry0, rx1, ry1,
            )
        ) {
            return false
        }
        val acx = (ds.s8(NAVAL_ARROW_CIRCLE_X + h) + ax).toShort().toInt()
        val acy = (ds.s8(NAVAL_ARROW_CIRCLE_Y + h) + ay).toShort().toInt()
        val acr = ds.u8(NAVAL_ARROW_CIRCLE_R + h)
        val kind = ds.navalKind(target)
        val heading = ds.navalHeading(target)
        val sx = ds.navalShipX(target)
        val sy = ds.navalShipY(target)
        for (c in 0 until CollideTable.CIRCLES) {
            val cx = (collide.circleDx(kind, heading, c) + sx).toShort().toInt()
            val cy = (collide.circleDy(kind, heading, c) + sy).toShort().toInt()
            val cr = collide.circleR(kind, heading, c)
            if (circleHit(acx, acy, acr, cx, cy, cr)) return true
        }
        return false
    }

    // --------------------------------------------------------- Combat pass steps

    /** Step 1 (`ov5:B24F..B27C`): updates `NAVAL_DIST`, `NAVAL_BEAR`, and `NAVAL_BEAR8`. */
    fun updateDistAndBearing() {
        val x0 = ds.navalShipX(0)
        val y0 = ds.navalShipY(0)
        val x1 = ds.navalShipX(1)
        val y1 = ds.navalShipY(1)
        val d = dist(x0, y0, x1, y1)
        ds.w16(NAVAL_DIST, d)
        val b = bearing(x1, y1, x0, y0, d)
        ds.w8(NAVAL_BEAR, b)
        ds.w8(NAVAL_BEAR8, (b - 8) and 0x0F)
    }

    /**
     * Step 2 (`ov5:C366..C3D2`, `Q-NAVAL-08`): reads directional [held] bitmask (`DS:00A2`) and single
     * raw [key] byte (no `toUpper`). Returns `4` on `'r'` (`0x72`), `0` otherwise.
     */
    fun readPlayerInput(held: Int, key: Int): Int {
        val h = held and 0xFF
        if (h != 0) {
            if ((h and 8) != 0) ds.setNavalPoar(1, 1)
            if ((h and 4) != 0) ds.setNavalPoar(1, -1)
            if ((h and 2) != 0) ds.setNavalPturn(1, -1)
            if ((h and 1) != 0) ds.setNavalPturn(1, 1)
        }
        return when (key and 0xFF) {
            0x72 -> 4 // 'r' only (not 'R')
            0x0D, 0x2B -> { // Enter or '+'
                ds.setNavalGrappleReq(1, 0x14)
                0
            }
            0x10, 0x20 -> { // Insert or Space
                firePot(1)
                0
            }
            else -> 0
        }
    }

    /** Step 3 (`ov5:B6A0..B7F8`): AI steering, oar pace, fire-pot, and dead enemy grapple call. */
    fun aiThink() {
        val w = ((ds.u8(NAVAL_ROLL_WITH_FLAGSHIP + 6 + ds.navalKind(0)) shl 2) and 0xFF).toByte().toInt()
        val weak = w >= ds.navalHullSigned(1)
        val enemyPower = (ds.navalRate(0) * ds.navalCrew(0)).toShort().toInt()
        val romePower = (ds.navalRate(1) * ds.navalCrew(1)).toShort().toInt()
        val better = romePower > enemyPower

        val h = ds.navalHeading(0)
        if (ds.u8(NAVAL_PTURN) == 0) {
            var rel = (h - ds.u8(NAVAL_BEAR8)) and 0x0F
            if (rel == 8) {
                rel = rng.next(16) and 0xFF
            }
            var turn = ds.s8(NAVAL_TURN_BY_REL + rel)
            if (rel == 0) {
                firePot(0)
            }
            if (turn == 0) {
                val dy = (ds.navalShipY(0) - ds.navalShipY(1)).toShort().toInt()
                val dx = (ds.navalShipX(0) - ds.navalShipX(1)).toShort().toInt()
                var a = (ds.s8(NAVAL_FINE_Y + h) * dy).toShort().toInt()
                var b = (ds.s8(NAVAL_FINE_X + h) * dx).toShort().toInt()
                if (b != 0) a = abs16(a)
                if (a != 0) b = abs16(b)
                if (a < b) {
                    turn = ds.s8(NAVAL_FINE_TURN + h)
                } else if (a > b) {
                    turn = (-ds.s8(NAVAL_FINE_TURN + h)).toByte().toInt()
                }
            }
            if (weak || better || ds.u16(NAVAL_DIST) > 0x5F) {
                ds.setNavalPturn(0, turn)
            }
            if (ds.navalPot(1) != 0) {
                ds.setNavalPturn(0, (rng.next(3) - 1) and 0xFF)
            }
        }

        val limit = if (weak) 3 else 2
        if (ds.s8(NAVAL_OAR) > limit) {
            ds.setNavalPoar(0, (rng.next(3) - 1) and 0xFF)
        } else {
            ds.setNavalPoar(0, rng.next(2) and 0xFF)
        }

        if (better && ds.u16(NAVAL_DIST) < 0x55) {
            grapple(0) // dead per Q-NAVAL-08 while DS:C3AA == 0
        }
    }

    /** Step 4a (`ov5:C3D3..C41F`): applies pending turn when cooldown elapsed and ship is moving. */
    fun applyTurn(i: Int) {
        val slot = 8 * i + 3
        val e = timer.elapsed(slot)
        if (ds.u8(NAVAL_TURN_COOLDOWN + ds.navalKind(i)) < e) {
            if (ds.navalSpeed(i) != 0 && ds.u8(NAVAL_PTURN + i) != 0) {
                ds.setNavalHeading(i, (ds.navalHeading(i) + ds.u8(NAVAL_PTURN + i)) and 0x0F)
                timer.mark(slot)
            }
            ds.setNavalPturn(i, 0)
        }
    }

    /**
     * Step 4b (`ov5:C422..C4D6`): applies pending oar change, enforces oar-0 frame-6 wait, updates
     * speed, and for Rome (`i == 1`) drives `HUDMSG` and `017f:5D29`/`5D20` song playback (`Q-NAVAL-08`).
     */
    fun applyOars(i: Int) {
        val slot = 8 * i + 4
        val e = timer.elapsed(slot)
        if (ds.u8(NAVAL_OAR_COOLDOWN + ds.navalKind(i)) >= e) return

        if (ds.u8(NAVAL_POAR + i) != 0) {
            val o = (ds.u8(NAVAL_OAR + i) + ds.u8(NAVAL_POAR + i)).toByte().toInt()
            ds.setNavalOar(i, o)
            if (o > 4) {
                ds.setNavalOar(i, 4)
                ds.setNavalPoar(i, 0)
            } else if (o <= 0) {
                if (ds.navalOarFrame(i) != 6) {
                    ds.setNavalOar(i, (o + 1) and 0xFF)
                } else {
                    ds.setNavalOar(i, 0)
                    ds.setNavalPoar(i, 0)
                }
            } else {
                if (i == 1) {
                    ds.w8(NAVAL_HUDMSG, 10)
                }
                timer.mark(slot)
                ds.setNavalPoar(i, 0)
            }
        }

        val speed = ds.u8(NAVAL_SPEED_TABLE + 5 * ds.navalKind(i) + ds.s8(NAVAL_OAR + i))
        ds.setNavalSpeed(i, speed)
        if (i == 1) {
            if (speed != 0) {
                playSong(ds.u8(NAVAL_SONGS + ds.s8(NAVAL_OAR + 1)))
            } else {
                stopSong()
            }
        }
    }

    /** Step 4c (`ov5:B7FA..B8E0`): advances oar animation frame and fractional ship position. */
    fun moveShip(i: Int) {
        val slot = 8 * i + 2
        val e = timer.elapsed(slot)
        val s = ds.navalSpeed(i)
        if (ds.u8(NAVAL_PERIOD + s) >= e) return

        if (s != 0) {
            val f = ds.s8(NAVAL_OAR_FRAME + i) + 1
            ds.setNavalOarFrame(i, if (f > 6) 0 else f)
        }
        val step = ds.s8(NAVAL_STEP + s)
        val h = ds.navalHeading(i)
        accAdd(NAVAL_ACC_X + 4 * i, NAVAL_SHIP_X + 4 * i, (sin(h) * step).toShort().toInt())
        accAdd(NAVAL_ACC_Y + 4 * i, NAVAL_SHIP_Y + 4 * i, (cos(h) * step).toShort().toInt())
        timer.mark(slot)
    }

    private fun edgeCorrY(i: Int): Int {
        val y = ds.navalShipY(i)
        return when {
            y < 15 -> (15 - y).toShort().toInt()
            y > 0xAA -> (0xAA - y).toShort().toInt()
            else -> 0
        }
    }

    private fun edgeCorrX(i: Int): Int {
        val x = ds.navalShipX(i)
        return when {
            x < 15 -> (15 - x).toShort().toInt()
            x > 0x130 -> (0x130 - x).toShort().toInt()
            else -> 0
        }
    }

    /** `ov5:D33D..D38A`: returns `DS:9926[i]` when ship [i] faces outward on [axis], else `0`. */
    private fun edgeBit(i: Int, axis: Int, corr: Int): Int {
        val want = if (corr < 0) ds.s8(NAVAL_EDGE_OUTWARD_NEG + axis) else ds.s8(NAVAL_EDGE_OUTWARD_POS + axis)
        val d = abs16(want - ds.s8(NAVAL_HEADING + i))
        return if (d in 4..12) 0 else ds.u8(NAVAL_EDGE_BITS + i)
    }

    /**
     * Step 5 (`ov5:D242..D3F0`): clamps ships to `x in 15..304`, `y in 15..170` (Y axis first, then X),
     * shifts opposite ship's and all 4 projectiles' fractional accumulators, and returns edge bitmask
     * (`0`, `4` Rome outward, `8` enemy outward, `12` both outward).
     */
    fun checkEdges(): Int {
        var bits = 0
        // Y axis first (axis = 1, ov5:D24A..D2BE)
        run {
            var p = edgeCorrY(1)
            var a = edgeCorrY(0)
            if (p != 0 && a != 0) {
                if (sameSign(p, a)) {
                    if (a >= p) p = 0 else a = 0
                } else {
                    bits = bits or edgeBit(1, 1, p) or edgeBit(0, 1, a)
                }
            }
            ds.setNavalShipY(1, ds.navalShipY(1) + p)
            ds.w16(NAVAL_ACC_Y, ds.u16(NAVAL_ACC_Y) + (p shl 8))
            ds.setNavalShipY(0, ds.navalShipY(0) + a)
            ds.w16(NAVAL_ACC_Y + 4, ds.u16(NAVAL_ACC_Y + 4) + (a shl 8))
            val s = ((p shl 8) + (a shl 8)) and 0xFFFF
            ds.w16(NAVAL_PYACC + 4, ds.u16(NAVAL_PYACC + 4) + s)
            ds.w16(NAVAL_PYACC, ds.u16(NAVAL_PYACC) + s)
            ds.w16(NAVAL_AYACC + 4, ds.u16(NAVAL_AYACC + 4) + s)
            ds.w16(NAVAL_AYACC, ds.u16(NAVAL_AYACC) + s)
        }
        // X axis second (axis = 0, ov5:D2BF..D336)
        run {
            var p = edgeCorrX(1)
            var a = edgeCorrX(0)
            if (p != 0 && a != 0) {
                if (sameSign(p, a)) {
                    if (a >= p) p = 0 else a = 0
                } else {
                    bits = bits or edgeBit(1, 0, p) or edgeBit(0, 0, a)
                }
            }
            ds.setNavalShipX(1, ds.navalShipX(1) + p)
            ds.w16(NAVAL_ACC_X, ds.u16(NAVAL_ACC_X) + (p shl 8))
            ds.setNavalShipX(0, ds.navalShipX(0) + a)
            ds.w16(NAVAL_ACC_X + 4, ds.u16(NAVAL_ACC_X + 4) + (a shl 8))
            val s = ((p shl 8) + (a shl 8)) and 0xFFFF
            ds.w16(NAVAL_PXACC + 4, ds.u16(NAVAL_PXACC + 4) + s)
            ds.w16(NAVAL_PXACC, ds.u16(NAVAL_PXACC) + s)
            ds.w16(NAVAL_AXACC + 4, ds.u16(NAVAL_AXACC + 4) + s)
            ds.w16(NAVAL_AXACC, ds.u16(NAVAL_AXACC) + s)
        }
        return bits
    }

    /** Step 6a (`ov5:CFDD..D06F`): updates `DS:C384` (`NAVAL_RAMMER`) via bow-tip `D070` checks. */
    fun pickRammer() {
        val r = ds.u16(NAVAL_RAMMER)
        val o = r xor 1
        val rBx = (collide.bowDx(ds.navalKind(r), ds.navalHeading(r)) + ds.navalShipX(r)).toShort().toInt()
        val rBy = (collide.bowDy(ds.navalKind(r), ds.navalHeading(r)) + ds.navalShipY(r)).toShort().toInt()
        if (!pointHitsShip(o, rBx, rBy)) {
            val oBx = (collide.bowDx(ds.navalKind(o), ds.navalHeading(o)) + ds.navalShipX(o)).toShort().toInt()
            val oBy = (collide.bowDy(ds.navalKind(o), ds.navalHeading(o)) + ds.navalShipY(o)).toShort().toInt()
            if (pointHitsShip(r, oBx, oBy)) {
                ds.w16(NAVAL_RAMMER, o)
            }
        }
    }

    /**
     * Step 6b (`ov5:CD96..CE7D`, `Q-NAVAL-04`): resolves ramming impact with unsigned-byte damage
     * underflow, unsigned parallel `ushr 1`, mod-256 hull subtraction, `rand(dmg)` crew loss, and
     * head-on (`angle in 6..10`) rammer damage. No bounce or cooldown; returns boarding bits.
     */
    fun ram(): Int {
        if (!touching()) return 0
        val r = ds.u16(NAVAL_RAMMER)
        val v = r xor 1
        val rawDiff = (ds.navalHeading(r) - ds.navalHeading(v)).toByte().toInt()
        val angle = if (rawDiff < 0) (-rawDiff) and 0xFF else rawDiff
        val idx = (ds.navalKind(r) + if (r == 1) 3 * ds.u8(NAVAL_DIFFICULTY) else 6) and 0xFF
        val n = rng.next(16)
        var dmg = (n + ds.u8(NAVAL_ROLL_WITH_FLAGSHIP + idx) * ds.navalOar(r) - 8) and 0xFF
        if (angle <= 2 || angle >= 14) {
            dmg = dmg ushr 1
        }
        ds.setNavalHull(v, (ds.navalHull(v) - dmg) and 0xFF)
        ds.setNavalCrew(v, subFloor(ds.navalCrew(v), rng.next(dmg), 0))
        var bits = ds.u8(NAVAL_BOARD_BITS + r)
        if (angle in 6..10) {
            ds.setNavalHull(r, (ds.navalHull(r) - dmg) and 0xFF)
            ds.setNavalCrew(r, subFloor(ds.navalCrew(r), rng.next(dmg), 0))
            bits = bits or ds.u8(NAVAL_BOARD_BITS + v)
        }
        return bits
    }

    /** `ov5:C846..C92A`: launches a fire-pot from side [i] when idle and cooldown `> 0x90`. */
    fun firePot(i: Int) {
        val slot = 8 * i + 5
        if (ds.navalPot(i) != 0 || ds.navalArrow(i) != 0) return
        if (timer.elapsed(slot) <= 0x90) return
        timer.mark(slot)
        ds.setNavalPot(i, 0xFF)
        ds.w8(NAVAL_PHEAD + i, ds.navalHeading(i))
        ds.w16(NAVAL_PX + 4 * i, ds.navalShipX(i))
        ds.w16(NAVAL_PY + 4 * i, ds.navalShipY(i))
        ds.w16(NAVAL_PXACC + 4 * i, ds.u16(NAVAL_ACC_INIT))
        ds.w16(NAVAL_PYACC + 4 * i, ds.u16(NAVAL_ACC_INIT + 2))
        ds.w8(NAVAL_POT_FRAME + i, 0)

        val other = i xor 1
        val d = abs16(ds.s8(NAVAL_HEADING + i) - ds.s8(NAVAL_HEADING + other))
        val div = ds.s8(NAVAL_POT_LEAD_DIV + d)
        var lead = if (div != 0) (ds.s16(NAVAL_DIST) / div).toShort().toInt() else 0
        if (ds.s8(NAVAL_SPEED + other) < 4) {
            lead = (lead / 2).toShort().toInt()
        }
        ds.w16(NAVAL_PRANGE + 2 * i, subFloor(ds.u16(NAVAL_DIST), lead, 0x5A))
    }

    /** `ov5:CC4D..CCDD`: moves fire-pot [i] by [steps] along `PHEAD[i]`. */
    private fun potMove(i: Int, steps: Int) {
        val h = ds.u8(NAVAL_PHEAD + i)
        accAdd(NAVAL_PXACC + 4 * i, NAVAL_PX + 4 * i, (sin(h) * steps).toShort().toInt())
        accAdd(NAVAL_PYACC + 4 * i, NAVAL_PY + 4 * i, (cos(h) * steps).toShort().toInt())
    }

    /** Step 7a (`ov5:CB11..CC4C`): advances fire-pot flight, splash frames `0x33..0x39`, or impact. */
    fun stepPot(i: Int) {
        val slot = 8 * i + 1
        if (ds.navalPot(i) == 0) return
        if (timer.elapsed(slot) <= 6) return

        if (ds.navalPot(i) == 1) {
            val f = (ds.s8(NAVAL_POT_FRAME + i) + 1).toByte().toInt()
            ds.w8(NAVAL_POT_FRAME + i, f)
            if (f > 0x39) {
                ds.setNavalPot(i, 0)
            }
            timer.mark(slot)
            return
        }

        ds.w8(NAVAL_POT_FRAME + i, ds.u8(NAVAL_POT_FRAME + i) xor 0x10)
        val r = (ds.s16(NAVAL_PRANGE + 2 * i) - 15).toShort().toInt()
        ds.w16(NAVAL_PRANGE + 2 * i, r)
        if (r > 0) {
            potMove(i, 15)
            val px = ds.s16(NAVAL_PX + 4 * i)
            val py = ds.s16(NAVAL_PY + 4 * i)
            if (px <= 0 || px >= 0x13F || py <= 0 || py >= 0xB9) {
                ds.setNavalPot(i, 0)
            }
            timer.mark(slot)
            return
        }

        val left = (r + 15) and 0xFFFF
        val target = i xor 1
        var hit = false
        var n = 0
        while (n < left) {
            potMove(i, 1)
            if (pointHitsShip(target, ds.s16(NAVAL_PX + 4 * i), ds.s16(NAVAL_PY + 4 * i))) {
                hit = true
                break
            }
            n++
        }
        if (hit) {
            val diff = ds.u8(NAVAL_DIFFICULTY)
            val dmgAddr = if (target == 0) NAVAL_POT_DMG_ENEMY else NAVAL_POT_DMG_ROME
            val dmg = ds.u8(dmgAddr + diff)
            ds.setNavalHull(target, (ds.navalHull(target) - dmg) and 0xFF)
            val sdmg = dmg.toByte().toInt()
            val crewLoss = rng.next((sdmg shl 1) and 0xFFFF)
            ds.setNavalCrew(target, subFloor(ds.navalCrew(target), crewLoss, 0))
            ds.setNavalBurning(target, (rng.next(0x32) + 10) and 0xFF)
            ds.setNavalPot(i, 0)
        } else {
            ds.setNavalPot(i, 1)
            ds.w8(NAVAL_POT_FRAME + i, 0x33)
        }
        timer.mark(slot)
    }

    /** Step 7b (`ov5:C92B..C9A2`): deterministic arrow volley launch (no `rand(8)`). */
    fun launchArrow(i: Int) {
        if (ds.navalArrow(i) != 0 || ds.navalPot(i) != 0) return
        if (ds.u16(NAVAL_DIST) >= 0x5A) return
        if (ds.navalCrew(i) == 0) return

        ds.setNavalArrow(i, 0xFF)
        ds.w8(NAVAL_AHEAD + i, ds.u8(NAVAL_BEAR8 + i))
        ds.w16(NAVAL_AX + 4 * i, ds.navalShipX(i))
        ds.w16(NAVAL_AY + 4 * i, ds.navalShipY(i))
        ds.w16(NAVAL_AXACC + 4 * i, ds.u16(NAVAL_ACC_INIT))
        ds.w16(NAVAL_AYACC + 4 * i, ds.u16(NAVAL_ACC_INIT + 2))
        ds.w16(NAVAL_ARANGE + 2 * i, subFloor(ds.u16(NAVAL_DIST), 10, 7))
    }

    /** Step 7c (`ov5:C9A3..CB10`): advances arrow volley on shared slot `8*i + 1` (`> 8`). */
    fun stepArrows(i: Int) {
        val slot = 8 * i + 1
        if (ds.navalArrow(i) == 0) return
        if (timer.elapsed(slot) <= 8) return

        if (ds.s16(NAVAL_ARANGE + 2 * i) <= 0) {
            ds.setNavalArrow(i, 0)
        } else {
            val rem = (ds.s16(NAVAL_ARANGE + 2 * i) - 6).toShort().toInt()
            ds.w16(NAVAL_ARANGE + 2 * i, rem)
            val h = ds.u8(NAVAL_AHEAD + i)
            accAdd(NAVAL_AXACC + 4 * i, NAVAL_AX + 4 * i, (sin(h) * 6).toShort().toInt())
            accAdd(NAVAL_AYACC + 4 * i, NAVAL_AY + 4 * i, (cos(h) * 6).toShort().toInt())
            if (rem <= 0) {
                val target = i xor 1
                if (hitArrow(target)) {
                    val diff = ds.u8(NAVAL_DIFFICULTY)
                    val oddsAddr = if (target == 0) NAVAL_ARROW_ODDS_ENEMY else NAVAL_ARROW_ODDS_ROME
                    val odds = ds.u8(oddsAddr + diff)
                    var kills = 0
                    repeat(10) {
                        if (rng.next(100) < odds) kills++
                    }
                    val crew = ds.navalCrew(target)
                    ds.setNavalCrew(target, if (crew > kills) crew - kills else 0)
                }
            }
            val ax = ds.s16(NAVAL_AX + 4 * i)
            val ay = ds.s16(NAVAL_AY + 4 * i)
            if (ax <= 0 || ax >= 0x13F || ay <= 0 || ay >= 0xB9) {
                ds.setNavalArrow(i, 0)
            }
        }
        timer.mark(slot)
    }

    /** Step 8 (`ov5:B2F4..B323`): periodic in-combat fleet roll on timer slot 8. */
    fun stepCombatFleetRoll() {
        if (timer.elapsed(8) > ds.u16(NAVAL_ROLLT)) {
            timer.mark(8)
            fleetRoll()
            ds.w16(NAVAL_ROLLT, ((rng.next(9) + 2) * 0x48) and 0xFFFF)
        }
    }

    // --------------------------------------------------------- Redraw-pass side effects (Step 9)

    /**
     * `ov5:CD4B..CD95` (invoked from `ov5:B96A` drawShip in order `rammer xor 1` then `rammer`):
     * decrements `BURN[i]`, decrements `HULL[i]` when `(b & 0xF) == 0`, and cycles `BURNF[i]` `0..2`.
     * No-op when `BURN[i] == 0`.
     */
    fun stepBurning(i: Int) {
        val cur = ds.navalBurning(i)
        if (cur == 0) return
        val b = (cur - 1) and 0xFF
        ds.setNavalBurning(i, b)
        if ((b and 0x0F) == 0) {
            ds.setNavalHull(i, (ds.navalHull(i) - 1) and 0xFF)
        }
        val f = ds.s8(NAVAL_BURN_FRAME + i) + 1
        ds.w8(NAVAL_BURN_FRAME + i, if (f >= 3) 0 else f)
    }

    /**
     * `ov5:BA7A..BB7D`: decrements `GRAPPLE_REQ[i]`, computes hook sprite & tip coordinates,
     * invokes optional [onDrawHook] callback (`BOMBS[spriteIndex]` at `(x, y)`), tests `D070`
     * against the opposite ship, and returns `DS:95D2[i]` on hit (`0` otherwise).
     */
    fun grapple(i: Int, onDrawHook: ((spriteIndex: Int, x: Int, y: Int) -> Unit)? = null): Int {
        var hit = false
        val req = ds.navalGrappleReq(i)
        if (req != 0) {
            ds.setNavalGrappleReq(i, (req - 1) and 0xFF)
            val h = ds.navalHeading(i)
            val idx = h + (ds.navalKind(i) shl 4)
            val rel = (h - ds.u8(NAVAL_BEAR8 + i)) and 0x0F
            var spr = 0xFF
            var dx = 0
            var dy = 0
            if (rel in 1..7) {
                spr = (ds.u8(NAVAL_HOOK_FRAME_1 + h) + 0x3A) and 0xFF
                dx = ds.s8(NAVAL_HOOK_X_1 + idx)
                dy = ds.s8(NAVAL_HOOK_Y_1 + idx)
            } else if (rel > 8) {
                spr = (ds.u8(NAVAL_HOOK_FRAME_2 + h) + 0x3A) and 0xFF
                dx = ds.s8(NAVAL_HOOK_X_2 + idx)
                dy = ds.s8(NAVAL_HOOK_Y_2 + idx)
            }
            if (spr != 0xFF) {
                val tx = (dx + ds.navalShipX(i)).toShort().toInt()
                val ty = (dy + ds.navalShipY(i)).toShort().toInt()
                onDrawHook?.invoke(spr, tx, ty)
                val f = (spr - 0x3A) and 0xFF
                val tipX = (ds.s8(NAVAL_HOOK_TIP_X + f) + tx).toShort().toInt()
                val tipY = (ds.s8(NAVAL_HOOK_TIP_Y + f) + ty).toShort().toInt()
                hit = pointHitsShip(i xor 1, tipX, tipY)
            } else {
                ds.setNavalGrappleReq(i, 0)
            }
        }
        return if (hit) ds.u8(NAVAL_BOARD_BITS + i) else 0
    }

    /** `ov5:C71B` pure DS side-effects: delegates to [clampHullsAndTickHud]. */
    fun clampHulls() = clampHullsAndTickHud(ds)

    /** `ov5:DC8E` pure DS side-effects: delegates to [updateShipCounts]. */
    fun updateCounts() = updateShipCounts(ds, player, ai)

    /**
     * Runs all redraw-pass DS side-effects (`ov5:B32C..B375`) without framebuffer drawing.
     * Callers using a live renderer should invoke [stepBurning], [grapple], [clampHulls], and
     * [updateCounts] directly in `ov5:B32C..B375` draw order instead.
     */
    fun stepRedrawEffects(boardBits: Int): Int {
        val rammer = ds.u16(NAVAL_RAMMER)
        stepBurning(rammer xor 1)
        stepBurning(rammer)
        val bits = boardBits or grapple(1) or grapple(0)
        clampHulls()
        updateCounts()
        return bits
    }

    /**
     * Executes one combat pass (`ov5:B248..B375`) in exact listing call order.
     *
     * Pass [runRedraw] `= false` when a live renderer handles the `elapsed(0) > 2` frame draw and
     * calls [stepBurning], [grapple], [clampHulls], and [updateCounts] interleaved with drawing.
     */
    fun stepPass(
        held: Int = ds.u8(HELD),
        key: Int = 0,
        edge: Int = 0,
        runRedraw: Boolean = true,
    ): NavalPassResult {
        // 1. Distance & bearing (ov5:B24F..B27C)
        updateDistAndBearing()
        // 2. Player input BEFORE aiThink (ov5:B27D, C366)
        val keyResult = readPlayerInput(held, key)
        // 3. AI decision (ov5:B283, B6A0)
        aiThink()
        // 4. Grouped per-ship: 1 (Rome) first, then 0 (enemy) (ov5:B286..B2AC)
        applyTurn(1)
        applyTurn(0)
        applyOars(1)
        applyOars(0)
        moveShip(1)
        moveShip(0)
        // 5. Arena edges (ov5:B2AD..B2B7)
        val nextEdge = if (edge == 0) checkEdges() else edge
        // 6. Rects, rammer, ram (ov5:B2B8..B2CC)
        shipRect(1)
        shipRect(0)
        pickRammer()
        var bits = ram()
        // 7. Projectiles: 1 then 0 (ov5:B2CD..B2F3)
        stepPot(1)
        stepPot(0)
        launchArrow(1)
        launchArrow(0)
        stepArrows(1)
        stepArrows(0)
        // 8. Periodic in-combat fleet roll (ov5:B2F4..B323)
        stepCombatFleetRoll()
        // 9. Redraw-pass side effects (ov5:B324..B375)
        var redrew = false
        if (runRedraw && timer.elapsed0() > 2) {
            timer.mark0()
            bits = stepRedrawEffects(bits)
            redrew = true
        }
        return NavalPassResult(
            keyResult = keyResult,
            edge = nextEdge,
            boardBits = bits,
            redrew = redrew,
        )
    }

    // --------------------------------------------------------- Fleet rolls

    /**
     * `ov5:DA50..DC8B`: runs one fleet resolution round (embarked forces, ship rolls, flagship
     * extra rolls, `DD2E` Roman losses, `DE51` enemy losses, total recomputation).
     * Returns `true` (`0xFFFF`) when either fleet is emptied (`SHIPS_PL == 0 || SHIPS_AI == 0`).
     */
    fun fleetRoll(): Boolean {
        val diff = ds.u8(NAVAL_DIFFICULTY)
        ds.w16(LOST_PL, 0)
        ds.w16(LOST_AI, 0)
        ds.w16(SHIPS_AI, 0)
        ds.w16(SHIPS_PL, 0)
        ds.w16(MEN_AI, 0)
        ds.w16(MEN_PL, 0)

        // Roman embarked legion rolls (ov5:DA6C..DAAD)
        val leg = gs.fleetLegion(player)
        if (leg != NONE) {
            val men = (gs.infantry(leg) + gs.cavalry(leg)) and 0xFFFF
            ds.w16(MEN_PL, men)
            var s = 0
            while (s < men) {
                if (rng.next(100) <= 5) {
                    ds.w16(LOST_AI, (ds.u16(LOST_AI) + 1) and 0xFFFF)
                }
                s += 500
            }
        }

        // Roman ship rolls across all 3 kinds (ov5:DAAE..DB17)
        for (t in 0 until SHIP_KINDS) {
            val n = gs.ships(player, t)
            ds.w16(SHIPS_PL, (ds.u16(SHIPS_PL) + n) and 0xFFFF)
            val pTable = if (ds.navalHull(1) != 0) NAVAL_ROLL_WITH_FLAGSHIP else NAVAL_ROLL_NO_FLAGSHIP
            val p = ds.u8(pTable + 3 * diff + t)
            repeat(n) {
                if (rng.next(100) <= p) {
                    ds.w16(LOST_AI, (ds.u16(LOST_AI) + 1) and 0xFFFF)
                }
            }
        }

        // Roman flagship extra rolls (ov5:DB18..DB52)
        if (ds.u16(SHIPS_PL) != 0) {
            val extra = ds.u8(NAVAL_FLAGSHIP_EXTRA_ROLLS + diff)
            repeat(extra) {
                val r = rng.next(100)
                val thresh = ds.navalHullSigned(1) / 4
                if (r <= thresh) {
                    ds.w16(LOST_AI, (ds.u16(LOST_AI) + 1) and 0xFFFF)
                }
            }
        }

        // Enemy embarked army rolls (ov5:DB53..DB94)
        val army = gs.fleetLegion(ai)
        if (army != NONE) {
            val men = (gs.armyCavalry(army) + gs.armyInfantry(army)) and 0xFFFF
            ds.w16(MEN_AI, men)
            var s = 0
            while (s < men) {
                if (rng.next(100) <= 5) {
                    ds.w16(LOST_PL, (ds.u16(LOST_PL) + 1) and 0xFFFF)
                }
                s += 500
            }
        }

        // Enemy ship rolls for enemy flagship kind only (ov5:DB95..DBE7)
        val aiKind = ds.navalKind(0)
        val aiShips = gs.ships(ai, aiKind)
        ds.w16(SHIPS_AI, aiShips)
        val aiPTable = if (ds.navalHull(0) != 0) NAVAL_ROLL_WITH_FLAGSHIP + 6 else NAVAL_ROLL_NO_FLAGSHIP + 6
        val aiP = ds.u8(aiPTable + aiKind)
        repeat(aiShips) {
            if (rng.next(100) <= aiP) {
                ds.w16(LOST_PL, (ds.u16(LOST_PL) + 1) and 0xFFFF)
            }
        }

        // Enemy flagship extra rolls (ov5:DBE8..DC12)
        if (ds.u16(SHIPS_AI) != 0) {
            repeat(4) {
                val r = rng.next(100)
                val thresh = ds.navalHullSigned(0) / 4
                if (r <= thresh) {
                    ds.w16(LOST_PL, (ds.u16(LOST_PL) + 1) and 0xFFFF)
                }
            }
        }

        // Apply losses (ov5:DC13..DC2E)
        if (ds.u16(SHIPS_PL) != 0) losePlayer()
        if (ds.u16(SHIPS_AI) != 0) loseEnemy()

        // Recompute totals across all 3 ship kinds (ov5:DC2F..DC8B)
        updateShipCounts(ds, player, ai)
        return ds.u16(SHIPS_PL) == 0 || ds.u16(SHIPS_AI) == 0
    }

    /** `ov5:DD2E..DE4F`: distributes `LOST_PL` across 3 ship kinds via 3-word remainders `DS:C3BE..C3C3`. */
    private fun losePlayer() {
        val shipsPl = ds.u16(SHIPS_PL)
        if (shipsPl == 0) return
        val leg = gs.fleetLegion(player)
        val lostPl = ds.u16(LOST_PL)
        var total = 0
        for (t in 0 until SHIP_KINDS) {
            var n = gs.ships(player, t)
            val v = (n * lostPl + ds.navalLossRem(t)) and 0xFFFF
            var q = v / shipsPl
            val r = v % shipsPl
            ds.setNavalLossRem(t, r)
            if (n >= q) {
                n -= q
            } else {
                q = n
                n = 0
            }
            gs.setShips(player, t, n)
            total = (total + q) and 0xFFFF
        }
        if (total == 0) return
        addU32(CAREER_SHIPS_LOST, total)
        val menPl = ds.u16(MEN_PL)
        if (menPl == 0) return

        var cav = gs.cavalry(leg)
        var inf = gs.infantry(leg)
        val men = (gs.menPerShip(player) * total) and 0xFFFF
        var lostCav = (((men * cav) and 0xFFFF) / menPl) ushr 2
        if (lostCav <= cav) {
            cav -= lostCav
        } else {
            lostCav = cav
            cav = 0
        }
        gs.setCavalry(leg, cav)

        var rest = (men - lostCav) and 0xFFFF
        if (rest <= inf) {
            inf -= rest
        } else {
            rest = inf
            inf = 0
        }
        gs.setInfantry(leg, inf)
        addU32(CAREER_ROMAN_LOST, (rest + lostCav) and 0xFFFF)
    }

    /** `ov5:DE51..DF79`: deducts `LOST_AI` from enemy flagship kind and embarked army. */
    private fun loseEnemy() {
        val army = gs.fleetLegion(ai)
        val aiKind = ds.navalKind(0)
        var n = gs.ships(ai, aiKind)
        var lost = ds.u16(LOST_AI)
        if (n >= lost) {
            n -= lost
        } else {
            lost = n
            n = 0
        }
        gs.setShips(ai, aiKind, n)
        if (lost == 0) return
        addU32(CAREER_SHIPS_SUNK, lost)
        val menAi = ds.u16(MEN_AI)
        if (menAi == 0) return

        var cav = gs.armyCavalry(army)
        var inf = gs.armyInfantry(army)
        var ele = gs.armyElephants(army)
        var men = (gs.menPerShip(ai) * lost) and 0xFFFF

        var lostEle = (((ele * men) and 0xFFFF) / menAi) ushr 3
        if (lostEle <= ele) {
            ele -= lostEle
        } else {
            lostEle = ele
            ele = 0
        }
        gs.setArmyElephants(army, ele)

        men = (men - lostEle) and 0xFFFF
        var lostCav = (((men * cav) and 0xFFFF) / menAi) ushr 2
        if (lostCav <= cav) {
            cav -= lostCav
        } else {
            lostCav = cav
            cav = 0
        }
        gs.setArmyCavalry(army, cav)

        men = (men - lostCav) and 0xFFFF
        if (men <= inf) {
            inf -= men
        } else {
            men = inf
            inf = 0
        }
        gs.setArmyInfantry(army, inf)
        addU32(CAREER_ENEMY_LOST, (men + lostEle + lostCav) and 0xFFFF)
    }
}

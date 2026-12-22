package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.CAREER_ENEMY_LOST
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_WON
import pl.pelotasplus.centurion.strategic.CAREER_ROMAN_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_SUNK
import pl.pelotasplus.centurion.strategic.EMPTY_TEXT
import pl.pelotasplus.centurion.strategic.FLEET_NAMES
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.PLACE_NAMES
import pl.pelotasplus.centurion.strategic.SHIP_KINDS
import pl.pelotasplus.centurion.strategic.disbandLegion
import pl.pelotasplus.centurion.strategic.strcpy

/** Inclusive 16-bit signed screen rectangle `(x1, y1, x2, y2)` used by wreck-turn and sinking geometry. */
data class NavalRect(val x1: Int, val y1: Int, val x2: Int, val y2: Int)

/** Diagnostic event emitted by `ov5:CD96` (`ram`) whenever a ramming impact resolves. */
data class NavalRamEvent(
    val rammer: Int,
    val oar: Int,
    val angle: Int,
    val rand16: Int,
    val dmg: Int,
    val hull0Before: Int,
    val hull1Before: Int,
    val hull0After: Int,
    val hull1After: Int,
    val crew0Before: Int,
    val crew1Before: Int,
    val crew0After: Int,
    val crew1After: Int,
    val bits: Int,
)

/** Live boarding state initialized by `ov5:BB86..BBD9`. */
data class BoardingState(
    val bits: Int,
    val midX: Int,
    val midY: Int,
    var count: Int = 20,
)

/** Result of one boarding animation/combat step (`ov5:BC06..BCA8`). */
data class BoardingStepResult(
    val smokeFrame: Int,
    val burnFrame1: Int?,
    val burnFrame0: Int?,
    val over: Boolean,
)

/** Result of answering the `"tides of battle"` prompt (`ov5:B3F0..B40B`). */
data class TidesResult(
    val end: Boolean,
    val edgeBits: Int,
)

/** Wreck-turn animation state (`ov5:D3F2..D60B`). */
sealed interface WreckTurnState {
    /** `bits == 3` (`ov5:D40F..D426`): renderer clears sea `(0, 0)-(319, 0xB9)` and returns immediately. */
    data object BothSunk : WreckTurnState

    /** Single-ship wreck turn (`bits == 1` or `2`): rotates [wreck] toward heading `4` while nudging [surv]. */
    data class Turning(
        val wreck: Int,
        val surv: Int,
        val wreckRect: NavalRect,
        var survRect: NavalRect,
        val step: Int,
        val smokeX: Int,
        val smokeY: Int,
        var done: Boolean = false,
    ) : WreckTurnState
}

/** Result of one wreck-turn animation step (`ov5:D507..D5CE`). */
data class WreckTurnStepResult(
    val smokeFrame: Int,
    val survBurnFrame: Int?,
    val wreckBurnFrame: Int?,
    val done: Boolean,
)

/** Draw/erase coordinates returned by `ov5:D89B` (`stepShark`). */
data class SharkDrawInfo(
    val oldX: Int,
    val newX: Int,
    val y: Int,
    val frameDrawn: Int,
)

/** Sinking animation state (`ov5:D60C..D893`, faithful `Q-NAVAL-06`). */
data class SinkingState(
    val bits: Int,
    val romeRect: NavalRect,
    val enemyRect: NavalRect,
    val sinksRome: Boolean,
    val sinksEnemy: Boolean,
    val romeFrameCount: Int,
    val enemyFrameCount: Int,
    var frame: Int = 0,
    var romeDone: Boolean = false,
    var enemyDone: Boolean = false,
) {
    val done: Boolean get() = romeDone && enemyDone
}

/** Result of one sinking animation step (`ov5:D7A5..D85F`). */
data class SinkingStepResult(
    val frame: Int,
    val drawRomeFrame: Int?,
    val drawEnemyFrame: Int?,
    val shark0: SharkDrawInfo?,
    val shark1: SharkDrawInfo?,
    val done: Boolean,
)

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

/** Post-pass branch decision (`ov5:B376..B418`). */
sealed interface PassDecision {
    /** Continue the combat pass loop (`ov5:B414`). */
    data class Continue(val edge: Int) : PassDecision

    /** Enter boarding (`ov5:B388..B39A`) with non-zero [boardBits], then exit loop. */
    data class Board(val boardBits: Int, val edge: Int) : PassDecision

    /** Prompt `"tides of battle"` (`ov5:B3B4..B40B`); caller passes answer to [NavalSim.applyTidesChoice]. */
    data class Tides(val edge: Int) : PassDecision

    /** Exit the combat pass loop (`ov5:B37B`, `B382`, `B3A8..B3B1`, `B417`) with resulting [edge]. */
    data class End(val edge: Int) : PassDecision
}

/**
 * Shared empty-fleet writeback (`ov5:B4C6..B55A`, `B618`) used by both [NavalSim.resolveOutcome]
 * and the `Q-NAVAL-05` zero-ship entry short-circuit (which runs before `NavalAssets` are loaded).
 */
internal fun resolveZeroShipOutcome(ds: DsImage, player: Int, ai: Int): Int {
    val gs = GameState(ds)
    val playerTotal = (0 until SHIP_KINDS).sumOf { gs.ships(player, it) } and 0xFFFF
    val aiTotal = (0 until SHIP_KINDS).sumOf { gs.ships(ai, it) } and 0xFFFF
    val emptyRome = playerTotal == 0
    val emptyAi = aiTotal == 0

    val outcome = if (!emptyRome && !emptyAi) {
        4
    } else {
        var r = 0
        if (emptyRome) {
            gs.setFleetStatus(player, NONE)
            val leg = gs.fleetLegion(player)
            if (leg != NONE) {
                gs.disbandLegion(leg)
            }
            r = 1
        }
        if (emptyAi) {
            gs.setFleetStatus(ai, NONE)
            val army = gs.fleetLegion(ai)
            if (army != NONE) {
                gs.clearArmy(army)
            }
            r = r or 2
        }
        r
    }

    if (outcome == 2) {
        ds.w16(CAREER_FLEET_WON, (ds.u16(CAREER_FLEET_WON) + 1) and 0xFFFF)
    }
    return outcome
}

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
    val oarBounds: List<List<HullBounds>> = emptyList(),
    val onRam: ((NavalRamEvent) -> Unit)? = null,
) {
    init {
        require(arrowBounds.size == CollideTable.HEADINGS) {
            "arrowBounds must have ${CollideTable.HEADINGS} entries (one per heading), got ${arrowBounds.size}"
        }
    }

    private val gs = GameState(ds)

    /** Active boarding state set by [initBoarding], stepped by [boardingStep]. */
    var boardingState: BoardingState? = null
        private set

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
        // Call onPlaySong before writing DS:3EEE so GameMachine.playSong does not dedup the new song away.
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
        val beforeHull0 = ds.navalHull(0)
        val beforeHull1 = ds.navalHull(1)
        val beforeCrew0 = ds.navalCrew(0)
        val beforeCrew1 = ds.navalCrew(1)
        ds.setNavalHull(v, (ds.navalHull(v) - dmg) and 0xFF)
        ds.setNavalCrew(v, subFloor(ds.navalCrew(v), rng.next(dmg), 0))
        var bits = ds.u8(NAVAL_BOARD_BITS + r)
        if (angle in 6..10) {
            ds.setNavalHull(r, (ds.navalHull(r) - dmg) and 0xFF)
            ds.setNavalCrew(r, subFloor(ds.navalCrew(r), rng.next(dmg), 0))
            bits = bits or ds.u8(NAVAL_BOARD_BITS + v)
        }
        onRam?.invoke(
            NavalRamEvent(
                rammer = r,
                oar = ds.navalOar(r),
                angle = angle,
                rand16 = n,
                dmg = dmg,
                hull0Before = beforeHull0,
                hull1Before = beforeHull1,
                hull0After = ds.navalHull(0),
                hull1After = ds.navalHull(1),
                crew0Before = beforeCrew0,
                crew1Before = beforeCrew1,
                crew0After = ds.navalCrew(0),
                crew1After = ds.navalCrew(1),
                bits = bits,
            ),
        )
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
     * `ov5:B958..B960`, `ov5:CD4B..CD95` (invoked from `drawShip`):
     * returns `null` when `BURN[i] == 0` (no fire drawn). Otherwise decrements `BURN[i]`,
     * decrements `HULL[i]` when `(b & 0xF) == 0`, cycles `BURNF[i]` `0..2`, and returns
     * the drawn fire sprite frame `0..2` (`BOMBS[0x30 + frame]`).
     */
    fun stepBurning(i: Int): Int? {
        val cur = ds.navalBurning(i)
        if (cur == 0) return null
        val b = (cur - 1) and 0xFF
        ds.setNavalBurning(i, b)
        if ((b and 0x0F) == 0) {
            ds.setNavalHull(i, (ds.navalHull(i) - 1) and 0xFF)
        }
        val f = ds.s8(NAVAL_BURN_FRAME + i) + 1
        val frame = if (f >= 3) 0 else f
        ds.w8(NAVAL_BURN_FRAME + i, frame)
        return frame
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

    /**
     * `ov5:B376..B418`: decides what follows a combat pass given [keyResult] (`[bp-2]`),
     * [edge] (`[bp-8]`), and [boardBits] (`SI` after ram and redraw grapples).
     */
    fun classifyPassEnd(keyResult: Int, edge: Int, boardBits: Int): PassDecision {
        if (ds.navalHull(1) != 0 && ds.navalHull(0) != 0) {
            if (boardBits != 0) return PassDecision.Board(boardBits = boardBits, edge = edge)
            if (keyResult != 0) return PassDecision.End(edge = keyResult)
            if ((edge and 4) != 0) return PassDecision.Tides(edge = edge)
            if ((edge and 8) != 0) return PassDecision.End(edge = edge)
            return PassDecision.Continue(edge = edge)
        }
        return PassDecision.End(edge = edge)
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

    // --------------------------------------------------------- Boarding (ov5:BB7E..BD86)

    /** Exact x86 16-bit `cwd; sub ax, dx; sar ax, 1` (signed division by 2 truncated toward zero). */
    private fun truncDiv2(v: Int): Int {
        val s = v.toShort().toInt()
        val dx = if (s < 0) -1 else 0
        return ((s - dx).toShort().toInt() shr 1).toShort().toInt()
    }

    /** `ov5:BD41..BD86`: rolls boarding kills for [side] with unsigned byte [rate]. */
    private fun boardingKills(side: Int, rate: Int): Int {
        val uRate = rate and 0xFF
        val crew = ds.navalCrew(side)
        var kills = 0
        repeat(crew) {
            if (rng.next(100) < uRate && rng.next(100) < 25) {
                kills++
            }
        }
        return kills
    }

    /**
     * `ov5:BB86..BBD9`: initializes boarding combat (`count = 20`, `HUDMSG = 0`, `+10` rate bonuses,
     * `OAR_FRAME[0..1] = 6`, `ROLLT = 0x48`, and truncated-toward-zero smoke midpoint).
     */
    fun initBoarding(bits: Int): BoardingState {
        ds.w8(NAVAL_HUDMSG, 0)
        if ((bits and 2) != 0) {
            ds.setNavalRate(0, (ds.u8(NAVAL_RATE) + 10) and 0xFF)
        }
        if ((bits and 1) != 0) {
            ds.setNavalRate(1, (ds.u8(NAVAL_RATE + 1) + 10) and 0xFF)
        }
        ds.setNavalOarFrame(0, 6)
        ds.setNavalOarFrame(1, 6)
        ds.w16(NAVAL_ROLLT, 0x48)
        val midX = truncDiv2((ds.navalShipX(1) + ds.navalShipX(0)).toShort().toInt())
        val midY = truncDiv2((ds.navalShipY(1) + ds.navalShipY(0)).toShort().toInt())
        return BoardingState(bits = bits, midX = midX, midY = midY, count = 20).also {
            boardingState = it
        }
    }

    /** `ov5:BBDC..BBF0`: true when boarding has finished (`(crew[0] == 0 || crew[1] == 0) && count == 0`). */
    fun isBoardingOver(): Boolean {
        val st = boardingState ?: return true
        return (ds.navalCrew(0) == 0 || ds.navalCrew(1) == 0) && st.count == 0
    }

    /**
     * `ov5:BCA9..BCD9`: zeroes hull(s) with zero crew and updates `DS:96D2` outcome pointer.
     * Call after the `while (!isBoardingOver())` loop exits (after rendering the final boarding frame's
     * HUD bar from `ov5:BCA0..BCA3`). Idempotent.
     */
    fun finishBoarding() {
        if (ds.navalCrew(0) == 0) {
            ds.setNavalHull(0, 0)
            ds.w16(NAVAL_BOARD_TEXTS + 14, ds.u16(NAVAL_BOARD_TEXTS + 6))
        }
        if (ds.navalCrew(1) == 0) {
            ds.setNavalHull(1, 0)
            val ptr = if (ds.navalHull(0) == 0) {
                ds.u16(NAVAL_BOARD_TEXTS + 8)
            } else {
                ds.u16(NAVAL_BOARD_TEXTS + 4)
            }
            ds.w16(NAVAL_BOARD_TEXTS + 14, ptr)
        }
    }

    /**
     * `ov5:BC06..BCA8`: executes one boarding step after the caller's `elapsed(2) > 8` / `mark(2)` gate.
     * Leaves loser hull intact so the caller can render the final frame's HUD (`ov5:BCA0..BCA3`) before
     * calling [finishBoarding] (`ov5:BCA9..BCD9`).
     */
    fun boardingStep(): BoardingStepResult {
        val st = requireNotNull(boardingState) { "Call initBoarding() before boardingStep()" }
        if (st.count > 0) {
            st.count--
        }
        if (timer.elapsed(8) > ds.u16(NAVAL_ROLLT)) {
            timer.mark(8)
            ds.w16(NAVAL_ROLLT, rng.next(0x6C))
            val byEnemy = boardingKills(side = 0, rate = ds.u8(NAVAL_RATE))
            val byRome = boardingKills(side = 1, rate = ds.u8(NAVAL_RATE + 1))
            ds.setNavalCrew(1, subFloor(ds.navalCrew(1), byEnemy, 0))
            ds.setNavalCrew(0, subFloor(ds.navalCrew(0), byRome, 0))
        }
        // ov5:BC77..BC81 drawShip(1), drawShip(0) -> stepBurning(1), stepBurning(0)
        val burnFrame1 = stepBurning(1)
        val burnFrame0 = stepBurning(0)
        val smokeFrame = rng.next(3)
        clampHulls()
        return BoardingStepResult(
            smokeFrame = smokeFrame,
            burnFrame1 = burnFrame1,
            burnFrame0 = burnFrame0,
            over = isBoardingOver(),
        )
    }

    /**
     * `ov5:BCA9..BD38`: selects attacker intro (`DS:96C4`/`96C6` -> `96CE`) and outcome (`96C8`/`96CA`/`96CC`
     * -> `96D2`), concatenates `[96CE] + [96D0] + [96D2]` into `DS:AC60` ([MESSAGE]), and returns the string.
     */
    fun buildBoardingResultText(bits: Int): String {
        finishBoarding()
        val introPtr = if ((bits and 2) != 0) ds.u16(NAVAL_BOARD_TEXTS) else ds.u16(NAVAL_BOARD_TEXTS + 2)
        ds.w16(NAVAL_BOARD_TEXTS + 10, introPtr)
        val text = ds.cstr(ds.u16(NAVAL_BOARD_TEXTS + 10)) +
            ds.cstr(ds.u16(NAVAL_BOARD_TEXTS + 12)) +
            ds.cstr(ds.u16(NAVAL_BOARD_TEXTS + 14))
        ds.strcpy(MESSAGE, text)
        return text
    }

    // --------------------------------------------------------- Tides (ov5:B3B4..B40B)

    /**
     * `ov5:B3F0..B40B`: applies the Yes/No answer to the `"tides of battle"` prompt.
     * - `reengage == true`: clears `edgeBits`, runs `resetRound(ds)` (`ov5:BE0F`) and `ov5:BEAE` DS side-effects.
     * - `reengage == false`: sets `end = true` while preserving [edgeBits] (`edge == 12` skips `B493`, `Q-NAVAL-08`).
     */
    fun applyTidesChoice(reengage: Boolean, edgeBits: Int): TidesResult {
        if (!reengage) {
            return TidesResult(end = true, edgeBits = edgeBits)
        }
        resetRound(ds)
        timer.markAll()
        clampHulls()
        updateCounts()
        stepBurning(1)
        stepBurning(0)
        return TidesResult(end = false, edgeBits = 0)
    }

    // --------------------------------------------------------- Flagship return (ov5:B422..B479)

    /**
     * `ov5:B422..B479`: classifies sunk flagships (`bits`: bit 0 Rome, bit 1 enemy), increments
     * `CAREER_SHIPS_LOST` / `CAREER_SHIPS_SUNK` or returns surviving flagships to their fleets,
     * clears `HUDMSG = 0`, calls [clampHulls], and returns `bits`.
     */
    fun finishDuelShips(): Int {
        var bits = 0
        if (ds.navalHull(1) == 0) {
            bits = 1
            addU32(CAREER_SHIPS_LOST, 1)
        }
        if (ds.navalHull(0) == 0) {
            bits = bits or 2
            addU32(CAREER_SHIPS_SUNK, 1)
        }
        if ((bits and 1) == 0) {
            val k1 = ds.navalKind(1)
            gs.setShips(player, k1, (gs.ships(player, k1) + 1) and 0xFFFF)
        }
        if ((bits and 2) == 0) {
            val k0 = ds.navalKind(0)
            gs.setShips(ai, k0, (gs.ships(ai, k0) + 1) and 0xFFFF)
        }
        ds.w8(NAVAL_HUDMSG, 0)
        clampHulls()
        return bits
    }

    // --------------------------------------------------------- Wreck turns (ov5:D3F2..D60B)

    /** `ov5:D919..D979`: wreck bounding box from `DS:9932[kind]` translated by ship pos with `y2 <= 0xB9`. */
    fun wreckRect(side: Int): NavalRect {
        val base = NAVAL_WRECK_RECTS + 8 * ds.navalKind(side)
        val x = ds.navalShipX(side)
        val y = ds.navalShipY(side)
        val x1 = (ds.s16(base) + x).toShort().toInt()
        val y1 = (ds.s16(base + 2) + y).toShort().toInt()
        val x2 = (ds.s16(base + 4) + x).toShort().toInt()
        val rawY2 = (ds.s16(base + 6) + y).toShort().toInt()
        val y2 = if (rawY2 > 0xB9) 0xB9 else rawY2
        return NavalRect(x1, y1, x2, y2)
    }

    private fun spriteRect(b: HullBounds, x: Int, y: Int): NavalRect {
        val x0 = (x - b.hotspotX).toShort().toInt()
        val y0 = (y - b.hotspotY).toShort().toInt()
        return NavalRect(
            x1 = x0,
            y1 = y0,
            x2 = (x0 + b.width).toShort().toInt(),
            y2 = (y0 + b.height).toShort().toInt(),
        )
    }

    /** `ov5:D97C..DA4C`: union of hull sprite rect and resting oar sprite rect (frame 6) for [side]. */
    fun shipAndOarsRect(side: Int): NavalRect {
        require(oarBounds.size >= 2 && oarBounds[0].size >= 56 && oarBounds[1].size >= 56) {
            "oarBounds must provide 2 sheets of 56 entries for shipAndOarsRect (ov5:D97C)"
        }
        val h = ds.navalHeading(side)
        val x = ds.navalShipX(side)
        val y = ds.navalShipY(side)
        val hull = spriteRect(hullBounds[ds.navalKind(side)][h], x, y)
        val base = ds.s8(NAVAL_OAR_BASE_BY_HEADING + h)
        val oar = if (h < 8) {
            oarBounds[0][base + 6]
        } else {
            oarBounds[1][base + 6 - 56]
        }
        val oarRect = spriteRect(oar, x, y)
        return NavalRect(
            x1 = minOf(hull.x1, oarRect.x1),
            y1 = minOf(hull.y1, oarRect.y1),
            x2 = maxOf(hull.x2, oarRect.x2),
            y2 = maxOf(hull.y2, oarRect.y2),
        )
    }

    private fun rectsMeet(a: NavalRect, b: NavalRect): Boolean =
        rectMeet(a.x1, a.y1, a.x2, a.y2, b.x1, b.y1, b.x2, b.y2)

    /**
     * `ov5:D3F2..D4FE`: prepares wreck-turn animation.
     * Returns `null` when `bits == 0`, [WreckTurnState.BothSunk] when `bits == 3`, or
     * [WreckTurnState.Turning] when a single ship sank (`bits == 1` or `2`).
     */
    fun initWreckTurn(bits: Int): WreckTurnState? {
        if (bits == 0) return null
        if (bits == 3) return WreckTurnState.BothSunk
        val wreck = if ((bits and 1) != 0) 1 else 0
        val surv = wreck xor 1
        val wr = wreckRect(wreck)
        ds.setNavalOarFrame(surv, 6)
        ds.setNavalOarFrame(wreck, 3)
        val sr = shipAndOarsRect(surv)
        val h = ds.s8(NAVAL_HEADING + wreck)
        val step = if (h in 5..11) -1 else 1
        var smokeX = ds.navalShipX(wreck)
        var smokeY = ds.navalShipY(wreck)
        if (rectsMeet(sr, wr)) {
            smokeX = truncDiv2((smokeX + ds.navalShipX(surv)).toShort().toInt())
            smokeY = truncDiv2((smokeY + ds.navalShipY(surv)).toShort().toInt())
        }
        return WreckTurnState.Turning(
            wreck = wreck,
            surv = surv,
            wreckRect = wr,
            survRect = sr,
            step = step,
            smokeX = smokeX,
            smokeY = smokeY,
        )
    }

    /** `ov5:D507..D5CE`: runs one frame of the single-ship wreck-turn loop. */
    fun stepWreckTurn(state: WreckTurnState.Turning): WreckTurnStepResult {
        timer.mark0()
        val over = rectsMeet(state.survRect, state.wreckRect)
        if (over) {
            val hs = ds.navalHeading(state.surv)
            ds.setNavalShipX(state.surv, (ds.navalShipX(state.surv) + ds.s8(NAVAL_NUDGE_X + hs)).toShort().toInt())
            ds.setNavalShipY(state.surv, (ds.navalShipY(state.surv) + ds.s8(NAVAL_NUDGE_Y + hs)).toShort().toInt())
            var f = ds.s8(NAVAL_OAR_FRAME + state.surv) - 1
            if (f < 0) f = 6
            if (f == 5) f = 3
            ds.setNavalOarFrame(state.surv, f)
            state.survRect = shipAndOarsRect(state.surv)
        }
        if (ds.navalHeading(state.wreck) == 4) {
            if (!over) {
                state.done = true
            }
        } else {
            ds.setNavalHeading(state.wreck, (ds.navalHeading(state.wreck) + state.step) and 0x0F)
        }
        // ov5:D5A6..D5AF drawShip(surv), drawShip(wreck)
        val survBurnFrame = stepBurning(state.surv)
        val wreckBurnFrame = stepBurning(state.wreck)
        val smokeFrame = rng.next(3)
        return WreckTurnStepResult(
            smokeFrame = smokeFrame,
            survBurnFrame = survBurnFrame,
            wreckBurnFrame = wreckBurnFrame,
            done = state.done,
        )
    }

    /**
     * `ov5:D5DE..D604`: finalizes wreck turn (`OAR_FRAME[wreck] = 6` and final `drawShip(surv)`),
     * returning the drawn survivor fire frame `0..2`, or `null` if not burning.
     */
    fun finishWreckTurn(state: WreckTurnState.Turning): Int? {
        ds.setNavalOarFrame(state.wreck, 6)
        return stepBurning(state.surv)
    }

    // --------------------------------------------------------- Sinking & sharks (ov5:D60C..D916)

    /**
     * `ov5:D60C..D735` (`Q-NAVAL-06`): initializes sinking state and shark coordinates/frames.
     * Faithfully reproduces `ov5:D6DD..D6E3`: when `bits == 3 && kind[0] == kind[1]`, enemy still sinks
     * using the shared sprite sheet but writing `DS:AACA/AACE/AAC7` is SKIPPED.
     */
    fun initSinking(bits: Int): SinkingState {
        val empty = NavalRect(0, 0, 0, 0)
        if (bits == 0) {
            return SinkingState(
                bits = 0,
                romeRect = empty,
                enemyRect = empty,
                sinksRome = false,
                sinksEnemy = false,
                romeFrameCount = 0,
                enemyFrameCount = 0,
                romeDone = true,
                enemyDone = true,
            )
        }
        val romeRect = wreckRect(1)
        val enemyRect = wreckRect(0)
        var sinksRome = false
        var sinksEnemy = false
        var romeFrames = 0
        var enemyFrames = 0

        if ((bits and 1) != 0) {
            sinksRome = true
            romeFrames = ds.u16(NAVAL_SINK_FRAMES + 2 * ds.navalKind(1))
            ds.w16(SHARK_X, romeRect.x1)
            val y = (romeRect.y2 + 4).toShort().toInt()
            ds.w16(SHARK_Y, if (y < 0xB9) y else (romeRect.y1 - 2).toShort().toInt())
            ds.w8(SHARK_FRAME, 0)
        }
        if ((bits and 2) != 0) {
            sinksEnemy = true
            enemyFrames = ds.u16(NAVAL_SINK_FRAMES + 2 * ds.navalKind(0))
            // Q-NAVAL-06 (ov5:D6CE..D6E3): when Rome also sank with the same ship kind, skip enemy shark init.
            if (!(sinksRome && ds.navalKind(0) == ds.navalKind(1))) {
                ds.w16(SHARK_X + 2, enemyRect.x1)
                val y = (enemyRect.y2 + 4).toShort().toInt()
                ds.w16(SHARK_Y + 2, if (y < 0xB9) y else (enemyRect.y1 - 2).toShort().toInt())
                ds.w8(SHARK_FRAME + 1, 1)
            }
        }
        return SinkingState(
            bits = bits,
            romeRect = romeRect,
            enemyRect = enemyRect,
            sinksRome = sinksRome,
            sinksEnemy = sinksEnemy,
            romeFrameCount = romeFrames,
            enemyFrameCount = enemyFrames,
        )
    }

    /**
     * `ov5:D89B..D916`: advances shark [side] (`0` = Rome's shark `AAC6/AAC8/AACC`, `1` = enemy's shark
     * `AAC7/AACA/AACE`). At frame `5`, calls `rng.next(10)`: if non-zero resets frame to `2`, if zero
     * leaves frame at `5` (`ov5:D8FC jz 0D911h`); at frame `8` wraps to `0`.
     */
    fun stepShark(side: Int): SharkDrawInfo {
        val oldX = ds.s16(SHARK_X + 2 * side)
        val y = ds.s16(SHARK_Y + 2 * side)
        val frameDrawn = ds.u8(SHARK_FRAME + side)
        val newX = (oldX + 1).toShort().toInt()
        ds.w16(SHARK_X + 2 * side, newX)
        val nextFrame = (frameDrawn + 1) and 0xFF
        ds.w8(SHARK_FRAME + side, nextFrame)
        if (nextFrame == 5) {
            if (rng.next(10) != 0) {
                ds.w8(SHARK_FRAME + side, 2)
            }
        } else if (nextFrame == 8) {
            ds.w8(SHARK_FRAME + side, 0)
        }
        return SharkDrawInfo(oldX = oldX, newX = newX, y = y, frameDrawn = frameDrawn)
    }

    /** `ov5:D7A5..D85F`: advances one sinking & shark animation step. */
    fun stepSinking(state: SinkingState): SinkingStepResult {
        timer.mark0()
        val curFrame = state.frame
        var drawRome: Int? = null
        var drawEnemy: Int? = null
        var shark0: SharkDrawInfo? = null
        var shark1: SharkDrawInfo? = null

        if (state.sinksRome) {
            if (!inRect(
                    state.enemyRect.x1, state.enemyRect.y1, state.enemyRect.x2, state.enemyRect.y2,
                    ds.s16(SHARK_X), ds.s16(SHARK_Y),
                )
            ) {
                shark0 = stepShark(0)
            }
            if (curFrame < state.romeFrameCount) {
                drawRome = curFrame
            } else {
                state.romeDone = true
            }
        } else {
            state.romeDone = true
        }

        if (state.sinksEnemy) {
            if (!inRect(
                    state.romeRect.x1, state.romeRect.y1, state.romeRect.x2, state.romeRect.y2,
                    ds.s16(SHARK_X + 2), ds.s16(SHARK_Y + 2),
                )
            ) {
                shark1 = stepShark(1)
            }
            if (curFrame < state.enemyFrameCount) {
                drawEnemy = curFrame
            } else {
                state.enemyDone = true
            }
        } else {
            state.enemyDone = true
        }

        state.frame = curFrame + 1
        return SinkingStepResult(
            frame = curFrame,
            drawRomeFrame = drawRome,
            drawEnemyFrame = drawEnemy,
            shark0 = shark0,
            shark1 = shark1,
            done = state.done,
        )
    }

    // --------------------------------------------------------- Outcome writeback & result text (ov5:B493..B695)

    /** `ov5:B493..B49D` (`Q-NAVAL-08`): zeroes enemy hull iff `edgeBits == 8` (never on `edgeBits == 12`). */
    fun applyEnemyFlight(edgeBits: Int) {
        if (edgeBits == 8) {
            ds.setNavalHull(0, 0)
        }
    }

    /** `ov5:B49E..B4AA`: true iff either flagship hull is zero, entering the `B4AC` do..while fleet-roll loop. */
    fun shouldRunPostDuelFleetRolls(): Boolean = ds.navalHull(1) == 0 || ds.navalHull(0) == 0

    /**
     * `ov5:B55B..B695` (pure text assembly, without mutating `CAREER_FLEET_WON`): populates `DS:934A..9359`
     * template pointers, builds the result message into `DS:AC60` ([MESSAGE]), and returns the string.
     */
    fun buildResultText(duelBits: Int, edgeBits: Int, outcome: Int): String {
        ds.w16(NAVAL_RESULT_PTRS + 0, ds.u16(FLEET_NAMES + 2 * player))
        ds.w16(NAVAL_RESULT_PTRS + 4, ds.u16(FLEET_NAMES + 2 * ai))
        ds.w16(NAVAL_RESULT_PTRS + 8, ds.u16(PLACE_NAMES + 2 * gs.fleetLoc(ai)))

        var flagPtr = when (duelBits) {
            0 -> EMPTY_TEXT
            1 -> NAVAL_RESULT_FLAG_ROME_SUNK
            2 -> NAVAL_RESULT_FLAG_ENEMY_SUNK
            3 -> NAVAL_RESULT_FLAG_BOTH_SUNK
            else -> ds.u16(NAVAL_RESULT_PTRS + 12)
        }
        if (edgeBits == 8) {
            flagPtr = NAVAL_RESULT_FLAG_ENEMY_FLED
        }
        ds.w16(NAVAL_RESULT_PTRS + 12, flagPtr)

        val fleetPtr = when (outcome) {
            1 -> if (edgeBits == 8) {
                NAVAL_RESULT_FLEET_LOST_ENEMY_FLED
            } else if ((duelBits and 1) != 0) {
                NAVAL_RESULT_FLEET_LOST_FLAG_SUNK
            } else {
                NAVAL_RESULT_FLEET_LOST_FLAG_OK
            }
            2 -> if (edgeBits == 8) {
                NAVAL_RESULT_FLEET_WON_ENEMY_FLED
            } else if ((duelBits and 1) != 0) {
                NAVAL_RESULT_FLEET_WON_FLAG_SUNK
            } else {
                NAVAL_RESULT_FLEET_WON_FLAG_OK
            }
            3 -> NAVAL_RESULT_FLEET_BOTH_LOST
            4 -> NAVAL_RESULT_FLEET_RETREAT
            else -> ds.u16(NAVAL_RESULT_PTRS + 14)
        }
        ds.w16(NAVAL_RESULT_PTRS + 14, fleetPtr)

        val sb = StringBuilder()
        for (i in 0 until 8) {
            sb.append(ds.cstr(ds.u16(NAVAL_RESULT_PTRS + 2 * i)))
        }
        val text = sb.toString()
        ds.strcpy(MESSAGE, text)
        return text
    }

    /**
     * `ov5:B493..B59C` & `ov5:B618`: writes back empty-fleet statuses, disbands a riding Roman legion
     * (`017f:4816`), clears any riding enemy army (`ov5:B542..B554`), increments `CAREER_FLEET_WON` iff
     * `outcome == 2` (NOT `3`), and (when `!shortCircuitZeroShip`) builds the result text into `DS:AC60`.
     */
    fun resolveOutcome(
        duelBits: Int,
        edgeBits: Int,
        shortCircuitZeroShip: Boolean = false,
    ): Int {
        if (!shortCircuitZeroShip) {
            applyEnemyFlight(edgeBits)
        }
        val outcome = resolveZeroShipOutcome(ds, player, ai)
        if (!shortCircuitZeroShip) {
            buildResultText(duelBits = duelBits, edgeBits = edgeBits, outcome = outcome)
        }
        return outcome
    }
}

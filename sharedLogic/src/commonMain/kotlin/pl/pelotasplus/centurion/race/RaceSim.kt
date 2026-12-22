package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.PcKeyboard
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.CAREER_BETS
import pl.pelotasplus.centurion.strategic.CAREER_RACES_WON
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.SCREEN_CLIP
import pl.pelotasplus.centurion.strategic.addCapped
import pl.pelotasplus.centurion.strategic.addPrestige
import pl.pelotasplus.centurion.strategic.s8
import pl.pelotasplus.centurion.strategic.subFloored
import kotlin.math.abs

/** A dust dot as `ov4:DE64` gets it: signed row, 16-bit pattern. */
data class DustDrawDot(val x: Int, val y: Int, val pattern: Int)

/** Sprite [spriteIndex] of the `RACE` sheet, in drawing order. */
data class TreeDrawSprite(val spriteIndex: Int, val x: Int, val y: Int)

/**
 * What `ov4:B190` drew this frame, from before it stepped. [finishLineTriggered]: the leader is on the last lap, and
 * the line appears on the overview (`B2D3..B2FB`). [medicsSeq], when set, is the medics' ending: they play before this
 * frame is shown, over [dust] and [sprites] in the back buffer, and what is then shown is their last picture.
 */
data class TrackFrameResult(
    val dust: List<DustDrawDot>,
    val finishLineTriggered: Boolean,
    val sprites: List<TreeDrawSprite>,
    val medicsSeq: Int? = null,
)

/** Locals of `ov4:D738`. Nothing but [RaceSim] moves them. */
class MedicsState internal constructor(
    internal val seq: Int,
    internal val horsesX: Int,
    internal var horsesY: Int,
    internal val driverX: Int,
    internal val driverY: Int,
    internal val horsesStep: Int,
    internal val walkFrames: Int,
    internal var medicsX: Int,
    internal var medicsY: Int,
) {
    /** 1 the medics run in, 2 they load the driver, 3 they leave: with the driver in ending 1, without in ending 0. */
    var phase = 1
        internal set
    internal var step = 0

    /** No frame is left. */
    var done = false
        internal set
}

/** One medics frame, drawn in this order; [medSprites] are (`MED` sprite, x, y). */
data class MedicsFrameSnapshot(
    val phase: Int,
    val dust: List<DustDrawDot>,
    val horsesSprites: List<TreeDrawSprite>,
    val medSprites: List<Triple<Int, Int, Int>>,
)

/**
 * Chariots by place, and the player's. [playerFailed]: never finished, so [playerPlace] does not count.
 * [resultMessagePtr] is the text for the message box, [wonParade] whether the win parade follows it.
 */
data class RaceOutcome(
    val order: IntArray,
    val playerPlace: Int,
    val playerFailed: Boolean,
    val wonParade: Boolean,
    val resultMessagePtr: Int,
)

/** Rule paths a replay counts, in [RaceSim.onEvent]. */
internal enum class RaceEvent {
    /** A frame of a chariot without its driver. */
    WRECK,

    /** A crash order for damage; every further hit before the crash counts again. */
    CRASH_BY_DAMAGE,
    CRASH_IN_TURN,
    LASH_ON_CHARIOT,
    LASH_ON_HORSES,

    /** A ram at an empty rect (Q-RACE-02). */
    EMPTY_BUMP,

    /** A rect with more than two contacts (Q-RACE-01). */
    CONTACT_SPILL,
    AI_TURN,
    AI_TURN_STEERS_IN,

    /** The race ends with the player alone still running (Q-RACE-04). */
    PLAYER_ALONE,
    RESULT_TIE,
}

private const val PLAYER = 3

// CH_STATE and CH_ORDER values. 2 and 3 lash inwards and outwards, 5 is a driver on the ground, 7 is out or finished.
private const val WHIP = 1
private const val LASH_IN = 2
private const val LASH_OUT = 3
private const val DOWN = 5
private const val GONE = 7
private const val BRAKE = 8
private const val STEER_IN = 9
private const val STEER_OUT = 10
private const val CRASH = 11

// Contact rects, and the bits of a contact byte.
private const val OUT_HORSES = 0
private const val OUT_CHARIOT = 1
private const val IN_CHARIOT = 2
private const val IN_HORSES = 3
private const val AHEAD = 4
private const val BEHIND = 5
private const val HORSES_BIT = 0x10
private const val CHARIOT_BIT = 0x20

private const val LAPS = 3
private const val POINT_DISTANCE = 75
private const val TRACK_DISTANCE = TrackTable.POINTS * POINT_DISTANCE
private const val MIN_SPEED = 0x14
private const val FAST = 0x46
private const val MAX_LAT = 0x118
private const val VIEW_BOTTOM = 0xAA
private const val VIEW_TOP = -0x16
private const val REGEN_FRAMES = 0x96
private const val HOLD_FRAMES = 0x19
private const val WRECK_FRAMES = 0x18
private const val FLAG = 0xFFFF
private const val DUST_DOTS = 10
private const val DUST_TOP = 0x2D

/** `017f:817C`'s output rectangle when the caller gives none. */
private const val INTERSECTION = 0x9AE8

/** `MED` picture of the thrown driver. */
private const val LYING_DRIVER = 29

private fun s16(v: Int) = v.toShort().toInt()

/**
 * The chariot race of `ov4:D08A..DE60`, a frame at a time, without drawing or timing. The one owner of the race's state:
 * what it returns are copies from before the step, for the renderer.
 *
 * [racePrep] has set the race up. Each frame is [stepFrame], then [updatePanelStackWord] once the panel is drawn, until
 * `DS:C32C` is set; then [sortOrder] and [applyResults].
 *
 * [downStackWord] stands for `DS:CBAA` while the player is down (Q-RACE-03). Known: only the timer interrupt writes there
 * then, and the word is a register it pushed: DS (`0FE2h`) if the tick lands in the wait loop, SI, DI, BP, DX, CX or BX
 * if inside `elapsed()`. Assumed: the wait loop, always. Any word above the leader's distance (at most 1839 in the
 * recordings) plays the same; slice19/race5 rules out `0196h` and less. Only tests change it.
 */
class RaceSim(
    val ds: DsImage,
    val rng: Rng,
    val mouse: MouseDriver,
    val keyboard: PcKeyboard,
    var downStackWord: Int = 0x0FE2,
) {
    /** Told of each [RaceEvent] and its chariot; for tests. */
    internal var onEvent: (RaceEvent, Int) -> Unit = { _, _ -> }

    private fun contact(rect: Int, entry: Int = 0) = ds.u8(RACE_CONT + 2 * rect + entry)

    /** [k] nodes below chariot [i]'s root: 0 horses, 1 body, 2 wreck, 3 thrown driver. */
    private fun node(i: Int, k: Int): Int {
        var p = ds.u16(RACE_TREES + 2 * i)
        repeat(k) { p = ds.u16(p + NODE_NEXT) }
        return p
    }

    private fun show(node: Int, visible: Boolean) = ds.w16(node + NODE_VISIBLE, if (visible) FLAG else 0)

    private fun setClip(at: Int, rect: Int) {
        for (k in 0..3) ds.w16(at + 2 * k, ds.u16(rect + 2 * k))
    }

    /** `ov4:D0CA..D11C`. */
    fun stepFrame(): TrackFrameResult {
        ai()
        readPlayerInput()
        physics()
        val drawn = stepTrack()
        stepHorseRegen()
        return drawn
    }

    // ------------------------------------------------------------------ dust

    /** `ov4:B0E0`. */
    fun dustInit() {
        for (k in 0 until DUST_DOTS) {
            val at = RACE_DUST + 6 * k
            ds.w16(at, rng.next(0x4D) * 4 + 5)
            ds.w16(at + 2, rng.next(0x6D) + DUST_TOP)
            ds.w16(at + 4, rng.next(0xFFFF))
        }
    }

    /**
     * `ov4:B11C`: the ground passes at the player's speed (u8), 16 to a row; a dot that leaves the view (s16) starts
     * again at its top. [move] false draws them standing.
     */
    fun stepDust(move: Boolean): List<DustDrawDot> {
        var rows = 0
        if (move) {
            val moved = (ds.u16(RACE_DUST_ACC) + ds.raceSpd(PLAYER)) and 0xFFFF
            rows = moved ushr 4
            ds.w16(RACE_DUST_ACC, moved and 0xF)
        }
        return List(DUST_DOTS) { k ->
            val at = RACE_DUST + 6 * k
            val drawn = DustDrawDot(ds.u16(at), ds.s16(at + 2), ds.u16(at + 4))
            ds.w16(at + 2, drawn.y + rows)
            if (ds.s16(at + 2) > VIEW_BOTTOM) {
                ds.w16(at, rng.next(0x4D) * 4 + 5)
                ds.w16(at + 2, DUST_TOP)
                ds.w16(at + 4, rng.next(0xFFFF))
            }
            drawn
        }
    }

    // ------------------------------------------------------------------ contacts

    /**
     * `ov4:D5E1`: who touches chariot [i]'s six rects. Each rect has two bytes but no limit of two entries: more run
     * on into the next rect, and past the last into `DS:C350..C353` (Q-RACE-01).
     */
    fun contacts(i: Int) {
        for (k in 0 until 12) ds.w8(RACE_CONT + k, 0)
        for (rect in 0..5) {
            var n = 0
            for (j in 0..3) {
                if (j == i || ds.raceAct(j) == 0) continue
                if (touches(T_RECTS + 8 * rect, i, T_HIT_H, j)) ds.w8(RACE_CONT + 2 * rect + n++, j or HORSES_BIT)
                if (touches(T_RECTS + 8 * rect, i, T_HIT_C, j)) ds.w8(RACE_CONT + 2 * rect + n++, j or CHARIOT_BIT)
            }
            if (n > 2) onEvent(RaceEvent.CONTACT_SPILL, i)
        }
    }

    /** `017f:817C` on box [a] at chariot [i] and box [b] at chariot [j]: s16, edges included. */
    private fun touches(a: Int, i: Int, b: Int, j: Int): Boolean {
        for (k in 0..3) {
            val axis = if (k and 1 == 0) RACE_LAT else RACE_VY
            val p = s16(ds.u16(a + 2 * k) + ds.u16(axis + 4 * i))
            val q = s16(ds.u16(b + 2 * k) + ds.u16(axis + 4 * j))
            ds.w16(INTERSECTION + 2 * k, if (k < 2) maxOf(p, q) else minOf(p, q))
        }
        return ds.s16(INTERSECTION + 6) >= ds.s16(INTERSECTION + 2) && ds.s16(INTERSECTION + 4) >= ds.s16(INTERSECTION)
    }

    // ------------------------------------------------------------------ the opponents

    /** Quarters of the track where the turns need care: the turn itself, and the run-up to it (u16). */
    private fun inTurn(pos: Int) = pos in 0x01..0x29 || pos in 0xAD..0xD4
    private fun nearTurn(pos: Int) = pos > 0x152 || pos in 0x8F..0xAB

    /** The lane, 16 wide, truncated towards 0 (`ov4:D20D`, `DB72`). */
    private fun lane(i: Int) = ds.raceLat(i) / 16

    /** `ov4:DACA`, `DB4B`: laps and last frame's position, u16. */
    private fun distance(i: Int) = ((ds.raceLap(i) + 1) * TrackTable.POINTS + ds.racePrevPos(i)) and 0xFFFF

    /** `ov4:DABA`: orders for chariots 0..2. The leader's distance starts from what the stack holds (Q-RACE-03). */
    fun ai() {
        for (i in 0..PLAYER) if (distance(i) > ds.u16(RACE_STACK_GARBAGE)) ds.w16(RACE_STACK_GARBAGE, distance(i))
        for (i in 0 until PLAYER) {
            val state = ds.raceState(i)
            if (ds.raceAct(i) != 0 && state != CRASH && state != DOWN) aiOrder(i)
        }
    }

    private fun aiOrder(i: Int) {
        val behind = distance(i) < ds.u16(RACE_STACK_GARBAGE)
        if (behind && ds.raceState(PLAYER) == DOWN) {
            ds.setRaceOrder(i, BRAKE)
            return
        }
        val lane = minOf(lane(i), 15) and 0xFF
        contacts(i)
        val pos = ds.racePos(i)
        if (nearTurn(pos) || inTurn(pos)) {
            aiTurn(i, ((lane + 14) shl 2) and 0xFF)
            return
        }
        if (ds.u8(HOLD_N + i) != 0) {
            ds.w8(HOLD_N + i, ds.u8(HOLD_N + i) - 1)
            if (ds.u8(HOLD_N + i) == 0) ds.w8(HOLD_ORD + i, 0)
            ds.setRaceOrder(i, ds.u8(HOLD_ORD + i))
            return
        }
        if (aiPlayerSide(i) || aiPlayerSide2(i)) return
        if (contact(AHEAD) != 0) {
            hold(i, if (lane < 7) STEER_OUT else STEER_IN)
            return
        }
        if (!behind && ((ds.raceTop(i) + 10) and 0xFF) <= ds.raceSpd(i)) {
            val roll = rng.next(10)
            hold(i, if (roll > 6) STEER_OUT else if (roll > 2) STEER_IN else 0)
            return
        }
        if (lane > 10 && rng.next(2) == 0) {
            hold(i, STEER_IN)
            return
        }
        ds.setRaceOrder(i, WHIP)
        ds.w8(HOLD_ORD + i, 0)
    }

    private fun hold(i: Int, order: Int, then: Int = order) {
        ds.setRaceOrder(i, order)
        ds.w8(HOLD_ORD + i, then)
        ds.w8(HOLD_N + i, HOLD_FRAMES)
    }

    /** `ov4:DDBD`: the player outside: push out against the chariot, else lash the horses once. */
    private fun aiPlayerSide(i: Int): Boolean {
        when (PLAYER) {
            contact(OUT_CHARIOT) and 0xF -> hold(i, STEER_OUT)
            contact(OUT_HORSES) and 0xF -> hold(i, LASH_OUT, then = 0)
            else -> return false
        }
        return true
    }

    /** `ov4:DE10`: the same inside. */
    private fun aiPlayerSide2(i: Int): Boolean {
        when (PLAYER) {
            contact(IN_CHARIOT) and 0xF -> hold(i, STEER_IN)
            contact(IN_HORSES) and 0xF -> hold(i, LASH_IN, then = 0)
            else -> return false
        }
        return true
    }

    /**
     * `ov4:DC3B`: slow down for the turn to [limit], or on the two easier levels to a guess around it when the skill
     * roll fails. The target and speed are u8.
     */
    private fun aiTurn(i: Int, limit: Int) {
        onEvent(RaceEvent.AI_TURN, i)
        val roll = rng.next(100) - ds.u8(RACE_SKILL + i)
        val difficulty = ds.u8(LEVELS + 1)
        if (difficulty <= 1) {
            if (roll >= 0) {
                ds.w8(RACE_AITGT + i, limit)
            } else {
                val miss = -roll
                val temper = ds.u8(RACE_TEMPER + i)
                val less = when (temper) {
                    0 -> miss shr 2
                    1 -> miss shr 1
                    else -> (3 * miss) shr 2
                } shr difficulty
                if (temper <= 2) ds.w8(RACE_AITGT + i, rng.next(miss) + limit - less)
            }
        } else if (difficulty <= 3) {
            ds.w8(RACE_AITGT + i, limit)
        }
        val inwards = when (difficulty) {
            1 -> 3
            2 -> 8
            3 -> 4
            else -> 0
        }
        if (inwards != 0 && rng.next(inwards) == 0) {
            onEvent(RaceEvent.AI_TURN_STEERS_IN, i)
            ds.setRaceOrder(i, STEER_IN)
        }
        ds.setRaceSpd(i, maxOf(minOf(ds.u8(RACE_AITGT + i), ds.raceSpd(i)), MIN_SPEED))
    }

    // ------------------------------------------------------------------ the player

    /**
     * `ov4:CECC`: a mouse move or key becomes the player's order. The mouse works by its move since last frame and goes
     * back to the middle near an edge. Without a mouse, any typed key keeps last frame's direction (Q-RACE-04).
     */
    fun readPlayerInput() {
        val key = keyboard.read()
        keyboard.flush()
        if (ds.raceAct(PLAYER) == 0 || ds.raceState(PLAYER) == CRASH || ds.raceOrder(PLAYER) == CRASH) return
        val hasMouse = ds.u16(MouseDriver.PRESENT) != 0
        var action = 0
        if (hasMouse) {
            ds.w8(MOUSE_DIR_BITS, 0)
            readMouseMove()
            val buttons = ds.u16(MouseDriver.BUTTONS) and 3
            action = if (buttons == 3) WHIP else if (buttons == 2) LASH_OUT else if (buttons == 1) LASH_IN else 0
            ds.w16(MOUSE_PREV_X, ds.u16(MouseDriver.POS_X))
            ds.w16(MOUSE_PREV_Y, ds.u16(MouseDriver.POS_Y))
        } else if (key == 0) {
            ds.w8(MOUSE_DIR_BITS, 0)
        }
        // DS:00A2 has 8 up, 4 down, 2 left, 1 right; the direction bits have up and down the other way round.
        val held = ds.u8(HELD)
        if (held and 8 != 0) {
            addDirection(4)
            if (ds.raceState(PLAYER) == 0) action = if (held and 1 != 0) LASH_OUT else if (held and 2 != 0) LASH_IN else WHIP
        } else {
            if (held and 4 != 0) addDirection(8)
            if (held and 2 != 0) addDirection(2) else if (held and 1 != 0) addDirection(1)
        }
        keyboard.flush()
        val direction = ds.u8(MOUSE_DIR_BITS)
        if (direction and 2 != 0) ds.setRaceOrder(PLAYER, STEER_IN)
        else if (direction and 1 != 0) ds.setRaceOrder(PLAYER, STEER_OUT)
        else if (direction and 8 != 0) ds.setRaceOrder(PLAYER, BRAKE)
        if (action != 0) ds.setRaceOrder(PLAYER, action)
    }

    private fun addDirection(bit: Int) = ds.w8(MOUSE_DIR_BITS, ds.u8(MOUSE_DIR_BITS) or bit)

    /** `ov4:CF06..CF9B`, s16: more than 2 pixels along the longer axis, the vertical one if equal. */
    private fun readMouseMove() {
        mouse.poll()
        val dx = s16(ds.u16(MOUSE_PREV_X) - ds.u16(MouseDriver.POS_X))
        val dy = s16(ds.u16(MOUSE_PREV_Y) - ds.u16(MouseDriver.POS_Y))
        if (ds.s16(MouseDriver.POS_X) !in 20..300 || ds.s16(MouseDriver.POS_Y) !in 20..180) mouse.setPosition(160, 100)
        val across = s16(abs(dx))
        val along = s16(abs(dy))
        if (along < across) {
            if (across > 2) addDirection(if (dx < 0) 1 else 2)
        } else if (along > 2) {
            addDirection(if (dy < 0) 8 else 4)
        }
    }

    // ------------------------------------------------------------------ turns

    /** `ov4:D17A`: the speed through turns, skidding, and crashing or sliding outwards when too fast. */
    fun physics() {
        for (i in 0..PLAYER) {
            if (ds.raceAct(i) != 0 && ds.raceState(i) != CRASH && ds.raceOrder(i) != CRASH) turn(i)
        }
    }

    private fun turn(i: Int) {
        val pos = ds.racePos(i)
        val turning = inTurn(pos)
        if (!turning && !nearTurn(pos)) {
            ds.setRaceSkid(i, maxOf(ds.raceSkid(i) - 3, 0))
            ds.w8(node(i, 1) + NODE_DX, ds.raceSkid(i))
            ds.setRaceVel(i, ds.raceSpd(i))
            return
        }
        val lane = lane(i) and 0xFF
        val limit = (lane + 15) shl 2
        if (turning) {
            val loss = s16(ds.u8(T_TURNLOSS + lane) * ds.raceSpd(i)) / s16((0xFFF1 - lane) shl 2)
            ds.setRaceVel(i, ds.raceSpd(i) + loss)
        }
        // From here on signed bytes: far over the limit wraps to under it.
        val spare = s8(limit - ds.raceSpd(i))
        var slide = if (spare > 0) 15 - minOf(spare / 4, 15) else 15
        val skid = ds.raceSkid(i)
        if (slide > skid) ds.setRaceSkid(i, minOf(skid + 3, slide))
        else if (slide < skid) ds.setRaceSkid(i, maxOf(skid - 3, slide))
        if (ds.raceSkid(i) < 0) ds.setRaceSkid(i, 0)
        if (spare < 0) {
            slide = s8(-spare)
            if (turning && rng.next(15) < slide) {
                onEvent(RaceEvent.CRASH_IN_TURN, i)
                ds.setRaceOrder(i, CRASH)
            }
        }
        if (turning && slide > 8) slideOut(i, lane, slide)
        ds.w8(node(i, 1) + NODE_DX, minOf(ds.raceSkid(i), 15))
    }

    /** `ov4:D2E0..D35D`: into the chariot outside, each ramming the other, or outwards when nothing is there. */
    private fun slideOut(i: Int, lane: Int, slide: Int) {
        contacts(i)
        val first = contact(OUT_CHARIOT)
        val second = contact(OUT_CHARIOT, 1)
        if (ds.raceState(i) != DOWN) {
            val other = if (first and CHARIOT_BIT != 0) first else if (second and CHARIOT_BIT != 0) second else null
            if (other != null) {
                ram(i, other and 0xF, chariot = true)
                ram(other and 0xF, i, chariot = true)
            }
        }
        if (first == 0 && second == 0 && lane < 14) ds.setRaceLat(i, ds.raceLat(i) + slide / 8 + 1)
    }

    // ------------------------------------------------------------------ the track

    /** `ov4:B190`: moves everyone, takes the orders and draws; ends the race. */
    fun stepTrack(): TrackFrameResult {
        ds.w16(RACE_OTHERS, 0)
        ds.w16(RACE_FRAMES, ds.u16(RACE_FRAMES) + 1)
        for (i in 0..PLAYER) ds.setRacePrevPos(i, ds.racePos(i))
        val dust = stepDust(true)
        val sprites = mutableListOf<TreeDrawSprite>()
        var finishLine = false
        var medicsSeq: Int? = null
        for (i in 0..PLAYER) {
            if (ds.raceAct(i) == 0) continue
            contacts(i)
            if (advance(i)) finishLine = true
            if (ds.raceLap(i) == LAPS && ds.raceState(i) != GONE) {
                ds.setRaceState(i, GONE)
                ds.setRaceFin(i, ds.u16(RACE_FRAMES))
            }
            val row = ds.raceVy(i)
            val seen = viewRow(i)
            ds.w16(RACE_VIS, seen)
            if (i != PLAYER) {
                ds.w16(RACE_OTHERS, ds.u16(RACE_OTHERS) or seen)
                if (seen == 0 && ds.raceState(PLAYER) == DOWN) leaveRace(i)
            }
            if (ds.raceState(i) == DOWN) medicsSeq = wreck(i)
            if (ds.raceAct(i) != 0) sprites += orders(i, row)
        }
        setClip(CLIP_RECT, RACE_FULL_RECT)
        checkOver()
        return TrackFrameResult(dust, finishLine, sprites, medicsSeq)
    }

    /** `ov4:B247..B2FB`: no faster than the one ahead, no slower than the one behind (u8). True on the last lap's start. */
    private fun advance(i: Int): Boolean {
        var speed = ds.raceVel(i)
        if (contact(AHEAD) != 0) speed = minOf(speed, ds.raceVel(contact(AHEAD) and 0xF))
        if (contact(BEHIND) != 0) speed = maxOf(speed, ds.raceVel(contact(BEHIND) and 0xF))
        ds.setRaceAcc(i, ds.raceAcc(i) + speed)
        ds.setRacePos(i, ds.raceAcc(i) / POINT_DISTANCE)
        if (ds.racePos(i) < TrackTable.POINTS) return false
        ds.setRaceAcc(i, ds.raceAcc(i) - TRACK_DISTANCE)
        ds.setRacePos(i, ds.racePos(i) - TrackTable.POINTS)
        ds.setRaceLap(i, ds.raceLap(i) + 1)
        if (ds.raceLap(i) <= ds.s8(RACE_LEAD)) return false
        ds.w16(F_LAPS, FLAG)
        ds.w8(RACE_LEAD, ds.u8(RACE_LEAD) + 1)
        return ds.u8(RACE_LEAD) == LAPS - 1
    }

    private fun leaveRace(i: Int) {
        ds.setRaceOrder(i, GONE)
        ds.setRaceState(i, GONE)
        ds.setRaceAct(i, 0)
    }

    /**
     * `ov4:B3EB..B454`: over when the player is out or finished, or alone on the track. Counted by lap, not state: an
     * opponent on lap 4 runs again (Q-RACE-04).
     */
    private fun checkOver() {
        val running = (0..PLAYER).count { ds.raceAct(it) != 0 && ds.raceLap(it) != LAPS }
        val state = ds.raceState(PLAYER)
        if (ds.raceAct(PLAYER) == 0 || state == GONE) {
            ds.w16(RACE_OVER, FLAG)
        } else if (running == 1 && state != DOWN && state != CRASH) {
            onEvent(RaceEvent.PLAYER_ALONE, PLAYER)
            ds.w16(RACE_OVER, FLAG)
            ds.setRaceFin(PLAYER, ds.u16(RACE_FRAMES) + 1)
        }
    }

    /**
     * `ov4:BAC5`, s16: chariot [i]'s row follows its distance to the player, 8 rows a point and at most 4 a frame, or at
     * once when far off or still out of view. FFFFh when it is in view.
     */
    internal fun viewRow(i: Int): Int {
        var gap = s16(ds.racePrevPos(PLAYER) - ds.racePrevPos(i))
        if (gap > 0xB8) gap -= TrackTable.POINTS else if (gap < -0xB8) gap += TrackTable.POINTS
        val target = s16((gap shl 3) + 0x64)
        val row = ds.raceVy(i)
        val jump = abs(gap) > 0x18 || (row > VIEW_BOTTOM && target > VIEW_BOTTOM) || (row < VIEW_TOP && target < VIEW_TOP)
        val from = row.coerceIn(VIEW_TOP, VIEW_BOTTOM)
        ds.setRaceVy(i, if (jump) target else from + (target - from).coerceIn(-4, 4))
        return if (ds.raceVy(i) in VIEW_TOP..VIEW_BOTTOM) FLAG else 0
    }

    // ------------------------------------------------------------------ orders

    /** `ov4:B460`: chariot [i]'s order, then its sprites. [row] is its row before [viewRow]. */
    internal fun orders(i: Int, row: Int): List<TreeDrawSprite> {
        moveAside(i, row)
        // A new order is taken when the body, or the wreck, is back at its first frame.
        if (atFirstFrame(node(i, 1)) || atFirstFrame(node(i, 2))) takeOrder(i)
        return stepSpriteTree(node(i, 0), ds.raceLat(i), ds.raceVy(i))
    }

    private fun atFirstFrame(node: Int) = ds.u16(node + NODE_VISIBLE) != 0 && ds.u8(node + NODE_FRAME) == 0

    /** `ov4:B477..B51A`: steering and braking happen every frame; a chariot in the way is rammed instead. */
    private fun moveAside(i: Int, row: Int) {
        when (ds.raceOrder(i)) {
            0, STEER_IN, STEER_OUT -> {
                if (ds.raceOrder(i) == STEER_OUT) {
                    if (!steerOut(i) && contact(OUT_CHARIOT) != 0) bump(i, OUT_CHARIOT)
                } else if (ds.raceOrder(i) == STEER_IN) {
                    if (!steerIn(i) && contact(IN_CHARIOT) != 0) bump(i, IN_CHARIOT)
                }
                if (ds.raceVy(i) > row && contact(BEHIND) != 0) {
                    ds.setRaceVy(i, row)
                    bump(i, BEHIND)
                }
                if (ds.raceVy(i) < row && contact(AHEAD) != 0) {
                    ds.setRaceVy(i, row)
                    // The one ahead rams, by the rect behind chariot i.
                    bump(contact(AHEAD) and 0xF, BEHIND)
                }
            }
            BRAKE -> if (!brake(i)) bump(i, BEHIND)
        }
    }

    /** `ov4:B567..B6A8`. */
    private fun takeOrder(i: Int) {
        if (ds.raceSpd(i) > ds.raceTop(i)) {
            ds.setRaceSpd(i, ds.raceTop(i))
            if (i == PLAYER) ds.w16(F_SPD, FLAG)
        }
        when (ds.raceOrder(i)) {
            0, BRAKE, STEER_IN, STEER_OUT -> pose(i, 0)
            LASH_IN -> lashOrWhip(i, IN_HORSES)
            LASH_OUT -> lashOrWhip(i, OUT_HORSES)
            CRASH -> {
                show(node(i, 1), false)
                show(node(i, 2), true)
            }
        }
        if (ds.raceOrder(i) == WHIP && contact(AHEAD) == 0) whip(i)
        ds.setRaceState(i, ds.raceOrder(i))
        ds.setRaceOrder(i, 0)
        when (ds.raceState(i)) {
            CRASH -> ds.setRaceOrder(i, DOWN)
            DOWN -> {
                show(node(i, 2), false)
                show(node(i, 3), true)
                ds.setRaceOrder(i, DOWN)
            }
        }
    }

    private fun lashOrWhip(i: Int, rect: Int) {
        if (contact(rect) != 0) {
            lash(i, rect)
            pose(i, if (rect == IN_HORSES) LASH_IN else LASH_OUT)
        } else {
            ds.setRaceOrder(i, WHIP)
        }
    }

    /** `ov4:B61D..B661`: tired horses (0) gain less and lose nothing. */
    private fun whip(i: Int) {
        if (ds.raceHorse(i) != 0) {
            faster(i, rng.next(10) + 10)
            ds.setRaceHorse(i, ds.raceHorse(i) - 1)
            if (i == PLAYER) ds.w16(F_HORSE, FLAG)
        } else {
            faster(i, rng.next(10))
        }
        pose(i, 1)
        ds.setRaceRegen(i, ds.u16(RACE_FRAMES))
    }

    /** `ov4:BA28`: shows the driver's pose [k], a child of the body; not again, and not while down or gone. */
    private fun pose(i: Int, k: Int) {
        val state = ds.raceState(i)
        if (state == k || state == CRASH || state in 4..7) return
        val first = ds.u16(node(i, 1) + NODE_CHILD)
        fun next(p: Int) = ds.u16(p + NODE_NEXT).let { if (it != 0) it else p }
        var p = first
        repeat(4) {
            show(p, false)
            p = next(p)
        }
        p = first
        repeat(k) { p = next(p) }
        show(p, true)
    }

    /** `ov4:B7D2`: false when someone is ahead. At least 20, tested as a word and stored as a byte. */
    internal fun faster(i: Int, by: Int): Boolean {
        if (contact(AHEAD) != 0) return false
        setSpeed(i, maxOf(ds.raceSpd(i) + by, MIN_SPEED))
        return true
    }

    /** `ov4:B810`: false when someone is behind. */
    internal fun brake(i: Int): Boolean {
        if (contact(BEHIND) != 0) return false
        setSpeed(i, maxOf(ds.raceSpd(i) - 5, MIN_SPEED))
        return true
    }

    private fun setSpeed(i: Int, speed: Int) {
        ds.setRaceSpd(i, speed)
        if (i == PLAYER) ds.w16(F_SPD, FLAG)
    }

    /** `ov4:B84E`: false when someone is outside. */
    internal fun steerOut(i: Int): Boolean {
        if (contact(OUT_HORSES) != 0 || contact(OUT_CHARIOT) != 0) return false
        ds.setRaceLat(i, minOf(s16(ds.raceLat(i) + 2), MAX_LAT))
        return true
    }

    /** `ov4:B886`: false when someone is inside. */
    internal fun steerIn(i: Int): Boolean {
        if (contact(IN_HORSES) != 0 || contact(IN_CHARIOT) != 0) return false
        ds.setRaceLat(i, maxOf(s16(ds.raceLat(i) - 2), 0))
        return true
    }

    // ------------------------------------------------------------------ damage

    /** Of a rect's two entries the second, if it has [wanted] and the first has [other]; else the first. */
    private fun pick(rect: Int, wanted: Int, other: Int): Int {
        val first = contact(rect)
        val second = contact(rect, 1)
        return if (second and wanted != 0 && first and other != 0) second else first
    }

    /**
     * `ov4:B8BC`: chariot [i] lashes at [rect], at the horses by choice. The horses' speed and rest are written by the
     * whole contact byte, not the chariot number in it: `DS:C3E8 + 18j`, and `DS:C344 + 2j` in the contact table
     * (Q-RACE-02). For the same reason its test for the player (`B963`) never sets [F_SPD].
     */
    internal fun lash(i: Int, rect: Int) {
        if (ds.raceAct(i) == 0) return
        val picked = pick(rect, HORSES_BIT, CHARIOT_BIT)
        if (picked and CHARIOT_BIT != 0) {
            onEvent(RaceEvent.LASH_ON_CHARIOT, i)
            hitChariot(picked and 0xF, 1)
        } else if (picked and HORSES_BIT != 0) {
            onEvent(RaceEvent.LASH_ON_HORSES, i)
            ds.setRaceSpd(picked, maxOf((ds.raceSpd(picked) + rng.next(10)) and 0xFF, MIN_SPEED))
            ds.setRaceRegen(picked, ds.u16(RACE_FRAMES))
            hitHorses(picked and 0xF, 1)
        }
    }

    /** `ov4:B977`: chariot [i] rams what is in [rect], the chariot by choice; when empty, chariot 0's horses (Q-RACE-02). */
    internal fun bump(i: Int, rect: Int) {
        if (ds.raceAct(i) == 0) return
        val picked = pick(rect, CHARIOT_BIT, HORSES_BIT)
        if (picked == 0) onEvent(RaceEvent.EMPTY_BUMP, i)
        ram(i, picked and 0xF, chariot = picked and CHARIOT_BIT != 0)
    }

    /** `ov4:B9C9`: two rolls at the ram chance of [by]'s type; one point a hit on a chariot, one in all on horses. */
    private fun ram(by: Int, victim: Int, chariot: Boolean) {
        var hits = 0
        repeat(2) { if (rng.next(100) < ds.u8(T_RAM + ds.raceType(by))) hits++ }
        if (hits == 0) return
        if (chariot) hitChariot(victim, hits) else hitHorses(victim, 1)
    }

    /** `ov4:D53E`, s8: a chariot at 0 crashes. */
    internal fun hitChariot(i: Int, by: Int) {
        ds.setRaceCdmg(i, if (ds.raceCdmg(i) > by) ds.raceCdmg(i) - by else 0)
        if (i == PLAYER) ds.w16(F_CDMG, FLAG)
        if (ds.raceCdmg(i) <= 0 && ds.raceState(i) != CRASH) {
            onEvent(RaceEvent.CRASH_BY_DAMAGE, i)
            ds.setRaceOrder(i, CRASH)
        }
    }

    /** `ov4:D590`: horses s8, speed u8 and back to the top speed. */
    internal fun hitHorses(i: Int, by: Int) {
        ds.setRaceHorse(i, if (ds.raceHorse(i) > by) ds.raceHorse(i) - by else 0)
        if (i == PLAYER) ds.w16(F_HORSE, FLAG)
        ds.setRaceSpd(i, minOf(ds.raceTop(i), ds.raceSpd(i)))
    }

    /**
     * `ov4:B6CB`: a chariot without its driver runs wild for 24 frames, then slows and pulls out. The wild part looks at
     * the player's speed, whoever's wreck it is (Q-RACE-02). Speeds and counter are u8. Once the player's own has
     * nobody else in view, the race stops for the medics: their ending, 0 or 1, rolled here and only here (`D748`).
     */
    internal fun wreck(i: Int): Int? {
        onEvent(RaceEvent.WRECK, i)
        show(node(i, 2), false)
        show(node(i, 3), true)
        if (ds.u16(RACE_VIS) == 0) leaveRace(i)
        ds.setRaceWrk(i, ds.raceWrk(i) + 1)
        if (ds.raceWrk(i) < WRECK_FRAMES) {
            if (ds.raceSpd(PLAYER) > FAST) brake(i) else faster(i, rng.next(10) + 10)
            ds.setRaceOrder(i, if (rng.next(2) == 0) STEER_IN else STEER_OUT)
            return null
        }
        val tooFast = if (i == PLAYER) {
            if (ds.u16(RACE_OTHERS) == 0) {
                for (k in 0..PLAYER) ds.setRaceAct(k, 0)
                show(node(PLAYER, 3), false)
                return if (rng.next(2) != 0) 0 else 1
            }
            (ds.raceWrk(i) > 2 * WRECK_FRAMES && ds.raceTop(i) < ds.raceSpd(i)) || ds.raceSpd(i) > FAST
        } else {
            ds.raceTop(i) / 3 < ds.raceSpd(i)
        }
        if (tooFast) brake(i)
        ds.setRaceOrder(i, STEER_OUT)
        return null
    }

    // ------------------------------------------------------------------ sprites

    /**
     * `ov4:BD0A`: draws [first] and its siblings at (x, y), children after their parent and relative to it, and moves
     * each on after drawing it. Hidden nodes stand still, with their children. A frame lasts until the tick is above
     * the node's count, but the test runs after the tick, so counts 1 and 2 both step every time (Q-RACE-04).
     */
    internal fun stepSpriteTree(first: Int, x: Int, y: Int): List<TreeDrawSprite> =
        buildList { stepSprites(first, x, y, this) }

    private fun stepSprites(first: Int, x: Int, y: Int, out: MutableList<TreeDrawSprite>) {
        var p = first
        while (p != 0) {
            if (ds.u16(p + NODE_VISIBLE) != 0) {
                val frame = ds.u8(p + NODE_FRAME)
                val offset = ds.u16(p + NODE_OFFS) + 2 * frame
                val px = s16(x + ds.s8(p + NODE_DX) + ds.s8(offset))
                val py = s16(y + ds.s8(p + NODE_DY) + ds.s8(offset + 1))
                val sprite = (ds.u16(p + NODE_SPRITE) - ds.u16(RACE_SHEET_PTR)) and 0xFFFF
                out += TreeDrawSprite(sprite / SPRITE_SIZE + frame, px, py)
                animate(p)
                stepSprites(ds.u16(p + NODE_CHILD), px, py, out)
            }
            p = ds.u16(p + NODE_NEXT)
        }
    }

    /** `ov4:BD64..BD7E`, u8. */
    private fun animate(p: Int) {
        ds.w8(p + NODE_TICK, ds.u8(p + NODE_TICK) + 1)
        if (ds.u8(p + NODE_TICK) > ds.u8(p + NODE_TICKS_PER_FRAME)) return
        ds.w8(p + NODE_TICK, 0)
        ds.w8(p + NODE_FRAME, ds.u8(p + NODE_FRAME) + 1)
        if (ds.u8(p + NODE_FRAMES) <= ds.u8(p + NODE_FRAME)) ds.w8(p + NODE_FRAME, 0)
    }

    // ------------------------------------------------------------------ after the track

    /**
     * `ov4:D0DE..D118`: a point back 150 frames after the last whip (u16 with wrap). `04FA` caps at the type's horses, so
     * what the gods gave above that goes with the first point.
     */
    fun stepHorseRegen() {
        for (i in 0..PLAYER) {
            if (((ds.raceRegen(i) + REGEN_FRAMES) and 0xFFFF) > ds.u16(RACE_FRAMES)) continue
            ds.setRaceHorse(i, addCapped(ds.raceHorse(i), 1, ds.u8(T_HORSE + ds.raceType(i))))
            ds.setRaceRegen(i, ds.u16(RACE_FRAMES))
            if (i == PLAYER) ds.w16(F_HORSE, FLAG)
        }
    }

    /**
     * `ov4:D3C2`, without the drawing: the word its calls leave on the stack for the next [ai] (Q-RACE-03), and the
     * redraw flags. Call it after the panel is drawn from those flags. [clearFlags] false is `D3C2(0)`.
     */
    fun updatePanelStackWord(clearFlags: Boolean = true) {
        val down = ds.raceState(PLAYER) == DOWN
        val word = when {
            ds.u16(F_LAPS) != 0 -> 0xCBB6
            down -> downStackWord
            ds.u16(F_HORSE) != 0 || ds.u16(F_CDMG) != 0 -> 0xCBBA
            else -> 0xD499
        }
        ds.w16(RACE_STACK_GARBAGE, word)
        if (clearFlags) for (flag in listOf(F_CDMG, F_HORSE, F_SPD, F_LAPS)) ds.w16(flag, 0)
    }

    // ------------------------------------------------------------------ medics

    /** `ov4:D738..D812` with the ending [seq] that [stepTrack] rolled. */
    fun medicsInit(seq: Int): MedicsState {
        for (at in listOf(CLIP_RECT, RACE_BACK_CLIP, SCREEN_CLIP)) setClip(at, RACE_VIEW_RECT)
        val x = ds.raceLat(PLAYER)
        val y = ds.raceVy(PLAYER)
        val driverX = x + 9
        val driverY = y + 0x1D
        val walk = (VIEW_BOTTOM - driverY) / 2 + 15
        return MedicsState(
            seq = seq,
            horsesX = x,
            horsesY = y,
            driverX = driverX,
            driverY = driverY,
            horsesStep = (ds.raceSpd(PLAYER) shl 3) / POINT_DISTANCE,
            walkFrames = walk,
            medicsX = driverX - 2 * walk - 0x13,
            medicsY = driverY + 2 * (walk + 6),
        ).also(::nextPhase)
    }

    /**
     * The frame of `ov4:D81D`, `D8BB` or `D97F`. The loop stops at [MedicsState.done], or earlier on Esc; either way
     * [medicsStandingDust] follows.
     */
    fun stepMedicsFrame(state: MedicsState): MedicsFrameSnapshot {
        check(!state.done) { "the medics have left" }
        val phase = state.phase
        val dust = stepDust(false)
        var horses = emptyList<TreeDrawSprite>()
        val med = when (phase) {
            1 -> {
                if (state.horsesY >= VIEW_TOP) {
                    state.horsesY -= state.horsesStep
                    horses = stepSpriteTree(node(PLAYER, 0), state.horsesX, state.horsesY)
                }
                listOf(lyingDriver(state), Triple(state.step and 1, state.medicsX, state.medicsY)).also { walkOn(state) }
            }
            2 -> liftFrame(state)
            else -> {
                // Counted from 1 here (`D97F`).
                val carried = Triple((state.step + 1 and 1) + if (state.seq == 0) 0 else 25, state.medicsX, state.medicsY)
                walkOn(state)
                if (state.seq == 0) listOf(droppedDriver(state), carried) else listOf(carried)
            }
        }
        state.step++
        nextPhase(state)
        return MedicsFrameSnapshot(phase, dust, horses, med)
    }

    /** `ov4:D8C4..D91F`. */
    private fun liftFrame(state: MedicsState): List<Triple<Int, Int, Int>> = buildList {
        val step = state.step
        if (step <= 7) add(lyingDriver(state))
        if (state.seq == 0 && step > 0x13) add(droppedDriver(state))
        val sprite = ds.u8((if (state.seq == 0) MED_SEQ0_FRAMES else MED_SEQ1_FRAMES) + step)
        val offset = (if (state.seq == 0) MED_SEQ0_XY else MED_SEQ1_XY) + 2 * step
        add(Triple(sprite, state.driverX + ds.s8(offset), state.driverY + ds.s8(offset + 1)))
    }

    /** The driver where they fell, and where ending 0 leaves them behind. */
    private fun lyingDriver(state: MedicsState) = Triple(LYING_DRIVER, state.driverX + 14, state.driverY + 6)
    private fun droppedDriver(state: MedicsState) = Triple(LYING_DRIVER, state.driverX - 9, state.driverY + 7)

    private fun walkOn(state: MedicsState) {
        state.medicsX += 2
        state.medicsY -= 2
    }

    /** `ov4:D815`, `D8B3`, `D952..D97D`: moves on when the phase has no frame left. */
    private fun nextPhase(state: MedicsState) {
        if (state.phase == 1 && state.step >= state.walkFrames) {
            state.phase = 2
            state.step = 0
        }
        if (state.phase == 2 && state.step >= if (state.seq == 0) 28 else 26) {
            state.phase = 3
            state.step = 0
            state.medicsX += if (state.seq == 0) 27 else 36
            state.medicsY -= if (state.seq == 0) 18 else 20
        }
        if (state.phase == 3 && (state.medicsX >= 319 || state.medicsY <= 21)) state.done = true
    }

    /**
     * `ov4:D9F9..DA24`, the end of the medics: the clip rects back to the whole screen. The dust returned is what the
     * original draws on an empty view, straight to the screen; the frame it returns to copies the back buffer, with the
     * medics' last picture, over it at once (`B3B3..B3C3`), so it is never seen.
     */
    fun medicsStandingDust(): List<DustDrawDot> {
        val dust = stepDust(false)
        for (at in listOf(CLIP_RECT, RACE_BACK_CLIP, SCREEN_CLIP)) setClip(at, RACE_FULL_RECT)
        return dust
    }

    // ------------------------------------------------------------------ results

    /**
     * `ov4:C9B6..CA94`: chariots by finish frame, then by distance, all u16. `rand(1)` on a tie is always 0: it swaps and
     * costs a draw (Q-RACE-04).
     */
    fun sortOrder(): IntArray {
        val order = intArrayOf(0, 1, 2, 3)
        for (o in 0..2) {
            for (k in 3 downTo o + 1) {
                val a = order[o]
                val b = order[k]
                val swap = when {
                    ds.raceFin(a) != ds.raceFin(b) -> ds.raceFin(a) > ds.raceFin(b)
                    ds.raceAcc(a) != ds.raceAcc(b) -> ds.raceAcc(b) > ds.raceAcc(a)
                    else -> (rng.next(1) == 0).also { onEvent(RaceEvent.RESULT_TIE, a) }
                }
                if (swap) {
                    order[o] = b
                    order[k] = a
                }
            }
        }
        return order
    }

    /**
     * `ov4:CA97..CBE0`. The original shows the message first and the parade amid this; neither reads or changes what is
     * written here. An opponent in first place calms their province even when the player did not finish.
     */
    fun applyResults(order: IntArray): RaceOutcome {
        val s = GameState(ds)
        val place = order.indexOf(PLAYER)
        val failed = ds.raceFin(PLAYER) == 0xFFFF
        val won = !failed && place == 0
        val message = if (failed) MSG_FAILED else MSG_PLACES + place
        val oddsAt = T_ODDS + ds.raceType(PLAYER)
        if (won) {
            s.addPrestige(10)
            s.popularity = addCapped(s.popularity, 1, 100)
            payBet(s, ds.u8(oddsAt))
            if (ds.u8(oddsAt) > 1) ds.w8(oddsAt, ds.u8(oddsAt) - 1)
            ds.w16(CAREER_RACES_WON, ds.u16(CAREER_RACES_WON) + 1)
        } else if (!failed && place == 1) {
            s.addPrestige(5)
        } else {
            if (!failed && place == 2) s.addPrestige(1)
            if (ds.u8(oddsAt) < 5) ds.w8(oddsAt, ds.u8(oddsAt) + 1)
        }
        if (!failed) adjustSkillBase(place)
        val winner = order[0]
        if (winner != PLAYER) {
            val province = ds.raceProv(winner)
            s.setUnrest(province, subFloored(s.unrest(province), 10, 1))
        }
        return RaceOutcome(order.copyOf(), place, failed, won, ds.u16(RACE_MSG_PTRS + 2 * message))
    }

    /** `ov4:CB00..CB19`: the stake and winnings; the career total (u32) takes them as a signed word. */
    private fun payBet(s: GameState, odds: Int) {
        val paid = (odds + 1) * ds.u16(RACE_BET)
        s.treasury += paid
        val total = (ds.u16(CAREER_BETS) or (ds.u16(CAREER_BETS + 2) shl 16)) + s16(paid)
        ds.w16(CAREER_BETS, total)
        ds.w16(CAREER_BETS + 2, total shr 16)
    }

    /** `ov4:CB59..CB97`: byte sums, clamped signed. */
    private fun adjustSkillBase(place: Int) {
        val byDifficulty = when (ds.u8(LEVELS + 1)) {
            0 -> -3
            1 -> 3
            2 -> 6
            else -> 0
        }
        ds.w8(RACE_SKILL_BASE, s8(ds.u8(RACE_SKILL_BASE) + ds.u8(T_PLACE_S + place) + byDifficulty).coerceIn(0x4B, 0x5F))
    }
}

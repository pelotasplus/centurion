package pl.pelotasplus.centurion.arena

import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import kotlin.math.abs

private const val PASSES_A_STATE = 6
private const val START_HP = 10
private const val MAX_CROWD = 0x1E
private const val MAX_MOOD = 2
private const val CHANGES_A_MOOD = 3
private const val CROWD_TIMER = 1
private const val COOLS_ABOVE = 0xD8

/** The walls: beyond them nobody is sent further out. O comes from the left, P from the right. */
private const val LEFT_WALL = 0x1E
private const val RIGHT_WALL = 0x122

private const val REACH = 0x14
private const val NEAR = 0x24
private const val DECISION = 0x1E

// Fighter states an order can give; a cat's attack is LONG_ATTACK. FFh, reached after a fall, ends the bout.
private const val STAND = 0
private const val ADVANCE = 1
private const val STEP_BACK = 2
private const val LONG_ATTACK = 3
private const val SHORT_ATTACK = 4
private const val LOW_GUARD = 5
private const val HIGH_GUARD = 6
private const val HIGH_GUARD_2 = 7
private const val FALL = 9
private const val CAT_FALL = 4
private const val FALLEN = 0xFF

// Flags of an animation entry.
private const val IDLE = 1
private const val ATTACK = 6
private const val GUARD = 0x18

/**
 * `ov3:B7FE..BB3A`: the rules of the bout, without its picture, waits and keys. One pass of its loop is [beginPass], the
 * picture (`C1A4`), [endPass], the wait of 4 ticks on timer 0 (`BAD3`), [cool]. The caller stops the song after the last.
 * [song] is `017f:5D29`.
 */
class ArenaSim(val ds: DsImage, val rng: Rng, val timer: PcTimer, private val song: (Int) -> Unit) {
    /** Locals of `B7FE` for one fighter. */
    private class Side(
        /** Passes to the end of his state, and to his next order (signed). */
        var stateTimer: Int = 0,
        var orderTimer: Int = 0,
        /** His state is new: its step is still to be made. */
        var steps: Boolean = false,
    ) {
        fun copy() = Side(stateTimer, orderTimer, steps)
    }

    private var p = Side()
    private var o = Side()
    private var over = false

    /** `B7FE..B8B6`. */
    fun start() {
        p = Side(stateTimer = PASSES_A_STATE)
        o = Side(stateTimer = PASSES_A_STATE)
        over = false
        for (counter in intArrayOf(ARENA_DOWNS, ARENA_UPS, ARENA_HITS, ARENA_BLOCKS)) ds.w16(counter, 0)
        ds.w16(ARENA_MOOD, 1)
        for (f in intArrayOf(ARENA_P, ARENA_O)) {
            ds.setFighterHp(f, START_HP)
            repeat(ds.fighterLevel(f)) { ds.setFighterHp(f, ds.fighterHp(f) + rng.next(10)) }
        }
        timer.mark(CROWD_TIMER)
        ds.w16(ARENA_CROWD, ds.fighterLevel(ARENA_O) + ds.fighterLevel(ARENA_P) + 2)
    }

    /**
     * `B8BF..BA61`: orders and positions; false when the bout is over, before anything moves. [orders] is `DS:00A2`,
     * asked only when an order is due (`B909`).
     */
    fun beginPass(orders: () -> Int): Boolean {
        if (fallen(ARENA_P) || fallen(ARENA_O)) over = true
        // With the end set, this pass still gives its orders (B8CD falls through to B8D2).
        if (orderDue(p, ARENA_P, passesALevel = 4)) {
            order(orders)
            p.steps = true
        }
        p.orderTimer--
        p.stateTimer--
        if (orderDue(o, ARENA_O, passesALevel = 2)) {
            decide()
            o.steps = true
        }
        o.orderTimer--
        o.stateTimer--
        if (over) return false
        timer.mark0()
        move()
        return true
    }

    /** `BA64..BACE`: who is at the end of his state strikes and goes on to the next, P first. */
    fun endPass() {
        endState(p, ARENA_P, ARENA_O)
        endState(o, ARENA_O, ARENA_P)
    }

    /** `BADB..BB1F`, after the wait; false when the bout is over. */
    fun cool(): Boolean {
        if (timer.elapsed(CROWD_TIMER) > COOLS_ABOVE) {
            crowd(-1)
            timer.mark(CROWD_TIMER)
        }
        // One has fallen, and the other has too or stands.
        val states = listOf(ds.fighterState(ARENA_P), ds.fighterState(ARENA_O))
        if (FALLEN in states && states.all { it == FALLEN || it == STAND }) over = true
        return !over
    }

    /** `BB3B`: the crowd by [d]; the fourth change in a row one way moves its mood. DOS also draws its bar here (`BB60`). */
    fun crowd(d: Int) {
        ds.w16(ARENA_CROWD, ds.u16(ARENA_CROWD) + d)
        ds.w16(ARENA_CROWD, ds.s16(ARENA_CROWD).coerceIn(0, MAX_CROWD))
        val rises = d > 0
        val counter = if (rises) ARENA_UPS else ARENA_DOWNS
        ds.w16(if (rises) ARENA_DOWNS else ARENA_UPS, 0)
        ds.w16(counter, ds.u16(counter) + 1)
        if (ds.s16(counter) <= CHANGES_A_MOOD) return
        ds.w16(counter, 0)
        ds.w16(ARENA_MOOD, (ds.s16(ARENA_MOOD) + if (rises) 1 else -1).coerceIn(0, MAX_MOOD))
        song(ds.u8(ARENA_SONGS + ds.u16(ARENA_MOOD)))
    }

    /** An independent copy on its own DS and timer; only [song] is shared. */
    internal fun fork(): ArenaSim {
        val copy = DsImage(ds.bytes.copyOf())
        return ArenaSim(copy, Rng(copy), PcTimer(copy), song).also {
            it.p = p.copy()
            it.o = o.copy()
            it.over = over
        }
    }

    private fun entry(f: Int) = ds.fighterTable(f) + 4 * ds.fighterState(f)
    private fun flags(f: Int) = ds.u8(entry(f) + 3)
    private fun fallen(f: Int) = ds.fighterState(f) == FALLEN

    /** `B8D2..B8FD`, `B99D..B9C6`: the timer starts again even if he is busy, and the order is lost. */
    private fun orderDue(side: Side, f: Int, passesALevel: Int): Boolean {
        if (side.orderTimer > 0) return false
        side.orderTimer = (4 - ds.fighterLevel(f)) * passesALevel
        return flags(f) and IDLE != 0
    }

    /** `B902..B98F`: P's order. One that is refused leaves the state as it is. */
    private fun order(orders: () -> Int) {
        val x = ds.fighterX(ARENA_P)
        val state = when {
            ds.fighterHp(ARENA_P) <= 0 -> FALL
            else -> when (orders()) {
                1 -> if (x < RIGHT_WALL) STEP_BACK else null
                2 -> if (x > LEFT_WALL) ADVANCE else null
                4 -> LOW_GUARD
                6 -> SHORT_ATTACK
                8 -> when {
                    ds.fighterState(ARENA_P) != STAND -> null
                    rng.next(2) != 0 -> HIGH_GUARD
                    else -> HIGH_GUARD_2
                }
                0x0A -> LONG_ATTACK
                else -> STAND
            }
        }
        if (state != null) ds.setFighterState(ARENA_P, state)
        ds.setFighterLast(ARENA_P, ds.fighterState(ARENA_P))
    }

    /** `BC4C`: O's order, when his counter is full. */
    private fun decide() {
        val personality = ds.manPersonality(ds.u8(ARENA_O_INDEX))
        if (ds.fighterHp(ARENA_O) <= 0) {
            ds.setFighterState(ARENA_O, if (personality == CAT) CAT_FALL else FALL)
            return
        }
        ds.w8(ARENA_AI, ds.u8(ARENA_AI) + ds.fighterLevel(ARENA_O) + ds.u8(ARENA_DIFFICULTY) + 5)
        if (ds.u8(ARENA_AI) < DECISION) return
        ds.w8(ARENA_AI, 0)
        val x = ds.fighterX(ARENA_O)
        val close = x + REACH >= ds.fighterX(ARENA_P)
        val near = !close && x + NEAR >= ds.fighterX(ARENA_P)
        val state = when (personality) {
            0 -> if (!close) ADVANCE else if (rng.next(2) == 0) SHORT_ATTACK else LONG_ATTACK
            1 -> if (near) ADVANCE else if (close) ds.u8(ARENA_AI_1 + rng.next(10)) else STEP_BACK
            2, 3 -> if (close) ds.u8(ARENA_AI_2_3 + rng.next(10)) else if (near) ADVANCE else guard()
            CAT -> when {
                ds.fighterHp(ARENA_O) > 5 -> if (close) LONG_ATTACK else ADVANCE
                x < LEFT_WALL || close -> LONG_ATTACK
                else -> STEP_BACK
            }
            else -> ds.fighterState(ARENA_O)
        }
        ds.setFighterState(ARENA_O, awayFromTheWall(state, x, personality))
    }

    /** `BD32`. */
    private fun guard() = when (rng.next(4)) {
        0, 1 -> LOW_GUARD
        2 -> HIGH_GUARD
        else -> HIGH_GUARD_2
    }

    /** `BD83..BDDD`: who would walk into a wall does something else. */
    private fun awayFromTheWall(state: Int, x: Int, personality: Int): Int {
        val right = state == ADVANCE && x > RIGHT_WALL
        val left = state == STEP_BACK && x < LEFT_WALL
        return when {
            !right && !left -> state
            personality == CAT -> LONG_ATTACK
            right -> SHORT_ATTACK
            rng.next(2) == 0 -> LOW_GUARD
            else -> HIGH_GUARD
        }
    }

    /** `B9E6..BA5D`: O stays left of P. If both cannot have their new x, chance picks who may, and only if he does not pass the other. */
    private fun move() {
        val oldP = ds.fighterX(ARENA_P)
        val oldO = ds.fighterX(ARENA_O)
        val newP = steppedX(p, ARENA_P)
        val newO = steppedX(o, ARENA_O)
        if (newO < newP) {
            ds.setFighterX(ARENA_P, newP)
            ds.setFighterX(ARENA_O, newO)
        } else if (rng.next(2) == 0) {
            if (oldO < newP) ds.setFighterX(ARENA_P, newP)
        } else {
            if (oldP > newO) ds.setFighterX(ARENA_O, newO)
        }
    }

    private fun steppedX(side: Side, f: Int): Int {
        val x = ds.fighterX(f) + if (side.steps) ds.s8(entry(f)) else 0
        side.steps = false
        return x
    }

    private fun endState(side: Side, f: Int, other: Int) {
        if (side.stateTimer != 0) return
        strike(f, other)
        ds.setFighterState(f, ds.u8(entry(f) + 1))
        side.steps = true
        side.stateTimer = PASSES_A_STATE
    }

    /** `BBC8`: a hit or a block, if [f] attacks and the other is in reach. The crowd likes both. */
    private fun strike(f: Int, other: Int) {
        val attack = flags(f) and ATTACK
        if (attack == 0 || abs(ds.fighterX(other) - ds.fighterX(f)) >= REACH) return
        if ((flags(other) and GUARD) shr 2 == attack) {
            ds.w16(ARENA_BLOCKS, ds.u16(ARENA_BLOCKS) + 1)
        } else {
            ds.w16(ARENA_HITS, ds.u16(ARENA_HITS) + 1)
            ds.setFighterHp(other, ds.fighterHp(other) - (ds.fighterLevel(f) + 1))
        }
        crowd(1)
        timer.mark(CROWD_TIMER)
    }
}

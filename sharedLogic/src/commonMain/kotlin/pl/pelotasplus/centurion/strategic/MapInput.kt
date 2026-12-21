package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.timing.GameScheduler

/** `359B` result: 1 = [Left], 2 = [Right], 0 = [Key] (key in `DS:C07F`, 0 after a middle-only press). */
enum class MapEvent { Key, Left, Right }

private const val FLAGS = 0xA4

/**
 * `017f:359B`. The original busy-loops; the port yields one tick per iteration. `B2` is tested before the
 * next poll, so a no-mouse click set by [mouseKey] is seen before `0644` clears it.
 */
suspend fun GameScheduler.waitInput(m: GameMachine): MapEvent {
    val ds = m.ds
    m.mouse.poll()
    while (true) {
        val b = ds.u16(MouseDriver.BUTTONS)
        if (b != 0) {
            ds.w8(KEY, 0)
            return when {
                b and 1 != 0 -> MapEvent.Left
                b and 2 != 0 -> MapEvent.Right
                else -> MapEvent.Key
            }
        }
        pollAndMove(m)
        val k = m.mouseKey()
        if (k != 0) {
            ds.w8(KEY, k)
            return MapEvent.Key
        }
        nextTick()
    }
}

/**
 * `017f:0143` (Q-NEGO-05): wait [ticks] from `mark0`, ended early by a button in `B2` or any key (consumed). The
 * original busy-loops; the port yields one tick per pass. Polls `0644` directly without redrawing the software
 * cursor, assuming the pointer is hidden (as at all six `0143` call sites in [Parley]).
 */
suspend fun GameScheduler.pause(m: GameMachine, ticks: Int) {
    m.timer.mark0()
    val target = (m.timer.now + (ticks and 0xFFFF)) and 0xFFFFFFFFL
    while (true) {
        val now = m.timer.now
        if (target shr 16 < now shr 16) return
        m.mouse.poll()
        if (m.ds.u16(MouseDriver.BUTTONS) != 0) return
        if (m.mouseKey() != 0) return
        if (now >= target) return
        nextTick()
    }
}

/**
 * `017f:011F`: waits until `DS:0042..0045` reaches 32-bit `mark0 + ticks` (unsigned, modulo 2^32).
 * Unlike `0183` (`Q-BOOT-07`), compares the full 32-bit value and does not exit early across a high-word carry.
 */
suspend fun GameScheduler.waitSinceMark0(m: GameMachine, ticks: Int) {
    val ds = m.ds
    val mark0 = (ds.u16(0x48).toLong() shl 16) or ds.u16(0x46).toLong()
    val target = (mark0 + (ticks and 0xFFFF)) and 0xFFFFFFFFL
    while (m.timer.now < target) nextTick()
}

/** `017f:358A`: waits on `03AA` until a non-zero key arrives, yielding one tick per pass. */
suspend fun GameScheduler.waitKey(m: GameMachine): Int {
    while (true) {
        val k = m.keyboard.read()
        if (k != 0) return k
        nextTick()
    }
}

/** `017f:35DB`. */
suspend fun GameScheduler.waitRelease(m: GameMachine) {
    while (m.ds.u16(MouseDriver.BUTTONS) != 0) {
        pollAndMove(m)
        nextTick()
    }
}

/** `017f:35F9`. */
suspend fun GameScheduler.waitClick(m: GameMachine) {
    waitRelease(m)
    waitInput(m)
    waitRelease(m)
}

/**
 * `017f:3603`: read a key. Without a driver (`DS:00BA == 0`, Q-INPUT-02) Space/Insert press left and Enter/'+'
 * right (`DS:00B2`, key consumed), then the held keypad bits move the pointer within `DS:00BC..00C2`.
 */
fun GameMachine.mouseKey(): Int {
    var al = keyboard.read()
    if (ds.u16(MouseDriver.PRESENT) != 0) return al
    when (al) {
        0x2B, 0x0D -> { ds.w16(MouseDriver.BUTTONS, 2); al = 0 }
        0x10, 0x20 -> { ds.w16(MouseDriver.BUTTONS, 1); al = 0 }
    }
    val held = ds.u8(HELD)
    if (held == 0 || timer.elapsed0() < 2) return al
    timer.mark0()
    val step = if (ds.u8(FLAGS) and 0x14 != 0) 1 else 8
    if (held and 0x0C != 0) {
        val y = ds.s16(MouseDriver.POS_Y) + if (held and 8 != 0) -step else step
        ds.w16(MouseDriver.POS_Y, y.coerceAtMost(ds.s16(MouseDriver.MAX_Y)).coerceAtLeast(ds.s16(MouseDriver.MIN_Y)))
    }
    if (held and 3 != 0) {
        val x = ds.s16(MouseDriver.POS_X) + if (held and 2 != 0) -step else step
        ds.w16(MouseDriver.POS_X, x.coerceAtMost(ds.s16(MouseDriver.MAX_X)).coerceAtLeast(ds.s16(MouseDriver.MIN_X)))
    }
    cursor.move(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
    if (ds.u8(COUNTER) == 0) ds.w8(HELD, held xor ds.u8(LAST))
    return al
}

private fun pollAndMove(m: GameMachine) {
    m.mouse.poll()
    m.cursor.move(m.ds.s16(MouseDriver.POS_X), m.ds.s16(MouseDriver.POS_Y))
}

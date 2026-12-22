package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.state.DsImage
import kotlin.math.abs

private const val WAYPOINTS = 72

/** Waypoint x that marks a gap, and both coordinates of a gap point. */
private const val GAP = -1

/** All chariots start here (`ov4:CDB3`). */
private const val START_POS = 0xDC

/**
 * Screen point on the overview track for each of the 368 track positions (`DS:C308`'s heap table); -1, -1 in the gaps.
 * The original never bounds-checks its 368-entry buffer; OVL0's waypoints fill it exactly.
 */
class TrackTable(val xs: IntArray, val ys: IntArray) {
    init {
        require(xs.size == POINTS && ys.size == POINTS) { "track is ${xs.size}/${ys.size} points, expected $POINTS" }
    }

    companion object {
        const val POINTS = 0x170
    }
}

/**
 * `ov4:CBE6..CDCD`: walks the waypoints one pixel at a time and puts the four chariots on the start.
 * A segment longer than 1 in x runs along x at the new waypoint's y; else one longer than 1 in y runs along y at its x.
 * Both ends are included, so the corner a long segment starts from appears twice. A shorter step adds just the waypoint.
 * A gap adds two points and restarts the walk at the waypoint after it, not joined to the one before.
 */
fun buildTrackTable(ds: DsImage): TrackTable {
    val xs = mutableListOf<Int>()
    val ys = mutableListOf<Int>()
    fun add(x: Int, y: Int) {
        xs += x
        ys += y
    }

    var px = ds.s16(RACE_WAYPOINTS) + 1
    var py = ds.s16(RACE_WAYPOINTS + 2)
    for (i in 0 until WAYPOINTS) {
        val at = RACE_WAYPOINTS + 4 * i
        val x = ds.s16(at)
        val y = ds.s16(at + 2)
        if (x == GAP) {
            repeat(2) { add(GAP, GAP) }
            // After the last waypoint this reads the word pair behind the table, unused.
            px = ds.s16(at + 4)
            py = ds.s16(at + 6)
            continue
        }
        when {
            abs(px - x) > 1 -> for (step in px towards x) add(step, y)
            abs(py - y) > 1 -> for (step in py towards y) add(x, step)
            else -> add(x, y)
        }
        px = x
        py = y
    }
    for (i in 0..3) {
        ds.setRacePrevPos(i, START_POS)
        ds.setRacePos(i, START_POS)
    }
    return TrackTable(xs.toIntArray(), ys.toIntArray())
}

private infix fun Int.towards(end: Int): IntProgression = if (end < this) this downTo end else this..end

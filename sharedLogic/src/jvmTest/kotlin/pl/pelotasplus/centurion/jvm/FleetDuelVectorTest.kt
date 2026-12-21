package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.fleetMoveTo
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * `017f:2C05..2C49` against the slice 30–32 fleet-move captures (listing "MOVING A FLEET", `tools/turn.py fleetmove`):
 * DS at `2C05` (before.bin) in, each duel checked at `ov5:B12A` (m-duelK/entry.bin, args.json) and continued from its
 * writeback (after.bin), DS at `2C4D` (after.bin) out. Every army box is dismissed with a click.
 */
class FleetDuelVectorTest {
    private fun vector(dir: String, f: Int, sea: Int, boxes: Int, duels: Int, moved: Boolean) {
        val re = TestData.reDirOrSkip() ?: return
        val before = capture("$dir/before.bin") ?: return
        val after = capture("$dir/after.bin")!!
        val problems = mutableListOf<String>()
        var n = 0
        val hooks = object : StrategicHooks {
            override suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int {
                n++
                val d = "$dir/m-duel$n"
                val args = File(re, "captures/$d/args.json").readText()
                fun arg(name: String) = Regex("\"$name\": (\\d+)").find(args)!!.groupValues[1].toInt()
                if (arg("player_fleet") to arg("ai_fleet") != player to ai) problems += "$d: args $args, called ($player, $ai)"
                problems += m.ds.stateEquals(capture("$d/entry.bin")!!).map { "$d entry: $it" }
                m.ds.copyState(capture("$d/after.bin")!!)
                val s = GameState(m.ds)
                val pl = (0 until 3).sumOf { s.ships(player, it) } and 0xFFFF != 0
                val en = (0 until 3).sumOf { s.ships(ai, it) } and 0xFFFF != 0
                return if (pl && en) 4 else (if (pl) 0 else 1) or (if (en) 0 else 2)
            }
        }
        var result: Boolean? = null
        val m = mapHandoff { run ->
            run.m.ds.copyState(before)
            result = fleetMoveTo(run.m, f, sea, hooks)
            waitInput(run.m)
        }?.m ?: return
        var clicks = 0
        while (result == null) {
            assertTrue(clicks < 10, "fleetMoveTo stalled")
            m.click(160, 100)
            clicks++
        }
        assertEquals(emptyList(), problems)
        assertEquals(boxes, clicks, "army boxes")
        assertEquals(duels, n, "seaDuel calls")
        assertEquals(moved, result)
        assertEquals(emptyList(), m.ds.stateEquals(after))
    }

    /** Fleet I onto 30: army 0's box, 531F, the duel sinks Fleet I (outcome 1): `4ADA` 0, `+06` stays 29. */
    @Test
    fun onto() = vector("slice30/onto", 0, 30, boxes = 1, duels = 1, moved = false)

    /** Fleet II: army 0 beaten (outcome 2), then the Carthaginian fleet 3 (outcome 4): stays on 29, `+08` 1. */
    @Test
    fun onto2() = vector("slice30/onto2", 1, 30, boxes = 1, duels = 2, moved = false)

    /** Fleet I with Legion I aboard: armies 0, 1 and fleets 3, 4 all beaten; `+06` 30, legion `+0C` 30. */
    @Test
    fun won() = vector("slice31/won", 0, 30, boxes = 2, duels = 4, moved = true)

    /** Outcome 3 (both sunk) has bit 2: the dead fleet moves and the disbanded legion's `+0C` = 30. */
    @Test
    fun sunk() = vector("slice32/sunk", 0, 30, boxes = 0, duels = 1, moved = true)
}

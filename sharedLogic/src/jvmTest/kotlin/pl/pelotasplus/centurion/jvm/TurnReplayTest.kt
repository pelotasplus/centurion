package pl.pelotasplus.centurion.jvm

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The port's End Turn against `tools/turn.py check` (plan 3d appendix A) through [replayTurn]. */
class TurnReplayTest {
    private val revolts: (String) -> Boolean = { it.startsWith("revolt") }

    /** Step 12's demands and events (Task 8) are left out of the trace. */
    private val armies: (String) -> Boolean = { it != "show" && it != "governor" && !it.startsWith("event ") }

    /** The `tNNN-battleK` dumps turn.py chains for [dir] turn [t]. */
    private fun battleDirs(dir: String, t: Int): Int =
        File(TestData.reDirOrSkip()!!, "captures/$dir").list()!!.count { it.startsWith("t%03d-battle".format(t)) }

    /** The 29 live turns with no event, takeover or army battle: steps 1–5 and 7–11 (economy fields) equal. */
    @Test
    fun economy36() {
        assertEquals(36, TurnTraces.LIVE.size)
        val turns = TurnTraces.LIVE.filter { k ->
            TurnTraces.getValue(k).none { "event" in it || "takes" in it || "meets" in it }
        }
        assertEquals(29, turns.size)
        for ((dir, t) in turns) {
            val r = replayTurn(dir, t, Compare.Economy, keep = revolts) ?: return
            assertEquals(emptyList(), r.problems, "$dir t$t")
            assertEquals(0, r.battles, "$dir t$t")
        }
    }

    /** Revolts with battles: each battle's entry equal (no RNG is drawn before step 6), the economy and the revolt trace. */
    @Test
    fun revoltBattles() {
        for ((dir, battles) in listOf("slice22/revolt" to 1, "slice23/revolt-lost" to 1, "slice24/revolt-two" to 2)) {
            val r = replayTurn(dir, 37, Compare.Economy, keep = revolts) ?: return
            assertEquals(emptyList(), r.problems, dir)
            assertEquals(battles, r.battles, dir)
            assertEquals(TurnTraces.getValue(dir to 37).filter(revolts), r.trace.filter(revolts), dir)
            assertTrue(r.trace.any { it.startsWith("revolt:") }, dir)
        }
    }

    /** slice22/revolt: the battle box (`1B4..1BE`), then the "Fails!" box (`1C6..1CA`), each before its click. */
    @Test
    fun revoltBoxText() {
        val seen = mutableListOf<Int>()
        val r = replayTurn("slice22/revolt", 37, Compare.Economy, keep = revolts, onWait = { i ->
            when (i) {
                0 -> assertBox("A Rebellion in Cilicia!!\nI Alp meets the rebel army\non the field of battle.")
                1 -> assertBox("The Revolt in\nCilicia Fails!")
            }
            seen += i
        }) ?: return
        assertEquals(listOf(0, 1), seen.take(2))
        assertEquals(emptyList(), r.problems)
        assertEquals(1, r.battles)
    }

    /**
     * Q-TURN-06 (slice24/ghost): army 0 beaten by Legion I Alp (battle1), army 1's ghost takes dest 10 and the
     * `ov2:DF24..DFAA` branch ends the battle with no hook call: `C0F8` +1, `C28C` = the legion's `+10`, army 1's
     * `+02..+0D` at `C29A..C2A5`.
     */
    @Test
    fun Q_TURN_06_ghostLegion() {
        val r = replayTurn("slice24/ghost", 37, Compare.NoEvents, keep = armies) ?: return
        assertEquals(emptyList(), r.problems)
        assertEquals(1, r.battles)
        assertTrue("army 1 meets legion 2 in 10: won, the army has ended (DFAA)" in r.trace)
        assertEquals(emptyList(), r.ds.differences(r.after, listOf(0xC0F8, 0xC0F9, 0xC28C) + (0xC29A..0xC2A5)))
        capture("slice24/ghost/t037-after.bin")?.let { assertEquals(35, it.u16(0xC0F8)) }
    }

    /** Q-TURN-06 (slice38/first): the first-move ghost through the `t037-ghost.json` seam (4066). */
    @Test
    fun Q_TURN_06_ghostFirst() {
        val r = replayTurn("slice38/first", 37, Compare.NoEvents, keep = armies) ?: return
        assertEquals(emptyList(), r.problems)
        assertEquals(listOf("army 0: the ghost, to 4066"), r.trace.filter(armies))
        assertEquals(0, r.battles)
    }

    /** Q-TURN-01 (slice41/takeover): popularity 100 (step 1's +5 caps at 100) → ·125/100 = 125, above the cap. */
    @Test
    fun Q_TURN_01_takeover() {
        val r = replayTurn("slice41/takeover", 37, Compare.NoEvents, keep = armies) ?: return
        capture("slice41/takeover/t037-before.bin")?.let { assertEquals(100, it.u8(0x634E)) }
        capture("slice41/takeover/t037-after.bin")?.let { assertEquals(125, it.u8(0x634E)) }
        assertEquals(125, r.ds.u8(0x634E))
        assertEquals(emptyList(), r.problems)
        assertTrue("army 10 takes province 9" in r.trace)
    }

    /** The 36 live turns and the land-army single vectors: state (no events) and trace equal, battles as the dumps. */
    @Test
    fun landArmies() {
        val singles = listOf(
            "slice22/legion", "slice22/garrison", "slice23/garrison-lost", "slice23/two-legions", "slice24/stale-slot",
            "slice39/march18", "slice39/march5", "slice40/bp4e0d", "slice40/invasion", "slice41/interrupted",
            "slice41/takeover", "slice42/battle-lost", "slice46/won", "slice47/lost-dx", "slice71/wiped",
        ).map { it to 37 } + listOf("slice36/lost" to 37, "slice36/lost" to 38)
        assertEquals(36, TurnTraces.LIVE.size)
        var battles = 0
        for ((dir, t) in TurnTraces.LIVE + singles) {
            val r = replayTurn(dir, t, Compare.NoEvents, keep = armies) ?: return
            assertEquals(emptyList(), r.problems, "$dir t$t")
            assertEquals(battleDirs(dir, t), r.battles, "$dir t$t")
            assertEquals(0, r.duels, "$dir t$t")
            battles += r.battles
        }
        assertEquals(9, battles)
    }

    /**
     * slice22/garrison: the `[bp-64h]` box (`508D..50C1`: `3D9D` + nation + `3DB4`), then `4733`'s box for
     * commander 5 (garrison number 0 → no numeral, name "Rome"), each before its click.
     */
    @Test
    fun garrisonBox() {
        val seen = mutableListOf<Int>()
        val r = replayTurn("slice22/garrison", 37, Compare.NoEvents, keep = armies, onWait = { i ->
            when (i) {
                0 -> assertBox("The Marauding Army of Carthago\nMeets the Roman Garrison")
                1 -> assertBox("Sulla is assigned\nto command Rome")
            }
            seen += i
        }) ?: return
        assertEquals(listOf(0, 1), seen.take(2))
        assertEquals(emptyList(), r.problems)
        assertEquals(1, r.battles)
    }
}

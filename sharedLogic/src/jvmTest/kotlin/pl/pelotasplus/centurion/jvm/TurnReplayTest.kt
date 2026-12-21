package pl.pelotasplus.centurion.jvm

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The port's End Turn against `tools/turn.py check` (plan 3d appendix A) through [replayTurn]. */
class TurnReplayTest {
    private val revolts: (String) -> Boolean = { it.startsWith("revolt") }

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
}

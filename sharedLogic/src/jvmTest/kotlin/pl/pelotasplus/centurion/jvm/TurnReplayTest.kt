package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The port's End Turn against `tools/turn.py check` (plan 3d appendix A) through [replayTurn]. */
class TurnReplayTest {
    private val revolts: (String) -> Boolean = { it.startsWith("revolt") }

    /** Without step 12's demands and events (full36, fullSingles check those). */
    private val armies: (String) -> Boolean = { it != "show" && it != "governor" && !it.startsWith("event ") }

    /** The `tNNN-battleK` dumps turn.py chains for [dir] turn [t]. */
    private fun battleDirs(dir: String, t: Int): Int = dumps(dir, t, "battle")

    private fun dumps(dir: String, t: Int, kind: String): Int =
        File(TestData.reDirOrSkip()!!, "captures/$dir").list()!!.count { it.startsWith("t%03d-$kind".format(t)) }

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

    /**
     * slice22/revolt: the battle box (`1B4..1BE`), then the "Fails!" box (`1C6..1CA`), then step 12's governor box
     * (after.bin: EDA FFFF, ED6 4 = Gaul), each before its click.
     */
    @Test
    fun revoltBoxText() {
        val seen = mutableListOf<Int>()
        val r = replayTurn("slice22/revolt", 37, Compare.Economy, keep = revolts, onWait = { i ->
            when (i) {
                0 -> assertBox("A Rebellion in Cilicia!!\nI Alp meets the rebel army\non the field of battle.")
                1 -> assertBox("The Revolt in\nCilicia Fails!")
                2 -> assertBox(
                    "The governor of Gaul\nrequests that games be held to\nentertain the populace.  Rome's\n" +
                        "honor is at stake, and you must\ncomply.",
                )
            }
            seen += i
        }) ?: return
        capture("slice22/revolt/t037-after.bin")?.let { assertEquals(listOf(0xFFFF, 4), listOf(it.u16(0x0EDA), it.u8(0x0ED6))) }
        assertEquals(3, r.clicks)
        assertEquals(listOf(0, 1, 2), seen)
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

    /**
     * Armies at sea (`51C5`, `5244`): the sea single vectors, each duel's entry equal (`duelK` problems), state (no
     * events) and trace equal, duels as the dumps. NoEvents covers navies 3..5 (`541F`), legion `+0C/+0D` and the
     * commanders (`4816`) the Economy mask omits; 21/cross2 and 44/disband disband a legion aboard. Refused duels
     * take their DX from args.json (48/low 138, 48/top 2, 49/keys 0); slice45 has none and runs the production default (mouse → 1); 45/refused-interrupted reads stale slot 3.
     */
    @Test
    fun seaDuels() {
        val dirs = listOf(
            "slice21/cross", "slice21/cross2", "slice22/cross-lost", "slice22/cross-won", "slice30/two", "slice37/ghost",
            "slice42/duel-army0", "slice42/duel-army10", "slice42/duel-stale", "slice43/nowhere", "slice43/retreat",
            "slice44/disband", "slice45/refused", "slice45/refused-interrupted", "slice48/low", "slice48/top", "slice49/keys",
        )
        val aboard = (0 until 12).flatMap { k -> listOf(0x0C, 0x0D, 0x10).map { GameState.LEGIONS + 20 * k + it } } +
            (GameState.COMMANDERS until GameState.COMMANDERS + 6 * GameState.COMMANDER_COUNT)
        val navies = (3..5).flatMap { f -> (0 until 12).map { GameState.FLEETS + 12 * f + it } }
        var duels = 0
        for (dir in dirs) {
            val r = replayTurn(dir, 37, Compare.NoEvents, keep = armies) ?: return
            assertTrue(turnAddresses(r.ds).containsAll(aboard + navies), dir)
            assertEquals(emptyList(), r.problems, dir)
            assertEquals(dumps(dir, 37, "duel"), r.duels, dir)
            assertEquals(battleDirs(dir, 37), r.battles, dir)
            assertTrue(r.trace.any { " meets fleet " in it }, dir)
            duels += r.duels
        }
        assertEquals(19, duels)
    }

    /** `turns.jsonl`'s "clicks" for [dir] turn [t]: the boxes the live End Turn waited on. */
    private fun liveClicks(dir: String, t: Int): Int {
        val line = File(TestData.reDirOrSkip()!!, "captures/$dir/turns.jsonl").readLines().first { "\"turn\": $t," in it }
        return Regex("\"clicks\": (\\d+)").find(line)!!.groupValues[1].toInt()
    }

    /** The 36 live turns through step 12: the whole turn state, every message and the clicks as `turns.jsonl`. */
    @Test
    fun full36() {
        var events = 0
        for ((dir, t) in TurnTraces.LIVE) {
            val r = replayTurn(dir, t, Compare.Full) ?: return
            assertEquals(0, battleDirs(dir, t) + dumps(dir, t, "duel"), "$dir t$t")
            assertEquals(emptyList(), r.problems, "$dir t$t")
            assertEquals(liveClicks(dir, t), r.clicks, "$dir t$t clicks")
            events += r.trace.count { it.startsWith("event ") || it == "show" }
        }
        assertEquals(15, events) // appendix A: 8 shows, 7 events
    }

    /**
     * The appendix's single vectors: 41 dirs, 42 turns, `Full` and every message; clicks as `turns.jsonl` where no
     * battle/duel dump exists.
     */
    @Test
    fun fullSingles() {
        val singles = TurnTraces.keys.filter { it !in TurnTraces.LIVE }
        assertEquals(42, singles.size)
        assertEquals(41, singles.map { it.first }.distinct().size)
        for ((dir, t) in singles) {
            val r = replayTurn(dir, t, Compare.Full) ?: return
            assertEquals(emptyList(), r.problems, "$dir t$t")
            if (battleDirs(dir, t) + dumps(dir, t, "duel") == 0) assertEquals(liveClicks(dir, t), r.clicks, "$dir t$t clicks")
        }
    }

    /**
     * Event 1 with legion 0 aboard Fleet I (slice21/storm, THE STORM): pct 7, 30/20/12 → 28/18/12, infantry 1,900 →
     * 1,600, `+0A` 96; one box, built in `AC60`.
     */
    @Test
    fun storm() {
        val text = "Storms rage across Mare Nostrum!!  The\nnavy rides at anchor but 4 ships are lost."
        val seen = mutableListOf<Int>()
        val r = replayTurn("slice21/storm", 37, Compare.Full, onWait = { i ->
            if (i == 0) {
                assertBox(text)
                assertEquals(text, ds.cstr(0xAC60))
            }
            seen += i
        }) ?: return
        val s = GameState(r.ds)
        assertEquals(listOf(28, 18, 12, 96), (0 until 3).map { s.ships(0, it) } + s.menPerShip(0))
        assertEquals(1600, s.infantry(0))
        assertEquals(listOf(0), seen)
        assertEquals(1, r.clicks)
        assertEquals(emptyList(), r.problems)
        assertEquals(listOf("rebels: army 7 in 6", "event 1"), r.trace)
    }

    /** Q-TURN-04 (slice34/rank8): event 2 reads `5974[2·rank]` at rank 8, `DS:5984` → the legend line; built in `AC60`. */
    @Test
    fun Q_TURN_04_rank8Text() {
        val text = "You discover Nero's fiddle in a junk shop\nand donate it to a museum.  The publicity\n" +
            "will help you reach    Upon reaching manhood, the twins founded Rome on the banks\n."
        val seen = mutableListOf<Int>()
        val r = replayTurn("slice34/rank8", 37, Compare.Full, onWait = { i ->
            if (i == 0) {
                assertBox(text)
                assertEquals(text, ds.cstr(0xAC60))
                assertEquals(8, ds.u8(0x5971))
            }
            seen += i
        }) ?: return
        assertEquals(listOf(0), seen)
        assertEquals(emptyList(), r.problems)
        assertEquals(listOf("event 2"), r.trace)
    }

    /** Q-TURN-09 (slice36/lost): Sicilia (21) lost, the governor's box still shows on t37 and t38; no event drawn. */
    @Test
    fun Q_TURN_09_governorKept() {
        val text = "The governor of Sicilia\nrequests that games be held to\nentertain the populace.  Rome's\n" +
            "honor is at stake, and you must\ncomply."
        for (t in listOf(37, 38)) {
            val seen = mutableListOf<Int>()
            val r = replayTurn("slice36/lost", t, Compare.Full, onWait = { i ->
                if (i == 0) assertBox(text)
                seen += i
            }) ?: return
            capture("slice36/lost/t%03d-before.bin".format(t))?.let {
                assertEquals(0, it.u8(GameState.PROVINCES + 32 * 21 + 0x19))
                assertEquals(21, it.u8(0x0ED6))
            }
            assertEquals(listOf(0), seen, "t$t")
            assertEquals(emptyList(), r.problems, "t$t")
            assertEquals(listOf("governor"), r.trace, "t$t")
        }
    }
}

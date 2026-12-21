package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.EndTurn
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.waitInput
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What [replayTurn] compares with `tNNN-after.bin` (besides the trace). */
internal enum class Compare { Economy, NoEvents, Full }

/** [ds] is the port's DS at the end, [after] the capture's `tNNN-after.bin`. */
internal class TurnRun(
    val trace: List<String>,
    val problems: List<String>,
    val clicks: Int,
    val battles: Int,
    val duels: Int,
    val ds: DsImage,
    val after: DsImage,
)

/** End Turn's tables `3D2E..3D9B` (invasion odds, rebel odds, sea weights, navies), copied with every dump. */
private val TURN_TABLES = 0x3D2E until 0x3D9C

/** What End Turn reads outside the state: events `0F02`, its tables, 37 neighbour rows, ranks, ship men, legion caps. */
private val READ_SET = listOf(0x0F02..0x0F47, TURN_TABLES, 0x50EC until 0x50EC + 8 * 37, 0x594E..0x5967, 0x8EDE..0x8EE0, 0x1AAC..0x1AB7)

private fun DsImage.copyTurn(from: DsImage, garrison: Boolean) {
    copyState(from)
    if (garrison) GARRISON_RANGE.let { (at, n) -> from.bytes.copyInto(bytes, at, at, at + n) }
    from.bytes.copyInto(bytes, TURN_TABLES.first, TURN_TABLES.first, TURN_TABLES.last + 1)
}

private fun jsonInt(text: String, name: String): Int? = Regex("\"$name\": (-?\\d+)").find(text)?.groupValues?.get(1)?.toInt()

/** `tools/turn.py` `chain_battle` / `chain_duel`: each hook call is checked at the dump's entry and continued from its after.bin. */
private class ChainHooks(private val captures: File, private val base: String) : GameHooks() {
    lateinit var turn: EndTurn
    val problems = mutableListOf<String>()
    var battles = 0
    var duels = 0

    private fun dump(d: String, name: String) = DsImage(File(captures, "$d/$name").readBytes())

    override suspend fun GameScheduler.landBattle(m: GameMachine, p: Int, legion: Int, enemy: Int): Boolean {
        val d = "$base-battle${++battles}"
        val args = File(captures, "$d/args.json").readText()
        assertEquals(listOf(p, legion, enemy), listOf("province", "legion", "enemy").map { jsonInt(args, it) }, "$d args")
        problems += m.ds.turnEquals(dump(d, "entry.bin")).map { "$d entry: $it" }
        val after = dump(d, "after.bin")
        m.ds.copyTurn(after, garrison = true)
        return after.u16(0xC2A0) == 0
    }

    override suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int {
        val d = "$base-duel${++duels}"
        val args = File(captures, "$d/args.json").readText()
        assertEquals(listOf(ai, player), listOf("ai_fleet", "player_fleet").map { jsonInt(args, it) }, "$d args")
        problems += m.ds.stateEquals(dump(d, "entry.bin")).map { "$d entry: $it" }
        if ("\"refused\": true" in args) {
            // No "dx" in args: the production default (MouseDriver.PRESENT; mapHandoff boots with a mouse) decides.
            jsonInt(args, "dx")?.let { turn.refusedDx = it }
            return 0
        }
        val after = dump(d, "after.bin")
        m.ds.copyTurn(after, garrison = false)
        return duelOutcome(after, player, ai)
    }
}

/** The bytes [Compare.Economy] checks. */
private fun economyAddresses(): List<Int> {
    fun words(base: Int, n: Int, size: Int, fields: List<Int>) =
        (0 until n).flatMap { i -> fields.flatMap { listOf(base + size * i + it, base + size * i + it + 1) } }
    fun bytes(base: Int, n: Int, size: Int, fields: List<Int>) = (0 until n).flatMap { i -> fields.map { base + size * i + it } }
    return words(GameState.PROVINCES, 27, 32, listOf(0x04, 0x06, 0x08)) +
        bytes(GameState.PROVINCES, 27, 32, listOf(0x0C, 0x12, 0x14, 0x15, 0x19, 0x1B, 0x1D)) +
        words(GameState.LEGIONS, 12, 20, listOf(0x06, 0x08)) + bytes(GameState.LEGIONS, 12, 20, listOf(0x0B, 0x0E)) +
        bytes(GameState.FLEETS, 3, 12, listOf(0x08)) +
        (0x634A..0x634F) + (0x594A..0x594B) + 0x5971 + (0xC092..0xC095)
}

/** Turn ranges minus the RNG and the games/event bytes; an event turn also drops what events touch. */
private fun noEventsAddresses(ds: DsImage, event: Boolean): List<Int> {
    val out = mutableSetOf<Int>().apply { addAll(0xC8..0xCB); addAll(0x0ED4..0x0F01) }
    if (event) {
        out += (0x634A..0x634B) + (0x594A..0x594B)
        for (k in 0 until 12) out += (0x06..0x09).map { GameState.LEGIONS + 20 * k + it }
        for (f in 0 until 3) out += (0x00..0x05).map { GameState.FLEETS + 12 * f + it } + (GameState.FLEETS + 12 * f + 0x0A)
    }
    return turnAddresses(ds).filter { it !in out }
}

/**
 * `tools/turn.py check` for `captures/[dir]/tNNN` through the port's End Turn: [mapHandoff], the before.bin state
 * (+ garrison, + `3D2E..3D9B`), the ghost/stale seams, the battle/duel chain, a click at (160,100) per wait
 * ([onWait] runs before each, with the click index), then [compare] and the trace ([keep] of the expected one).
 * Null only without game data or captures; a missing capture file throws.
 */
internal fun replayTurn(
    dir: String,
    turn: Int,
    compare: Compare,
    keep: (String) -> Boolean = { true },
    onWait: GameMachine.(Int) -> Unit = {},
): TurnRun? {
    val re = TestData.reDirOrSkip() ?: return null
    TestData.dataDirOrSkip() ?: return null
    val captures = File(re, "captures")
    val base = "%s/t%03d".format(dir, turn)
    val before = DsImage(File(captures, "$base-before.bin").readBytes())
    val after = DsImage(File(captures, "$base-after.bin").readBytes())
    val expected = TurnTraces.getValue(dir to turn)
    val hooks = ChainHooks(captures, base)
    val problems = mutableListOf<String>()
    lateinit var endTurn: EndTurn
    val ghost = File(captures, "$base-ghost.json").takeIf { it.exists() }?.let { jsonInt(it.readText(), "dest")!! }
    var done = false
    val m = mapHandoff { run ->
        val ds = run.m.ds
        ds.copyTurn(before, garrison = true)
        problems += ds.differences(before, READ_SET.flatten()).map { "read set: $it" }
        endTurn = EndTurn(run.m, hooks)
        ghost?.let { endTurn.ghostDest = it }
        File(captures, "$base-stale.json").takeIf { it.exists() }?.let { endTurn.staleWord = jsonInt(it.readText(), "slot")!! }
        hooks.turn = endTurn
        with(endTurn) { play() }
        done = true
        waitInput(run.m)
    }?.m ?: return null
    var clicks = 0
    while (!done) {
        assertTrue(clicks < 30, "$base: End Turn stalled after $clicks clicks")
        m.onWait(clicks)
        m.click(160, 100)
        clicks++
    }
    problems += hooks.problems
    ghost?.let {
        assertEquals(it, endTurn.ghostDest, "$base ghost seam")
        assertTrue(endTurn.trace.any { e -> e.endsWith(": the ghost, to $it") }, "$base: the ghost seam was not read")
    }
    problems += when (compare) {
        Compare.Economy -> m.ds.differences(after, economyAddresses())
        Compare.NoEvents -> m.ds.differences(after, noEventsAddresses(m.ds, expected.any { it.startsWith("event ") }))
        Compare.Full -> m.ds.turnEquals(after)
    }.map { "$base after: $it" }
    val want = expected.filter(keep)
    val got = endTurn.trace.filter(keep)
    if (got != want) problems += "$base trace: ours $got, turn.py $want"
    return TurnRun(endTurn.trace.toList(), problems, clicks, hooks.battles, hooks.duels, m.ds, after)
}

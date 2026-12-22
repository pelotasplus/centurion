package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.importShippedSaves
import pl.pelotasplus.centurion.strategic.EndTurn
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.Parley
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.anchor
import pl.pelotasplus.centurion.strategic.localLegionMove
import pl.pelotasplus.centurion.strategic.locationAt
import pl.pelotasplus.centurion.strategic.yesNo
import pl.pelotasplus.centurion.strategic.messageBox
import pl.pelotasplus.centurion.strategic.strategicLoop
import pl.pelotasplus.centurion.text.TextLayout
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Shared helpers for the Plan 3b panel tests (goldens, input, captures, `59D4` boxes). */

/**
 * The real 3a–3c flows with `landBattle` / `seaDuel` / `parley` recorded in [calls] as "landBattle(p,k,e)" /
 * "seaDuel(f,a)" / "parley(p,k)" and answered by [land] / [duel] / [talk] (defaults = the interface defaults).
 */
internal open class ScriptedHooks(
    val calls: MutableList<String> = mutableListOf(),
    val land: (p: Int, k: Int, e: Int) -> Boolean = { _, _, _ -> false },
    val duel: (f: Int, a: Int) -> Int = { _, _ -> 0 },
    val talk: (p: Int, k: Int) -> Int = { _, _ -> 0 },
) : GameHooks() {
    override suspend fun GameScheduler.landBattle(m: GameMachine, p: Int, legion: Int, enemy: Int): Boolean {
        calls += "landBattle($p,$legion,$enemy)"
        return land(p, legion, enemy)
    }

    override suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int {
        calls += "seaDuel($player,$ai)"
        return duel(player, ai)
    }

    override suspend fun GameScheduler.parley(m: GameMachine, p: Int, legion: Int): Int {
        calls += "parley($p,$legion)"
        return talk(p, legion)
    }

    override suspend fun GameScheduler.parade(m: GameMachine) {
        calls += "parade"
    }
}

/** [ScriptedHooks] whose End Turn keeps its [EndTurn] in [turns] (for the trace; `GameHooks.endTurn` drops it). */
internal class TurnHooks : ScriptedHooks() {
    val turns = mutableListOf<EndTurn>()
    override suspend fun GameScheduler.endTurn(m: GameMachine) {
        val t = EndTurn(m, this@TurnHooks)
        turns += t
        with(t) { play() }
    }
}

/** [ScriptedHooks] whose `08EF` chain counts its returns: [ended] stays 0 while `382A` waits. */
internal class Chain(calls: MutableList<String> = mutableListOf()) : ScriptedHooks(calls) {
    var ended = 0
    override suspend fun GameScheduler.localLegions(m: GameMachine, loc: Int) {
        localLegionMove(m, loc, this@Chain)
        ended++
    }
}

/** Reads integer field [name] from a small capture `args.json`. */
internal fun jsonInt(text: String, name: String): Int? = Regex("\"$name\": (-?\\d+)").find(text)?.groupValues?.get(1)?.toInt()

/**
 * Shared battle chaining (`tools/turn.py` `chain_battle` / `tools/nego.py` `fight`): asserts `args.json`, compares
 * `entry.bin` into [problems], copies `after.bin` into [m]'s DS, and returns true when the player won (`C2A0 == 0`).
 */
internal fun chainBattle(
    m: GameMachine,
    dir: File,
    p: Int,
    legion: Int,
    enemy: Int,
    problems: MutableList<String>,
    compare: DsImage.(DsImage) -> List<String>,
    copy: DsImage.(DsImage) -> Unit,
    label: String = dir.name,
): Boolean {
    val args = File(dir, "args.json").readText()
    assertEquals(listOf(p, legion, enemy), listOf("province", "legion", "enemy").map { jsonInt(args, it) }, "$label args")
    problems += m.ds.compare(DsImage(File(dir, "entry.bin").readBytes())).map { "$label entry: $it" }
    val after = DsImage(File(dir, "after.bin").readBytes())
    m.ds.copy(after)
    return after.u16(0xC2A0) == 0
}

/** [ScriptedHooks] running the real [Parley.talk] and optionally chaining one land battle capture. */
internal class NegoHooks(val captures: File? = null, val battle: String? = null) : ScriptedHooks() {
    val parleys = mutableListOf<Parley>()
    val problems = mutableListOf<String>()

    override suspend fun GameScheduler.parley(m: GameMachine, p: Int, legion: Int): Int {
        calls += "parley($p,$legion)"
        val parley = Parley(m, p, legion, this@NegoHooks)
        parleys += parley
        return with(parley) { talk() }
    }

    override suspend fun GameScheduler.landBattle(m: GameMachine, p: Int, legion: Int, enemy: Int): Boolean {
        calls += "landBattle($p,$legion,$enemy)"
        val b = battle ?: return false
        val dir = requireNotNull(captures) { "battle \"$b\" requires captures dir" }
        return chainBattle(m, File(dir, b), p, legion, enemy, problems, { stateEquals(it) }, { copyState(it) }, label = b)
    }
}

private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

/** [mapHandoff], then [before] and MAIN's loop with [hooks]. */
internal fun mapLoop(
    noMouse: Boolean = false,
    hooks: StrategicHooks = GameHooks(),
    saves: SaveStorage = MemorySaveStorage(),
    before: suspend GameScheduler.(MapRun) -> Unit = {},
): MapRun? = mapHandoff(noMouse, saves = saves) { before(it); strategicLoop(it.m, hooks) }

/** Full screen against `golden/[name].png`. */
internal fun GameMachine.checkGolden(name: String, fb: Framebuffer = display.screen) {
    val argb = fb.toArgb(display.dac.toPalette())
    assertNull(compareGolden(argb, File(goldenDir, "$name.png").path), name)
    println("$name: %,d/%,d pixels equal".format(Locale.ROOT, argb.size, argb.size))
}

/** Inclusive rect of [fb] against the same rect of a 320x200 golden. */
internal fun GameMachine.checkGoldenRect(
    name: String, x1: Int, y1: Int, x2: Int, y2: Int, fb: Framebuffer = display.screen,
) {
    val img = ImageIO.read(File(goldenDir, "$name.png"))
    val argb = fb.toArgb(display.dac.toPalette())
    for (y in y1..y2) for (x in x1..x2) {
        assertEquals(img.getRGB(x, y) and 0xFFFFFF, argb[y * 320 + x] and 0xFFFFFF, "$name at $x,$y")
    }
    val n = (x2 - x1 + 1) * (y2 - y1 + 1)
    println("$name ($x1,$y1)-($x2,$y2): %,d/%,d pixels equal".format(Locale.ROOT, n, n))
}

/** One action, then 3 ticks. */
internal fun GameMachine.key(a: GameAction) {
    post(a)
    repeat(3) { tick() }
}

internal fun GameMachine.char(c: Char) = key(GameAction.Char(c.code))

internal fun GameMachine.esc() = key(GameAction.Cancel)

/** One step per tap: press (A5 = 1 on the first), release next tick, then 11 ticks (`5901` step period). */
internal fun GameMachine.tap(bits: Int) {
    post(GameAction.Direction(bits, true))
    tick()
    post(GameAction.Direction(bits, false))
    repeat(11) { tick() }
}

internal fun GameMachine.moveTo(x: Int, y: Int) {
    post(GameAction.PointerMove(x, y))
    tick()
}

/** Move, press, release, 3 ticks. */
internal fun GameMachine.click(x: Int, y: Int, button: Int = 1) {
    post(GameAction.PointerMove(x, y))
    post(GameAction.PointerButton(button, true))
    tick()
    post(GameAction.PointerButton(button, false))
    repeat(3) { tick() }
}

/**
 * Holds [bits] until [done], at most [limit] ticks (Q-INPUT-02: 8 px per 2 ticks), then releases. [repeat] sends the
 * make code twice, as a typematic repeat: after a release `A5` is FF, so a single make leaves it 0 and `3603` drops
 * the bit (`A2 ^= A3`) after one step.
 */
internal fun GameMachine.hold(bits: Int, limit: Int = 20, repeat: Boolean = false, done: GameMachine.() -> Boolean) {
    post(GameAction.Direction(bits, true))
    if (repeat) post(GameAction.Direction(bits, true))
    var n = 0
    while (!done()) {
        assertTrue(n++ < limit, "pointer stalled at ${ds.u16(0xB6)},${ds.u16(0xB8)}")
        tick()
    }
    post(GameAction.Direction(bits, false))
    tick()
}

/** Keypad until the pointer is within a step of [loc]'s anchor, on [loc]. */
internal fun GameMachine.steer(loc: Int) {
    val (x, y) = anchor(ds, loc)
    hold(if (ds.s16(0xB6) < x) 1 else 2, 60, true) { kotlin.math.abs(ds.s16(0xB6) - x) < 8 }
    hold(if (ds.s16(0xB8) < y) 4 else 8, 60, true) { kotlin.math.abs(ds.s16(0xB8) - y) < 8 }
    assertEquals(loc, locationAt(ds.s16(0xB6), ds.s16(0xB8)))
}

/** Pokes the rank `DS:5971`. */
internal fun GameMachine.rank(r: Int) = ds.w8(0x5971, r)

/** The `11DC` item labels (`116A/1176/1182`) as `2A32` rewrites them. */
internal fun GameMachine.shipLabels() = listOf(0x116A, 0x1176, 0x1182).map { ds.cstr(ds.u16(it)) }

/** No-mouse map (pointer at (125,114)): Right held to x 133, Down to y 122 (Q-INPUT-02), Space -> Italia's panel. */
internal fun GameMachine.noMouseItalia() {
    assertEquals(125 to 114, ds.u16(0xB6) to ds.u16(0xB8))
    hold(1) { ds.u16(0xB6) == 133 }
    hold(4) { ds.u16(0xB8) == 122 }
    assertEquals(133 to 122, ds.u16(0xB6) to ds.u16(0xB8))
    key(GameAction.Char(' '.code))
}

/** Scatters the save chunks of game file [file] into DS. */
internal fun MapRun.loadSave(file: String) = SaveChunks.scatter(m.ds, TestData.readGameFile(dir, file))

/** Memory save storage pre-populated with the shipped `0/1/2.CSV` saves from [dir]. */
internal fun shippedSaves(dir: File): MemorySaveStorage =
    MemorySaveStorage().also { importShippedSaves(TestData.source(dir), it) }

/** `captures/[path]` of the RE repo, or null (SKIPPED) without it. */
internal fun capture(path: String): DsImage? =
    TestData.reDirOrSkip()?.let { DsImage(File(it, "captures/$path").readBytes()) }

/**
 * RGB pixels of `captures/[path]`, a 320x240 DOSBox shot, as the 320x200 it was scaled from: shot row y is game row
 * y * 5 / 6, unblended, so nothing is lost. Null (SKIPPED) without the RE repo.
 */
internal fun scaledShot(path: String): IntArray? {
    val file = File(TestData.reDirOrSkip() ?: return null, "captures/$path")
    val img = ImageIO.read(file)
    assertEquals(320 to 240, img.width to img.height, path)
    val out = IntArray(320 * 200)
    for (y in 0 until 240) for (x in 0 until 320) {
        val c = img.getRGB(x, y) and 0xFFFFFF
        val at = y * 5 / 6 * 320 + x
        if (y % 6 == 1) assertEquals(out[at], c, "$path is blended at $x,$y") else out[at] = c
    }
    return out
}

/** Pixels of the screen that differ from [shot], as (x, y). */
internal fun GameMachine.differencesFrom(shot: IntArray): List<Pair<Int, Int>> {
    val argb = display.screen.toArgb(display.dac.toPalette())
    return argb.indices.filter { argb[it] and 0xFFFFFF != shot[it] }.map { it % 320 to it / 320 }
}

/**
 * The `59D4` box for [text] is on screen: its rect (as [messageBox]) equals, pixel for pixel, the same box drawn by
 * [messageBox] on a copy of this machine (DS bytes, screen pixels, assets) after one tick.
 */
internal fun GameMachine.assertBox(text: String) {
    val font = gfx.font()
    val footer = ds.cstr(ds.u16(0x3E40))
    val r = TextLayout.rect(font, text, 0x9F, 0x63, 1, TextLayout.measure(font, footer))
    val x1 = r[0] - 7; val y1 = r[1] - 7; val x2 = r[2] + 7; val y2 = r[3] + 7
    val copy = GameMachine(DsImage(ds.bytes.copyOf()), assets, strategic = strategic)
    display.screen.pixels.copyInto(copy.display.screen.pixels)
    copy.start { messageBox(copy, text) }
    copy.tick()
    for (y in y1..y2) for (x in x1..x2) {
        assertEquals(copy.display.screen.get(x, y), display.screen.get(x, y), "box \"$text\" at $x,$y")
    }
}

/**
 * The `5C20` box for [text] is on screen: `DS:3E5A` is its layout and its rect equals, pixel for pixel, the same box
 * drawn by [yesNo] on a copy of this machine after one tick.
 */
internal fun GameMachine.assertYesNoBox(text: String) {
    val r = TextLayout.rect(gfx.font(), text, 0x9F, 0x63, 1, 0x4A)
    val box = listOf(r[0] - 7, r[1] - 7, r[2] + 7, r[3] + 7)
    assertEquals(box, List(4) { ds.u16(0x3E5A + 2 * it) }, "yes/no rect")
    val copy = GameMachine(DsImage(ds.bytes.copyOf()), assets, strategic = strategic)
    display.screen.pixels.copyInto(copy.display.screen.pixels)
    copy.start { yesNo(copy, text) }
    copy.tick()
    for (y in box[1]..box[3]) for (x in box[0]..box[2]) {
        assertEquals(copy.display.screen.get(x, y), display.screen.get(x, y), "yes/no \"$text\" at $x,$y")
    }
}

/** Pixels of the inclusive rect. */
internal fun GameMachine.rect(x1: Int, y1: Int, x2: Int, y2: Int) =
    (y1..y2).flatMap { y -> (x1..x2).map { x -> display.screen.get(x, y) } }

/** A point of [loc] off its anchor, so a warp to the anchor is visible. */
internal fun GameMachine.offAnchor(loc: Int): Pair<Int, Int> {
    val (x, y) = anchor(ds, loc)
    return listOf(3 to 2, -3 to 2, 3 to -2, -3 to -2, 2 to 0, 0 to 2).map { (dx, dy) -> x + dx to y + dy }
        .first { (px, py) -> locationAt(px, py) == loc }
}

/** The game pointer `B6/B8`. */
internal fun GameMachine.pointer() = ds.u16(0xB6) to ds.u16(0xB8)

/** Pixels within 10 of [loc]'s anchor (the mark, sprite #3 hotspot (2,9), lies inside). */
internal fun GameMachine.around(loc: Int) = anchor(ds, loc).let { (x, y) -> rect(x - 10, y - 10, x + 10, y + 10) }

internal fun GameMachine.clickAnchor(loc: Int, button: Int = 1) = anchor(ds, loc).let { (x, y) -> click(x, y, button) }

/** What `tools/turn.py` compares: the save chunks, the RNG `C8..CB`, `3D9C` and slot 6, the Marauding Fleet `1156..1161`. */
private val stateExtras = listOf(0xC8 to 4, 0x3D9C to 1, 0x1156 to 12)

internal fun stateRanges(ds: DsImage) = SaveChunks.table(ds) + stateExtras

/** Legion slot 12, Rome's garrison `1A08..1A1B` (no save holds it). */
internal val GARRISON_RANGE = 0x1A08 to 20

/** `tools/turn.py` `diff` for End Turn: the save chunks, `C8..CB`, `3D9C` and the garrison (no slot 6). */
internal fun turnRanges(ds: DsImage) = SaveChunks.table(ds) + listOf(0xC8 to 4, 0x3D9C to 1, GARRISON_RANGE)

/** Copies [from]'s game state (as [stateEquals] compares it) into this DS. */
internal fun DsImage.copyState(from: DsImage) {
    SaveChunks.scatter(this, SaveChunks.gather(from))
    for ((at, n) in stateExtras) from.bytes.copyInto(bytes, at, at, at + n)
}

/** The bytes of [addresses] that differ from [other], as "DS:xxxx ours/theirs". */
internal fun DsImage.differences(other: DsImage, addresses: Iterable<Int>): List<String> =
    addresses.distinct().filter { u8(it) != other.u8(it) }
        .map { "DS:%04X %02X/%02X".format(Locale.ROOT, it, u8(it), other.u8(it)) }

private fun List<Pair<Int, Int>>.addresses() = flatMap { (at, n) -> at until at + n }

/** The state bytes that differ from [other], as "DS:xxxx ours/theirs"; empty when equal. */
internal fun DsImage.stateEquals(other: DsImage): List<String> = differences(other, stateRanges(this).addresses())

/** As [stateEquals] over [turnRanges]. */
internal fun DsImage.turnEquals(other: DsImage): List<String> = differences(other, turnRanges(this).addresses())

/** The addresses of [turnRanges]. */
internal fun turnAddresses(ds: DsImage): List<Int> = turnRanges(ds).addresses()

/**
 * `ov5:B4C6`'s duel outcome from the ships in [ds] (`tools/turn.py` `chain_duel`): both fleets left → 4, else
 * bit 0 = [player] sunk, bit 1 = [ai] sunk (Σ ships u16).
 */
internal fun duelOutcome(ds: DsImage, player: Int, ai: Int): Int {
    val s = GameState(ds)
    val pl = (0 until 3).sumOf { s.ships(player, it) } and 0xFFFF != 0
    val en = (0 until 3).sumOf { s.ships(ai, it) } and 0xFFFF != 0
    return if (pl && en) 4 else (if (pl) 0 else 1) or (if (en) 0 else 2)
}

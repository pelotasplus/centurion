package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.StrategicHooks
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
}

private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

/** [mapHandoff], then [before] and MAIN's loop with [hooks]. */
internal fun mapLoop(
    noMouse: Boolean = false,
    hooks: StrategicHooks = GameHooks(),
    before: suspend GameScheduler.(MapRun) -> Unit = {},
): MapRun? = mapHandoff(noMouse) { before(it); strategicLoop(it.m, hooks) }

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

/** Scatters the save chunks of game file [file] into DS. */
internal fun MapRun.loadSave(file: String) = SaveChunks.scatter(m.ds, TestData.readGameFile(dir, file))

/** `captures/[path]` of the RE repo, or null (SKIPPED) without it. */
internal fun capture(path: String): DsImage? =
    TestData.reDirOrSkip()?.let { DsImage(File(it, "captures/$path").readBytes()) }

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

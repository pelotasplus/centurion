package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.MenuDesc
import pl.pelotasplus.centurion.strategic.NEGO_MENU
import pl.pelotasplus.centurion.strategic.NegoWait
import pl.pelotasplus.centurion.strategic.banner
import pl.pelotasplus.centurion.strategic.moveLegion
import pl.pelotasplus.centurion.strategic.waitInput
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** One recorded negotiation from plan 3e appendix A (`captures/`-relative paths, legion 0). */
internal class NegoVector(
    val name: String,
    val before: String,
    val after: String,
    val prov: Int,
    val panel: Int,
    val choices: List<Int>,
    val battle: String? = null,
    val blinks: Int = 0,
    val outcome: String,
    val lines: List<String>,
)

/** Outcome of one [replayNego] run. */
internal class NegoRun(
    val m: GameMachine,
    val hooks: NegoHooks,
    val problems: List<String>,
    val waits: List<NegoWait>,
    val songs: List<Int>,
)

/**
 * `tools/nego.py check` through the port's `moveLegion` -> `enterProvince` -> `Parley.talk`: [mapHandoff], [v.before],
 * [banner] for [v.panel], click/steer to [v.prov], then drive each [NegoWait] (calling [onWait] before the wait's
 * input) until `moveLegion` ends; asserts outcome and leader trace and returns DS/hook problems plus waits.
 * Returns null only when game data or captures are absent; a missing capture file throws.
 */
internal fun replayNego(
    v: NegoVector,
    noMouse: Boolean = false,
    onWait: NegoRun.(NegoWait, Int) -> Unit = { _, _ -> },
): NegoRun? {
    val re = TestData.reDirOrSkip() ?: return null
    TestData.dataDirOrSkip() ?: return null
    val captures = File(re, "captures")
    val before = DsImage(File(captures, v.before).readBytes())
    val after = DsImage(File(captures, v.after).readBytes())
    val hooks = NegoHooks(captures, v.battle)
    var done = false
    val mapRun = mapHandoff(noMouse) { run ->
        run.m.ds.copyState(before)
        banner(run.m, v.panel)
        moveLegion(run.m, 0, hooks)
        done = true
        waitInput(run.m)
    } ?: return null
    val m = mapRun.m

    if (noMouse) {
        m.steer(v.prov)
        m.key(GameAction.Char(' '.code))
    } else {
        m.clickAnchor(v.prov)
    }

    val waits = mutableListOf<NegoWait>()
    var j = 0
    if (v.choices.isEmpty()) {
        repeat(5) { m.tick() }
        if (noMouse) m.char('x') else m.click(0x9F, 0x63)
        var ticks = 0
        while (!done) {
            assertTrue(ticks++ < 4000, "${v.name}: stalled")
            m.tick()
        }
    } else {
        while (!done) {
            var ticks = 0
            while (!done && hooks.parleys.lastOrNull()?.waiting == null) {
                assertTrue(ticks++ < 4000, "${v.name}: stalled")
                m.tick()
            }
            if (done) break
            val w = hooks.parleys.last().waiting!!
            val index = waits.size
            waits += w
            NegoRun(m, hooks, hooks.problems, waits, mapRun.songs).onWait(w, index)
            if (done || hooks.parleys.last().waiting != w) continue
            val d = MenuDesc(m.ds, NEGO_MENU)
            when (w) {
                NegoWait.Menu -> {
                    val i = v.choices[j++] - 1
                    if (noMouse) m.char(d.hotkey(i).toChar())
                    else m.click(d.x1 + d.boxX1(i) + 1, d.y1 + d.boxY1(i) + 1)
                }
                NegoWait.Click -> {
                    if (noMouse) m.char('x')
                    else m.click(d.x1 + d.boxX1(0) + 1, d.y1 + d.boxY1(0) + 1)
                }
                NegoWait.Key -> {
                    awaitDraws(m, v.blinks, "${v.name}: stalled in Key")
                    m.char('x')
                }
            }
        }
    }

    val problems = buildList {
        addAll(hooks.problems)
        addAll(m.ds.stateEquals(after).map { "${v.name} after: $it" })
        if (j < v.choices.size) add("${v.name}: choices left (${v.choices.size - j})")
    }
    val portOutcome = if (hooks.parleys.isEmpty()) {
        "revolt, " + if (GameState(m.ds).legionLoc(0) == v.prov) "won" else "lost"
    } else {
        hooks.parleys.single().outcome
    }
    assertEquals(v.outcome, portOutcome, "${v.name} outcome")
    assertEquals(v.lines, hooks.parleys.singleOrNull()?.trace ?: emptyList(), "${v.name} trace")
    return NegoRun(m, hooks, problems, waits, mapRun.songs)
}

/** Ticks [m] until `m.rng.state()` changes [count] times. */
internal fun awaitDraws(m: GameMachine, count: Int, label: String = "stalled waiting for $count draws") {
    var draws = 0
    var rng = m.rng.state()
    var ticks = 0
    while (draws < count) {
        assertTrue(ticks++ < 4000 * (count + 1), "$label (at $draws)")
        m.tick()
        val now = m.rng.state()
        if (now != rng) {
            rng = now
            draws++
        }
    }
}

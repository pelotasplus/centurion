package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.NoHooks
import pl.pelotasplus.centurion.strategic.strategicLoop
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** MAIN `07EF` loop on real data: Esc and the date panel `DS:3C4A` (277,2,317,18; map-new.bin) open `1A8B`;
 * goldens and the Quit hotkey as ControlMenuGoldenTest. */
class StrategicLoopDataTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private class Loop { var outcome: MapOutcome? = null; lateinit var m: GameMachine }

    private fun loop(): Loop? {
        val l = Loop()
        l.m = mapHandoff { l.outcome = strategicLoop(it.m, NoHooks) }?.m ?: return null
        return l
    }

    private fun GameMachine.post3(vararg a: GameAction) {
        a.forEach { post(it) }
        repeat(4) { tick() }
    }

    private fun GameMachine.assertControlMenu() =
        assertNull(compareGolden(display.screen.toArgb(display.dac.toPalette()), File(goldenDir, "control-menu.png").path))

    @Test
    fun escOpensTheControlMenuAndQuitEndsTheLoop() {
        val r = loop() ?: return
        val m = r.m
        m.post3(GameAction.PointerMove(155, 92))
        m.post3(GameAction.Cancel)
        m.assertControlMenu()
        m.post3(GameAction.Char('q'.code))
        assertNull(r.outcome)
        m.post3(GameAction.Char('y'.code))
        assertEquals(MapOutcome.Quit, r.outcome)
    }

    /** `0932` sends Esc to `0828`, the date panel's path: same screen with the pointer at (277,2). */
    @Test
    fun datePanelClickIsEsc() {
        val byClick = loop() ?: return
        byClick.m.post3(GameAction.PointerMove(277, 2), GameAction.PointerButton(1, true), GameAction.PointerButton(1, false))
        val byEsc = loop() ?: return
        byEsc.m.post3(GameAction.PointerMove(277, 2))
        byEsc.m.post3(GameAction.Cancel)
        assertContentEquals(byEsc.m.display.screen.pixels, byClick.m.display.screen.pixels)
        byClick.m.post3(GameAction.Char('q'.code))
        byClick.m.post3(GameAction.Char('y'.code))
        assertEquals(MapOutcome.Quit, byClick.outcome)
    }
}

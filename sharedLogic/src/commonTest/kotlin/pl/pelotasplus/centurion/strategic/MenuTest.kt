package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.DsImage
import kotlin.test.Test
import kotlin.test.assertEquals

class MenuTest {
    private fun machine(noMouse: Boolean = false, disabled: Int = -1) = GameMachine(
        SyntheticBoot.ds().also {
            MainStartup.apply(it, BootOptions(biosTicks = 4, noMouse = noMouse))
            it.menu(disabled)
        },
        SyntheticBoot.assets(),
    )

    private class Run { var result = -1; var at = -1L }

    private fun run(m: GameMachine, current: Int = 0, delay: Int = 0): Run {
        val r = Run()
        m.start {
            if (delay > 0) waitTicks(delay)
            r.result = runMenu(m, MenuDesc(m.ds, MENU), current)
            r.at = m.ticks
        }
        return r
    }

    private fun click(m: GameMachine, x: Int, y: Int, button: Int = 1) {
        m.post(GameAction.PointerMove(x, y))
        m.post(GameAction.PointerButton(button, true))
        m.post(GameAction.PointerButton(button, false))
    }

    // Item k's box on screen: x 12..144, y 102 + 10k .. 112 + 10k (menu (6,79) + box (6,23+10k)-(138,33+10k)).

    @Test
    fun clickInsideBox1Returns1() {
        val m = machine()
        val r = run(m)
        click(m, 22, 117)
        repeat(4) { m.tick() }
        assertEquals(1, r.result)
    }

    @Test
    fun clickOnSharedRowPicksUpperItem() {
        // 8238 is inclusive and 552B scans from item 0: y 112 is box 0's y2 and box 1's y1.
        val m = machine()
        val r = run(m)
        click(m, 22, 112)
        repeat(4) { m.tick() }
        assertEquals(0, r.result)
    }

    @Test
    fun clickOnGapKeepsWaiting() {
        // x 8 is inside the menu rect (6..156) but left of every box (12..144): 552B -> 0x100.
        val m = machine()
        val r = run(m)
        click(m, 8, 117)
        repeat(5) { m.tick() }
        assertEquals(-1, r.result)
    }

    @Test
    fun clickOutsideMenuKeepsWaiting() {
        val m = machine()
        val r = run(m)
        click(m, 200, 117)
        repeat(5) { m.tick() }
        assertEquals(-1, r.result)
    }

    @Test
    fun heldButtonOnGapKeepsWaitingOneIterationPerTick() {
        val m = machine()
        val r = run(m)
        m.post(GameAction.PointerMove(8, 117))
        m.post(GameAction.PointerButton(1, true))
        repeat(5) { m.tick() }
        assertEquals(-1, r.result)
        assertEquals(5L, m.ticks)
    }

    @Test
    fun hotkeyIsUpperCased() {
        val m = machine()
        val r = run(m)
        m.post(GameAction.Char('b'.code))
        repeat(3) { m.tick() }
        assertEquals(1, r.result)
    }

    @Test
    fun escReturnsFF() {
        // 55D5: no item matched and the key is 0x1B -> 0xFF.
        val m = machine()
        val r = run(m)
        m.post(GameAction.Cancel)
        repeat(3) { m.tick() }
        assertEquals(0xFF, r.result)
    }

    @Test
    fun unknownKeyKeepsWaiting() {
        val m = machine()
        val r = run(m)
        m.post(GameAction.Char('z'.code))
        repeat(5) { m.tick() }
        assertEquals(-1, r.result)
        m.post(GameAction.Char('a'.code))
        repeat(3) { m.tick() }
        assertEquals(0, r.result)
    }

    @Test
    fun rightClickOnItemKeepsWaiting() {
        // 54EB: not Left -> 5593(C07F), and 359B left C07F = 0.
        val m = machine()
        val r = run(m)
        click(m, 22, 117, button = 2)
        repeat(5) { m.tick() }
        assertEquals(-1, r.result)
    }

    @Test
    fun Q_MENU_01_disabledPickable() {
        val m = machine(disabled = 2)
        val r = run(m)
        m.post(GameAction.Char('c'.code))
        repeat(3) { m.tick() }
        assertEquals(2, r.result)

        val m2 = machine(disabled = 2)
        val r2 = run(m2)
        click(m2, 22, 127)
        repeat(4) { m2.tick() }
        assertEquals(2, r2.result)
    }

    @Test
    fun pickIsDrawnLit() {
        // 550D: 585B(menu, k, FFFF) -> label in 0x0F; the synthetic font is a solid block from (x + 11, y).
        val m = machine()
        m.ds.bytes.copyInto(m.ds.bytes, 0x9B56, SyntheticBoot.FONT0_DS, SyntheticBoot.FONT0_DS + 10)
        run(m)
        m.post(GameAction.Char('b'.code))
        repeat(3) { m.tick() }
        assertEquals(m.tables.map(m.ds.u8(0x9B6A) and 0x3F, 0x0F), m.display.screen.get(6 + 6 + 11, 79 + 33))
    }

    @Test
    fun noMouse_downHeldMovesEveryTenTicks() {
        // slice18/panels/nomouse-ticks.txt: with A2 = 4 held the move at 5927 repeats every 10 ticks.
        val m = machine(noMouse = true)
        m.timer.mark0()
        m.post(GameAction.Direction(4, true))
        run(m, delay = 10)
        val moves = mutableListOf<Pair<Long, Int>>()
        var last = -1
        repeat(40) {
            m.tick()
            val now = lit(m)
            if (now != last) moves += m.ticks to now
            last = now
        }
        assertEquals(listOf(10L to 1, 20L to 2, 30L to 0, 40L to 1), moves)
    }

    @Test
    fun noMouse_upAtZeroWrapsToLast() {
        // 5940: si == 0 -> si = count, then dec.
        val m = machine(noMouse = true)
        m.timer.mark0()
        m.post(GameAction.Direction(8, true))
        run(m, delay = 10)
        repeat(10) { m.tick() }
        assertEquals(2, lit(m))
    }

    @Test
    fun noMouse_diagonalDoesNotMove() {
        // 5932/594C compare A2 for equality: KP7 (A2 = 0x0A) moves neither way.
        val m = machine(noMouse = true)
        m.timer.mark0()
        m.post(GameAction.Direction(0x0A, true))
        val r = run(m, delay = 10)
        repeat(40) { m.tick() }
        assertEquals(0x0A, m.ds.u8(0xA2))
        assertEquals(0, lit(m))
        assertEquals(-1, r.result)
    }

    @Test
    fun noMouse_enterReturnsCurrentAfterTheMove() {
        // One 5918 pass moves first, then reads the key: Down then Enter at entry returns 1.
        val m = machine(noMouse = true)
        m.timer.mark0()
        m.post(GameAction.Direction(4, true))
        m.post(GameAction.Confirm)
        val r = run(m, delay = 10)
        repeat(10) { m.tick() }
        assertEquals(1, r.result)
        assertEquals(10L, r.at)
    }

    @Test
    fun noMouse_selectKeysReturnCurrent() {
        // 5985..599A: '+', Enter, Insert (0x10) and Space return si.
        for (a in listOf(GameAction.Char('+'.code), GameAction.Confirm, GameAction.Key(0x52, 0, true), GameAction.Char(' '.code))) {
            val m = machine(noMouse = true)
            val r = run(m, current = 2)
            m.post(a)
            repeat(3) { m.tick() }
            assertEquals(2, r.result, a.toString())
        }
    }

    @Test
    fun noMouse_hotkeyMovesTheLightAndReturns() {
        val m = machine(noMouse = true)
        val r = run(m)
        m.post(GameAction.Char('c'.code))
        repeat(3) { m.tick() }
        assertEquals(2, r.result)
        assertEquals(2, lit(m))
        assertEquals(m.ds.u16(0x6346), m.display.screen.get(MARK_X, markY(0)))
    }

    @Test
    fun noMouse_escUnlightsAndReturnsFF() {
        // 59B7 unlights si; 585B(menu, 0xFF, lit) draws nothing.
        val m = machine(noMouse = true)
        val r = run(m, current = 1)
        m.post(GameAction.Cancel)
        repeat(3) { m.tick() }
        assertEquals(0xFF, r.result)
        assertEquals(-1, lit(m))
    }

    @Test
    fun noMouse_unknownKeyKeepsWaiting() {
        val m = machine(noMouse = true)
        val r = run(m)
        m.post(GameAction.Char('z'.code))
        repeat(5) { m.tick() }
        assertEquals(-1, r.result)
        assertEquals(0, lit(m))
    }

    @Test
    fun drawMenuMouseFlagBarAndDeactivate() {
        // 56B6 with a mouse and flag != 0: columns x + 2, 4, 6 (x = 12) from y 102 to the last y2 - 1 = 131.
        val m = machine()
        val d = MenuDesc(m.ds, MENU)
        m.gfx.drawMenu(d, 2, m.assets)
        val s = m.display.screen
        for (x in listOf(14, 16, 18)) assertEquals(8, s.get(x, 110), "x $x")
        assertEquals(8, s.get(13, 102)); assertEquals(8, s.get(19, 131))
        // 57F7: the strip (12, 102)-(20, 131) back to DS:6346, active word 0.
        m.gfx.deactivateMenu(d)
        assertEquals(0, d.active)
        for (x in 12..20) assertEquals(m.ds.u16(0x6346), s.get(x, 110), "x $x")
    }

    private fun lit(m: GameMachine): Int =
        (0 until 3).firstOrNull { m.display.screen.get(MARK_X, markY(it)) == 8 } ?: -1

    private fun markY(k: Int) = 79 + 23 + 10 * k + 3

    private fun DsImage.menu(disabled: Int) {
        // struct[menu] (listing "THE PANELS AND THEIR LABELS"): rect, colour, items, title, count, flag, active.
        listOf(6, 79, 156, 197, 0, ITEMS, TITLE).forEachIndexed { i, v -> w16(MENU + 2 * i, v) }
        w8(MENU + 0x0E, 3); w8(MENU + 0x0F, 0xFF); w16(MENU + 0x10, 0xFFFF)
        put(TITLE, "Pick one")
        listOf("Alpha", "Beta", "Gamma").forEachIndexed { k, s ->
            val a = ITEMS + 12 * k
            val label = LABELS + 0x10 * k
            put(label, s)
            w16(a, label); w8(a + 2, 'A'.code + k); w8(a + 3, if (k == disabled) 1 else 0)
            listOf(6, 23 + 10 * k, 138, 33 + 10 * k).forEachIndexed { j, v -> w16(a + 4 + 2 * j, v) }
        }
    }

    private fun DsImage.put(at: Int, s: String) {
        s.forEachIndexed { i, c -> w8(at + i, c.code) }
        w8(at + s.length, 0)
    }

    private companion object {
        const val MENU = 0x7800
        const val ITEMS = 0x7820
        const val TITLE = 0x7860
        const val LABELS = 0x7880
        const val MARK_X = 6 + 6 + 2
    }
}

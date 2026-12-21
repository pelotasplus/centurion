package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.COURAGE_NAMES
import pl.pelotasplus.centurion.strategic.FONT_H
import pl.pelotasplus.centurion.strategic.FONT_L
import pl.pelotasplus.centurion.strategic.FOOTER
import pl.pelotasplus.centurion.strategic.HELD
import pl.pelotasplus.centurion.strategic.KEY
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.strcpy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class BattleCommandBarTest {

    private fun battleMachine(noMouse: Boolean = false): Triple<GameMachine, BattleSim, BattleAssets> {
        val ds = SyntheticBoot.ds().also {
            MainStartup.apply(it, BootOptions(biosTicks = 4, noMouse = noMouse))
        }
        setupBattleDs(ds, noMouse)
        val m = GameMachine(ds, SyntheticBoot.assets())
        m.cursor.setSprite(m.assets.init[0], 0)
        m.gfx.targetBack()
        val sim = BattleSim(ds)
        sim.initGrid()
        val field = Framebuffer().also { it.pixels.fill(3) }
        val assets = BattleAssets(field, emptyList(), TacticsTable(ByteArray(TacticsTable.ROW_SIZE) { 0x80.toByte() }))
        return Triple(m, sim, assets)
    }

    private fun setupBattleDs(ds: DsImage, noMouse: Boolean) {
        // Active font at DS:9B56 (same simple 4x8 font used in BattleRendererTest).
        ds.w16(0x9B56, 0x0200)
        ds.w16(0x9B58, 0x0300)
        ds.w16(0x9B5A, 0x0400)
        ds.w8(FONT_H, 8)
        ds.w8(FONT_L, 2)
        ds.w8(0x9B5E, 1)
        ds.w8(0x9B5F, 0)
        for (ch in 0x20..0x7E) {
            val g = ch - 0x20
            ds.w8(0x0200 + g, 4)
            repeat(8) { row -> ds.w8(0x0400 + g * 8 + row, if (ch == 0x20) 0 else 0x80) }
        }
        ds.w16(0xC0DA, 0); ds.w16(0xC0DC, 0); ds.w16(0xC0DE, 319); ds.w16(0xC0E0, 199)
        ds.w16(PANEL_COLOUR, 7)

        var pool = 0x5400
        fun alloc(s: String): Int {
            val addr = pool
            ds.strcpy(addr, s)
            pool += s.length + 1
            return addr
        }

        // Footer for messageBox (DS:3E40).
        ds.w16(FOOTER, alloc(if (noMouse) "Hit any key to continue" else "Click to continue"))

        // Roman numeral tables (017f:6738).
        val ones = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX")
        val tens = listOf("", "X", "XX", "XXX", "XL", "L", "LX", "LXX", "LXXX", "XC")
        val hundreds = listOf("", "C", "CC", "CCC", "CD", "D", "DC", "DCC", "DCCC", "CM")
        ones.forEachIndexed { idx, s -> ds.w16(0x4F5A + 2 * idx, alloc(s)) }
        tens.forEachIndexed { idx, s -> ds.w16(0x4F6E + 2 * idx, alloc(s)) }
        hundreds.forEachIndexed { idx, s -> ds.w16(0x4F82 + 2 * idx, alloc(s)) }
        ds.strcpy(0x4F54, "OOPS")

        // Unit footprint tables: CAV(2,2), ELE(2,3), INF(2,2), GEN(1,2).
        listOf(2, 2, 2, 1).forEachIndexed { i, v -> ds.w8(UNIT_WIDTH + i, v) }
        listOf(2, 3, 2, 2).forEachIndexed { i, v -> ds.w8(UNIT_DEPTH + i, v) }

        // Command bar rects (DS:748E) & labels (DS:74AE).
        val barRects = listOf(
            intArrayOf(124, 2, 209, 20),
            intArrayOf(289, 2, 317, 20),
            intArrayOf(211, 2, 244, 20),
            intArrayOf(246, 2, 287, 20),
        )
        val barLabels = listOf("Select Roman Unit", "Done", "Melee", "Retreat")
        barRects.forEachIndexed { k, r ->
            for (j in 0 until 4) ds.w16(BAR_RECTS + 8 * k + 2 * j, r[j])
            ds.w16(BAR_LABELS + 2 * k, alloc(barLabels[k]))
        }

        // Command bar message strings & pointers (verified against OVL0 DGROUP).
        ds.w16(0x74B6, alloc("Release"))
        ds.w16(0x74B8, alloc(" The Legion!"))
        ds.w16(0x74BA, alloc(" Cohort"))
        ds.strcpy(0x74D4, "Run Away!\nRun Away!")
        ds.strcpy(0x74E8, "Run Away!")
        ds.strcpy(0x74F2, " ")

        // 12 nearby offsets at DS:74BC..74D3.
        val nearby = listOf(
            1 to 1, 0 to 1, -1 to 1, -1 to 0, -1 to -1, 0 to -1,
            1 to -1, 1 to 0, 2 to 1, 1 to 2, 0 to 2, 2 to 0,
        )
        nearby.forEachIndexed { k, (dx, dy) ->
            ds.w8(NEARBY_OFFSETS + 2 * k, dx and 0xFF)
            ds.w8(NEARBY_OFFSETS + 2 * k + 1, dy and 0xFF)
        }

        // Unit panel strings & pointers.
        listOf("Panicky", "Weak", "Good", "Fierce").forEachIndexed { k, s ->
            ds.w16(COURAGE_NAMES + 2 * k, alloc(s))
        }
        ds.strcpy(0x751A, " Unit")
        ds.strcpy(0x7520, "Panicked")
        ds.strcpy(0x7529, "\nCharisma:")
        ds.strcpy(0x7534, "\nVoice:")
        ds.w16(0x753C, alloc(" Cavalry"))
        ds.w16(0x753E, alloc(" Elephants"))
        ds.w16(0x7540, alloc(" Infantry"))
        ds.w16(0x7542, alloc("General"))
        listOf(4, 12, 15, 9).forEachIndexed { k, c -> ds.w16(0x7544 + 2 * k, c) }

        // Commander 0 ("Scipio", charisma = 12, voice = 8, state = 0).
        ds.w8(BATTLE_COMMANDER, 0)
        ds.w16(GameState.COMMANDERS, alloc("Scipio"))
        ds.w8(GameState.COMMANDERS + 2, 12)
        ds.w8(GameState.COMMANDERS + 3, 8)
        ds.w8(GameState.COMMANDERS + 4, 0)

        // Battle heap pointers.
        ds.w16(BATTLE_UNITS, HEAP_UNITS)
        ds.w16(BATTLE_PENDING, HEAP_PENDING)
        ds.w16(BATTLE_GRID, HEAP_GRID)
        ds.w16(BATTLE_COUNT, 1)
        ds.w16(DRAW_COUNT, 0)
    }

    private fun placeUnit(
        ds: DsImage,
        index: Int,
        side: Int,
        type: Int,
        x: Int,
        y: Int,
        men: Int = 500,
        state: Int = STATE_ORDERS,
        facing: Int = if (side == 0) 3 else 1,
        morale: Int = 80,
        order1: Int = 0xC5,
        order2: Int = 0x80,
        order3: Int = 0x80,
        turning: Int = 0,
    ) {
        if (ds.battleUnitCount() <= index) ds.w16(BATTLE_COUNT, index + 1)
        val p = ds.unitAddr(index)
        ds.w16(p + U_MEN, men)
        ds.w8(p + U_X, x)
        ds.w8(p + U_Y, y)
        ds.w16(p + U_TURNING, turning)
        ds.w8(p + U_ORDER1, order1)
        ds.w8(p + U_ORDER2, order2)
        ds.w8(p + U_ORDER3, order3)
        ds.w8(p + U_ANIM, 0)
        ds.w8(p + U_TYPE, type)
        ds.w8(p + U_SIDE, side)
        ds.w8(p + U_MORALE, morale)
        ds.w8(p + U_STATE, state)
        ds.w8(p + U_FACING, facing)
        ds.w8(p + U_FRAME, 0)
        ds.w8(p + U_CMD, IDLE)
        ds.w8(p + U_NEXT, 0)
        val w = ds.unitWidth(type)
        val d = ds.unitDepth(type)
        val dx = if (facing == 0 || facing == 2) d else w
        val dy = if (facing == 0 || facing == 2) w else d
        for (ix in 0 until dx) {
            for (iy in 0 until dy) {
                ds.setGridCell(x + ix, y + iy, index)
            }
        }
        if (side == 0 && type == GEN) ds.w8(ROMAN_GENERAL, index)
    }

    /** Finds a screen pixel `(sx, sy)` whose `screenToBattleCell(sx, sy)` equals `(gx, gy)`. */
    private fun screenPixelForCell(gx: Int, gy: Int): Pair<Int, Int> {
        val (bx, by) = battleScreenXY(gx, gy)
        for (dy in -6..10) {
            for (dx in -8..8) {
                val sx = (bx + dx).coerceIn(0, 319)
                val sy = (by + dy).coerceIn(0, 199)
                if (screenToBattleCell(sx, sy) == (gx to gy)) return sx to sy
            }
        }
        error("No screen pixel maps to cell ($gx, $gy)")
    }

    private fun runTicks(m: GameMachine, maxTicks: Int, stopWhen: () -> Boolean) {
        repeat(maxTicks) {
            if (stopWhen()) return
            m.tick()
        }
    }

    private fun openBarWithClick(m: GameMachine, sim: BattleSim, assets: BattleAssets, onDone: () -> Unit) {
        m.post(GameAction.PointerButton(1, true))
        m.post(GameAction.PointerButton(1, false))
        m.tick()
        m.tick()
        m.start { checkAndRunCommandBar(m, sim, assets); onDone() }
    }

    @Test
    fun mouseOpenAndBarButtons() {
        // 1. Direct hitCommandBar checks (hotkeys, mouse buttons, no-mouse rect test).
        run {
            val (m, _, _) = battleMachine()
            val ds = m.ds
            ds.w8(KEY, 's'.code); assertEquals(0, hitCommandBar(ds))
            ds.w8(KEY, 'D'.code); assertEquals(1, hitCommandBar(ds))
            ds.w8(KEY, 'm'.code); assertEquals(2, hitCommandBar(ds))
            ds.w8(KEY, 'r'.code); assertEquals(3, hitCommandBar(ds))
            ds.w8(KEY, 0)
            // Inside button 2 ("Melee": 211..244, 2..20) with mouse present: requires BUTTONS != 0.
            ds.w16(MouseDriver.POS_X, 220); ds.w16(MouseDriver.POS_Y, 10)
            ds.w16(MouseDriver.BUTTONS, 0); assertEquals(4, hitCommandBar(ds))
            ds.w16(MouseDriver.BUTTONS, 1); assertEquals(2, hitCommandBar(ds))
            // Outside all 4 rects -> 4.
            ds.w16(MouseDriver.POS_X, 50); ds.w16(MouseDriver.POS_Y, 100)
            assertEquals(4, hitCommandBar(ds))
            // Without mouse (PRESENT == 0), rects match even when BUTTONS == 0.
            ds.w16(MouseDriver.PRESENT, 0); ds.w16(MouseDriver.BUTTONS, 0)
            ds.w16(MouseDriver.POS_X, 300); ds.w16(MouseDriver.POS_Y, 10)
            assertEquals(1, hitCommandBar(ds))
        }

        // 2. No trigger when idle: cursor is still hidden; target remains back.
        run {
            val (m, sim, assets) = battleMachine()
            m.cursor.show()
            var finished = false
            m.start { checkAndRunCommandBar(m, sim, assets); finished = true }
            m.tick()
            assertTrue(finished)
            assertEquals(0, m.ds.u16(0x0686)) // cursor hidden (D18F)
            assertSame(m.display.back, m.display.target)
        }

        // 3. Unconditional drain: pressCount(0), pressCount(1), AND keyboard.read() all run (no short-circuit!).
        //    Then click 'S' (show all orders), click to dismiss, press 'd' Done -> exits cleanly & drains counts.
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 1, side = 0, type = INF, x = 20, y = 26, order1 = 0xC4)
            placeUnit(m.ds, 2, side = 0, type = GEN, x = 22, y = 28, order1 = 0x80)
            placeUnit(m.ds, 3, side = 1, type = INF, x = 20, y = 16)

            // Queue BOTH left and right presses AND a non-trigger key 'x' via post -> tick before checkAndRunCommandBar.
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            m.post(GameAction.PointerButton(2, true))
            m.post(GameAction.PointerButton(2, false))
            m.post(GameAction.Char('x'.code))
            repeat(5) { m.tick() }

            var done = false
            m.start { checkAndRunCommandBar(m, sim, assets); done = true }
            assertFalse(done)
            // Both mouse press counts were drained (no short-circuit) and 'x' was consumed into DS:C07F before flush.
            assertEquals(0, m.mouse.pressCount(0))
            assertEquals(0, m.mouse.pressCount(1))
            assertEquals(0, m.keyboard.pending())
            assertEquals('x'.code, m.ds.u8(KEY))

            // Click "Select Roman Unit" ('S') button rect (150, 10) -> draws orders & waits for click.
            m.post(GameAction.PointerMove(150, 10))
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(5) { m.tick() }
            assertFalse(done)
            // Orders (colour 1 dots) should be drawn on screen while waiting in showAllOrders.
            assertTrue(m.display.screen.pixels.any { it.toInt() and 0xFF == 1 })

            // Click to dismiss showAllOrders, then press 'd' (Done).
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }
            assertFalse(done)

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
            assertSame(m.display.back, m.display.target)
            assertEquals(0, m.ds.u16(0x0686)) // cursor hidden
            assertEquals(0, m.mouse.pressCount(0))
            assertEquals(0, m.mouse.pressCount(1))
        }

        // 4. 'm' shows "Release The Legion!" box and releases Roman cohorts (general trims steps only), then exits bar.
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 1, side = 0, type = INF, x = 20, y = 26, state = STATE_ORDERS, order1 = 0xC5)
            placeUnit(m.ds, 2, side = 0, type = GEN, x = 22, y = 28, state = STATE_ORDERS, order1 = 0xC5)
            placeUnit(m.ds, 3, side = 1, type = INF, x = 20, y = 16, state = STATE_ORDERS)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }
            m.post(GameAction.Char('m'.code))
            repeat(4) { m.tick() }
            assertFalse(done)
            assertEquals("Release The Legion!", m.ds.cstr(MESSAGE))
            // Dismiss messageBox with click -> Melee applies and bar exits!
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            runTicks(m, 10) { done }
            assertTrue(done)
            assertEquals(STATE_RELEASED, m.ds.unitState(1))
            assertEquals(STATE_ORDERS, m.ds.unitState(2)) // general stays STATE_ORDERS
            assertEquals(0xC0, m.ds.unitOrder(2, 0))      // general steps zeroed
            assertEquals(STATE_ORDERS, m.ds.unitState(3)) // enemy untouched
        }

        // 5. 'r' shows "Run Away!\nRun Away!" box and flees all Roman units, then exits bar.
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 1, side = 0, type = INF, x = 20, y = 26, state = STATE_RELEASED, order1 = 0xC5)
            placeUnit(m.ds, 2, side = 0, type = GEN, x = 22, y = 28, state = STATE_ORDERS, order1 = 0x80)
            placeUnit(m.ds, 3, side = 1, type = INF, x = 20, y = 16, state = STATE_ORDERS, order1 = 0x45)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }
            m.post(GameAction.Char('r'.code))
            repeat(4) { m.tick() }
            assertFalse(done) // blocked inside "Run Away!\nRun Away!" messageBox
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            runTicks(m, 10) { done }
            assertTrue(done)
            assertEquals(STATE_ORDERS, m.ds.unitState(1))
            assertEquals(1, (m.ds.unitOrder(1, 0) ushr 6) and 3) // fleeing south (dir 1)
            assertEquals(1, (m.ds.unitOrder(2, 0) ushr 6) and 3)
            assertEquals(0x45, m.ds.unitOrder(3, 0)) // enemy untouched
        }

        // 6. Esc exits command bar immediately without waiting for release, clearing DS:C07F.
        run {
            val (m, sim, assets) = battleMachine()
            var done = false
            openBarWithClick(m, sim, assets) { done = true }
            m.post(GameAction.Cancel)
            runTicks(m, 10) { done }
            assertTrue(done)
            assertEquals(0, m.ds.u8(KEY))
            assertEquals(0, m.mouse.pressCount(0))
            assertEquals(0, m.mouse.pressCount(1))
        }
    }

    @Test
    fun mouseDragIssuesOrderAndCommits() {
        // Direct nearestUnit check: exact hit, nearby offset hit, and wall/empty returns.
        run {
            val (m, _, _) = battleMachine()
            placeUnit(m.ds, 4, side = 0, type = INF, x = 20, y = 26)
            assertEquals(4, nearestUnit(m.ds, 20, 26))
            // Cell (19, 25) is empty; first nearby offset (+1, +1) finds unit 4 at (20, 26)!
            assertEquals(4, nearestUnit(m.ds, 19, 25))
            // Far empty cell finds nothing (0).
            assertEquals(0, nearestUnit(m.ds, 10, 24))
            // Wall cell returns WALL (0xFE) directly without walking nearby.
            m.ds.setGridCell(10, 24, WALL)
            assertEquals(WALL, nearestUnit(m.ds, 10, 24))
        }

        // Drag cohort to a new cell -> updates order1/2/3 live via CBEE and commits turning=0xFFFF, state=1.
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 1, side = 0, type = INF, x = 20, y = 26, state = STATE_RELEASED, order1 = 0xC5, order2 = 0x42, order3 = 0x03, turning = 0)
            placeUnit(m.ds, 2, side = 0, type = GEN, x = 22, y = 28)

            val (ux, uy) = screenPixelForCell(20, 26)
            val (tx, ty) = screenPixelForCell(25, 26)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }

            // First click on cohort 1 to select it.
            m.post(GameAction.PointerMove(ux, uy))
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }
            assertFalse(done)

            // Press on cohort 1 again and drag to cell (25, 26).
            m.post(GameAction.PointerMove(ux, uy))
            m.post(GameAction.PointerButton(1, true))
            repeat(3) { m.tick() }
            m.post(GameAction.PointerMove(tx, ty))
            repeat(3) { m.tick() }

            // Live order updated while still holding button!
            assertEquals(sim.orderForTarget(1, 25, 26), m.ds.unitOrder(1, 0))
            assertEquals(0x80, m.ds.unitOrder(1, 1))
            assertEquals(0x80, m.ds.unitOrder(1, 2))
            assertEquals(0, m.ds.unitTurning(1)) // not yet committed

            // Release button -> commits turning = 0xFFFF, state = STATE_ORDERS.
            m.post(GameAction.PointerButton(1, false))
            repeat(5) { m.tick() }
            assertEquals(0xFFFF, m.ds.unitTurning(1))
            assertEquals(STATE_ORDERS, m.ds.unitState(1))

            // Exit command bar with 'd'.
            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }

        // Press & release on cohort WITHOUT leaving its cell -> moved == false (no turning/state write).
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 1, side = 0, type = INF, x = 20, y = 26, state = STATE_RELEASED, order1 = 0xC5, order2 = 0x42, turning = 0x1234)
            placeUnit(m.ds, 2, side = 0, type = GEN, x = 22, y = 28)
            val (ux, uy) = screenPixelForCell(20, 26)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }

            // Click to select cohort 1.
            m.post(GameAction.PointerMove(ux, uy))
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }

            // Second press & immediate release at same cell.
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }

            assertEquals(0xC5, m.ds.unitOrder(1, 0))
            assertEquals(0x42, m.ds.unitOrder(1, 1))
            assertEquals(0x1234, m.ds.unitTurning(1))
            assertEquals(STATE_RELEASED, m.ds.unitState(1))

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }
    }

    @Test
    fun mouseReleaseCohortAndRunAwayAndEnemyInspect() {
        // Direct inVoiceRange checks: exact boundary, beyond boundary, dead/non-zero commander state.
        run {
            val (m, _, _) = battleMachine()
            placeUnit(m.ds, 1, side = 0, type = INF, x = 20, y = 26)
            placeUnit(m.ds, 2, side = 0, type = GEN, x = 20, y = 34) // dist = 8 == voice(8)
            assertTrue(inVoiceRange(m.ds, 1))
            m.ds.setUnitY(2, 35) // dist = 9 > voice(8)
            assertFalse(inVoiceRange(m.ds, 1))
            m.ds.setUnitY(2, 34)
            m.ds.w8(GameState.COMMANDERS + 4, 1) // commander dead/unavailable
            assertFalse(inVoiceRange(m.ds, 1))
        }

        // 1. Pick Roman cohort -> 'm' shows "Release Cohort III", sets state=2 and shifts orderByte.
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 3, side = 0, type = INF, x = 20, y = 26, state = STATE_ORDERS, order1 = 0xC5)
            placeUnit(m.ds, 4, side = 0, type = GEN, x = 22, y = 28)
            placeUnit(m.ds, 5, side = 1, type = INF, x = 20, y = 16)
            val (ux, uy) = screenPixelForCell(20, 26)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }

            m.post(GameAction.PointerMove(ux, uy))
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }

            m.post(GameAction.Char('m'.code))
            repeat(4) { m.tick() }
            assertEquals("Release Cohort III", m.ds.cstr(MESSAGE))
            // Dismiss "Release Cohort III" box.
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }

            assertEquals(STATE_RELEASED, m.ds.unitState(3))
            assertEquals(0xC1, m.ds.unitOrder(3, 0)) // shifted orderByte (dir=3, step=1)
            assertNotEquals(0x80, m.ds.unitOrder(3, 1)) // seek result shifted into order2

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }

        // 2. Pre-flight fix (ov2:D803): pick Roman GENERAL -> 'm' returns early WITHOUT "Release Cohort ..." messageBox!
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 4, side = 0, type = GEN, x = 22, y = 28, state = STATE_ORDERS, order1 = 0xC5)
            placeUnit(m.ds, 5, side = 1, type = INF, x = 20, y = 16)
            val (gx, gy) = screenPixelForCell(22, 28)
            m.ds.strcpy(MESSAGE, "SENTINEL")

            var done = false
            openBarWithClick(m, sim, assets) { done = true }

            // Select general 4.
            m.post(GameAction.PointerMove(gx, gy))
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }
            // General panel wrote "Scipio\nCharisma:12\nVoice:8" into MESSAGE; sentinel checks 'm' skips Release Cohort box.
            m.ds.strcpy(MESSAGE, "SENTINEL")

            // Press 'm': must NOT open messageBox or overwrite MESSAGE; returns straight to bar so 'd' exits immediately!
            m.post(GameAction.Char('m'.code))
            repeat(5) { m.tick() }
            assertEquals("SENTINEL", m.ds.cstr(MESSAGE))
            assertEquals(STATE_ORDERS, m.ds.unitState(4))
            assertEquals(0xC5, m.ds.unitOrder(4, 0))

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }

        // 3. Pick Roman cohort -> 'r' shows "Run Away!" box, sets state=1, flees, shifts orderByte.
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 2, side = 0, type = INF, x = 20, y = 26, state = STATE_RELEASED, order1 = 0xC4)
            placeUnit(m.ds, 4, side = 0, type = GEN, x = 22, y = 28)
            val (ux, uy) = screenPixelForCell(20, 26)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }

            m.post(GameAction.PointerMove(ux, uy))
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }

            m.post(GameAction.Char('r'.code))
            repeat(4) { m.tick() }
            // Still blocked inside "Run Away!" messageBox until clicked!
            assertEquals(STATE_RELEASED, m.ds.unitState(2))
            m.post(GameAction.PointerButton(1, true))
            m.post(GameAction.PointerButton(1, false))
            repeat(6) { m.tick() }

            assertEquals(STATE_ORDERS, m.ds.unitState(2))
            assertEquals(0xC1, m.ds.unitOrder(2, 0))
            assertEquals(1, (m.ds.unitOrder(2, 1) ushr 6) and 3) // flee dir 1 shifted to order2

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }

        // 4. Click enemy unit -> draws enemy panel while held, does not allow editing.
        run {
            val (m, sim, assets) = battleMachine()
            placeUnit(m.ds, 1, side = 1, type = INF, x = 20, y = 16, men = 400, order1 = 0x45)
            val (ex, ey) = screenPixelForCell(20, 16)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }

            m.post(GameAction.PointerMove(ex, ey))
            m.post(GameAction.PointerButton(1, true))
            repeat(4) { m.tick() }
            // Enemy panel was drawn while held (MESSAGE holds "400 Infantry").
            assertEquals("400 Infantry", m.ds.cstr(MESSAGE))
            // Release returns to command bar cleanly; 'd' closes bar.
            m.post(GameAction.PointerButton(1, false))
            repeat(4) { m.tick() }
            assertEquals(0x45, m.ds.unitOrder(1, 0))

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }

        // 5. Click panicked or out-of-voice Roman unit -> draws panel & path while held, disallows edit.
        for (panicked in listOf(true, false)) {
            val (m, sim, assets) = battleMachine()
            placeUnit(
                m.ds, 1, side = 0, type = INF, x = 20, y = 26, men = 300,
                state = if (panicked) STATE_PANICKED else STATE_ORDERS,
                order1 = 0xC4,
            )
            // Place general in voice range if panicked test, out of voice range otherwise.
            placeUnit(m.ds, 2, side = 0, type = GEN, x = 20, y = if (panicked) 28 else 40)
            val (ux, uy) = screenPixelForCell(20, 26)

            var done = false
            openBarWithClick(m, sim, assets) { done = true }

            // Hold mouse button on unit -> panel + path drawn, blocked in waitRelease.
            m.post(GameAction.PointerMove(ux, uy))
            m.post(GameAction.PointerButton(1, true))
            repeat(4) { m.tick() }
            assertEquals("300 Infantry", m.ds.cstr(MESSAGE))
            assertTrue(m.display.screen.pixels.any { it.toInt() and 0xFF == 1 })

            // Release -> exits unit selection immediately (does NOT enter edit mode, so 'r' triggers Retreat all? No, 'd' exits bar!).
            m.post(GameAction.PointerButton(1, false))
            repeat(4) { m.tick() }
            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
            assertEquals(0xC4, m.ds.unitOrder(1, 0))
        }
    }

    @Test
    fun noMouseKeypadEditAndCommit() {
        // 1. Space opens bar, Space selects cohort, held keypad moves target every 9 ticks across D56A
        //    (including diagonals 5, 6, 9, 10), Space clears orders (D5EE) WITHOUT setting moved=true,
        //    and moving + 'm' releases cohort THEN D6E4 commit sets turning=0xFFFF, state=1 (matching slice27/k1)!
        run {
            val (m, sim, assets) = battleMachine(noMouse = true)
            placeUnit(m.ds, 11, side = 0, type = INF, x = 20, y = 30, state = STATE_ORDERS, order1 = 0xC5, turning = 0)
            placeUnit(m.ds, 12, side = 0, type = INF, x = 24, y = 30, state = STATE_RELEASED, order1 = 0xC5, turning = 0x2222)
            placeUnit(m.ds, 15, side = 0, type = GEN, x = 21, y = 32)
            placeUnit(m.ds, 16, side = 1, type = INF, x = 20, y = 17)

            // Position pointer on cohort 12 first: test Space clear ONLY -> moved stays false (turning & state unchanged!).
            val (u12x, u12y) = screenPixelForCell(24, 30)
            m.mouse.setPosition(u12x, u12y)

            // Open bar with Space via post -> tick.
            m.post(GameAction.Char(' '.code))
            m.tick()
            var done = false
            m.start { checkAndRunCommandBar(m, sim, assets); done = true }
            assertFalse(done)

            // Space selects cohort 12 under pointer.
            m.post(GameAction.Char(' '.code))
            repeat(4) { m.tick() }

            // In 9-tick keypad loop: press Space to clear orders (D5EE must NOT set moved=true).
            m.post(GameAction.Char(' '.code))
            repeat(10) { m.tick() }
            assertEquals(0x80, m.ds.unitOrder(12, 0))
            assertEquals(0x80, m.ds.unitOrder(12, 1))
            assertEquals(0x80, m.ds.unitOrder(12, 2))

            // Press Enter to commit and exit unit 12 editor -> moved was false, so turning & state stay untouched!
            m.post(GameAction.Confirm)
            repeat(12) { m.tick() }
            assertEquals(0x2222, m.ds.unitTurning(12))
            assertEquals(STATE_RELEASED, m.ds.unitState(12))

            // Now move pointer to cohort 11 (20, 30) and select it with Space.
            val (u11x, u11y) = screenPixelForCell(20, 30)
            m.mouse.setPosition(u11x, u11y)
            m.post(GameAction.Char(' '.code))
            repeat(3) { m.tick() }
            assertEquals(0, m.timer.elapsed0()) // aligned to start of 9-tick keypad window

            // Test every entry of the D56A jump table (1..10):
            // Start (20, 30):
            //   held=1 (Right)      -> x+1 -> (21, 30)
            //   held=2 (Left)       -> x-1 -> (20, 30)
            //   held=3 (no-op)      -> (20, 30)
            //   held=4 (Down)       -> y+1 -> (20, 31)
            //   held=5 (Down-Right) -> x+1 -> (21, 31)
            //   held=6 (Down-Left)  -> y+1 -> (21, 32)
            //   held=7 (no-op)      -> (21, 32)
            //   held=8 (Up)         -> y-1 -> (21, 31)
            //   held=9 (Up-Right)   -> y-1 -> (21, 30)
            //   held=10 (Up-Left)   -> x-1 -> (20, 30)
            //   held=4 (Down)       -> y+1 -> (20, 31)
            val steps = listOf(
                1 to (21 to 30),
                2 to (20 to 30),
                3 to (20 to 30),
                4 to (20 to 31),
                5 to (21 to 31),
                6 to (21 to 32),
                7 to (21 to 32),
                8 to (21 to 31),
                9 to (21 to 30),
                10 to (20 to 30),
                4 to (20 to 31),
            )
            for ((bits, expected) in steps) {
                m.ds.w8(HELD, bits)
                repeat(9) { m.tick() }
                assertEquals(
                    sim.orderForTarget(11, expected.first, expected.second),
                    m.ds.unitOrder(11, 0),
                    "held=$bits expected target $expected",
                )
            }
            assertEquals(0, m.timer.elapsed0())

            // Pre-flight fix (ov2:D551): final-poll rawKey != 0 must suppress keypad move!
            // Poll #1 already ran at elapsed0 == 0; polls #2..#8 run over 7 ticks, poll #9 (final poll, elapsed0 == 8)
            // runs on tick 8, and elapsed0 == 9 exits on tick 9 to evaluate D551.
            m.ds.w8(HELD, 1)
            repeat(7) { m.tick() }
            m.post(GameAction.Char('z'.code))
            m.tick() // 9th (final) poll at elapsed0 == 8 reads 'z' (rawKey != 0)
            m.tick() // elapsed0 == 9 exits loop -> D551 sees rawKey != 0 and skips keypad move!
            assertEquals(sim.orderForTarget(11, 20, 31), m.ds.unitOrder(11, 0))

            // Inject 'z' early (poll 2), leaving final poll rawKey == 0 -> keypad move DOES run -> (21, 31)!
            m.post(GameAction.Char('z'.code))
            repeat(9) { m.tick() }
            assertEquals(sim.orderForTarget(11, 21, 31), m.ds.unitOrder(11, 0))
            m.ds.w8(HELD, 0)

            // Press 'm' -> Release Cohort XI messageBox -> dismiss with key -> D6E4 commits moved=true (turning=0xFFFF, state=1)!
            m.post(GameAction.Char('m'.code))
            repeat(10) { m.tick() }
            assertEquals("Release Cohort XI", m.ds.cstr(MESSAGE))
            // Dismiss messageBox with Space -> ReleaseCohort runs (state=2, order1=0xC1, order2=seek),
            // THEN loop exits to D6E4 which sees moved=true and overwrites turning=0xFFFF, state=1!
            m.post(GameAction.Char(' '.code))
            repeat(8) { m.tick() }
            assertEquals(0xFFFF, m.ds.unitTurning(11))
            assertEquals(STATE_ORDERS, m.ds.unitState(11))
            assertEquals(0xC1, m.ds.unitOrder(11, 0))

            // Close command bar with 'd'.
            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }

        // 2. No-mouse Run Away ('r') after moving commits moved=true; panicked Roman unit uses waitKey (D75B).
        run {
            val (m, sim, assets) = battleMachine(noMouse = true)
            placeUnit(m.ds, 13, side = 0, type = INF, x = 17, y = 30, state = STATE_ORDERS, order1 = 0xC5, turning = 0)
            placeUnit(m.ds, 14, side = 0, type = INF, x = 22, y = 30, state = STATE_PANICKED, order1 = 0xC5)
            placeUnit(m.ds, 15, side = 0, type = GEN, x = 20, y = 32)
            val (u13x, u13y) = screenPixelForCell(17, 30)
            m.mouse.setPosition(u13x, u13y)

            m.post(GameAction.Char('+'.code)) // '+' also opens command bar
            m.tick()
            var done = false
            m.start { checkAndRunCommandBar(m, sim, assets); done = true }
            assertFalse(done)

            // Select unit 13 with Space, move left once (held=2), then press 'r' (Run Away).
            m.post(GameAction.Char(' '.code))
            repeat(3) { m.tick() }
            m.ds.w8(HELD, 2)
            repeat(9) { m.tick() }
            m.ds.w8(HELD, 0)
            assertEquals(sim.orderForTarget(13, 16, 30), m.ds.unitOrder(13, 0))

            m.post(GameAction.Char('r'.code))
            repeat(10) { m.tick() }
            // Dismiss "Run Away!" messageBox with Space -> flee + shift + D6E4 CommitOrder(moved=true).
            m.post(GameAction.Char(' '.code))
            repeat(8) { m.tick() }
            assertEquals(0xFFFF, m.ds.unitTurning(13))
            assertEquals(STATE_ORDERS, m.ds.unitState(13))
            assertEquals(0xC1, m.ds.unitOrder(13, 0))
            assertEquals(1, (m.ds.unitOrder(13, 1) ushr 6) and 3)

            // Panicked Roman unit 14 in no-mouse mode waits for waitKey (358A) and writes DS:C07F.
            val (u14x, u14y) = screenPixelForCell(22, 30)
            m.mouse.setPosition(u14x, u14y)
            m.post(GameAction.Char(' '.code))
            repeat(4) { m.tick() }
            m.post(GameAction.Char('k'.code))
            repeat(4) { m.tick() }
            assertEquals('k'.code, m.ds.u8(KEY))

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }

        // 3. No-mouse enemy inspection uses waitKey (358A) and stores key in DS:C07F.
        run {
            val (m, sim, assets) = battleMachine(noMouse = true)
            placeUnit(m.ds, 1, side = 1, type = INF, x = 20, y = 16, men = 250)
            val (ex, ey) = screenPixelForCell(20, 16)
            m.mouse.setPosition(ex, ey)

            m.post(GameAction.Confirm) // Enter also opens command bar!
            m.tick()
            var done = false
            m.start { checkAndRunCommandBar(m, sim, assets); done = true }
            assertFalse(done)

            // Space selects enemy unit 1 -> draws panel, waits in waitKey.
            m.post(GameAction.Char(' '.code))
            repeat(4) { m.tick() }
            assertEquals("250 Infantry", m.ds.cstr(MESSAGE))

            // Press 'q' to dismiss enemy panel -> stored in DS:C07F!
            m.post(GameAction.Char('q'.code))
            repeat(4) { m.tick() }
            assertEquals('q'.code, m.ds.u8(KEY))

            m.post(GameAction.Char('d'.code))
            runTicks(m, 10) { done }
            assertTrue(done)
        }
    }

    @Test
    fun middleMouseButtonYieldsWithoutHangingInBothLoops() {
        val (m, sim, assets) = battleMachine()
        placeUnit(m.ds, 1, side = 0, type = INF, x = 20, y = 26, state = STATE_ORDERS, order1 = 0xC5)
        placeUnit(m.ds, 2, side = 0, type = GEN, x = 22, y = 28)
        placeUnit(m.ds, 3, side = 1, type = INF, x = 20, y = 16)
        val (ux, uy) = screenPixelForCell(20, 26)

        var done = false
        openBarWithClick(m, sim, assets) { done = true }

        // 1. Inside commandBarTurn: middle mouse button (DS:00B2 == 4) must yield per tick without hanging,
        //    and subsequent valid click on unit 1 still enters selectAndOrderUnit.
        m.post(GameAction.PointerButton(3, true))
        repeat(3) { m.tick() }
        m.post(GameAction.PointerButton(3, false))
        repeat(2) { m.tick() }
        assertFalse(done)

        m.post(GameAction.PointerMove(ux, uy))
        m.post(GameAction.PointerButton(1, true))
        m.post(GameAction.PointerButton(1, false))
        repeat(6) { m.tick() }
        assertFalse(done)
        assertEquals("500 Infantry", m.ds.cstr(MESSAGE))

        // 2. Inside selectAndOrderUnit: middle mouse button (DS:00B2 == 4) must yield per tick without hanging,
        //    and subsequent valid 'm' hotkey still releases cohort 1.
        m.post(GameAction.PointerButton(3, true))
        repeat(3) { m.tick() }
        m.post(GameAction.PointerButton(3, false))
        repeat(2) { m.tick() }
        assertFalse(done)

        m.post(GameAction.Char('m'.code))
        repeat(4) { m.tick() }
        assertEquals("Release Cohort I", m.ds.cstr(MESSAGE))
        m.post(GameAction.PointerButton(1, true))
        m.post(GameAction.PointerButton(1, false))
        repeat(6) { m.tick() }
        assertEquals(STATE_RELEASED, m.ds.unitState(1))

        m.post(GameAction.Char('d'.code))
        runTicks(m, 10) { done }
        assertTrue(done)
    }
}

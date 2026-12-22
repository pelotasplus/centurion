package pl.pelotasplus.centurion.battle

import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.render.walkLine
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.COURAGE_NAMES
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.FONT_H
import pl.pelotasplus.centurion.strategic.FONT_L
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.strcpy
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BattleRendererTest {
    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })

    /**
     * Synthetic DS with a simple 5x8 font at `0x9B56`, Roman numeral tables (`017f:6738`),
     * unit footprint tables (`6AE8`/`6AEC`), command bar rects/labels (`748E`/`74AE`),
     * unit panel strings & pointers (`7486`, `74BA`, `751A..754B`), and a clip rect covering 320x200.
     */
    private fun rendererDs(): DsImage = DsImage().apply {
        // Font descriptor at 0x9B56: every printable ASCII glyph width 4, extra 1, height 8, leading 2 (step 10),
        // bit 0x80 set on rows 0..7 so every character inks a distinct 1x8 bar at its left column.
        w16(0x9B56, 0x0200)
        w16(0x9B58, 0x0300)
        w16(0x9B5A, 0x0400)
        w8(FONT_H, 8)
        w8(FONT_L, 2)
        w8(0x9B5E, 1)
        w8(0x9B5F, 0)
        for (ch in 0x20..0x7E) {
            val g = ch - 0x20
            w8(0x0200 + g, 4)
            repeat(8) { row -> w8(0x0400 + g * 8 + row, if (ch == 0x20) 0 else 0x80) }
        }
        w16(0x9B24, 0xFFFF)
        w16(0xC0DA, 0); w16(0xC0DC, 0); w16(0xC0DE, 319); w16(0xC0E0, 199)
        w16(PANEL_COLOUR, 7)

        // Roman numeral tables for 017f:6738 (units 4F5A, tens 4F6E, hundreds 4F82, oops 4F54).
        var strCur = 0x2000
        fun allocStr(s: String): Int {
            val addr = strCur
            strcpy(addr, s)
            strCur += s.length + 1
            return addr
        }
        val ones = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX")
        val tens = listOf("", "X", "XX", "XXX", "XL", "L", "LX", "LXX", "LXXX", "XC")
        val hundreds = listOf("", "C", "CC", "CCC", "CD", "D", "DC", "DCC", "DCCC", "CM")
        ones.forEachIndexed { idx, s -> w16(0x4F5A + 2 * idx, allocStr(s)) }
        tens.forEachIndexed { idx, s -> w16(0x4F6E + 2 * idx, allocStr(s)) }
        hundreds.forEachIndexed { idx, s -> w16(0x4F82 + 2 * idx, allocStr(s)) }
        strcpy(0x4F54, "OOPS")

        // Unit footprint tables: CAV(2,2), ELE(2,3), INF(2,2), GEN(1,2).
        listOf(2, 2, 2, 1).forEachIndexed { i, v -> w8(UNIT_WIDTH + i, v) }
        listOf(2, 3, 2, 2).forEachIndexed { i, v -> w8(UNIT_DEPTH + i, v) }

        // Command bar rects (DS:748E) & labels (DS:74AE).
        val barRects = listOf(
            intArrayOf(124, 2, 209, 20),
            intArrayOf(289, 2, 317, 20),
            intArrayOf(211, 2, 244, 20),
            intArrayOf(246, 2, 287, 20),
        )
        val barLabels = listOf("Select Roman Unit", "Done", "Melee", "Retreat")
        barRects.forEachIndexed { k, r ->
            for (j in 0 until 4) w16(BAR_RECTS + 8 * k + 2 * j, r[j])
            w16(BAR_LABELS + 2 * k, allocStr(barLabels[k]))
        }

        // Unit panel strings & pointers (verified against OVL0 DGROUP).
        val courage = listOf("Panicky", "Weak", "Good", "Fierce")
        courage.forEachIndexed { k, s -> w16(COURAGE_NAMES + 2 * k, allocStr(s)) }
        w16(0x74BA, allocStr(" Cohort")) // pointer!
        strcpy(0x751A, " Unit") // direct string!
        strcpy(0x7520, "Panicked") // direct string!
        strcpy(0x7529, "\nCharisma:") // direct string!
        strcpy(0x7534, "\nVoice:") // direct string!
        w16(0x753C, allocStr(" Cavalry"))
        w16(0x753E, allocStr(" Elephants"))
        w16(0x7540, allocStr(" Infantry"))
        w16(0x7542, allocStr("General"))
        listOf(4, 12, 15, 9).forEachIndexed { k, c -> w16(0x7544 + 2 * k, c) }

        // Commander 0 ("Scipio", charisma = 12, voice = 4, state = 0).
        w8(BATTLE_COMMANDER, 0)
        w16(GameState.COMMANDERS, allocStr("Scipio"))
        w8(GameState.COMMANDERS + 2, 12)
        w8(GameState.COMMANDERS + 3, 4)
        w8(GameState.COMMANDERS + 4, 0)

        // Unit heap setup.
        w16(BATTLE_UNITS, HEAP_UNITS)
        w16(BATTLE_PENDING, HEAP_PENDING)
        w16(BATTLE_GRID, HEAP_GRID)
        w16(BATTLE_COUNT, 1)
    }

    private fun putUnit(
        ds: DsImage,
        index: Int,
        men: Int = 100,
        x: Int = 20,
        y: Int = 20,
        type: Int = INF,
        side: Int = 0,
        morale: Int = 60,
        state: Int = STATE_ORDERS,
        facing: Int = 3,
        order1: Int = 0x80,
        order2: Int = 0x80,
        order3: Int = 0x80,
        anim: Int = 0,
        frame: Int = 0,
    ) {
        if (ds.battleUnitCount() <= index) ds.w16(BATTLE_COUNT, index + 1)
        val p = ds.unitAddr(index)
        ds.w16(p + U_MEN, men)
        ds.w8(p + U_X, x)
        ds.w8(p + U_Y, y)
        ds.w8(p + U_ORDER1, order1)
        ds.w8(p + U_ORDER2, order2)
        ds.w8(p + U_ORDER3, order3)
        ds.w8(p + U_ANIM, anim)
        ds.w8(p + U_TYPE, type)
        ds.w8(p + U_SIDE, side)
        ds.w8(p + U_MORALE, morale)
        ds.w8(p + U_STATE, state)
        ds.w8(p + U_FACING, facing)
        ds.w8(p + U_FRAME, frame)
    }

    private fun inkedCoords(fb: Framebuffer, colour: Int): Set<Pair<Int, Int>> = buildSet {
        for (y in 0 until fb.height) for (x in 0 until fb.width) {
            if (fb.get(x, y) == colour) add(x to y)
        }
    }

    @Test
    fun projectionRoundTrip() {
        // Exact formula checks from ov2:C7B0.
        assertEquals(0xA4 to -0x4A, battleScreenXY(0, 0))
        assertEquals(((20 - 20) * 8 + 0xA4) to ((20 + 20) * 4 - 0x4A), battleScreenXY(20, 20))
        // Signed byte handling in C7B0 (x = -1 = 0xFF, y = 2).
        assertEquals(((-1 - 2) * 8 + 0xA4) to ((-1 + 2) * 4 - 0x4A), battleScreenXY(0xFF, 2))

        // Full 1..44 x 1..44 round trip through C7B0 -> C752.
        for (x in 1..44) {
            for (y in 1..44) {
                val (sx, sy) = battleScreenXY(x, y)
                assertEquals(x to y, screenToBattleCell(sx, sy), "round-trip failed for ($x, $y) via ($sx, $sy)")
            }
        }
        // Negative-diff branch of C752 (gy < 20): verify floor truncation when diff < 0.
        assertEquals(0 to 19, screenToBattleCell(10, 0))
        assertEquals(0 to 20, screenToBattleCell(0, 0))

        // unitCentre (ov2:DBEB): swaps W/D for facing 0 and 2 (ELE: W=2, D=3; GEN: W=1, D=2).
        val ds = rendererDs()
        // ELE at (20, 20): facing 1 -> (20,20) & (22,23) => (164, 86) & (156, 106) -> (160, 92)
        assertEquals(160 to 92, unitCentre(ds, ELE, 1, 20, 20))
        assertEquals(160 to 92, unitCentre(ds, ELE, 3, 20, 20))
        // ELE at (20, 20): facing 0/2 swaps W=3, D=2 -> (20,20) & (23,22) => (164, 86) & (172, 106) -> (168, 92)
        assertEquals(168 to 92, unitCentre(ds, ELE, 0, 20, 20))
        assertEquals(168 to 92, unitCentre(ds, ELE, 2, 20, 20))
        // GEN at (20, 20): facing 3 -> W=1, D=2 => (164, 86) & (156, 98) -> (160, 88)
        assertEquals(160 to 88, unitCentre(ds, GEN, 3, 20, 20))
        // GEN at (20, 20): facing 0 -> W=2, D=1 => (164, 86) & (172, 98) -> (168, 88)
        assertEquals(168 to 88, unitCentre(ds, GEN, 0, 20, 20))
    }

    @Test
    fun bd67SortOrderMatchesExactKeys() {
        val ds = rendererDs()

        // 1. Positive x, ties, and negative x (sign-extended into cx via cbw: y<<8 | s8(x)&0xFFFF).
        // Record 0: x = 10, y = 20 -> 0x140A (+5130)
        // Record 1: x = -1 (0xFF), y = 20 -> 0xFFFF (-1 signed, 65535 unsigned!)
        // Record 2: x = 5, y = 10 -> 0x0A05 (+2565)
        // Record 3: x = -5 (0xFB), y = 20 -> 0xFFFB (-5 signed, 65531 unsigned!)
        // Record 4: x = 5, y = 10 -> 0x0A05 (+2565, tie with record 2)
        val keys = intArrayOf(0x140A, 0xFFFF, 0x0A05, 0xFFFB, 0x0A05)
        ds.w16(DRAW_COUNT, keys.size)
        keys.forEachIndexed { idx, k -> ds.w16(DRAW_RECORDS + 6 * idx, k) }

        sortDrawList(ds)
        val sorted = IntArray(keys.size) { ds.u16(DRAW_ORDER + 2 * it) }
        val sortedKeys = sorted.map { ds.s16(DRAW_RECORDS + 6 * it) }
        // Signed order: -5 (rec 3), -1 (rec 1), 2565, 2565, 5130 (rec 0).
        assertEquals(listOf(-5, -1, 0x0A05, 0x0A05, 0x140A), sortedKeys)
        assertEquals(3, sorted[0])
        assertEquals(1, sorted[1])
        assertEquals(0, sorted[4])

        // 2. Exact ov2:BD67 tie-breaking permutation for 4 equal keys [0, 1, 2, 3] -> [2, 3, 0, 1].
        clearDrawList(ds)
        assertEquals(0, ds.u16(DRAW_COUNT))
        ds.w16(DRAW_COUNT, 4)
        for (i in 0 until 4) ds.w16(DRAW_RECORDS + 6 * i, 0x1010)
        sortDrawList(ds)
        assertContentEquals(intArrayOf(2, 3, 0, 1), IntArray(4) { ds.u16(DRAW_ORDER + 2 * it) })

        // 3. Edge cases: n = 0 and n = 1 do not crash or clobber.
        ds.w16(DRAW_COUNT, 0)
        sortDrawList(ds)
        ds.w16(DRAW_COUNT, 1)
        ds.w16(DRAW_RECORDS, 0x1234)
        sortDrawList(ds)
        assertEquals(0, ds.u16(DRAW_ORDER))
    }

    @Test
    fun walkLineAndWalkCircleExactPoints() {
        fun line(x1: Int, y1: Int, x2: Int, y2: Int): List<Pair<Int, Int>> = buildList {
            walkLine(x1, y1, x2, y2) { x, y -> add(x to y) }
        }

        // Degenerate single point
        assertEquals(listOf(5 to 5), line(5, 5, 5, 5))
        // Cardinal horizontal & vertical (both directions)
        assertEquals(listOf(1 to 2, 2 to 2, 3 to 2, 4 to 2), line(1, 2, 4, 2))
        assertEquals(listOf(4 to 2, 3 to 2, 2 to 2, 1 to 2), line(4, 2, 1, 2))
        assertEquals(listOf(3 to 5, 3 to 4, 3 to 3), line(3, 5, 3, 3))
        // Exact diagonal: |dx| == |dy| steps y (else branch in 017f:97B6)
        assertEquals(listOf(0 to 0, 1 to 1, 2 to 2, 3 to 3), line(0, 0, 3, 3))
        // Shallow slope (|dx| > |dy|): steps x every iteration, e = 2*dy - dx = 2*1 - 3 = -1
        // (0,0) e=-1 -> x=1, e+=2=1 -> (1,0) e=1>=0 -> x=2, y=1, e+=2-6=-3 -> (2,1) e=-3 -> x=3 -> (3,1)
        assertEquals(listOf(0 to 0, 1 to 0, 2 to 1, 3 to 1), line(0, 0, 3, 1))
        // Steep slope (|dx| < |dy|): steps y every iteration, e = 2*1 - 3 = -1
        assertEquals(listOf(0 to 0, 0 to 1, 1 to 2, 1 to 3), line(0, 0, 1, 3))
        // Negative-x diagonal (|dx| == |dy| == 2, sx = -1, sy = +1)
        assertEquals(listOf(2 to 0, 1 to 1, 0 to 2), line(2, 0, 0, 2))

        // Midpoint circle walkCircle(10, 10, 4) exact point set & axis deduplication (017f:98BC).
        val circleList = buildList { walkCircle(10, 10, 4) { x, y -> add(x to y) } }
        val expectedSet = setOf(
            // x=0, y=4 (4 axis points)
            10 to 14, 10 to 6, 14 to 10, 6 to 10,
            // x=1, y=4 (8 octant points)
            11 to 14, 11 to 6, 9 to 6, 9 to 14,
            14 to 11, 14 to 9, 6 to 9, 6 to 11,
            // x=2, y=3 (8 octant points)
            12 to 13, 12 to 7, 8 to 7, 8 to 13,
            13 to 12, 13 to 8, 7 to 8, 7 to 12,
            // x=3, y=3 (4 diagonal points)
            13 to 13, 13 to 7, 7 to 7, 7 to 13,
        )
        assertEquals(expectedSet, circleList.toSet())
        // Verify no duplicate axis points were emitted.
        for (axisPt in listOf(10 to 14, 10 to 6, 14 to 10, 6 to 10)) {
            assertEquals(1, circleList.count { it == axisPt }, "axis point $axisPt must be emitted once")
        }
    }

    @Test
    fun drawDotAndDrawMenAndDrawAllUnitsStatic() {
        val ds = rendererDs()
        val display = Display()
        val gfx = Gfx(ds, display, tables)

        // Clipped drawDot (017f:0524): 3x3 square clipped to DS:C0DA..C0E0.
        ds.w16(0xC0DA, 10); ds.w16(0xC0DC, 10); ds.w16(0xC0DE, 10); ds.w16(0xC0E0, 11)
        ds.w16(FILL_COLOUR, 5)
        drawDot(gfx, 10, 10)
        assertEquals(setOf(10 to 10, 10 to 11), inkedCoords(display.screen, 5))

        // Restore full clip and test drawField + drawAllUnitsStatic + drawMen.
        ds.w16(0xC0DA, 0); ds.w16(0xC0DC, 0); ds.w16(0xC0DE, 319); ds.w16(0xC0E0, 199)
        val field = Framebuffer().apply { clear(2) }
        // Single 1x1 opaque sprite (colour 9, key 0, table 0) for picture 0, plus pose offset (3, -2) for anim 0 frame 0.
        val sprite = Picture(1, 1, 0, 0, key = 0, tableIndex = 0, pixels = byteArrayOf(9), usesPaletteTable = true)
        val assets = BattleAssets(
            field = field,
            sheets = listOf(BattleAssets.SheetEntry(0, listOf(sprite))),
            tactics = TacticsTable(ByteArray(TacticsTable.ROW_SIZE)),
        )
        // Pose offset table for anim 0 at DS:2800 -> (dx = 3, dy = -2).
        ds.w16(POSE_OFFSET_PTR, 0x2800)
        ds.w8(0x2800, 3)
        ds.w8(0x2801, (-2) and 0xFF)
        // Anim 0 sequence pointer at DS:2810 -> 0xFF (identity), base pic = 0, frames = 4.
        ds.w16(ANIM_SEQ_PTR, 0x2810)
        ds.w8(0x2810, 0xFF)
        ds.w16(ANIM_BASE_PIC, 0)
        ds.w8(ANIM_FRAMES, 4)

        putUnit(ds, 1, men = 100, x = 20, y = 20, type = INF, side = 0, state = STATE_ORDERS, anim = 0, frame = 0)
        putUnit(ds, 2, men = 100, x = 15, y = 15, type = INF, side = 0, state = STATE_GONE, anim = 0, frame = 0)

        drawField(gfx, assets)
        assertEquals(2, display.screen.get(0, 0))
        assertEquals(2, display.screen.get(319, 199))

        val sim = BattleSim(ds)
        drawAllUnitsStatic(sim, gfx, assets)
        // Only unit 1 (not STATE_GONE) is recorded; frame does not advance.
        assertEquals(1, ds.u16(DRAW_COUNT))
        assertEquals(0, ds.unitFrame(1))
        val (sx, sy) = battleScreenXY(20, 20)
        assertEquals(9, display.screen.get(sx + 3, sy - 2 - 4))
    }

    @Test
    fun drawUnitOrdersHandlesNoOrderGapsAndGeneralVoice() {
        val ds = rendererDs()
        val display = Display()
        val gfx = Gfx(ds, display, tables)

        // Unit 1: infantry at (20, 20), order1 = 0x80 (gap -> dots start), order2 = 0x04 (dir 0, 4 steps), order3 = 0x80.
        // Because pts = [p0, null, p2, null], NO line is drawn across the null gap; only start p0 gets dotted!
        putUnit(ds, 1, men = 100, x = 20, y = 20, type = INF, side = 0, state = STATE_ORDERS, facing = 3, order1 = 0x80, order2 = 0x04, order3 = 0x80)
        val p0 = unitCentre(ds, INF, 3, 20, 20)
        val p2 = unitCentre(ds, INF, 0, 24, 20)
        drawUnitOrders(gfx, 1)

        // Start point p0 has a 3x3 colour-1 dot; p2 was not connected because pts[1] == null.
        assertEquals(1, ds.u16(FILL_COLOUR))
        for (dy in -1..1) for (dx in -1..1) {
            assertEquals(1, display.screen.get(p0.first + dx, p0.second + dy))
        }
        assertEquals(0, display.screen.get(p2.first, p2.second))

        // Now give unit 1 a connected 2-leg order (order1 = 0x04, order2 = 0x43) -> line p0..p1 and p1..p2 drawn!
        display.screen.clear(0)
        putUnit(ds, 1, men = 100, x = 20, y = 20, type = INF, side = 0, state = STATE_ORDERS, facing = 3, order1 = 0x04, order2 = 0x43, order3 = 0x80)
        val leg1End = unitCentre(ds, INF, 0, 24, 20)
        val leg2End = unitCentre(ds, INF, 1, 24, 23)
        drawUnitOrders(gfx, 1)
        assertEquals(1, display.screen.get(p0.first, p0.second))
        assertEquals(1, display.screen.get(leg1End.first, leg1End.second))
        assertEquals(1, display.screen.get(leg2End.first, leg2End.second))

        // Unit 2: Roman general at (22, 22), all orders 0x80 -> draws start dot AND commander voice circle (radius 4) around (22, 22).
        display.screen.clear(0)
        putUnit(ds, 2, men = 5, x = 22, y = 22, type = GEN, side = 0, state = STATE_ORDERS, facing = 3, order1 = 0x80, order2 = 0x80, order3 = 0x80)
        drawUnitOrders(gfx, 2)
        val expectedVoicePixels = buildSet {
            val g0 = unitCentre(ds, GEN, 3, 22, 22)
            for (dy in -1..1) for (dx in -1..1) add((g0.first + dx) to (g0.second + dy))
            walkCircle(22, 22, 4) { gx, gy ->
                val (sx, sy) = battleScreenXY(gx, gy)
                for (dy in -1..1) for (dx in -1..1) add((sx + dx) to (sy + dy))
            }
        }
        assertEquals(expectedVoicePixels, inkedCoords(display.screen, 1))

        // Unit 3: STATE_GONE is skipped without touching FILL_COLOUR or pixels.
        display.screen.clear(0)
        ds.w16(FILL_COLOUR, 9)
        putUnit(ds, 3, men = 0, x = 22, y = 22, type = INF, side = 0, state = STATE_GONE)
        drawUnitOrders(gfx, 3)
        assertEquals(9, ds.u16(FILL_COLOUR))
        assertTrue(inkedCoords(display.screen, 1).isEmpty())

        // drawAllRomanOrders skips enemy (side == 1) and draws all Roman units (side == 0).
        display.screen.clear(0)
        putUnit(ds, 4, men = 100, x = 12, y = 12, type = INF, side = 1, state = STATE_ORDERS, facing = 1, order1 = 0x80)
        val enemyStart = unitCentre(ds, INF, 1, 12, 12)
        drawAllRomanOrders(gfx)
        assertEquals(0, display.screen.get(enemyStart.first, enemyStart.second))
        assertEquals(1, display.screen.get(p0.first, p0.second))
    }

    @Test
    fun drawCommandBarAndUnitPanelLeftRight() {
        val ds = rendererDs()
        val display = Display()
        val gfx = Gfx(ds, display, tables)
        val cursor = SoftwareCursor(ds, gfx)
        gfx.cursor = cursor

        // 1. drawCommandBar draws 4 bevelled buttons at DS:748E in PANEL_COLOUR (7) with 0x0F text and restores cursor visibility.
        ds.w16(0x0686, 0) // cursor hidden initially
        drawCommandBar(gfx)
        assertEquals(0x0F, ds.u16(TEXT_COLOUR))
        assertFalse(cursor.visible)
        val barRects = listOf(
            intArrayOf(124, 2, 209, 20),
            intArrayOf(289, 2, 317, 20),
            intArrayOf(211, 2, 244, 20),
            intArrayOf(246, 2, 287, 20),
        )
        for (r in barRects) {
            // Top highlight bevel edge = 0x0F, bottom shadow edge = 0, interior fill = 7, text ink at (x1+5, y1+5) = 0x0F.
            assertEquals(0x0F, display.screen.get(r[0], r[1]))
            assertEquals(0, display.screen.get(r[0] + 2, r[3]))
            assertEquals(7, display.screen.get(r[0] + 4, r[1] + 4))
            assertEquals(0x0F, display.screen.get(r[0] + 5, r[1] + 5))
        }

        // 2. Roman cohort with ux >= 0x9F -> panel on LEFT at x = 2..0x48, y = 0x18..0x40.
        // (25, 20): ux = (25 - 20) * 8 + 164 = 204 >= 159 (0x9F).
        display.screen.clear(0)
        putUnit(ds, 4, men = 250, x = 25, y = 20, type = INF, side = 0, morale = 80, state = STATE_ORDERS)
        drawUnitPanel(gfx, 4)
        // Left bevel at x = 2, right side x = 0xF7 untouched.
        assertEquals(0x0F, display.screen.get(2, 0x18))
        assertEquals(0, display.screen.get(2 + 4, 0x40))
        assertEquals(0, display.screen.get(0xF7, 0x18))
        // Title line "IV Cohort" (9 chars, advance 5, space blank): 8 non-space glyphs at y = 0x1D in 0x0F -> x = 7 + 5*i.
        assertEquals(0x0F, display.screen.get(7 + 5 * 8, 0x1D)) // 't' of "IV Cohort" (proves DS:[74BA] pointer used!)
        assertEquals(7, display.screen.get(7 + 5 * 9, 0x1D))    // past end of "IV Cohort"
        // Morale 80 / 25 = 3 ("Fierce", colour 9) drawn at (7, 2*10 + 0x1D = 49).
        assertEquals(9, ds.u16(TEXT_COLOUR))
        assertEquals(9, display.screen.get(7, 0x1D + 20))
        // MESSAGE ends holding line 2 ("250 Infantry").
        assertEquals("250 Infantry", ds.cstr(MESSAGE))

        // 3. Enemy unit with ux < 0x9F -> panel on RIGHT at x = 0xF7..0x13D, y = 0x18..0x40, panicked -> "Panicked" in colour 4!
        // (15, 20): ux = (15 - 20) * 8 + 164 = 124 < 159 (0x9F).
        display.screen.clear(0)
        putUnit(ds, 21, men = 120, x = 15, y = 20, type = CAV, side = 1, morale = 75, state = STATE_PANICKED)
        drawUnitPanel(gfx, 21)
        assertEquals(0, display.screen.get(2, 0x18))
        assertEquals(0x0F, display.screen.get(0xF7, 0x18))
        // Title line "XXI Unit" (8 chars, 7 non-space): 't' at col 7 -> x = 0xF7 + 5 + 5*7 (proves DS:751A direct string used!).
        assertEquals(0x0F, display.screen.get(0xF7 + 5 + 5 * 7, 0x1D))
        assertEquals(7, display.screen.get(0xF7 + 5 + 5 * 8, 0x1D))
        assertEquals(4, ds.u16(TEXT_COLOUR))
        assertEquals(4, display.screen.get(0xF7 + 5, 0x1D + 20))
        assertEquals("120 Cavalry", ds.cstr(MESSAGE))

        // 4. Roman general -> "Scipio\nCharisma:12\nVoice:4" box, aligned right when ux < 0x9F (flush to 0x13D), centred in 0x0F.
        display.screen.clear(0)
        putUnit(ds, 12, men = 5, x = 15, y = 20, type = GEN, side = 0, morale = 99, state = STATE_ORDERS)
        drawUnitPanel(gfx, 12)
        assertEquals("Scipio\nCharisma:12\nVoice:4", ds.cstr(MESSAGE))
        assertEquals(0x0F, ds.u16(TEXT_COLOUR))
        assertEquals(0x0F, display.screen.get(0x13D, 0x18))
        assertEquals(0, display.screen.get(2, 0x18))

        // 5. Enemy general with ux >= 0x9F -> "General" box at x = 2, y = 0x18.
        display.screen.clear(0)
        putUnit(ds, 13, men = 5, x = 25, y = 20, type = GEN, side = 1, morale = 99, state = STATE_ORDERS)
        drawUnitPanel(gfx, 13)
        assertEquals("General", ds.cstr(MESSAGE))
        assertEquals(0x0F, display.screen.get(2, 0x18))
        assertEquals(0, display.screen.get(0x13D, 0x18))

        // 6. Unit with men == 0 draws nothing.
        display.screen.clear(0)
        putUnit(ds, 14, men = 0, x = 25, y = 20, type = INF, side = 0)
        drawUnitPanel(gfx, 14)
        assertEquals(0, display.screen.get(2, 0x18))
        assertEquals(0, display.screen.get(0xF7, 0x18))
    }
}

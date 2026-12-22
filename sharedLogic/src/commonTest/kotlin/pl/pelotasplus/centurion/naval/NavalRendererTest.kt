package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.SCREEN_CLIP
import pl.pelotasplus.centurion.strategic.SHIP_MEN
import pl.pelotasplus.centurion.strategic.strcpy
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class NavalRendererTest {

    // Exact shipped water DAC tables from OVL0 (DS:9762..97B9).
    private val waterIndices1 = listOf(140, 139, 138, 137, 136, 135)
    private val waterIndices2 = listOf(132, 103, 133, 191, 134)
    private val waterRgb1 = listOf(
        Triple(28, 36, 40),
        Triple(24, 32, 32),
        Triple(20, 28, 28),
        Triple(16, 24, 28),
        Triple(20, 28, 32),
        Triple(32, 36, 36),
    )
    private val waterRgb2 = listOf(
        Triple(20, 20, 24),
        Triple(20, 24, 28),
        Triple(24, 28, 32),
        Triple(20, 24, 28),
        Triple(12, 20, 24),
    )

    private fun testDs(): DsImage = SyntheticBoot.ds().also { ds ->
        MainStartup.apply(ds, BootOptions(biosTicks = 4))
        ds.w8(GameMachine.CURRENT_SONG_DS, 0xFF)
        ds.w16(PANEL_COLOUR, 7)
        ds.w16(CLIP_RECT, 0); ds.w16(CLIP_RECT + 2, 0); ds.w16(CLIP_RECT + 4, 319); ds.w16(CLIP_RECT + 6, 199)
        ds.w16(SCREEN_CLIP, 0); ds.w16(SCREEN_CLIP + 2, 0); ds.w16(SCREEN_CLIP + 4, 319); ds.w16(SCREEN_CLIP + 6, 199)
        ds.w16(BACK_CLIP_Y2, 199)

        // Font 1 descriptor at 0xA3B4 (separate from Font 0 at 0xA05C; space is blank, printable chars distinct).
        ds.w16(FontLoader.FONT1_DESCRIPTOR_DS, 0x2500)
        ds.w16(FontLoader.FONT1_DESCRIPTOR_DS + 2, 0x2560)
        ds.w16(FontLoader.FONT1_DESCRIPTOR_DS + 4, 0x2600)
        ds.w8(FontLoader.FONT1_DESCRIPTOR_DS + 6, 5) // height 5
        ds.w8(FontLoader.FONT1_DESCRIPTOR_DS + 7, 1) // leading
        ds.w8(FontLoader.FONT1_DESCRIPTOR_DS + 8, 1) // extra
        ds.w8(FontLoader.FONT1_DESCRIPTOR_DS + 9, 0) // rowShift
        for (ch in 0x20..0x7F) {
            val idx = ch - 0x20
            ds.w8(0x2500 + idx, 3) // width 3
            ds.w8(0x2560 + idx, 0) // yOffset 0
            val pattern = when {
                ch == 0x20 -> 0x00
                ch in '0'.code..'9'.code -> 0xA0 // digits: bits 7 and 5
                else -> 0xE0 // letters: bits 7, 6, 5
            }
            repeat(5) { row -> ds.w8(0x2600 + idx * 5 + row, pattern) }
        }
        // Copy Font 1 into active FONT_DS for direct HUD calls.
        ds.bytes.copyInto(ds.bytes, Gfx.FONT_DS, FontLoader.FONT1_DESCRIPTOR_DS, FontLoader.FONT1_DESCRIPTOR_DS + 10)

        // Water DAC tables (DS:9762..97B9) & persistent state (DS:9812..9817).
        waterIndices1.forEachIndexed { i, v -> ds.w16(WATER_DAC_INDICES + 2 * i, v) }
        waterIndices2.forEachIndexed { i, v -> ds.w16(WATER_DAC_INDICES + 12 + 2 * i, v) }
        waterRgb1.forEachIndexed { i, (r, g, b) ->
            ds.w16(WATER_DAC_RGB + 6 * i, r)
            ds.w16(WATER_DAC_RGB + 6 * i + 2, g)
            ds.w16(WATER_DAC_RGB + 6 * i + 4, b)
        }
        waterRgb2.forEachIndexed { i, (r, g, b) ->
            ds.w16(WATER_DAC_RGB + 36 + 6 * i, r)
            ds.w16(WATER_DAC_RGB + 36 + 6 * i + 2, g)
            ds.w16(WATER_DAC_RGB + 36 + 6 * i + 4, b)
        }
        ds.w16(WATER_CYCLE_LAST, 0); ds.w16(WATER_CYCLE_LAST + 2, 0)
        ds.w8(WATER_CYCLE_PHASE1, 0); ds.w8(WATER_CYCLE_PHASE2, 0)

        // HUD strings & oar-speed texts.
        ds.strcpy(NAVAL_HUD_SHIPS_LABEL, "SHIPS")
        ds.strcpy(NAVAL_HUD_MEN_LABEL, "MEN")
        val oarLabels = listOf("STOPPED", "CRUISING SPEED", "BATTLE SPEED", "ATTACK SPEED", "RAMMING SPEED")
        var strPos = 0x9830
        oarLabels.forEachIndexed { i, label ->
            ds.w16(NAVAL_OAR_TEXTS + 2 * i, strPos)
            ds.strcpy(strPos, label)
            strPos += label.length + 1
        }

        // Core naval tables.
        ds.w16(NAVAL_ACC_INIT, 0); ds.w16(NAVAL_ACC_INIT + 2, 0)
        listOf(50, 100, 200).forEachIndexed { i, v -> ds.w8(SHIP_MEN + i, v) }
        listOf(30, 45, 60).forEachIndexed { i, v -> ds.w8(NAVAL_BASE_HULL + i, v) }
        for (h in 0 until 16) ds.w8(NAVAL_OAR_BASE_BY_HEADING + h, 7 * h)
        ds.w16(NAVAL_START_POS, 280); ds.w16(NAVAL_START_POS + 2, 160)
        ds.w16(NAVAL_START_POS + 4, 40); ds.w16(NAVAL_START_POS + 6, 40)
        listOf(0, 2, 3, 5, 6, 0, 2, 3, 4, 5, 0, 1, 2, 3, 4).forEachIndexed { i, v ->
            ds.w8(NAVAL_SPEED_TABLE + i, v)
        }
        // Boarding bits & hook tables.
        ds.w8(NAVAL_BOARD_BITS, 1)
        ds.w8(NAVAL_BOARD_BITS + 1, 2)
        for (h in 0 until 16) {
            ds.w8(NAVAL_HOOK_FRAME_1 + h, h and 7)
            ds.w8(NAVAL_HOOK_FRAME_2 + h, (h + 4) and 7)
        }
        for (k in 0 until 48) {
            ds.w8(NAVAL_HOOK_X_1 + k, 4)
            ds.w8(NAVAL_HOOK_Y_1 + k, 0)
            ds.w8(NAVAL_HOOK_X_2 + k, -4)
            ds.w8(NAVAL_HOOK_Y_2 + k, 0)
        }
        for (f in 0 until 8) {
            ds.w8(NAVAL_HOOK_TIP_X + f, 2)
            ds.w8(NAVAL_HOOK_TIP_Y + f, 0)
        }
        // Wreck rects, sink frame counts, nudges.
        listOf(-12, -10, 12, 10, -14, -10, 14, 10, -16, -12, 16, 12).forEachIndexed { i, v ->
            ds.w16(NAVAL_WRECK_RECTS + 2 * i, v)
        }
        listOf(4, 5, 6).forEachIndexed { i, v -> ds.w16(NAVAL_SINK_FRAMES + 2 * i, v) }
        listOf(0, -1, -1, -1, -1, -1, -1, -1, 0, 1, 1, 1, 1, 1, 1, 1).forEachIndexed { i, v ->
            ds.w8(NAVAL_NUDGE_X + i, v)
        }
        listOf(1, 1, 1, 1, 0, -1, -1, -1, -1, -1, -1, -1, 0, 1, 1, 1).forEachIndexed { i, v ->
            ds.w8(NAVAL_NUDGE_Y + i, v)
        }

        // Fleets 0 (player) and 3 (ai).
        val gs = GameState(ds)
        gs.setShips(0, 0, 5); gs.setShips(0, 1, 3); gs.setShips(0, 2, 2)
        gs.setShips(3, 0, 0); gs.setShips(3, 1, 12); gs.setShips(3, 2, 0)
    }

    /** Builds a solid raw (non-table-mapped) sprite so every pixel index is directly observable in the framebuffer. */
    private fun solidSprite(w: Int, h: Int, hotX: Int, hotY: Int, colour: Int): Picture =
        Picture(w, h, hotX, hotY, key = -1, tableIndex = 0, pixels = ByteArray(w * h) { colour.toByte() }, usesPaletteTable = false)

    private fun testAssets(): NavalAssets {
        val galleys = ByteArray(NavalAssets.GALLEYS_SIZE) { (16 + (it % 200)).toByte() }
        // Distinct non-sea pixel colours per asset category so draw order & clipping are unambiguously testable:
        // OARS1 = 21, OARS2 = 22
        val oars1 = List(56) { solidSprite(11, 11, 5, 5, 21) }
        val oars2 = List(56) { solidSprite(11, 11, 5, 5, 22) }
        // HULLS: kind 0 = 30, kind 1 = 31, kind 2 = 32
        val hulls = List(3) { kind -> List(16) { solidSprite(9, 9, 4, 4, 30 + kind) } }
        // BOMBS: 0..31 pots = 40, 32..47 arrows = 45, 48..50 fire = 50 + f, 51..57 splash = 55, 58..65 hooks = 60 + (i-58)
        val bombs = List(66) { i ->
            when (i) {
                in 0..31 -> solidSprite(3, 3, 1, 1, 40)
                in 32..47 -> solidSprite(3, 3, 1, 1, 45)
                in 48..50 -> solidSprite(5, 5, 2, 2, 50 + (i - 48))
                in 51..57 -> solidSprite(3, 3, 1, 1, 55)
                else -> solidSprite(3, 3, 1, 1, 60 + (i - 58))
            }
        }
        // SMOKE: 70 + f
        val smoke = List(3) { f -> solidSprite(7, 7, 3, 3, 70 + f) }
        // FLAG: 80 + f
        val flag = List(4) { f -> solidSprite(10, 6, 0, 0, 80 + f) }
        // SINK: 90 + f
        val sink = listOf(
            List(4) { f -> solidSprite(9, 9, 4, 4, 90 + f) },
            List(5) { f -> solidSprite(9, 9, 4, 4, 100 + f) },
            List(6) { f -> solidSprite(9, 9, 4, 4, 110 + f) },
        )
        // SHARK: 120 + f
        val shark = List(8) { f -> solidSprite(5, 3, 2, 1, 120 + f) }
        // Collide table with generous circle radii so pointHitsShip can hit cleanly when testing grapple.
        val collideBytes = ByteArray(CollideTable.EXPECTED_SIZE).also { b ->
            // Each (kind, heading) has 5 circles of radius 10 at (0, 0).
            for (kind in 0 until 3) {
                val base = kind * 272
                for (h in 0 until 16) {
                    val off = base + h * 15
                    for (c in 0 until 5) {
                        b[off + c * 3 + 0] = 0
                        b[off + c * 3 + 1] = 0
                        b[off + c * 3 + 2] = 10
                    }
                }
            }
        }
        return NavalAssets(
            galleys = galleys,
            oars = listOf(oars1, oars2),
            hulls = hulls,
            bombs = bombs,
            smoke = smoke,
            flag = flag,
            collide = CollideTable(collideBytes),
            sink = sink,
            shark = shark,
        )
    }

    private fun makeSim(m: GameMachine, assets: NavalAssets, seedA: Int = 1234, seedB: Int = 5678): NavalSim {
        m.rng.seed(seedA, seedB)
        return NavalSim(
            ds = m.ds,
            rng = m.rng,
            timer = m.timer,
            collide = assets.collide,
            hullBounds = assets.hullBounds,
            arrowBounds = assets.arrowBounds,
            player = 0,
            ai = 3,
            oarBounds = assets.oarBounds,
        )
    }

    private fun setTicks(ds: DsImage, ticks: Long) {
        ds.w16(0x42, (ticks and 0xFFFFL).toInt())
        ds.w16(0x44, ((ticks ushr 16) and 0xFFFFL).toInt())
    }

    private fun snapshotSimDs(ds: DsImage): ByteArray {
        val out = ByteArray(0xA2 + 2 + 2 + 1 + 0x49 + 0x48 + 10)
        var pos = 0
        fun copy(addr: Int, len: Int) {
            ds.bytes.copyInto(out, pos, addr, addr + len)
            pos += len
        }
        copy(0xC36E, 0xA2) // live duel state C36E..C40F
        copy(NAVAL_POT_FRAME, 2)
        copy(NAVAL_BURN_FRAME, 2)
        copy(GameMachine.CURRENT_SONG_DS, 1)
        copy(0x0042, 0x49) // timer now + all 16 mark slots + BIOS_DIV
        copy(0x110E, 0x48) // all 6 fleet slots (6 * 12 bytes)
        copy(SHARK_FRAME, 10) // shark state DS:AAC6..AACF (frame, x, y for both sharks)
        return out
    }

    private fun fontBytes(ds: DsImage, addr: Int): ByteArray = ds.bytes.copyOfRange(addr, addr + 10)

    @Test
    fun Q_NAVAL_07_waterCycleWritesStaticTableEvery5Ticks() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        // Seed DAC[191] and DAC[134] with CMAP-like values distinct from static DS:979C[3] = (20, 24, 28).
        m.display.dac.set(191, 16, 20, 24)
        m.display.dac.set(134, 1, 2, 3)

        // now = 0..4 -> no-op.
        for (t in 0L..4L) {
            setTicks(ds, t)
            assertFalse(NavalRenderer.cycleWaterPalette(m), "tick $t should not cycle")
            assertEquals(0, ds.u8(WATER_CYCLE_PHASE1))
            assertEquals(0, ds.u8(WATER_CYCLE_PHASE2))
            assertEquals(0, ds.u16(WATER_CYCLE_LAST))
            assertEquals(Triple(1, 2, 3), m.display.dac.get(134))
        }

        // now = 5 -> advances p1: 0->1, p2: 0->1, writes static DS:9778..97B9 to shifted indices.
        setTicks(ds, 5L)
        assertTrue(NavalRenderer.cycleWaterPalette(m))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE2))
        assertEquals(5, ds.u16(WATER_CYCLE_LAST))
        assertEquals(0, ds.u16(WATER_CYCLE_LAST + 2))
        for (i in 0 until 6) {
            assertEquals(waterRgb1[i], m.display.dac.get(waterIndices1[(1 + i) % 6]), "group 1 slot $i")
        }
        for (i in 0 until 5) {
            assertEquals(waterRgb2[i], m.display.dac.get(waterIndices2[(1 + i) % 5]), "group 2 slot $i")
        }
        // Specifically verify DAC[134] got static DS:979C[3] = (20,24,28), NOT CMAP[191] (16,20,24).
        assertEquals(Triple(20, 24, 28), m.display.dac.get(134))

        // now = 9 -> still within last+4 (5+4 = 9) -> no-op.
        setTicks(ds, 9L)
        assertFalse(NavalRenderer.cycleWaterPalette(m))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE2))

        // now = 10 -> advances to p1 = 2, p2 = 2.
        setTicks(ds, 10L)
        assertTrue(NavalRenderer.cycleWaterPalette(m))
        assertEquals(2, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(2, ds.u8(WATER_CYCLE_PHASE2))
        assertEquals(10, ds.u16(WATER_CYCLE_LAST))

        // Phase wrap check: p1 wraps 5->0 while p2 wraps 4->0.
        ds.w8(WATER_CYCLE_PHASE1, 5)
        ds.w8(WATER_CYCLE_PHASE2, 4)
        setTicks(ds, 15L)
        assertTrue(NavalRenderer.cycleWaterPalette(m))
        assertEquals(0, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(0, ds.u8(WATER_CYCLE_PHASE2))

        // Non-VGA skip: DS:9B26 != 2 -> returns false without changing DAC or DS.
        ds.w16(0x9B26, 4)
        val dacBefore = m.display.dac.get(134)
        setTicks(ds, 25L)
        assertFalse(NavalRenderer.cycleWaterPalette(m))
        assertEquals(0, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(15, ds.u16(WATER_CYCLE_LAST))
        assertEquals(dacBefore, m.display.dac.get(134))

        // 32-bit unsigned boundary wrap: last = 0xFFFFFFFD -> (last + 4) & 0xFFFFFFFF = 1.
        ds.w16(0x9B26, 2)
        ds.w16(WATER_CYCLE_LAST, 0xFFFD)
        ds.w16(WATER_CYCLE_LAST + 2, 0xFFFF)
        setTicks(ds, 1L)
        assertFalse(NavalRenderer.cycleWaterPalette(m), "now == (last+4) mod 2^32 must not fire")
        setTicks(ds, 2L)
        assertTrue(NavalRenderer.cycleWaterPalette(m), "now > (last+4) mod 2^32 must fire")
        assertEquals(2, ds.u16(WATER_CYCLE_LAST))
        assertEquals(0, ds.u16(WATER_CYCLE_LAST + 2))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE2))
    }

    @Test
    fun Q_NAVAL_07_waterCycleNotRestoredOnExit() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        m.display.dac.set(134, 1, 2, 3)

        NavalRenderer.drawIntroBackground(m, assets)
        setTicks(ds, 5L)
        assertTrue(NavalRenderer.cycleWaterPalette(m))
        val cycled134 = m.display.dac.get(134)
        assertEquals(Triple(20, 24, 28), cycled134)

        // Draw pennant and finish intro (matching ov5:C17C..C17F — dead C18C never called).
        NavalRenderer.drawIntroPennant(m, assets, frame = 1)
        NavalRenderer.finishIntro(m)

        // DAC retains modified values and phases persist into a second duel.
        assertEquals(cycled134, m.display.dac.get(134))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(1, ds.u8(WATER_CYCLE_PHASE2))

        NavalRenderer.drawIntroBackground(m, assets)
        setTicks(ds, 10L)
        assertTrue(NavalRenderer.cycleWaterPalette(m))
        assertEquals(2, ds.u8(WATER_CYCLE_PHASE1))
        assertEquals(2, ds.u8(WATER_CYCLE_PHASE2))
    }

    @Test
    fun clipRectWidenedToC7AndRestoredToB9ByHudAndShipCounts() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val sim = makeSim(m, assets)
        ds.setNavalHull(0, 30); ds.setNavalHull(1, 30)
        ds.setNavalCrew(0, 50); ds.setNavalCrew(1, 50)
        ds.w8(NAVAL_HUDMSG, 0)

        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)
        assertEquals(0xB9, ds.u16(CLIP_RECT + 6))
        assertEquals(0xB9, ds.u16(BACK_CLIP_Y2))
        assertEquals(0xB9, ds.u16(SCREEN_CLIP + 6))

        m.display.screen.clear(0x55)
        m.gfx.targetScreen()
        NavalRenderer.drawHud(m, sim)
        // Clip restored to 0xB9.
        assertEquals(0xB9, ds.u16(CLIP_RECT + 6))
        assertEquals(0xB9, ds.u16(BACK_CLIP_Y2))
        assertEquals(0xB9, ds.u16(SCREEN_CLIP + 6))
        // Hull bars at row 0xBE..0xC4 (> 0xB9) were drawn, proving clip was widened to 0xC7.
        assertEquals(4, m.display.screen.get(1, 0xBE))
        assertEquals(4, m.display.screen.get(318, 0xC4))

        m.display.screen.clear(0x55)
        NavalRenderer.drawShipCounts(m, sim.player, sim.ai)
        assertEquals(0xB9, ds.u16(CLIP_RECT + 6))
        assertEquals(0xB9, ds.u16(BACK_CLIP_Y2))
        assertEquals(0xB9, ds.u16(SCREEN_CLIP + 6))
        // Ship count boxes at row 0xBB..0xC0 (> 0xB9) were cleared to PANEL_COLOUR (7).
        assertEquals(7, m.display.screen.get(0xAE + 20, 0xBB))
        assertEquals(7, m.display.screen.get(0x90 - 20, 0xBB))
    }

    @Test
    fun drawPassFrameMatchesStepRedrawEffectsDsAndRngState() {
        fun setup(): Triple<GameMachine, NavalAssets, NavalSim> {
            val ds = testDs()
            val m = GameMachine(ds, SyntheticBoot.assets())
            val assets = testAssets()
            val sim = makeSim(m, assets, seedA = 777, seedB = 999)
            resetRound(ds)
            ds.setNavalKind(0, 1); ds.setNavalKind(1, 0)
            ds.setNavalShipX(0, 100); ds.setNavalShipY(0, 80)
            ds.setNavalShipX(1, 95); ds.setNavalShipY(1, 80)
            ds.setNavalHeading(0, 4); ds.setNavalHeading(1, 12)
            ds.w8(NAVAL_BEAR, 9); ds.w8(NAVAL_BEAR8, 1) // rel(1) = (12 - 9) & 15 = 3 in 1..7 -> broadside hook thrown!
            ds.setNavalHull(0, 0xFF) // signed -1 -> must clamp to 0 and zero crew
            ds.setNavalHull(1, 30)
            ds.setNavalCrew(0, 80); ds.setNavalCrew(1, 40)
            ds.setNavalBurning(0, 1) // last burn tick -> decrements to 0, hull-- (and (0 & 0xF) == 0!)
            ds.setNavalBurning(1, 17) // decrements to 16 -> (16 & 0xF) == 0 -> hull[1]--
            ds.w8(NAVAL_BURN_FRAME, 2); ds.w8(NAVAL_BURN_FRAME + 1, 1)
            ds.setNavalGrappleReq(1, 5) // active Roman grapple hitting enemy at (95+4+2, 80) = (101, 80)
            ds.w8(NAVAL_HUDMSG, 1) // last HUD label tick
            ds.w16(NAVAL_RAMMER, 0) // non-default rammer
            sim.shipRect(0); sim.shipRect(1)
            NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)
            return Triple(m, assets, sim)
        }

        val (m1, assets1, sim1) = setup()
        val (m2, _, sim2) = setup()

        val bitsDraw = NavalRenderer.drawPassFrame(m1, assets1, sim1, boardBits = 1)
        val bitsHeadless = sim2.stepRedrawEffects(boardBits = 1)

        assertEquals(bitsHeadless, bitsDraw)
        assertEquals(3, bitsDraw, "boardBits=1 OR Roman grapple hit=2 should yield 3")
        assertEquals(sim2.rng.state(), sim1.rng.state())
        assertContentEquals(snapshotSimDs(m2.ds), snapshotSimDs(m1.ds))
    }

    @Test
    fun lastFireFrameAndLastHudLabelAreDrawn() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val sim = makeSim(m, assets)
        resetRound(ds)
        ds.setNavalKind(0, 1); ds.setNavalKind(1, 0)
        ds.setNavalShipX(0, 60); ds.setNavalShipY(0, 60)
        ds.setNavalShipX(1, 240); ds.setNavalShipY(1, 140)
        ds.setNavalHull(0, 45); ds.setNavalHull(1, 30)
        ds.setNavalCrew(0, 100); ds.setNavalCrew(1, 50)
        ds.setNavalOar(1, 4) // "RAMMING SPEED"
        ds.setNavalBurning(0, 1) // LAST burn frame: stepBurning will set BURN[0] = 0 and advance BURNF 0 -> 1!
        ds.w8(NAVAL_BURN_FRAME, 0)
        ds.w8(NAVAL_HUDMSG, 1) // LAST HUD label tick: clampHulls will set HUDMSG = 0!
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        // Render a reference screen with HUDMSG = 0 ("MEN" + crew) to verify the oar-speed label differs.
        val dsRef = testDs()
        val mRef = GameMachine(dsRef, SyntheticBoot.assets())
        val simRef = makeSim(mRef, assets)
        resetRound(dsRef)
        dsRef.setNavalKind(0, 1); dsRef.setNavalKind(1, 0)
        dsRef.setNavalShipX(0, 60); dsRef.setNavalShipY(0, 60)
        dsRef.setNavalShipX(1, 240); dsRef.setNavalShipY(1, 140)
        dsRef.setNavalHull(0, 45); dsRef.setNavalHull(1, 30)
        dsRef.setNavalCrew(0, 100); dsRef.setNavalCrew(1, 50)
        dsRef.w8(NAVAL_HUDMSG, 0)
        NavalRenderer.setSeaClip(dsRef, NavalRenderer.SEA_CLIP_Y2)
        NavalRenderer.drawPassFrame(mRef, assets, simRef)

        NavalRenderer.drawPassFrame(m, assets, sim)

        // State has stepped to 0 for both BURN[0] and HUDMSG.
        assertEquals(0, ds.navalBurning(0))
        assertEquals(0, ds.u8(NAVAL_HUDMSG))
        // Last fire frame (BOMBS[48 + 1] = colour 51) MUST be drawn at enemy ship (60, 60)!
        assertEquals(51, m.display.screen.get(60, 60))
        // Last HUD oar-speed label ("RAMMING SPEED", wider than "MEN") MUST be drawn in rows 0xC1..0xC5!
        val hudRowChanged = (0x77..0xC7).any { x -> m.display.screen.get(x, 0xC1) != mRef.display.screen.get(x, 0xC1) }
        assertTrue(hudRowChanged, "Last HUD oar-speed label should be drawn instead of MEN/crews")
    }

    @Test
    fun passFrameDrawsBothOarsBeforeBothHullsInRammerOrder() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val sim = makeSim(m, assets)
        resetRound(ds)
        // Kind 0 hull colour = 30 (side 0), kind 1 hull colour = 31 (side 1).
        // Heading 4 -> OARS1 (21), heading 12 -> OARS2 (22).
        ds.setNavalKind(0, 0); ds.setNavalKind(1, 1)
        ds.setNavalHeading(0, 4); ds.setNavalHeading(1, 12)
        ds.setNavalHull(0, 30); ds.setNavalHull(1, 45)
        // Place ships 4 px apart horizontally so rammer's oars (11x11, hot 5,5) overlap non-rammer's hull (9x9, hot 4,4),
        // and both hulls overlap at x = 102!
        ds.setNavalShipX(0, 100); ds.setNavalShipY(0, 80) // hull x=96..104, oars x=95..105
        ds.setNavalShipX(1, 105); ds.setNavalShipY(1, 80) // hull x=101..109, oars x=100..110
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        // Case 1: rammer = 1 -> order: oars(0), oars(1), hull(0), hull(1).
        // At x = 100: inside hull(0) AND inside oars(1) AND outside hull(1) -> MUST show hull(0)=30, NOT oars(1)=22!
        // At x = 102: inside hull(0) AND hull(1) -> MUST show hull(1)=31 (rammer on top)!
        ds.w16(NAVAL_RAMMER, 1)
        NavalRenderer.drawPassFrame(m, assets, sim)
        assertEquals(30, m.display.screen.get(100, 80), "non-rammer hull must paint over rammer oars (ov5:B96A)")
        assertEquals(31, m.display.screen.get(102, 80), "rammer hull must paint over non-rammer hull")

        // Case 2: rammer = 0 -> order: oars(1), oars(0), hull(1), hull(0).
        // At x = 105: inside hull(1) AND inside oars(0) AND outside hull(0) -> MUST show hull(1)=31, NOT oars(0)=21!
        // At x = 102: inside hull(1) AND hull(0) -> MUST show hull(0)=30 (rammer on top)!
        ds.w16(NAVAL_RAMMER, 0)
        NavalRenderer.drawPassFrame(m, assets, sim)
        assertEquals(31, m.display.screen.get(105, 80), "non-rammer hull must paint over rammer oars when rammer=0")
        assertEquals(30, m.display.screen.get(102, 80), "rammer hull must paint over non-rammer hull when rammer=0")
    }

    @Test
    fun boardingWreckAndSinkingDrawFunctionsMutateNoSimOrRngState() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val sim = makeSim(m, assets, seedA = 42, seedB = 99)
        resetRound(ds)
        ds.setNavalKind(0, 1); ds.setNavalKind(1, 0)
        ds.setNavalShipX(0, 100); ds.setNavalShipY(0, 80)
        ds.setNavalShipX(1, 130); ds.setNavalShipY(1, 90)
        ds.setNavalHull(0, 24); ds.setNavalHull(1, 12)
        ds.setNavalCrew(0, 90); ds.setNavalCrew(1, 0) // last boarding frame: crew[1] == 0, hull[1] still 12 (Ruling #5)
        ds.setNavalBurning(1, 1) // last burn tick during boardingStep -> BURN[1] becomes 0, burnFrame1 != null
        ds.w8(NAVAL_BURN_FRAME + 1, 0)
        ds.setNavalGrappleReq(1, 10) // MUST NOT be drawn or decremented during boarding!
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        // 1. Boarding draw-only check.
        val boardState = sim.initBoarding(bits = 2)
        val boardStep = sim.boardingStep()
        assertNotNull(boardStep.burnFrame1)
        assertEquals(0, ds.navalBurning(1))
        val beforeBoardDs = snapshotSimDs(ds)
        val beforeBoardRng = sim.rng.state()

        NavalRenderer.drawBoardingFrame(m, assets, boardState, boardStep)

        assertContentEquals(beforeBoardDs, snapshotSimDs(ds), "drawBoardingFrame must not mutate sim DS")
        assertEquals(beforeBoardRng, sim.rng.state(), "drawBoardingFrame must not advance RNG")
        // Smoke drawn at midpoint (115, 85), fire drawn on ship 1 even though BURN[1] == 0, hull bar still non-zero!
        assertEquals(70 + boardStep.smokeFrame, m.display.screen.get(boardState.midX, boardState.midY))
        assertEquals(50 + boardStep.burnFrame1, m.display.screen.get(130, 90))
        assertEquals(4, m.display.screen.get(318, 0xBE), "Last boarding frame HUD must show non-zero hull before finishBoarding")

        // 2. Wreck turn draw-only check (Ruling #3: smoke at state.smokeX/smokeY, NOT wreck pos!).
        sim.finishBoarding()
        ds.setNavalShipX(0, 100); ds.setNavalShipY(0, 80)
        ds.setNavalShipX(1, 108); ds.setNavalShipY(1, 84) // overlapping -> smoke at midpoint (104, 82), distinct from wreck (108, 84)!
        ds.setNavalHeading(0, 5); ds.setNavalHeading(1, 12)
        ds.setNavalBurning(1, 1)
        val turnState = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))
        assertEquals(104, turnState.smokeX)
        assertEquals(82, turnState.smokeY)
        val turnStep = sim.stepWreckTurn(turnState)
        // Move wreck far away after step to prove smoke uses state.smokeX/smokeY, not wreck (x, y)!
        ds.setNavalShipX(turnState.wreck, 220); ds.setNavalShipY(turnState.wreck, 150)
        val beforeTurnDs = snapshotSimDs(ds)
        val beforeTurnRng = sim.rng.state()

        NavalRenderer.drawWreckTurnFrame(m, assets, turnState, turnStep)

        assertContentEquals(beforeTurnDs, snapshotSimDs(ds), "drawWreckTurnFrame must not mutate sim DS")
        assertEquals(beforeTurnRng, sim.rng.state(), "drawWreckTurnFrame must not advance RNG")
        assertEquals(70 + turnStep.smokeFrame, m.display.screen.get(104, 82), "smoke must be at state.smokeX/smokeY")
        assertNotEquals(70 + turnStep.smokeFrame, m.display.screen.get(220, 150))

        // Wreck turn finish draw-only check (draws survivor on back only, does NOT presentBack).
        val finishBurn = sim.finishWreckTurn(turnState)
        val beforeFinishDs = snapshotSimDs(ds)
        val beforeFinishRng = sim.rng.state()
        val screenBeforeFinish = m.display.screen.pixels.copyOf()

        NavalRenderer.drawWreckTurnFinish(m, assets, turnState, finishBurn)

        assertContentEquals(beforeFinishDs, snapshotSimDs(ds), "drawWreckTurnFinish must not mutate sim DS")
        assertEquals(beforeFinishRng, sim.rng.state(), "drawWreckTurnFinish must not advance RNG")
        assertContentEquals(screenBeforeFinish, m.display.screen.pixels, "drawWreckTurnFinish must not call presentBack")
        assertEquals(31, m.display.back.get(ds.navalShipX(turnState.surv), ds.navalShipY(turnState.surv)))
        assertEquals(9, m.display.back.get(220, 150), "wreck must be cleared on back buffer")

        // 3. Sinking init & step draw-only check (incremental over back, preserving survivor!).
        val sinkState = sim.initSinking(bits = 1)
        val beforeSinkInitDs = snapshotSimDs(ds)
        val beforeSinkInitRng = sim.rng.state()

        NavalRenderer.drawSinkingInit(m, assets, sinkState)

        assertContentEquals(beforeSinkInitDs, snapshotSimDs(ds), "drawSinkingInit must not mutate sim DS")
        assertEquals(beforeSinkInitRng, sim.rng.state(), "drawSinkingInit must not advance RNG")
        assertEquals(90, m.display.screen.get(220, 150), "drawSinkingInit copies frame 0 to screen")
        assertEquals(31, m.display.back.get(ds.navalShipX(turnState.surv), ds.navalShipY(turnState.surv)))

        val sinkStep = sim.stepSinking(sinkState)
        val beforeSinkStepDs = snapshotSimDs(ds)
        val beforeSinkStepRng = sim.rng.state()

        NavalRenderer.drawSinkingStep(m, assets, sinkState, sinkStep)

        assertContentEquals(beforeSinkStepDs, snapshotSimDs(ds), "drawSinkingStep must not mutate sim DS")
        assertEquals(beforeSinkStepRng, sim.rng.state(), "drawSinkingStep must not advance RNG")
        // Survivor pixel preserved on incremental draw, shark drawn at newX/y, wreck frame 0 drawn at (220, 150).
        assertEquals(31, m.display.screen.get(ds.navalShipX(turnState.surv), ds.navalShipY(turnState.surv)))
        val shark0 = assertNotNull(sinkStep.shark0)
        assertEquals(120 + shark0.frameDrawn, m.display.screen.get(shark0.newX, shark0.y))
        assertEquals(90 + sinkStep.drawRomeFrame!!, m.display.screen.get(220, 150))

        // 4. Tides re-engage drawStartFrameOnly must not mutate sim DS, timer, or RNG.
        setTicks(ds, 50L)
        sim.applyTidesChoice(reengage = true, edgeBits = 4)
        setTicks(ds, 60L) // advance clock to prove drawStartFrameOnly does NOT call markAll()!
        val beforeTidesDs = snapshotSimDs(ds)
        val beforeTidesRng = sim.rng.state()
        NavalRenderer.setSeaClip(ds, NavalRenderer.FULL_CLIP_Y2)

        NavalRenderer.drawStartFrameOnly(m, assets)

        assertContentEquals(beforeTidesDs, snapshotSimDs(ds), "drawStartFrameOnly must not mutate sim DS or timers")
        assertEquals(beforeTidesRng, sim.rng.state(), "drawStartFrameOnly must not advance RNG")
    }

    @Test
    fun shipAndOarsRectFailsFastWithoutOarBounds() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val simNoOars = NavalSim(
            ds = ds,
            rng = m.rng,
            timer = m.timer,
            collide = assets.collide,
            hullBounds = assets.hullBounds,
            arrowBounds = assets.arrowBounds,
            player = 0,
            ai = 3,
        )
        resetRound(ds)
        assertFailsWith<IllegalArgumentException> { simNoOars.shipAndOarsRect(0) }
        assertFailsWith<IllegalArgumentException> { simNoOars.initWreckTurn(bits = 1) }
    }

    @Test
    fun drawStartFrameMarksAll16TimerSlotsSelectsFont1AndSavesToBack() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val sim = makeSim(m, assets)
        resetRound(ds)
        ds.setNavalKind(0, 1); ds.setNavalKind(1, 0)
        ds.setNavalHull(0, 45); ds.setNavalHull(1, 30)
        ds.setNavalCrew(0, 100); ds.setNavalCrew(1, 50)
        // Start with Font 0 active and timer at tick 77, all slots stale at 0.
        m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
        setTicks(ds, 77L)
        repeat(16) { slot ->
            ds.w16(0x46 + 4 * slot, 0)
            ds.w16(0x48 + 4 * slot, 0)
        }
        NavalRenderer.setSeaClip(ds, NavalRenderer.FULL_CLIP_Y2)

        NavalRenderer.drawStartFrame(m, assets, sim)

        // All 16 timer slots marked to 77 (00FF, NOT mark0!).
        repeat(16) { slot ->
            assertEquals(77, ds.u16(0x46 + 4 * slot), "timer slot $slot should be marked by markAll")
        }
        // Font 1 selected into DS:9B56.
        assertContentEquals(
            ds.bytes.copyOfRange(FontLoader.FONT1_DESCRIPTOR_DS, FontLoader.FONT1_DESCRIPTOR_DS + 10),
            ds.bytes.copyOfRange(Gfx.FONT_DS, Gfx.FONT_DS + 10),
        )
        // Sea, black divider at y=0xBA, HUD strip at 0xBB, both ships drawn and saved to both back & screen.
        assertEquals(9, m.display.screen.get(0, 0))
        assertEquals(0, m.display.screen.get(10, 0xBA))
        assertEquals(7, m.display.screen.get(10, 0xBB))
        assertEquals(30, m.display.screen.get(280, 160)) // Rome kind 0 hull at (280, 160)
        assertEquals(31, m.display.screen.get(40, 40)) // Enemy kind 1 hull at (40, 40)
        assertContentEquals(m.display.screen.pixels, m.display.back.pixels)
        assertEquals(m.display.back, m.display.target)
        assertEquals(0xB9, ds.u16(CLIP_RECT + 6))
        assertEquals(0xB9, ds.u16(BACK_CLIP_Y2))
        assertEquals(0xB9, ds.u16(SCREEN_CLIP + 6))
    }

    @Test
    fun drawWreckTurnBothSunkClearsSeaOnBackOnly() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        m.display.screen.clear(0x44)
        m.display.back.clear(0x55)
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        NavalRenderer.drawWreckTurnBothSunk(m)

        assertEquals(m.display.back, m.display.target)
        assertEquals(9, m.display.back.get(100, 100), "sea area on back must be cleared to 9")
        assertEquals(0x55, m.display.back.get(100, 0xBB), "HUD area on back must remain untouched")
        assertEquals(0x44, m.display.screen.get(100, 100), "screen must not be presented")
    }

    @Test
    fun drawShotsDistinguishesFlightSplashAndArrows() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        m.display.back.clear(9)
        m.gfx.targetBack()
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        // Side 1: flying pot (pot = 0xFF, frame = 0 + phead 4 -> BOMBS[4] = colour 40) + arrow (ahead 3 -> BOMBS[35] = colour 45).
        ds.setNavalPot(1, 0xFF); ds.w8(NAVAL_POT_FRAME + 1, 0); ds.w8(NAVAL_PHEAD + 1, 4)
        ds.w16(NAVAL_PX + 4, 50); ds.w16(NAVAL_PY + 4, 50)
        ds.setNavalArrow(1, 0xFF); ds.w8(NAVAL_AHEAD + 1, 3)
        ds.w16(NAVAL_AX + 4, 70); ds.w16(NAVAL_AY + 4, 70)

        // Side 0: splashing pot (pot = 1, frame = 0x33 = 51, MUST NOT add phead 5 -> BOMBS[51] = colour 55).
        ds.setNavalPot(0, 1); ds.w8(NAVAL_POT_FRAME, 0x33); ds.w8(NAVAL_PHEAD, 5)
        ds.w16(NAVAL_PX, 90); ds.w16(NAVAL_PY, 90)
        ds.setNavalArrow(0, 0)

        NavalRenderer.drawShots(m, assets, 1)
        NavalRenderer.drawShots(m, assets, 0)

        assertEquals(40, m.display.back.get(50, 50), "flying pot uses BOMBS[potFrame + phead]")
        assertEquals(45, m.display.back.get(70, 70), "arrow uses BOMBS[0x20 + ahead]")
        assertEquals(55, m.display.back.get(90, 90), "splash uses BOMBS[potFrame] without adding phead")
    }

    // --------------------------------------------------------- Phase-boundary helpers

    @Test
    fun finishIntroSyncsBackFromScreenAndTargetsScreen() {
        val ds = testDs()
        ds.w16(0x9ABA, 0xA000)
        val m = GameMachine(ds, SyntheticBoot.assets())
        NavalRenderer.setSeaClip(ds, NavalRenderer.FULL_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
        m.display.screen.clear(0x21)
        m.display.back.clear(0x33)
        m.gfx.targetBack()

        NavalRenderer.finishIntro(m)

        assertEquals(m.display.screen, m.display.target)
        assertEquals(NavalRenderer.FULL_CLIP_Y2, ds.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.FULL_CLIP_Y2, ds.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.FULL_CLIP_Y2, ds.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds, FontLoader.FONT0_DESCRIPTOR_DS), fontBytes(ds, Gfx.FONT_DS))
        assertEquals(0x21, m.display.screen.get(100, 100))
        assertEquals(0x21, m.display.back.get(100, 100), "saveBackOnVga copies screen -> back on VGA")
    }

    @Test
    fun prepareTidesPromptClearsSeaOnScreenPreservesBackAndSelectsFont0() {
        val ds = testDs()
        ds.w16(0x9ABA, 0xA000)
        val m = GameMachine(ds, SyntheticBoot.assets())
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        m.display.screen.clear(0x41)
        m.display.back.clear(0x52)
        m.gfx.targetBack()

        NavalRenderer.prepareTidesPrompt(m)

        assertEquals(m.display.screen, m.display.target)
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds, FontLoader.FONT0_DESCRIPTOR_DS), fontBytes(ds, Gfx.FONT_DS))
        // Screen sea cleared to 9, screen HUD strip untouched; back holds saved pre-clear screen.
        assertEquals(9, m.display.screen.get(100, 50), "sea on screen must be cleared to 9")
        assertEquals(9, m.display.screen.get(319, 0xB9), "bottom-right sea pixel must be cleared to 9")
        assertEquals(0x41, m.display.screen.get(100, 0xBA), "divider & HUD on screen must stay intact")
        assertEquals(0x41, m.display.back.get(100, 50), "back buffer holds pre-clear screen via saveBackOnVga")
        assertEquals(0x41, m.display.back.get(100, 0xBA))
    }

    @Test
    fun boardingExitHelpersPrepareAndRestoreFontAroundMessageBox() {
        val ds = testDs()
        ds.w16(0x9ABA, 0xA000)
        val m = GameMachine(ds, SyntheticBoot.assets())
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        m.display.screen.clear(0x61)
        m.display.back.clear(0x72)
        m.gfx.targetBack()

        NavalRenderer.prepareBoardingMessage(m)

        assertEquals(m.display.screen, m.display.target)
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds, FontLoader.FONT0_DESCRIPTOR_DS), fontBytes(ds, Gfx.FONT_DS))
        assertEquals(0x61, m.display.screen.get(80, 80))
        assertEquals(0x61, m.display.back.get(80, 80), "saveBackOnVga copies screen -> back before messageBox")

        val screenBeforeFinish = m.display.screen.pixels.copyOf()
        val backBeforeFinish = m.display.back.pixels.copyOf()

        NavalRenderer.finishBoardingMessage(m)

        assertEquals(m.display.screen, m.display.target)
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds, FontLoader.FONT1_DESCRIPTOR_DS), fontBytes(ds, Gfx.FONT_DS))
        assertContentEquals(screenBeforeFinish, m.display.screen.pixels)
        assertContentEquals(backBeforeFinish, m.display.back.pixels)
    }

    @Test
    fun drawPostCombatHudPreservesTargetClipFontAndSyncsBack() {
        // Case 1: entering from boarding (target = screen, Font 1) -> draws zeroed hull on screen, syncs to back.
        val ds1 = testDs()
        val m1 = GameMachine(ds1, SyntheticBoot.assets())
        NavalRenderer.setSeaClip(ds1, NavalRenderer.SEA_CLIP_Y2)
        m1.gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        ds1.setNavalHull(0, 30); ds1.setNavalHull(1, 0)
        ds1.setNavalCrew(0, 50); ds1.setNavalCrew(1, 0)
        m1.display.screen.clear(0x22)
        m1.display.back.clear(0x33)
        m1.gfx.targetScreen()

        NavalRenderer.drawPostCombatHud(m1)

        assertEquals(m1.display.screen, m1.display.target, "must preserve incoming screen target")
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds1.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds1.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds1.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds1, FontLoader.FONT1_DESCRIPTOR_DS), fontBytes(ds1, Gfx.FONT_DS))
        // Enemy hull bar red (4) on left, zeroed Rome hull bar panel colour (7) on right, synced to BOTH screen & back.
        assertEquals(4, m1.display.screen.get(1, 0xBE))
        assertEquals(7, m1.display.screen.get(318, 0xBE))
        assertEquals(4, m1.display.back.get(1, 0xBE))
        assertEquals(7, m1.display.back.get(318, 0xBE))
        assertEquals(0x22, m1.display.back.get(100, 50), "sea pixels synced from screen -> back")

        // Case 2: entering from combat pass (target = back, Font 1) -> draws on back, then saveBackOnVga copies screen -> back, preserving target = back.
        val ds2 = testDs()
        val m2 = GameMachine(ds2, SyntheticBoot.assets())
        NavalRenderer.setSeaClip(ds2, NavalRenderer.SEA_CLIP_Y2)
        m2.gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        ds2.setNavalHull(0, 30); ds2.setNavalHull(1, 0)
        ds2.setNavalCrew(0, 50); ds2.setNavalCrew(1, 0)
        m2.display.screen.clear(0x24)
        m2.display.back.clear(0x35)
        m2.gfx.targetBack()

        NavalRenderer.drawPostCombatHud(m2)

        assertEquals(m2.display.back, m2.display.target, "must preserve incoming back target")
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds2.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds2.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds2.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds2, FontLoader.FONT1_DESCRIPTOR_DS), fontBytes(ds2, Gfx.FONT_DS))
        assertEquals(0x24, m2.display.screen.get(1, 0xBE), "screen untouched when targeting back")
        assertEquals(0x24, m2.display.back.get(1, 0xBE), "saveBackOnVga copies screen -> back on VGA")
    }

    @Test
    fun finishSinkingSyncsBackAndTargetsScreen() {
        val ds = testDs()
        ds.w16(0x9ABA, 0xA000)
        val m = GameMachine(ds, SyntheticBoot.assets())
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        m.display.screen.clear(0x44)
        m.display.back.clear(0x55)
        m.gfx.targetBack()

        NavalRenderer.finishSinking(m)

        assertEquals(m.display.screen, m.display.target)
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.SEA_CLIP_Y2, ds.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds, FontLoader.FONT1_DESCRIPTOR_DS), fontBytes(ds, Gfx.FONT_DS))
        assertEquals(0x44, m.display.screen.get(100, 100))
        assertEquals(0x44, m.display.back.get(100, 100), "saveBackOnVga copies screen -> back on VGA")
    }

    @Test
    fun prepareResultMessageWidensClipToFullAndSelectsFont0() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)
        m.gfx.selectFont(FontLoader.FONT1_DESCRIPTOR_DS)
        m.display.screen.clear(0x66)
        m.display.back.clear(0x77)
        m.gfx.targetScreen()

        NavalRenderer.prepareResultMessage(m)

        assertEquals(m.display.screen, m.display.target)
        assertEquals(NavalRenderer.FULL_CLIP_Y2, ds.u16(CLIP_RECT + 6))
        assertEquals(NavalRenderer.FULL_CLIP_Y2, ds.u16(BACK_CLIP_Y2))
        assertEquals(NavalRenderer.FULL_CLIP_Y2, ds.u16(SCREEN_CLIP + 6))
        assertContentEquals(fontBytes(ds, FontLoader.FONT0_DESCRIPTOR_DS), fontBytes(ds, Gfx.FONT_DS))
        assertEquals(0x66, m.display.screen.get(100, 100))
        assertEquals(0x77, m.display.back.get(100, 100))
    }

    // --------------------------------------------------------- Wreck-turn target fidelity (ov5:D429..D5CE)

    @Test
    fun wreckTurnFirstFrameAfterBoardingDrawsToScreenThenOverwrittenByPreTurnBack() {
        val ds = testDs()
        ds.w16(0x9ABA, 0xA000)
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val sim = makeSim(m, assets, seedA = 11, seedB = 22)
        resetRound(ds)
        ds.setNavalKind(0, 1); ds.setNavalKind(1, 0)
        ds.setNavalShipX(0, 100); ds.setNavalShipY(0, 80)
        ds.setNavalShipX(1, 200); ds.setNavalShipY(1, 100)
        ds.setNavalHeading(0, 4); ds.setNavalHeading(1, 12)
        ds.setNavalHull(0, 30); ds.setNavalHull(1, 0)
        ds.setNavalCrew(0, 50); ds.setNavalCrew(1, 0)
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        // Pre-turn screen holds sentinel 0x6A after boarding message & post-combat HUD.
        m.display.screen.clear(0x6A)
        m.display.back.clear(0x11)
        m.gfx.targetBack()
        NavalRenderer.prepareBoardingMessage(m)
        NavalRenderer.finishBoardingMessage(m)
        NavalRenderer.drawPostCombatHud(m)
        assertEquals(m.display.screen, m.display.target, "boarding exit + post-combat HUD leaves target = screen")

        val turnState = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))
        val step1 = sim.stepWreckTurn(turnState)
        NavalRenderer.drawWreckTurnFrame(m, assets, turnState, step1)

        // Frame 1 drew to screen and presentBack (6887) immediately overwrote screen with pre-turn back (0x6A),
        // while switching target to back for frame 2+.
        assertEquals(m.display.back, m.display.target, "6887 switches target to back after frame 1")
        assertEquals(0x6A, m.display.screen.get(turnState.smokeX, turnState.smokeY), "frame 1 overwritten by pre-turn back")
        assertEquals(0x6A, m.display.back.get(turnState.smokeX, turnState.smokeY), "back was never drawn on frame 1")

        // Frame 2 now targets back, so smoke & ships appear on both back and screen!
        val step2 = sim.stepWreckTurn(turnState)
        NavalRenderer.drawWreckTurnFrame(m, assets, turnState, step2)
        assertEquals(m.display.back, m.display.target)
        assertEquals(70 + step2.smokeFrame, m.display.screen.get(turnState.smokeX, turnState.smokeY))
        assertEquals(70 + step2.smokeFrame, m.display.back.get(turnState.smokeX, turnState.smokeY))
        assertEquals(31, m.display.screen.get(100, 80), "survivor drawn on frame 2")
    }

    @Test
    fun wreckTurnFirstFrameAfterRammingDrawsToBackAndPresentsDirectly() {
        val ds = testDs()
        val m = GameMachine(ds, SyntheticBoot.assets())
        val assets = testAssets()
        val sim = makeSim(m, assets, seedA = 11, seedB = 22)
        resetRound(ds)
        ds.setNavalKind(0, 1); ds.setNavalKind(1, 0)
        ds.setNavalShipX(0, 100); ds.setNavalShipY(0, 80)
        ds.setNavalShipX(1, 200); ds.setNavalShipY(1, 100)
        ds.setNavalHeading(0, 4); ds.setNavalHeading(1, 12)
        ds.setNavalHull(0, 30); ds.setNavalHull(1, 0)
        ds.setNavalCrew(0, 50); ds.setNavalCrew(1, 0)
        NavalRenderer.setSeaClip(ds, NavalRenderer.SEA_CLIP_Y2)

        // Combat pass redraw leaves target = back; post-combat HUD preserves target = back.
        NavalRenderer.drawPassFrame(m, assets, sim)
        NavalRenderer.drawPostCombatHud(m)
        assertEquals(m.display.back, m.display.target, "combat pass + post-combat HUD leaves target = back")

        val turnState = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))
        val step1 = sim.stepWreckTurn(turnState)
        NavalRenderer.drawWreckTurnFrame(m, assets, turnState, step1)

        // Frame 1 drew directly to back and presentBack (6887) presented it to screen immediately.
        assertEquals(m.display.back, m.display.target)
        assertEquals(70 + step1.smokeFrame, m.display.screen.get(turnState.smokeX, turnState.smokeY))
        assertEquals(70 + step1.smokeFrame, m.display.back.get(turnState.smokeX, turnState.smokeY))
        assertEquals(31, m.display.screen.get(100, 80), "survivor presented on frame 1")
        assertEquals(9, m.display.screen.get(10, 10), "sea cleared to 9 on frame 1")
    }
}

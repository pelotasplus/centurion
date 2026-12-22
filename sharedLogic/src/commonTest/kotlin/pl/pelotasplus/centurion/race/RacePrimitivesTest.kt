package pl.pelotasplus.centurion.race

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.CAREER_BETS
import pl.pelotasplus.centurion.strategic.CAREER_RACES
import pl.pelotasplus.centurion.strategic.CAREER_RACES_WON
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.LAST_RACE
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.PictureCache
import pl.pelotasplus.centurion.strategic.PictureCacheTest
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.strategic.SyntheticMap
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.numberBox
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.showTalents
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RacePrimitivesTest {
    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })

    private fun ds(): DsImage = DsImage().apply {
        w16(0x9B24, 0xFFFF)
        w16(0xC0DA, 0); w16(0xC0DC, 0); w16(0xC0DE, 319); w16(0xC0E0, 199)
    }

    private fun gfx(d: DsImage = ds()) = Gfx(d, Display(), tables)

    private fun inked(fb: Framebuffer): Map<Pair<Int, Int>, Int> = buildMap {
        for (y in 0 until fb.height) for (x in 0 until fb.width) fb.get(x, y).let { if (it != 0) put(x to y, it) }
    }

    private fun clip(g: Gfx, x1: Int, y1: Int, x2: Int, y2: Int) {
        g.ds.w16(0xC0DA, x1); g.ds.w16(0xC0DC, y1); g.ds.w16(0xC0DE, x2); g.ds.w16(0xC0E0, y2)
    }

    // ------------------------------------------------------------------ shared DS constants

    @Test
    fun sharedDsConstantsMatchListingAddresses() {
        assertEquals(0xC096, CAREER_BETS)
        assertEquals(0xC102, CAREER_RACES)
        assertEquals(0xC104, CAREER_RACES_WON)
        assertEquals(0x154E, LAST_RACE)
    }

    // ------------------------------------------------------------------ 017f:3233 insetBox

    /**
     * `exe_code:3233..32df`: fill (if != 0xFFFF), then sides in 8 (2px), bottom in 0 (2px), top in 0x0F (2px).
     * Separates drawing order at corners (top 0x0F and bottom 0 overwrite sides 8; outer sides at y1+1/y2-1 stay 8)
     * and separates `3233` from `3134` `bevel` (no ±3 inner colour-8 frame). Leaves `DS:9AFA = 0x0F`.
     */
    @Test
    fun insetBoxMatches3233WithFill() {
        val g = gfx()
        g.insetBox(0, 0, 9, 9, 7)
        val grid = (0..9).map { y -> (0..9).map { x -> g.display.screen.get(x, y) } }
        val expected = listOf(
            "FFFFFFFFFF",
            "8FFFFFFFF8",
            "8877777788",
            "8877777788",
            "8877777788",
            "8877777788",
            "8877777788",
            "8877777788",
            "8000000008",
            "0000000000",
        ).map { r -> r.map { it.digitToInt(16) } }
        assertEquals(expected, grid)
        assertEquals(0x0F, g.ds.u16(0x9AFA))
    }

    /** `323b: cmp word ptr [bp+4], -1; je 3256`: `fill = 0xFFFF` skips fill, draws borders, leaves `DS:9AFA = 0x0F`. */
    @Test
    fun insetBoxWithoutFillPreservesInteriorAndLeaves9afa0f() {
        val g = gfx()
        g.display.screen.clear(5)
        g.ds.w16(0x9AFA, 3)
        g.insetBox(0, 0, 9, 9, 0xFFFF)
        val grid = (0..9).map { y -> (0..9).map { x -> g.display.screen.get(x, y) } }
        val expected = listOf(
            "FFFFFFFFFF",
            "8FFFFFFFF8",
            "8855555588",
            "8855555588",
            "8855555588",
            "8855555588",
            "8855555588",
            "8855555588",
            "8000000008",
            "0000000000",
        ).map { r -> r.map { it.digitToInt(16) } }
        assertEquals(expected, grid)
        assertEquals(0x0F, g.ds.u16(0x9AFA))
    }

    /**
     * `323b` compares the word `[bp+4]` with -1, so a caller's `-1` and `0xFFFF` both skip the fill.
     * Origin (3, 4) separates x from y and coordinates from 0; nothing outside the box changes.
     */
    @Test
    fun insetBoxAwayFromOriginTreatsMinusOneAsNoFill() {
        val box = listOf(
            "FFFFFFFFFF",
            "8FFFFFFFF8",
            "8855555588",
            "8855555588",
            "8855555588",
            "8855555588",
            "8000000008",
            "0000000000",
        ).map { r -> r.map { it.digitToInt(16) } }
        for (noFill in listOf(-1, 0xFFFF)) {
            val g = gfx()
            g.display.screen.clear(5)
            g.insetBox(3, 4, 12, 11, noFill)
            for (y in 0 until 200) for (x in 0 until 320) {
                val want = if (x in 3..12 && y in 4..11) box[y - 4][x - 3] else 5
                assertEquals(want, g.display.screen.get(x, y), "fill=$noFill ($x, $y)")
            }
            assertEquals(0x0F, g.ds.u16(0x9AFA))
        }
    }

    /** `32a4` (bottom 0) runs BEFORE `32c0` (top 0x0F): on a 1-row box, top 0x0F wins over bottom 0. */
    @Test
    fun insetBoxTopOverwritesBottomOnSingleRow() {
        val g = gfx()
        g.insetBox(2, 5, 6, 5, 7)
        for (x in 2..6) assertEquals(0x0F, g.display.screen.get(x, 5), "x=$x")
        assertEquals(0x0F, g.ds.u16(0x9AFA))
    }

    // ------------------------------------------------------------------ 017f:979C -> 97B6 line

    /**
     * Verified against `ov4:B2FB` finish line `(0x78, 0x16)-(0x78, 0x1C)` and `ov4:D496` steering mark `(x, 0xB7)-(x, 0xBA)`:
     * both endpoints inclusive, no off-by-one ends.
     */
    @Test
    fun lineVerticalFinishLineAndSteeringMarkInclusive() {
        val g = gfx()
        g.ds.w16(0x9AFA, 0x0E)
        g.line(0x78, 0x16, 0x78, 0x1C)
        val expectedFinish = (0x16..0x1C).associate { (0x78 to it) to 0x0E }
        assertEquals(expectedFinish, inked(g.display.screen))
        assertEquals(0, g.display.screen.get(0x78, 0x15))
        assertEquals(0, g.display.screen.get(0x78, 0x1D))

        g.display.screen.clear(0)
        g.ds.w16(0x9AFA, 0x0F)
        g.line(0x40, 0xB7, 0x40, 0xBA)
        val expectedMark = (0xB7..0xBA).associate { (0x40 to it) to 0x0F }
        assertEquals(expectedMark, inked(g.display.screen))
        assertEquals(0, g.display.screen.get(0x40, 0xB6))
        assertEquals(0, g.display.screen.get(0x40, 0xBB))
    }

    /** Horizontal and vertical lines in both directions, plus single-point degenerate (`97ec..97f4 -> 9877`). */
    @Test
    fun lineHorizontalVerticalBothDirectionsAndSinglePoint() {
        val g = gfx()
        g.ds.w16(0x9AFA, 4)
        g.line(10, 4, 14, 4)
        assertEquals((10..14).associate { (it to 4) to 4 }, inked(g.display.screen))

        g.display.screen.clear(0)
        g.line(14, 4, 10, 4)
        assertEquals((10..14).associate { (it to 4) to 4 }, inked(g.display.screen))

        g.display.screen.clear(0)
        g.line(7, 12, 7, 8)
        assertEquals((8..12).associate { (7 to it) to 4 }, inked(g.display.screen))

        // Degenerate single point under XOR: must plot exactly once (twice would cancel to 0).
        g.display.screen.clear(0)
        g.ds.w16(0x9AFA, 0x4005)
        g.line(5, 5, 5, 5)
        assertEquals(mapOf((5 to 5) to 5), inked(g.display.screen))
    }

    /**
     * Exact Bresenham tie-breaking from `exe_code:97b6..9883`:
     * - `9819..981b`: `cmp absDx, absDy; jle 9849` (strictly `absDx > absDy` X-major; ties `absDx == absDy` and steeper Y-major).
     * - `9833..9835` / `9863..9865`: `or bx, bx; jns` (`err >= 0` steps minor axis immediately).
     * - Endpoints are NOT swapped, so reversing direction on an exact tie chooses the opposite midpoint pixel.
     */
    @Test
    fun lineDiagonalExactPixelsAllSlopesAndDirections() {
        fun pixelsOf(x1: Int, y1: Int, x2: Int, y2: Int): Set<Pair<Int, Int>> {
            val g = gfx()
            g.ds.w16(0x9AFA, 9)
            g.line(x1, y1, x2, y2)
            return inked(g.display.screen).keys
        }

        // X-major exact tie (|dx|=2 > |dy|=1, initial err = 2*1 - 2 = 0 >= 0 -> jns steps y on step 1):
        // Separates swapped endpoints and separates err >= 0 vs err > 0.
        assertEquals(setOf(0 to 0, 1 to 1, 2 to 1), pixelsOf(0, 0, 2, 1))
        assertEquals(setOf(2 to 1, 1 to 0, 0 to 0), pixelsOf(2, 1, 0, 0))
        assertEquals(setOf(0 to 2, 1 to 1, 2 to 1), pixelsOf(0, 2, 2, 1))
        assertEquals(setOf(2 to 0, 1 to 1, 0 to 1), pixelsOf(2, 0, 0, 1))

        // Y-major exact tie (|dx|=1 <= |dy|=2, initial err = 2*1 - 2 = 0 >= 0 -> jns steps x on step 1):
        assertEquals(setOf(0 to 0, 1 to 1, 1 to 2), pixelsOf(0, 0, 1, 2))
        assertEquals(setOf(1 to 2, 0 to 1, 0 to 0), pixelsOf(1, 2, 0, 0))
        assertEquals(setOf(2 to 0, 1 to 1, 1 to 2), pixelsOf(2, 0, 1, 2))
        assertEquals(setOf(0 to 2, 1 to 1, 1 to 0), pixelsOf(0, 2, 1, 0))

        // Non-tie shallow (|dx|=5 > |dy|=2, err = -1) and steep (|dx|=2 <= |dy|=5, err = -1):
        assertEquals(setOf(0 to 0, 1 to 0, 2 to 1, 3 to 1, 4 to 2, 5 to 2), pixelsOf(0, 0, 5, 2))
        assertEquals(setOf(5 to 2, 4 to 2, 3 to 1, 2 to 1, 1 to 0, 0 to 0), pixelsOf(5, 2, 0, 0))
        assertEquals(setOf(0 to 0, 0 to 1, 1 to 2, 1 to 3, 2 to 4, 2 to 5), pixelsOf(0, 0, 2, 5))
        assertEquals(setOf(2 to 5, 2 to 4, 1 to 3, 1 to 2, 0 to 1, 0 to 0), pixelsOf(2, 5, 0, 0))

        // 45-degree diagonals (|dx| == |dy| == 3) in all four directions:
        assertEquals(setOf(1 to 1, 2 to 2, 3 to 3, 4 to 4), pixelsOf(1, 1, 4, 4))
        assertEquals(setOf(4 to 4, 3 to 3, 2 to 2, 1 to 1), pixelsOf(4, 4, 1, 1))
        assertEquals(setOf(1 to 4, 2 to 3, 3 to 2, 4 to 1), pixelsOf(1, 4, 4, 1))
        assertEquals(setOf(4 to 1, 3 to 2, 2 to 3, 1 to 4), pixelsOf(4, 1, 1, 4))
    }

    /** `979C` calls `82DE` (`putPixel`): respects `clipRect()` and XOR high-byte `0x40`. */
    @Test
    fun lineRespectsClipRectAndXorMode() {
        val g = gfx()
        clip(g, 10, 10, 12, 12)
        g.ds.w16(0x9AFA, 7)
        g.line(8, 8, 14, 14)
        assertEquals(mapOf((10 to 10) to 7, (11 to 11) to 7, (12 to 12) to 7), inked(g.display.screen))

        // XOR mode 0x4005: 0x0F xor 0x05 == 0x0A; second draw restores 0x0F (proves no double-plotted pixel).
        val gx = gfx()
        gx.display.screen.clear(0x0F)
        gx.ds.w16(0x9AFA, 0x4005)
        gx.line(2, 2, 5, 4)
        val expectedLine = setOf(2 to 2, 3 to 3, 4 to 3, 5 to 4)
        for (y in 0..6) for (x in 0..6) {
            assertEquals(if ((x to y) in expectedLine) 0x0A else 0x0F, gx.display.screen.get(x, y), "($x,$y)")
        }
        gx.line(2, 2, 5, 4)
        for (y in 0..6) for (x in 0..6) {
            assertEquals(0x0F, gx.display.screen.get(x, y), "restore ($x,$y)")
        }
    }

    // ------------------------------------------------------------------ 017f:44E5 showTalents

    /**
     * `exe_code:44e5..450d`: sets `FILL_COLOUR = [PANEL_COLOUR]`, `TEXT_COLOUR = 0`, and draws `[bp+4]`
     * zero-extended (`sub dx, dx`) via `numberBox(m, amount, 0xD3, 0xA7, 0x37)`.
     */
    @Test
    fun showTalentsDrawsExplicitAmountWithoutMutatingTreasury() {
        fun bootMachine(treasury: Int): GameMachine {
            val d = SyntheticBoot.ds()
            d.bytes.copyInto(d.bytes, Gfx.FONT_DS, SyntheticBoot.FONT0_DS, SyntheticBoot.FONT0_DS + 10)
            d.w16(0x9B24, 0xFFFF)
            d.w16(0xC0DA, 0); d.w16(0xC0DC, 0); d.w16(0xC0DE, 319); d.w16(0xC0E0, 199)
            d.w16(PANEL_COLOUR, 0x0B)
            d.w16(TEXT_COLOUR, 0x0F)
            d.w16(FILL_COLOUR, 0x03)
            GameState(d).treasury = treasury
            return GameMachine(d, SyntheticBoot.assets())
        }

        // Explicit amount (45) != treasury (120), matching ov4:C54E / C8B4 passing DS:AABC = treasury - bet.
        val mExplicit = bootMachine(treasury = 120)
        showTalents(mExplicit, 45)
        assertEquals(120, GameState(mExplicit.ds).treasury)
        assertEquals(0x0B, mExplicit.ds.u16(FILL_COLOUR))
        assertEquals(0, mExplicit.ds.u16(TEXT_COLOUR))

        val mRef = bootMachine(treasury = 120)
        mRef.ds.w16(FILL_COLOUR, 0x0B)
        mRef.ds.w16(TEXT_COLOUR, 0)
        numberBox(mRef, 45, 0xD3, 0xA7, 0x37)
        assertContentEquals(mRef.display.screen.pixels, mExplicit.display.screen.pixels)

        // Default 1-arg call draws treasury (120) and differs from amount 45.
        val mDefault = bootMachine(treasury = 120)
        showTalents(mDefault)
        assertFalse(mDefault.display.screen.pixels.contentEquals(mExplicit.display.screen.pixels))

        val mDefaultRef = bootMachine(treasury = 120)
        mDefaultRef.ds.w16(FILL_COLOUR, 0x0B)
        mDefaultRef.ds.w16(TEXT_COLOUR, 0)
        numberBox(mDefaultRef, 120, 0xD3, 0xA7, 0x37)
        assertContentEquals(mDefaultRef.display.screen.pixels, mDefault.display.screen.pixels)

        // 44f7: `sub dx, dx` zero-extends 16-bit [bp+4], so 0xFFFF / -1 draws 65535.
        val mWrap = bootMachine(treasury = 10)
        showTalents(mWrap, -1)
        val mWrapRef = bootMachine(treasury = 10)
        mWrapRef.ds.w16(FILL_COLOUR, 0x0B)
        mWrapRef.ds.w16(TEXT_COLOUR, 0)
        numberBox(mWrapRef, 65535, 0xD3, 0xA7, 0x37)
        assertContentEquals(mWrapRef.display.screen.pixels, mWrap.display.screen.pixels)
    }

    // ------------------------------------------------------------------ PictureCache slot 3 & MRACE helpers

    private class DualSrc(
        private val mapBytes: ByteArray,
        private val mraceFiles: Map<String, ByteArray>,
    ) : StrategicAssets {
        var mapReads = 0
        val mraceRequests = mutableListOf<String>()
        override val mapCbm: ByteArray get() = mapBytes.also { mapReads++ }
        override val newGame: ByteArray get() = error("unused")
        override fun mrace(name: String): ByteArray {
            mraceRequests += name
            return mraceFiles.getValue(name)
        }
    }

    /**
     * `exe_code:13A8..13EE`: slot 3 loads `MRACE/RACEEST.CBM` with `88A7` `Q-GFX-01` last-pixel rule,
     * writes `0xFFFF` to `DS:026C`, and on VGA (`DS:9B26 != 4`) clears every other slot `k != 3` in `0..4`.
     */
    @Test
    fun pictureCacheSlot3LoadsRaceEstQ_GFX_01AndClearsOtherHandlesOnVga() {
        val t = IntArray(16) { 100 + it }
        val pal = PaletteTables(listOf(t))
        val ds = DsImage().apply {
            w16(0x9B26, 2) // VGA
            for (k in 0..4) w16(0x0254 + 8 * k, if (k == 3) 0 else 0x1111 + k)
        }
        val src = DualSrc(
            mapBytes = PictureCacheTest.cbm2x1(0x33),
            mraceFiles = mapOf("RACEEST.CBM" to PictureCacheTest.cbm2x1(0x8A)),
        )
        val cache = PictureCache(ds, pal, src)
        assertFailsWith<IllegalStateException> { cache.raceEst }

        cache.ensure(3)

        assertEquals(listOf("RACEEST.CBM"), src.mraceRequests)
        assertTrue(cache.loaded(3))
        assertEquals(0xFFFF, ds.u16(0x026C))
        for (k in listOf(0, 1, 2, 4)) {
            assertFalse(cache.loaded(k), "slot $k should be cleared on VGA")
            assertEquals(0, ds.u16(0x0254 + 8 * k), "DS handle for slot $k")
        }
        // Q-GFX-01: 0x8A -> hi=8 overwrites byte -> last = t[t[8] & 15].
        val p = cache.raceEst
        assertEquals(2, p.width)
        assertEquals(1, p.height)
        assertEquals(-1, p.key)
        assertFalse(p.usesPaletteTable)
        assertContentEquals(listOf(t[8], t[t[8] and 15]), p.pixels.map { it.toInt() and 0xFF })
    }

    /**
     * `exe_code:13CE..13EE` + `MapView.kt:29`: loading slot 3 clears slot 0's DS handle (`DS:0254 = 0`),
     * and returning to the map re-ensures slot 0 (`DS:0254 = 0xFFFF`, `DS:026C = 0`) using the cached Kotlin ref.
     */
    @Test
    fun pictureCacheReturnToMapAfterSlot3WorksAndKeepsCachedRefs() {
        val t = IntArray(16) { 100 + it }
        val pal = PaletteTables(listOf(t))
        val ds = DsImage().apply { w16(0x9B26, 2) }
        val src = DualSrc(
            mapBytes = PictureCacheTest.cbm2x1(0x42),
            mraceFiles = mapOf("RACEEST.CBM" to PictureCacheTest.cbm2x1(0x8A)),
        )
        val cache = PictureCache(ds, pal, src)

        cache.ensure(0)
        assertEquals(0xFFFF, ds.u16(0x0254))
        assertEquals(0, ds.u16(0x026C))
        assertEquals(1, src.mapReads)

        cache.ensure(3)
        assertEquals(0, ds.u16(0x0254))
        assertEquals(0xFFFF, ds.u16(0x026C))
        assertEquals(1, src.mraceRequests.size)
        // Slot 0 was evicted: reading it without ensure(0) must fail, not hand out the stale picture.
        assertFailsWith<IllegalStateException> { cache.map }

        // Returning to map: DS:0254 == 0 triggers ensure(0); cached mapPic reused (mapReads stays 1).
        cache.ensure(0)
        assertEquals(0xFFFF, ds.u16(0x0254))
        assertEquals(0, ds.u16(0x026C))
        assertEquals(1, src.mapReads)
        assertContentEquals(listOf(t[4], t[t[4] and 15]), cache.map.pixels.map { it.toInt() and 0xFF })
        assertFailsWith<IllegalStateException> { cache.raceEst }

        // Re-entering race: DS:026C == 0 triggers ensure(3); cached raceEstPic reused (mraceRequests stays 1).
        cache.ensure(3)
        assertEquals(0, ds.u16(0x0254))
        assertEquals(0xFFFF, ds.u16(0x026C))
        assertEquals(1, src.mraceRequests.size)
        assertContentEquals(listOf(t[8], t[t[8] and 15]), cache.raceEst.pixels.map { it.toInt() and 0xFF })
        assertFailsWith<IllegalStateException> { cache.map }
    }

    /** Full `redrawMap` after `ensure(3)` re-ensures slot 0 (`DS:0254 = 0xFFFF`, `DS:026C = 0`) and draws the map. */
    @Test
    fun redrawMapRecoversAfterSlot3ClearedSlot0Handle() {
        val ds = SyntheticMap.ds().apply {
            w16(0x9B26, 2)
            // Keep provinces unowned so SyntheticMap's default (0,0) flood seeds don't overwrite pixel (0,0).
            for (p in 0 until GameState.PROVINCE_COUNT) w8(GameState.PROVINCES + 32 * p + 0x19, 0)
        }
        val src = DualSrc(
            mapBytes = PictureCacheTest.cbm2x1(0x55),
            mraceFiles = mapOf("RACEEST.CBM" to PictureCacheTest.cbm2x1(0x99)),
        )
        val m = GameMachine(ds, SyntheticBoot.assets(), strategic = src)
        m.pictures.ensure(0)
        m.pictures.ensure(3)
        assertEquals(0, ds.u16(0x0254))
        assertEquals(0xFFFF, ds.u16(0x026C))
        val raceEstFirst = m.pictures.raceEst.pixels[0].toInt() and 0xFF

        var done = false
        m.start {
            redrawMap(m, 0)
            done = true
        }
        m.tick()
        assertTrue(done)
        assertEquals(0xFFFF, ds.u16(0x0254))
        assertEquals(0, ds.u16(0x026C))
        assertEquals(1, src.mapReads)
        assertEquals(m.pictures.map.pixels[0].toInt() and 0xFF, m.display.screen.get(0, 0))
        assertNotEquals(raceEstFirst, m.display.screen.get(0, 0))
    }

    /** `13B8..13C2` early return keeps existing handles untouched; `13CE..13D3` EGA (`DS:9B26 == 4`) does not clear other slots. */
    @Test
    fun pictureCacheEarlyReturnAndEgaPreserveOtherHandles() {
        val pal = PaletteTables(listOf(IntArray(16) { 100 + it }))
        val src = DualSrc(
            mapBytes = PictureCacheTest.cbm2x1(0x42),
            mraceFiles = mapOf("RACEEST.CBM" to PictureCacheTest.cbm2x1(0x8A)),
        )

        // Early return when slot 3 already has non-zero handle: does not overwrite slot 3 or clear slot 0.
        val dsEarly = DsImage().apply {
            w16(0x9B26, 2)
            w16(0x0254, 0x5678)
            w16(0x026C, 0x1234)
        }
        val cacheEarly = PictureCache(dsEarly, pal, src)
        cacheEarly.ensure(3)
        assertEquals(0x1234, dsEarly.u16(0x026C))
        assertEquals(0x5678, dsEarly.u16(0x0254))

        // EGA (DS:9B26 == 4): 13CE jumps past 13DA loop, so slot 0 handle is NOT cleared.
        val dsEga = DsImage().apply { w16(0x9B26, 4) }
        val cacheEga = PictureCache(dsEga, pal, src)
        cacheEga.ensure(0)
        cacheEga.ensure(3)
        assertEquals(0xFFFF, dsEga.u16(0x0254))
        assertEquals(0xFFFF, dsEga.u16(0x026C))

        // Unmodelled slots still reject cleanly.
        assertFailsWith<IllegalArgumentException> { cacheEga.ensure(1) }
        assertFailsWith<IllegalArgumentException> { cacheEga.ensure(2) }
        assertFailsWith<IllegalArgumentException> { cacheEga.ensure(4) }
    }

    @Test
    fun strategicAssetsMraceDefaultsAndBlockHelpers() {
        assertFailsWith<IllegalStateException> { StrategicAssets.Missing.mrace("RACEEST.CBM") }

        // Minimal packed blocks: u32le unpacked size + LZSS literal flag bytes (bit=1 -> literal).
        fun packLiterals(bytes: ByteArray): ByteArray = buildList<Byte> {
            add((bytes.size and 0xFF).toByte())
            add(((bytes.size shr 8) and 0xFF).toByte())
            add(((bytes.size shr 16) and 0xFF).toByte())
            add(((bytes.size shr 24) and 0xFF).toByte())
            var i = 0
            while (i < bytes.size) {
                val chunk = minOf(8, bytes.size - i)
                add(((1 shl chunk) - 1).toByte())
                for (k in 0 until chunk) add(bytes[i + k])
                i += chunk
            }
        }.toByteArray()

        // 1-sprite HDR (14 bytes: 2x1, hot 0,0, bpr 1, h 1, key 0, pal 0, datOff+2 = 2) + DAT (1 byte 0x35).
        val hdr = byteArrayOf(2, 0, 0, 0, 0, 0, 1, 1, 0, 0, 2, 0, 0, 0)
        val dat = byteArrayOf(0x35)
        val src = DualSrc(
            mapBytes = PictureCacheTest.CBM_2X1,
            mraceFiles = mapOf(
                "FOO.LZW" to packLiterals(byteArrayOf(0x41, 0x42)),
                "TESTHDR.LZW" to packLiterals(hdr),
                "TESTDAT.LZW" to packLiterals(dat),
            ),
        )
        assertContentEquals(byteArrayOf(0x41, 0x42), src.mraceBlock("FOO.LZW"))
        val sprites = src.mraceSprites("TEST")
        assertEquals(1, sprites.size)
        assertEquals(2, sprites[0].width)
        assertEquals(1, sprites[0].height)
        assertContentEquals(byteArrayOf(3, 5), sprites[0].pixels)
        assertEquals(listOf("FOO.LZW", "TESTHDR.LZW", "TESTDAT.LZW"), src.mraceRequests)
    }
}

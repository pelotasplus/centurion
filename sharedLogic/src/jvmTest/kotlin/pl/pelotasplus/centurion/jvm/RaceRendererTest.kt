package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.Display
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.picture.Picture
import pl.pelotasplus.centurion.race.DUST_CLIP_MASK
import pl.pelotasplus.centurion.race.DustDrawDot
import pl.pelotasplus.centurion.race.F_CDMG
import pl.pelotasplus.centurion.race.F_HORSE
import pl.pelotasplus.centurion.race.F_LAPS
import pl.pelotasplus.centurion.race.F_SPD
import pl.pelotasplus.centurion.race.GalleryAssets
import pl.pelotasplus.centurion.race.MedicsFrameSnapshot
import pl.pelotasplus.centurion.race.NODE_CHILD
import pl.pelotasplus.centurion.race.NODE_FRAME
import pl.pelotasplus.centurion.race.NODE_FRAMES
import pl.pelotasplus.centurion.race.NODE_NEXT
import pl.pelotasplus.centurion.race.NODE_VISIBLE
import pl.pelotasplus.centurion.race.RACE_COLORS
import pl.pelotasplus.centurion.race.RACE_FRAMES
import pl.pelotasplus.centurion.race.RACE_FULL_RECT
import pl.pelotasplus.centurion.race.RACE_LEAD
import pl.pelotasplus.centurion.race.RACE_PANEL_LETTERS
import pl.pelotasplus.centurion.race.RACE_TREES
import pl.pelotasplus.centurion.race.RACE_VIEW_RECT
import pl.pelotasplus.centurion.race.RaceAssets
import pl.pelotasplus.centurion.race.RaceRenderer
import pl.pelotasplus.centurion.race.RaceSim
import pl.pelotasplus.centurion.race.TrackFrameResult
import pl.pelotasplus.centurion.race.TrackTable
import pl.pelotasplus.centurion.race.TreeDrawSprite
import pl.pelotasplus.centurion.race.buildTrackTable
import pl.pelotasplus.centurion.race.setRaceAct
import pl.pelotasplus.centurion.race.setRaceCdmg
import pl.pelotasplus.centurion.race.setRaceHorse
import pl.pelotasplus.centurion.race.setRaceLap
import pl.pelotasplus.centurion.race.setRaceLat
import pl.pelotasplus.centurion.race.setRacePos
import pl.pelotasplus.centurion.race.setRaceSpd
import pl.pelotasplus.centurion.race.setRaceState
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.FILL_COLOUR
import pl.pelotasplus.centurion.strategic.PANEL_COLOUR
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.text.FontLoader
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertSame

/**
 * [RaceRenderer]: vectors worked out from the listing on made-up pictures, and frames of the game against DOS video
 * memory. Every draw call goes through [Scene.draws], which allows it to change nothing in DS but the bytes named there.
 */
class RaceRendererTest {
    // ------------------------------------------------------------------ made-up race

    private val tables = PaletteTables(List(33) { t -> IntArray(16) { (t * 16 + it) and 0xFF } })
    private fun raw(w: Int, h: Int, colour: Int) = Picture(w, h, 0, 0, -1, 0, ByteArray(w * h) { colour.toByte() }, usesPaletteTable = false)

    /** Two pixels: the key, then [n] by table 2. */
    private fun keyed(n: Int) = Picture(2, 1, 0, 0, key = 9, tableIndex = 2, pixels = byteArrayOf(9, n.toByte()), usesPaletteTable = true)

    /**
     * Changing the colour is part of drawing: `DS:9AFA`, a word (`ov4:B1A2`, `B2E8`, `B3FE`, `C5D2`, `D408`, `D4A2`, `D4F4`,
     * `DA3B`). The static screen also sets the text colour, `DS:9B69` (`C66E`).
     */
    private val colour = setOf(FILL_COLOUR, FILL_COLOUR + 1)

    private inner class Scene(val ds: DsImage, val gfx: Gfx, val assets: RaceAssets) {
        val screen get() = gfx.display.screen
        val back get() = gfx.display.back

        /** Runs [draw]; of all 64 KiB of DS only [scratch] may differ after it. */
        fun draws(scratch: Set<Int> = colour, draw: RaceRenderer.() -> Unit) {
            val before = ds.bytes.copyOf()
            RaceRenderer.draw()
            assertEquals(emptyList(), before.indices.filter { before[it] != ds.bytes[it] && it !in scratch }.map { "%04X".format(it) }, "DS")
        }

        fun clip(rect: Int) = ds.bytes.copyInto(ds.bytes, CLIP_RECT, rect, rect + 8)
        fun words(at: Int, vararg v: Int) = v.forEachIndexed { i, w -> ds.w16(at + 2 * i, w) }
    }

    /** Font 0's letters are 3 rows of colour, font 1's a single pixel; both 1 wide at the left. */
    private fun scene(): Scene {
        val ds = DsImage()
        val s = Scene(
            ds, Gfx(ds, Display(), tables),
            RaceAssets(
                raw(320, 61, 0x30), GalleryAssets(raw(1, 1, 0), raw(1, 1, 0), emptyList()),
                List(92) { raw(2, 2, 0x60 + it) }, List(4) { keyed(it + 1) }, List(30) { raw(3, 3, 0xC0 + it) },
            ),
        )
        s.words(RACE_VIEW_RECT, 0, 61, 319, 170)
        s.words(RACE_FULL_RECT, 0, 0, 319, 199)
        s.words(RACE_COLORS, 4, 10, 1, 15)
        for (k in 0..15) ds.w16(DUST_CLIP_MASK + 2 * k, 0xFFFF shl (15 - k))
        ds.w16(0x9B24, 0xFFFF); ds.w16(0x9B26, 2)
        ds.w16(PANEL_COLOUR, 0x1A)
        ds.w16(FILL_COLOUR, 0x77)
        "S\u0000H\u0000C\u0000".forEachIndexed { i, c -> ds.w8(RACE_PANEL_LETTERS + i, c.code) }
        for ((font, rows) in listOf(FontLoader.FONT0_DESCRIPTOR_DS to 3, FontLoader.FONT1_DESCRIPTOR_DS to 1)) {
            val at = 0x200 * rows
            s.words(font, at, at + 0x80, 0x1000 * rows)
            ds.w8(font + 6, rows); ds.w8(font + 8, 1)
            for (c in "SHC") { ds.w8(at + c.code - 32, 1); repeat(rows) { ds.w8(0x1000 * rows + (c.code - 32) * rows + it, 0x80) } }
        }
        s.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
        s.clip(RACE_FULL_RECT)
        return s
    }

    private fun inked(fb: Framebuffer): Map<Pair<Int, Int>, Int> =
        fb.pixels.indices.filter { fb.pixels[it] != 0.toByte() }.associate { (it % 320 to it / 320) to (fb.pixels[it].toInt() and 0xFF) }

    private fun Framebuffer.row(y: Int, xs: IntRange) = xs.map { get(it, y) }

    // ------------------------------------------------------------------ dust

    private fun dot(x: Int, y: Int, pattern: Int): Map<Pair<Int, Int>, Int> {
        val s = scene()
        s.clip(RACE_VIEW_RECT)
        s.draws(emptySet()) { drawDustDot(s.gfx, DustDrawDot(x, y, pattern)) }
        return inked(s.screen)
    }

    private fun dust(x: Int, vararg rows: Int) = rows.flatMap { listOf((x to it) to 0x52, (x + 1 to it) to 0x56) }.toMap()

    /** `ov4:DEC4`: bit 15 is the top row; a word 5652h for a set bit. */
    @Test
    fun dustIsAColumnOfTwoColours() {
        assertEquals(dust(50, 100, 102, 103, 115), dot(50, 100, 0xB001))
        assertEquals(dust(309, 100), dot(309, 100, 0x8000))
        assertEquals(emptyMap(), dot(50, 100, 0))
    }

    /** `ov4:DE75..DE85`. */
    @Test
    fun dustAboveTheViewShiftsUp() {
        assertEquals(dust(5, 61, 76), dot(5, 61, 0x8001))
        assertEquals(dust(5, 61, 75), dot(5, 60, 0xC001)) // bit 15 is gone
        assertEquals(dust(5, 61), dot(5, 46, 0xFFFF))
        assertEquals(emptyMap(), dot(5, 45, 0xFFFF))
        assertEquals(emptyMap(), dot(5, -300, 0xFFFF))
    }

    /** `ov4:DE88..DE9B`: the last row is drawn, but not by a dot that starts on it. */
    @Test
    fun dustBelowTheViewIsMasked() {
        assertEquals(dust(5, *(154..169).toList().toIntArray()), dot(5, 154, 0xFFFF))
        assertEquals(dust(5, *(155..170).toList().toIntArray()), dot(5, 155, 0xFFFF))
        assertEquals(dust(5, *(156..170).toList().toIntArray()), dot(5, 156, 0xFFFF))
        assertEquals(dust(5, 169, 170), dot(5, 169, 0xFFFF))
        assertEquals(emptyMap(), dot(5, 170, 0xFFFF))
        assertEquals(emptyMap(), dot(5, 180, 0xFFFF))
    }

    /** `ov4:DE8C` subtracts `dx`, still the dot's own row after the top has cut it: a low view is overrun by the cut. */
    @Test
    fun dustMeasuresTheBottomFromItsOwnRow() {
        val s = scene()
        s.words(CLIP_RECT, 0, 100, 319, 110)
        s.draws(emptySet()) { drawDustDot(s.gfx, DustDrawDot(5, 98, 0xFFFF)) }
        assertEquals(dust(5, *(100..112).toList().toIntArray()), inked(s.screen))
    }

    // ------------------------------------------------------------------ the frame

    private val track = TrackTable(
        IntArray(TrackTable.POINTS) { if (it == 7) -1 else 0x70 + it % 100 }, IntArray(TrackTable.POINTS) { if (it == 7) -1 else 0x18 + it % 8 },
    )

    private fun frame(finish: Boolean = false, medics: Int? = null, sprites: List<TreeDrawSprite> = emptyList(), dust: List<DustDrawDot> = emptyList()) =
        TrackFrameResult(dust, finish, sprites, medics)

    /** `ov4:B1A2..B3D6`: only the view and the monuments reach the screen. */
    @Test
    fun trackFrameShowsTheViewAndTheMonuments() {
        val s = scene()
        s.screen.clear(0x21); s.back.clear(0x22)
        s.draws { drawTrackFrame(s.gfx, s.assets, track, frame()) }
        for (y in 0..199) for (x in 0..319) {
            val view = y in 61..170
            val monuments = y in 0x16..0x27 && x in 0x68..0x113
            assertEquals(if (view) 0x11 else 0x22, s.back.get(x, y), "back $x,$y")
            assertEquals(if (view) 0x11 else if (monuments) 0x22 else 0x21, s.screen.get(x, y), "screen $x,$y")
        }
        assertSame(s.screen, s.gfx.display.target)
    }

    /** Dust first, then the sprites in the order given, all cut at the view's edges. */
    @Test
    fun trackFrameDrawsDustUnderSpritesInOrder() {
        val s = scene()
        val sprites = listOf(TreeDrawSprite(1, 50, 100), TreeDrawSprite(5, 51, 100), TreeDrawSprite(3, 51, 101), TreeDrawSprite(7, 10, 60), TreeDrawSprite(8, 20, 170))
        s.draws { drawTrackFrame(s.gfx, s.assets, track, frame(sprites = sprites, dust = listOf(DustDrawDot(50, 100, 0xE000)))) }
        assertEquals(listOf(0x61, 0x65, 0x65), s.screen.row(100, 50..52))
        assertEquals(listOf(0x61, 0x63, 0x63), s.screen.row(101, 50..52))
        assertEquals(listOf(0x52, 0x63, 0x63), s.screen.row(102, 50..52))
        assertEquals(listOf(0, 0x67), listOf(s.screen.get(10, 60), s.screen.get(10, 61)))
        assertEquals(listOf(0x68, 0), listOf(s.screen.get(20, 170), s.screen.get(20, 171)))
        assertEquals(listOf(0, 0), listOf(s.back.get(10, 60), s.back.get(20, 171)))
    }

    /** `ov4:B2E8..B2FB`: into the back buffer, so it stays for every later frame. */
    @Test
    fun finishLineIsDrawnOnceAndStays() {
        val s = scene()
        fun line() = (0x15..0x1D).map { s.screen.get(0x78, it) }
        s.draws { drawTrackFrame(s.gfx, s.assets, track, frame()) }
        assertEquals(List(9) { 0 }, line())
        s.draws { drawTrackFrame(s.gfx, s.assets, track, frame(finish = true)) }
        assertEquals(listOf(0) + List(7) { 0x0F } + 0, line())
        assertEquals(listOf(0, 0), listOf(s.screen.get(0x77, 0x18), s.screen.get(0x79, 0x18)))
        s.draws { drawTrackFrame(s.gfx, s.assets, track, frame()) }
        assertEquals(listOf(0) + List(7) { 0x0F } + 0, line())
    }

    /** `ov4:B3EB..B421`: on the screen only, so the next frame's copy takes them off again. */
    @Test
    fun mapDotsAreTheRunningChariots() {
        val s = scene()
        val at = listOf(0, 9, 18, 27)
        fun dots() = at.map { s.screen.get(track.xs[it], track.ys[it]) }
        for (i in 0..3) { s.ds.setRaceAct(i, 0xFFFF); s.ds.setRacePos(i, at[i]) }
        s.draws { drawTrackFrame(s.gfx, s.assets, track, frame()) }
        assertEquals(listOf(4, 10, 1, 15), dots())
        assertEquals(List(4) { 0 }, at.map { s.back.get(track.xs[it], track.ys[it]) })
        s.ds.setRaceAct(0, 0); s.ds.setRaceLap(1, 3); s.ds.setRaceLap(2, 4); s.ds.setRacePos(3, 7)
        s.draws { drawTrackFrame(s.gfx, s.assets, track, frame()) }
        assertEquals(listOf(0, 0, 1, 0), dots()) // out, finished, past the last lap, behind the monuments
    }

    // ------------------------------------------------------------------ the panel

    private fun panel(drawAll: Boolean = true, set: DsImage.() -> Unit): Scene = scene().also { s ->
        s.ds.set()
        s.draws { drawPanel(s.gfx, s.assets, drawAll) }
    }

    private fun Scene.bar(y: Int, xs: IntRange, mark: Int? = null): Map<Int, IntRange> =
        xs.groupBy { screen.get(it, y) }.filterKeys { it != mark }.mapValues { (_, v) -> v.min()..v.max() }

    /** `ov4:D400..D44B`: `6Eh * SPD / 82h`; the 7 covers the last column of the 2. */
    @Test
    fun speedBar() {
        fun speed(spd: Int) = panel { setRaceSpd(3, spd); setRaceLat(3, -64) } // the mark at x 47
        for ((spd, end) in listOf(0x64 to 98, 0x82 to 124, 0x81 to 123)) {
            val s = speed(spd)
            for (y in 0xB7..0xBA) assertEquals(mapOf(2 to 14..end - 1, 7 to end..124), s.bar(y, 14..124, mark = 4), "$spd row $y")
            assertEquals(listOf(0, 0, 0, 0), listOf(s.screen.get(13, 0xB8), s.screen.get(125, 0xB8), s.screen.get(20, 0xB6), s.screen.get(20, 0xBB)))
        }
        assertEquals(mapOf(7 to 14..124), speed(0).bar(0xB8, 14..124, mark = 4))
        // Unsigned, and past the end 7E74 turns the corners round: 14 + 215 = 229.
        assertEquals(mapOf(2 to 14..123, 7 to 124..229), speed(0xFF).bar(0xB8, 14..240, mark = 4) - 0)
    }

    /** `ov4:D453..D496`: `((LAT / 16, at most 15) + 15) * 4`, a byte, `* 6Eh / 82h + 0Dh`. */
    @Test
    fun steeringMark() {
        val marks = listOf(0 to 63, 15 to 63, 16 to 67, 0x46 to 77, 240 to 114, 0x118 to 114, -15 to 63, -16 to 60, -240 to 13, -256 to 226)
        for ((lat, x) in marks) {
            val s = panel { setRaceLat(3, lat) }
            for (y in 0xB7..0xBA) assertEquals(listOf(x), (0..319).filter { s.screen.get(it, y) == 4 }, "$lat row $y")
            assertEquals(listOf(0, 0), listOf(s.screen.get(x, 0xB6), s.screen.get(x, 0xBB)), "$lat")
        }
    }

    /** `ov4:D49A`, `D4EC`: signed, over 60 and 20. */
    @Test
    fun conditionBars() {
        for ((horse, end) in listOf(40 to 272, 59 to 307, 60 to 309, 1 to 200)) {
            val s = panel { setRaceHorse(3, horse) }
            for (y in 0xB3..0xB5) assertEquals(mapOf(4 to 199..end - 1, 7 to end..309), s.bar(y, 199..309), "$horse row $y")
            assertEquals(listOf(0, 0, 0, 0), listOf(s.screen.get(198, 0xB4), s.screen.get(310, 0xB4), s.screen.get(300, 0xB2), s.screen.get(300, 0xB6)))
        }
        for ((chariot, end) in listOf(20 to 309, 7 to 237, 1 to 204)) {
            val s = panel { setRaceCdmg(3, chariot) }
            for (y in 0xBC..0xBE) assertEquals(mapOf(1 to 199..end - 1, 7 to end..309), s.bar(y, 199..309), "$chariot row $y")
            assertEquals(listOf(0, 0), listOf(s.screen.get(300, 0xBB), s.screen.get(300, 0xBF)))
        }
        val s = panel { setRaceHorse(3, 0xFF); setRaceCdmg(3, 0x80) }
        assertEquals(mapOf(7 to 199..309), s.bar(0xB4, 199..309))
        assertEquals(mapOf(7 to 199..309), s.bar(0xBD, 199..309))
        assertEquals(listOf(0, 0), listOf(s.screen.get(198, 0xB4), s.screen.get(198, 0xBD)), "a negative bar runs out to the left")
    }

    /** `ov4:D392`: signed; the key colour keeps what stands there. */
    @Test
    fun lapCounter() {
        for ((lead, colour) in listOf(0xFF to 0x21, 0 to 0x21, 1 to 0x22, 3 to 0x24)) {
            val s = scene()
            s.screen.clear(0x55)
            s.ds.w8(RACE_LEAD, lead)
            s.draws { drawPanel(s.gfx, s.assets, drawAll = true) }
            assertEquals(listOf(0x55, colour, 0x55), s.screen.row(0xB9, 0x86..0x88), "$lead")
        }
        // An opponent on lap 4 (Q-RACE-04): there is no such picture, and the original draws heap bytes. Nothing here.
        assertEquals(listOf(0, 0), panel { w8(RACE_LEAD, 4) }.screen.row(0xB9, 0x86..0x87))
    }

    /** `ov4:D3C2`: the speed always, the rest by flag; drawn from the prep (`C6B0..C6B9`), all. */
    @Test
    fun panelPartsFollowTheirFlags() {
        fun parts(drawAll: Boolean, state: Int, vararg flags: Int): String {
            val s = panel(drawAll) { setRaceState(3, state); for (f in flags) w16(f, 0xFFFF) }
            val seen = mapOf("speed" to s.screen.get(120, 0xB8), "horses" to s.screen.get(300, 0xB4), "chariot" to s.screen.get(300, 0xBD), "laps" to s.screen.get(0x87, 0xB9))
            return seen.filterValues { it != 0 }.keys.joinToString(" ")
        }
        assertEquals("speed", parts(false, 0))
        assertEquals("speed", parts(false, 0, F_SPD))
        assertEquals("speed horses", parts(false, 0, F_HORSE))
        assertEquals("speed chariot", parts(false, 0, F_CDMG))
        assertEquals("speed laps", parts(false, 0, F_LAPS))
        assertEquals("speed horses chariot laps", parts(true, 0))
        assertEquals("speed horses chariot laps", parts(true, 11))
        // The player is on the ground.
        assertEquals("laps", parts(false, 5, F_SPD, F_HORSE, F_CDMG, F_LAPS))
        assertEquals("", parts(false, 5, F_SPD, F_HORSE, F_CDMG))
        assertEquals("laps", parts(true, 5))
    }

    // ------------------------------------------------------------------ the static screen

    /** `ov4:C5C4..C6C8`, on made-up pictures; [raceFramesMatchVideoMemory] has the real ones. */
    @Test
    fun staticScreen() {
        val s = scene()
        s.back.clear(0x22)
        s.draws(colour + setOf(TEXT_COLOUR, TEXT_COLOUR + 1)) { drawStaticRaceScreen(s.gfx, s.assets) } // C66E writes a word
        val fb = s.screen
        assertEquals(listOf(0x30, 0x11, 0x11), listOf(fb.get(0, 60), fb.get(0, 61), fb.get(319, 199)))
        // 017f:3134 in 0, its frame, and the frames of the three boxes with DS:6346 inside.
        assertEquals(listOf(0x11, 0x0F, 0x0F, 0), listOf(170, 171, 172, 173).map { fb.get(160, it) })
        assertEquals(listOf(0x11, 0x0F, 0x0F, 0x11), listOf(0, 1, 318, 319).map { fb.get(it, 171) })
        assertEquals(listOf(0, 0x11), listOf(fb.get(160, 198), fb.get(160, 199)))
        for ((x1, y1, x2, y2) in listOf(listOf(0x0B, 0xB4, 0x7F, 0xBD), listOf(0xC4, 0xB0, 0x138, 0xB8), listOf(0xC4, 0xB9, 0x138, 0xC1))) {
            assertEquals(listOf(0, 0x0F, 0x0F, 0x1A), listOf(fb.get(x1 - 1, y1 + 2), fb.get(x1, y1), fb.get(x2, y1), fb.get(x1 + 2, y1 + 2)))
            assertEquals(listOf(0, 0, 0x1A), listOf(fb.get(x1, y2), fb.get(x2, y2), fb.get(x2 - 2, y2 - 2)))
        }
        // The letters are font 1's single pixel, not font 0's three.
        for ((x, y) in listOf(7 to 0xB5, 0xBF to 0xB1, 0xBF to 0xBA)) assertEquals(listOf(0, 0x0F, 0, 0), (-1..2).map { fb.get(x, y + it) }, "$x,$y")
        // All four parts of the panel, though no flag is set.
        assertEquals(listOf(7, 7, 7, 0x21), listOf(fb.get(120, 0xB8), fb.get(300, 0xB4), fb.get(300, 0xBD), fb.get(0x87, 0xB9)))
        assertEquals(fb.pixels.toList(), s.back.pixels.toList())
        assertEquals(0x0F, s.ds.u16(TEXT_COLOUR))
    }

    // ------------------------------------------------------------------ the medics

    /** `ov4:DA2E`, `D82C..D86A`, `D987..D9EF`: into the back buffer, shown 7 ticks later. */
    @Test
    fun medicsFrameIsDrawnBehindAndShownLater() {
        val s = scene()
        s.clip(RACE_VIEW_RECT) // as RaceSim.medicsInit leaves it
        s.back.clear(0x22); s.screen.clear(0x21)
        val snap = MedicsFrameSnapshot(
            1, listOf(DustDrawDot(80, 100, 0xF000)), listOf(TreeDrawSprite(4, 81, 100)), listOf(Triple(29, 82, 100), Triple(1, 83, 101), Triple(2, 200, 169), Triple(3, 100, 59)),
        )
        s.draws { drawMedicsFrame(s.gfx, s.assets, snap) }
        assertEquals(setOf<Byte>(0x21), s.screen.pixels.toSet())
        assertEquals(listOf(0x52, 0x64, 0xDD, 0xDD, 0xDD, 0x11), s.back.row(100, 80..85))
        assertEquals(listOf(0x52, 0x64, 0xDD, 0xC1, 0xC1, 0xC1), s.back.row(101, 80..85))
        assertEquals(listOf(0xC2, 0xC2, 0x22), (169..171).map { s.back.get(200, it) })
        assertEquals(listOf(0x22, 0xC3, 0x11), (60..62).map { s.back.get(100, it) })
        s.draws(emptySet()) { presentView(s.gfx) }
        assertSame(s.screen, s.gfx.display.target)
        for (y in 0..199) assertEquals(if (y in 61..170) s.back.row(y, 0..319) else List(320) { 0x21 }, s.screen.row(y, 0..319), "row $y")
    }

    /**
     * `ov4:B78A` returns into the frame that called it, which ends as any other (`B39B..B3D6`): the back buffer, with the
     * medics' last frame, goes to the screen.
     */
    @Test
    fun theFrameOfTheMedicsEndsWithTheirLastPicture() {
        val s = scene()
        val drawn = frame(finish = true, medics = 0, sprites = listOf(TreeDrawSprite(1, 50, 100)))
        assertFailsWith<IllegalArgumentException> { RaceRenderer.drawTrackFrame(s.gfx, s.assets, track, drawn) }
        s.draws { drawTrackBack(s.gfx, s.assets, drawn) }
        assertEquals(setOf<Byte>(0), s.screen.pixels.toSet())
        assertEquals(0x61, s.back.get(50, 100))
        s.clip(RACE_VIEW_RECT)
        s.draws { drawMedicsFrame(s.gfx, s.assets, MedicsFrameSnapshot(3, emptyList(), emptyList(), listOf(Triple(29, 82, 100)))) }
        s.clip(RACE_FULL_RECT) // RaceSim.medicsEnd
        s.draws { presentTrack(s.gfx, track) }
        assertEquals(listOf(0x11, 0xDD, 0x0F), listOf(s.screen.get(50, 100), s.screen.get(82, 100), s.screen.get(0x78, 0x18)))
    }

    // ------------------------------------------------------------------ DOS video memory

    private fun ready(): LoadResult.Ready? {
        val dir = TestData.dataDirOrSkip() ?: return null
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    }

    private fun vga(path: String): ByteArray? =
        TestData.reDirOrSkip()?.let { File(it, "captures/$path").readBytes() }?.also { assertEquals(64000, it.size, path) }

    /** A race on [ds] with the game's pictures, loaded on a copy: loading resets the sprite trees. */
    private fun real(ready: LoadResult.Ready, ds: DsImage): Pair<Scene, RaceSim> {
        val loader = GameMachine(DsImage(ds.bytes.copyOf()), GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        val assets = RaceAssets.load(loader)
        val m = GameMachine(ds, GameAssets.boot(ready))
        return Scene(ds, m.gfx, assets) to RaceSim(ds, m.rng, m.mouse, m.keyboard)
    }

    private fun different(got: Framebuffer, want: ByteArray, rows: IntRange = 0..199): List<Pair<Int, Int>> =
        rows.flatMap { y -> (0..319).filter { got.pixels[y * 320 + it] != want[y * 320 + it] }.map { it to y } }

    /**
     * The video memory at `ov4:D144`, after the panel. The state is from `B1D1` of the same frame, so [RaceSim.stepTrack]
     * makes the frame that is drawn. What stood before it is drawn first: the static screen, the bars and laps of the
     * frames before, and the finish line.
     */
    @Test
    fun raceFramesMatchVideoMemory() {
        for (name in listOf("slice16/panels/race", "slice17/panels/race-wreck", "slice17/panels/race-finish")) {
            val before = capture("$name-before.bin") ?: return
            val after = capture(if (name.endsWith("race")) "$name-after.bin" else "$name.bin") ?: return
            val want = vga("$name-vga.bin") ?: return
            val ready = ready() ?: return
            val (s, sim) = real(ready, before)
            val ds = s.ds
            val now = ds.bytes.copyOf()

            // The player still up, so that the bars are drawn; on the ground they stay as they were.
            ds.setRaceState(3, 0)
            val lead = ds.s8(RACE_LEAD)
            ds.w8(RACE_LEAD, 0xFF)
            s.draws(colour + setOf(TEXT_COLOUR, TEXT_COLOUR + 1)) { drawStaticRaceScreen(s.gfx, s.assets) }
            for (lap in 0..lead) {
                ds.w8(RACE_LEAD, lap)
                s.draws { drawPanel(s.gfx, s.assets, drawAll = true) }
            }
            now.copyInto(ds.bytes)
            if (lead >= 2) s.draws { drawTrackBack(s.gfx, s.assets, TrackFrameResult(emptyList(), true, emptyList())) }

            val track = buildTrackTable(DsImage(now.copyOf()))
            ds.w16(RACE_FRAMES, ds.u16(RACE_FRAMES) - 1) // B19E has counted it
            val drawn = sim.stepTrack()
            sim.stepHorseRegen()
            s.draws { drawTrackFrame(s.gfx, s.assets, track, drawn) }
            s.draws { drawPanel(s.gfx, s.assets, drawAll = false) }
            sim.updatePanelStackWord()
            assertEquals(emptyList(), different(s.screen, want), name)
            println("$name: 64,000/64,000 indices equal")
            assertEquals(emptyList(), ds.differences(after, (0xAA70..0xAAC6) + (0x8000..0x88FF) + (0xC2BE..0xC2FF) + (0xC30A..0xC350)), "$name: state")
        }
    }

    /** The view at `ov4:D947`, `D89A` and `D9F2`; [frames] of the scene lead to it, all after the state was saved but the trees. */
    @Test
    fun medicsFramesMatchVideoMemory() {
        for ((name, phase, step) in listOf(Triple("slice18/panels/race-runin", 1, 4), Triple("slice17/panels/medics", 2, 0), Triple("slice17/panels/medics22", 2, 0x16), Triple("slice18/panels/race-leave", 3, 3))) {
            val ds = capture("$name.bin") ?: return
            val want = vga("$name-vga.bin") ?: return
            val ready = ready() ?: return
            val (s, sim) = real(ready, ds)
            val saved = ds.bytes.copyOf()
            if (phase == 1) ds.rewindTree(ds.u16(RACE_TREES + 6), step + 1)
            val state = sim.medicsInit(0)
            // In phase 3 steps count from 1 (D97F).
            var n = if (phase == 3) 1 else 0
            while (true) {
                val at = state.phase
                val snap = sim.stepMedicsFrame(state)
                if (at < phase) continue
                if (n++ < step) continue
                s.draws { drawMedicsFrame(s.gfx, s.assets, snap) }
                break
            }
            s.draws(emptySet()) { presentView(s.gfx) }
            assertEquals(emptyList(), different(s.screen, want, 61..170), name)
            println("$name: 35,200/35,200 view indices equal")
            if (phase == 1) assertEquals(emptyList(), ds.differences(DsImage(saved), 0x8000..0x83FF), "$name: trees")
        }
    }

    /** Takes back [steps] of the visible nodes; each step is a frame (`ov4:BD64..BD7E`). */
    private fun DsImage.rewindTree(first: Int, steps: Int) {
        var p = first
        while (p != 0) {
            if (u16(p + NODE_VISIBLE) != 0) {
                w8(p + NODE_FRAME, (u8(p + NODE_FRAME) - steps).mod(u8(p + NODE_FRAMES)))
                rewindTree(u16(p + NODE_CHILD), steps)
            }
            p = u16(p + NODE_NEXT)
        }
    }
}

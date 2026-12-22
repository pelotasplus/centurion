package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.race.NODE_CHILD
import pl.pelotasplus.centurion.race.NODE_FRAME
import pl.pelotasplus.centurion.race.NODE_FRAMES
import pl.pelotasplus.centurion.race.NODE_NEXT
import pl.pelotasplus.centurion.race.NODE_VISIBLE
import pl.pelotasplus.centurion.race.RACE_FRAMES
import pl.pelotasplus.centurion.race.RACE_LEAD
import pl.pelotasplus.centurion.race.RACE_TREES
import pl.pelotasplus.centurion.race.RaceAssets
import pl.pelotasplus.centurion.race.RaceSim
import pl.pelotasplus.centurion.race.TrackFrameResult
import pl.pelotasplus.centurion.race.buildTrackTable
import pl.pelotasplus.centurion.race.drawGalleryFrame
import pl.pelotasplus.centurion.race.racePrep
import pl.pelotasplus.centurion.race.raceType
import pl.pelotasplus.centurion.race.runGallery
import pl.pelotasplus.centurion.race.runParade
import pl.pelotasplus.centurion.race.setRaceState
import pl.pelotasplus.centurion.render.Framebuffer
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.TEXT_COLOUR
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The 16 race and parade goldens, and the 13 dumps of video memory behind them, against pictures drawn by the port.
 * Provenance is in `golden/README.md`; `RaceGoldenProvenanceTest` checks the files themselves.
 *
 * All 320x200 pixels are compared, but for the medics: only the race view, rows 61..170. The frames before drew the
 * dashboard around it, and the captures do not hold their state.
 *
 * Unlike the goldens, these have no 320x200 capture yet (owner captures C-46..C-51 in `golden/README.md`):
 * - C-46: the prepare, bet and skulduggery screens and their boxes. Most are compared with 320x240 shots scaled back, in
 *   `RacePrepParityTest`; the gods' box, "all bribed", "not enough talents" and the exit question with nothing.
 * - C-47: the five result boxes. Scaled shots too, in `RaceReplayTest`.
 * - C-48: the medics' ending 1. No picture at all.
 * - C-49: a race steered by mouse. No recording; `RaceEndToEndTest` drives one.
 * - C-50: contacts that spill into `DS:C350`, and a tie in the results. No recording.
 * - C-51: the race's menus without a mouse, and the victory parade cut in its first part. No 320x200 picture.
 */
class RaceGoldenTest {
    private enum class Group { PREP, TRACK, GALLERY, MEDICS }

    /** `golden/[name].png` and, unless it is a raw shot, `captures/[dump]-vga.bin`. */
    private class Golden(val group: Group, val name: String, val dump: String? = null)

    private val goldens = listOf(
        Golden(Group.PREP, "race-cards"),
        Golden(Group.PREP, "race-card-player"),
        Golden(Group.PREP, "race-anyway"),
        Golden(Group.TRACK, "race-frame", "slice16/panels/race"),
        Golden(Group.TRACK, "race-wreck", "slice17/panels/race-wreck"),
        Golden(Group.TRACK, "race-finish", "slice17/panels/race-finish"),
        Golden(Group.GALLERY, "race-gallery", "slice17/panels/gallery"),
        Golden(Group.GALLERY, "race-gallery-gallop", "slice18/panels/race-gallop"),
        Golden(Group.GALLERY, "race-parade-1", "slice17/panels/race3-parade1"),
        Golden(Group.GALLERY, "race-parade-2", "slice17/panels/race3-parade2"),
        Golden(Group.GALLERY, "victory-parade-1", "slice18/panels/victory-parade1"),
        Golden(Group.GALLERY, "victory-parade-2", "slice18/panels/victory-parade2"),
        Golden(Group.MEDICS, "race-medics-runin", "slice18/panels/race-runin"),
        Golden(Group.MEDICS, "race-medics", "slice17/panels/medics"),
        Golden(Group.MEDICS, "race-medics-22", "slice17/panels/medics22"),
        Golden(Group.MEDICS, "race-medics-leave", "slice18/panels/race-leave"),
    )

    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    /** The tests below go through a [Group] each, so with this none of the files is left out. */
    @Test
    fun everyRaceGoldenIsListed() {
        val files = assertNotNull(goldenDir.list()).filter { it.startsWith("race-") || it.startsWith("victory-parade-") }
        assertEquals(files.sorted(), goldens.map { "${it.name}.png" }.sorted())
        assertEquals(listOf(16, 13), listOf(goldens.size, goldens.mapNotNull { it.dump }.distinct().size))
        assertEquals(listOf(3, 3, 6, 4), Group.entries.map { g -> goldens.count { it.group == g } })
    }

    /** Runs [compare] on every golden of [group]; skipped without the data or the RE repo. */
    private fun each(group: Group, compare: (Golden, LoadResult.Ready) -> Unit) {
        val ready = readyOrSkip() ?: return
        TestData.reDirOrSkip() ?: return
        goldens.filter { it.group == group }.forEach { compare(it, ready) }
    }

    private fun captured(path: String) = assertNotNull(capture("$path.bin"))

    /** [drawn] equals the dump, index by index, and the golden, colour by colour, in [rows]; the two equal each other in full. */
    private fun Golden.check(drawn: Framebuffer, m: GameMachine, rows: IntRange = 0..199) {
        val dump = assertNotNull(vgaDump(assertNotNull(dump)))
        val different = rows.flatMap { y -> (0..319).filter { drawn.pixels[y * 320 + it] != dump[y * 320 + it] }.map { it to y } }
        assertEquals(emptyList(), different.take(20), "$name: ${different.size} indices differ")
        println("$name: %,d indices equal".format(320 * rows.count()))
        m.display.dac.loadCmap(m.assets.cmap)
        val whole = Framebuffer().also { dump.copyInto(it.pixels) }
        assertNull(compareGolden(whole.toArgb(m.display.dac.toPalette()), File(goldenDir, "$name.png").path), "$name: dump")
        if (rows == 0..199) m.checkGolden(name, drawn) else m.checkGoldenRect(name, 0, rows.first, 319, rows.last, drawn)
    }

    // ------------------------------------------------------------------ the preparation

    /** The live [racePrep] on the DS of the shot, by keys only. */
    @Test
    fun raceCardsAndPlayerCardAndRaceAnywayMatchRawPngs() = each(Group.PREP) { g, ready ->
        fun start(ds: DsImage, treasury: Int = GameState(ds).treasury): GameMachine {
            val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
            m.context = InputContext.StrategicMap
            m.mouse.hostMove(ds.s16(MouseDriver.POS_X), ds.s16(MouseDriver.POS_Y))
            GameState(ds).treasury = treasury
            m.display.dac.loadCmap(m.assets.cmap)
            m.cursor.setSprite(m.assets.init[0], 0)
            m.start {
                m.cursor.push(false) // the dump has it shown
                val a = RaceAssets.load(m)
                racePrep(m, a, a.gallery) {}
            }
            m.moveTo(ds.s16(0x680), ds.s16(0x682))
            return m
        }
        val m = when (g.name) {
            "race-cards" -> start(captured("slice17/panels/race-cards"))
            // With the box that waits for a click.
            "race-card-player" -> start(captured("slice17/panels/race-cards")).apply {
                char('m')
                val shown = captured("slice17/panels/race-card-player")
                assertEquals(listOf(shown.raceType(3), GameState(shown).treasury), listOf(ds.raceType(3), GameState(ds).treasury))
            }
            "race-anyway" -> {
                val ds = captured("slice16/panels/race-anyway")
                val type = ds.raceType(3)
                start(ds, GameState(ds).treasury + listOf(5, 10, 20)[type]).apply { char("lmh"[type]); char('x'); char('r') }
            }
            else -> error(g.name)
        }
        m.checkGolden(g.name)
    }

    // ------------------------------------------------------------------ the track

    /** A race on [ds] with the game's pictures, loaded on a copy: loading resets the sprite trees. */
    private fun track(ready: LoadResult.Ready, ds: DsImage): Triple<GameMachine, RaceCanvas, RaceSim> {
        val loader = GameMachine(DsImage(ds.bytes.copyOf()), GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        val assets = RaceAssets.load(loader)
        val m = GameMachine(ds, GameAssets.boot(ready))
        return Triple(m, RaceCanvas(ds, m.gfx, assets), RaceSim(ds, m.rng, m.mouse, m.keyboard))
    }

    /**
     * The video memory at `ov4:D144`, after the panel. The state is from `B1D1` of the same frame, so [RaceSim.stepTrack]
     * makes the frame that is drawn. What stood before it is drawn first: the static screen, the bars and laps of the
     * frames before, and the finish line.
     */
    @Test
    fun raceFramesMatchPngsAndVgaIndexDumps() = each(Group.TRACK) { g, ready ->
        val path = assertNotNull(g.dump)
        val after = captured(if (g.name == "race-frame") "$path-after" else path)
        val (m, s, sim) = track(ready, captured("$path-before"))
        val ds = s.ds
        val now = ds.bytes.copyOf()

        // The player still up, so that the bars are drawn; on the ground they stay as they were.
        ds.setRaceState(3, 0)
        val lead = ds.s8(RACE_LEAD)
        ds.w8(RACE_LEAD, 0xFF)
        s.draws(RACE_DRAW_COLOUR + setOf(TEXT_COLOUR, TEXT_COLOUR + 1)) { drawStaticRaceScreen(s.gfx, s.assets) }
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
        g.check(s.screen, m)
        assertEquals(emptyList(), ds.differences(after, (0xAA70..0xAAC6) + (0x8000..0x88FF) + (0xC2BE..0xC2FF) + (0xC30A..0xC350)), "${g.name}: state")
    }

    // ------------------------------------------------------------------ the medics

    /** The view at `ov4:D947`, `D89A` and `D9F2`; the state was saved after the scene's frames, but for the trees. */
    @Test
    fun medicsPhasesMatchPngsAndVgaViewIndices() = each(Group.MEDICS) { g, ready ->
        val (phase, step) = when (g.name) {
            "race-medics-runin" -> 1 to 4
            "race-medics" -> 2 to 0
            "race-medics-22" -> 2 to 0x16
            "race-medics-leave" -> 3 to 3
            else -> error(g.name)
        }
        val (m, s, sim) = track(ready, captured(assertNotNull(g.dump)))
        val ds = s.ds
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
        g.check(s.screen, m, rows = 61..170)
        if (phase == 1) assertEquals(emptyList(), ds.differences(DsImage(saved), 0x8000..0x83FF), "${g.name}: trees")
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

    // ------------------------------------------------------------------ the gallery and the parades

    @Test
    fun galleryAndParadeFramesMatchPngsAndVgaIndexDumps() = each(Group.GALLERY) { g, ready ->
        val d = captured(assertNotNull(g.dump))
        when (g.name) {
            "race-gallery" -> g.pawing(ready, d)
            "race-gallery-gallop" -> g.gallop(ready, d)
            // Phase 1 stops at ov4:C0F1, phase 2 at ov4:C1B1.
            "race-parade-1" -> g.parade(ready, d, mode = 0, bp = 0xCB9C, phase = 1)
            "race-parade-2" -> g.parade(ready, d, mode = 0, bp = 0xCB9C, phase = 2)
            "victory-parade-1" -> g.parade(ready, d, mode = 1, bp = 0xCBCE, phase = 1)
            "victory-parade-2" -> g.parade(ready, d, mode = 1, bp = 0xCBCE, phase = 2)
            else -> error(g.name)
        }
    }

    /** `ov4:BF14`, BP = CB96; how long it had pawed is not recorded, so the frame is drawn from DS. */
    private fun Golden.pawing(ready: LoadResult.Ready, d: DsImage) {
        val s = galleryScene(ready, d)
        val x = d.s16(0xCB96 - 4)
        val legs = d.s16(0xCB96 - 2)
        val last = s.brazier + 4
        // The brazier is not cleared between frames, so its last five show.
        val drawn = s.render { for (b in last - 4..last) drawGalleryFrame(gfx, s.assets, b % 5, x, legs, true) }
        check(Framebuffer().also { drawn.copyInto(it.pixels) }, s.m)
    }

    /** `ov4:BEBA`, BP = CB96, x at `[bp-4]`: the scene run live up to it. */
    private fun Golden.gallop(ready: LoadResult.Ready, d: DsImage) {
        val frames = (0x14B - d.s16(0xCB96 - 4)) / 6
        assertEquals(5, frames)
        val s = rewoundGallery(ready, d, frames, 0)
        s.start { runGallery(s.m, s.assets) }
        s.tickTo(7 * frames)
        check(s.m.display.screen, s.m)
    }

    /** The parade run live up to the dumped frame. `[bp-2]` frames of phase 2 are finished; the player's x is the last of the xs. */
    private fun Golden.parade(ready: LoadResult.Ready, d: DsImage, mode: Int, bp: Int, phase: Int) {
        assertEquals(mode, d.u8(bp + 4))
        val p = d.s16(bp - 0x54)
        val n = if (phase == 2) d.s8(bp - 2) else 0
        val x0 = 0x14B + 0x5A * p + 0x2D
        val frames = if (phase == 1) (x0 - d.s16(bp - 0x28 + 2 * p)) / 6 else (if (mode == 1) 189 else 99) + n + 1
        assertTrue(frames > 5)
        val s = rewoundGallery(ready, d, frames, n + 10 * mode)
        s.start { runParade(s.m, s.assets, mode) }
        s.tickTo(7 * frames)
        check(s.m.display.screen, s.m)
        assertEquals(rngAfter(phase - 1, d.u16(0xC8) to d.u16(0xCA)), s.m.rng.state(), "$name: this frame's draw")
    }
}

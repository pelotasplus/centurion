package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.race.GalleryAssets
import pl.pelotasplus.centurion.race.RACE_BRAZIER
import pl.pelotasplus.centurion.race.RACE_GALLERY_LOADED
import pl.pelotasplus.centurion.race.drawGalleryFrame
import pl.pelotasplus.centurion.race.drawParadePhase1Frame
import pl.pelotasplus.centurion.race.drawParadePhase2Frame
import pl.pelotasplus.centurion.race.loadGallery
import pl.pelotasplus.centurion.race.runGallery
import pl.pelotasplus.centurion.race.runParade
import pl.pelotasplus.centurion.race.setRaceType
import pl.pelotasplus.centurion.race.victoryParade
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.strategic.victory
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import kotlin.coroutines.Continuation
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resumeWithException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** `ov4:BE10` the gallery entrance and `ov4:BF6A` the parades: cadence, cuts, music, cancellation, pixels. */
class GalleryParadeTest {
    private class Music : MusicSink {
        val events = mutableListOf<String>()
        override fun play(song: Int) { events += "play($song)" }
        override fun stop() { events += "stop" }
    }

    /** One scene on its own machine; [ticks] counts from its start. */
    private class Scene(val m: GameMachine, val music: Music) {
        val assets: GalleryAssets = loadGallery(m)
        var ticks = 0
            private set
        var done = false
            private set
        var failure: Throwable? = null
            private set

        fun start(block: suspend GameScheduler.() -> Unit) = apply {
            m.start {
                try {
                    block()
                    done = true
                } catch (e: Throwable) {
                    failure = e
                    throw e
                }
            }
        }

        fun tickTo(n: Int) {
            while (ticks < n) { m.tick(); ticks++ }
        }

        /** [a] is applied on tick [n], before the scene runs in it. */
        fun postAt(n: Int, a: GameAction) { tickTo(n - 1); m.post(a); tickTo(n) }

        fun finish(limit: Int = 5000): Int {
            while (!done) { assertTrue(ticks < limit, "still running after $limit ticks"); m.tick(); ticks++ }
            return ticks
        }

        /** Resumes the suspended scene with a cancellation, as a cancelled job does. */
        fun cancel() {
            val field = GameScheduler::class.java.getDeclaredField("tickWaiter").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val waiter = field.get(m.scheduler) as Continuation<Unit>
            field.set(m.scheduler, null)
            waiter.resumeWithException(CancellationException("cancelled"))
        }
    }

    private fun ready(): LoadResult.Ready? {
        val dir = TestData.dataDirOrSkip() ?: return null
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    }

    private fun scene(ready: LoadResult.Ready, ds: DsImage): Scene {
        val music = Music()
        val m = GameMachine(ds, GameAssets.boot(ready), music, GameAssets.strategic(ready))
        m.context = InputContext.StrategicMap
        return Scene(m, music)
    }

    /** OVL0 state with the map song on, the pointer hidden as both callers leave it, and seed 0/0. */
    private fun fresh(brazier: Int = 0): Scene? {
        val ready = ready() ?: return null
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 0)) }
        return scene(ready, ds).apply {
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.show()
            m.cursor.hide()
            m.playSong(1)
            music.events.clear()
            m.rng.seed(0, 0)
            ds.w16(RACE_BRAZIER, brazier)
        }
    }

    private fun rngAfter(steps: Int, from: Pair<Int, Int> = 0 to 0): Pair<Int, Int> =
        Rng(DsImage()).apply { seed(from.first, from.second); repeat(steps) { next(1) } }.state()

    private val space = GameAction.Char(' '.code)
    private fun button(down: Boolean) = GameAction.PointerButton(1, down)
    private val Scene.song get() = m.ds.u8(GameMachine.CURRENT_SONG_DS)
    private val Scene.brazier get() = m.ds.u16(RACE_BRAZIER)

    /** The back buffer after [frames] drawn over a fresh picture, on a machine of its own. */
    private fun Scene.render(frames: GameMachine.() -> Unit): ByteArray {
        val c = GameMachine(DsImage(m.ds.bytes.copyOf()), m.assets, strategic = m.strategic)
        c.gfx.targetBack()
        c.ds.w16(0x9AFA, 0)
        c.gfx.fill(0, 0, 319, 199)
        c.gfx.sprite(assets.gallery1, 0, 0)
        c.frames()
        return c.display.back.pixels
    }

    private fun Scene.assertScreen(expected: ByteArray, label: String) {
        val got = m.display.screen.pixels
        val bad = got.indices.filter { got[it] != expected[it] }
        assertTrue(bad.isEmpty(), "$label: ${bad.size} of 64000 differ, first at ${bad.firstOrNull()?.let { it % 320 to it / 320 }}")
    }

    // ------------------------------------------------------------------ Q-GALLERY-01

    @Test
    fun Q_GALLERY_01_exactSevenTickGallopAndPawCadence() {
        val s = fresh(brazier = 3) ?: return
        s.start { runGallery(s.m, s.assets) }
        s.tickTo(315)
        assertEquals(0 to 0, s.m.rng.state(), "no draw in the gallop")
        s.postAt(315 + 35, space)
        assertTrue(s.done)
        assertEquals(rngAfter(5), s.m.rng.state())
        assertEquals((3 + 46 + 5) % 5, s.brazier)
        assertEquals(listOf("play(2)", "stop"), s.music.events)
        assertEquals(0xFF, s.song)
        assertTrue(s.m.display.target === s.m.display.screen)
    }

    /** The 46th frame (x 55) is neither waited for nor presented: the screen goes from x 61 to the pawing. */
    @Test
    fun Q_GALLERY_01_everyGallopFrameShowsItsPosition() {
        val s = fresh() ?: return
        s.start { runGallery(s.m, s.assets) }
        for (f in 1..45) {
            s.tickTo(7 * f)
            s.assertScreen(
                s.render { for (g in 1..f) drawGalleryFrame(gfx, s.assets, (g - 1) % 5, 0x14B - 6 * g, (g - 1) % 4, false) },
                "gallop frame $f",
            )
            // Frame f + 1 has begun; at 315 so have frame 46 (BE8C steps before BEA2 leaves) and the first pawing one.
            assertEquals((if (f < 45) f + 1 else 47) % 5, s.brazier, "one brazier step per frame")
        }
        val shown = s.m.display.screen.pixels.copyOf()
        s.tickTo(315 + 6)
        assertContentEquals(shown, s.m.display.screen.pixels, "frame 46 is not shown")
        s.tickTo(315 + 7)
        s.assertScreen(s.render { for (g in 42..47) drawGalleryFrame(gfx, s.assets, (g - 1) % 5, 0x3E, 0, true) }, "first pawing frame")
    }

    /** `BF14..BF32`: a 0 from `rand(25)` flips the legs and rocks x between 3Eh and 3Fh. */
    @Test
    fun Q_GALLERY_01_pawingFlipsLegsAndRocksOnZero() {
        val s = fresh() ?: return
        s.start { runGallery(s.m, s.assets) }
        val rng = Rng(DsImage())
        var zeros = 0
        var f = 0
        while (zeros < 3) {
            f++
            assertTrue(f < 500)
            s.tickTo(315 + 7 * f)
            val odd = zeros % 2
            s.assertScreen(
                s.render { for (g in f + 42..f + 46) drawGalleryFrame(gfx, s.assets, (g - 1) % 5, 0x3E + odd, odd, true) },
                "pawing frame $f after $zeros zeros",
            )
            if (rng.next(25) == 0) zeros++
        }
    }

    @Test
    fun Q_GALLERY_01_gallopCutSkipsPawing() {
        val key = fresh() ?: return
        key.start { runGallery(key.m, key.assets) }
        key.postAt(14, space)
        assertTrue(key.done, "a key ends the scene when frame 2 is shown")
        assertEquals(0 to 0, key.m.rng.state())
        assertEquals(2, key.brazier)
        assertEquals(listOf("play(2)", "stop"), key.music.events)

        // The button is polled at the start of frame 2 (tick 7), tested at its end, then waited out.
        val mouse = fresh() ?: return
        mouse.start { runGallery(mouse.m, mouse.assets) }
        mouse.postAt(7, button(true))
        mouse.tickTo(200)
        assertFalse(mouse.done, "waits for the release")
        assertEquals(listOf("play(2)", "stop"), mouse.music.events)
        assertEquals(2, mouse.brazier)
        assertEquals(0 to 0, mouse.m.rng.state())
        mouse.postAt(201, button(false))
        assertEquals(202, mouse.finish())
    }

    /** A press shorter than a frame is missed: `0644` runs only at the frame's start. */
    @Test
    fun buttonsAreReadOnlyAtTheFrameStart() {
        val s = fresh() ?: return
        s.start { runGallery(s.m, s.assets) }
        s.postAt(8, button(true))
        s.postAt(12, button(false))
        s.tickTo(100)
        assertFalse(s.done)
        assertEquals(15 % 5, s.brazier, "in frame 15")
    }

    /** `BE72` with a fresh poll (Q-NAVAL-10): the click that opened the scene does not cut its first frame. */
    @Test
    fun Q_GALLERY_01_heldButtonOnEntryWaitsForRelease() {
        for (parade in listOf(false, true)) {
            val s = fresh() ?: return
            s.m.post(button(true))
            s.m.post(space) // typed before the scene: flushed
            s.m.tick(); s.m.tick()
            assertEquals(0, s.m.ds.u16(MouseDriver.BUTTONS), "stale")
            s.start { if (parade) runParade(s.m, s.assets, 0) else runGallery(s.m, s.assets) }
            s.tickTo(50)
            assertEquals(0, s.brazier, "no frame while held")
            s.assertScreen(s.render { gfx.sprite(s.assets.raceEst, 0, 130) }, "the empty gallery is shown")
            s.postAt(51, button(false))
            s.tickTo(52)
            assertEquals(1, s.brazier, "frame 1 starts one tick after the poll that saw the release")
            s.tickTo(52 + 21)
            assertFalse(s.done)
            assertEquals(4, s.brazier)
        }
    }

    // ------------------------------------------------------------------ Q-GALLERY-03, Q-RACE-04

    @Test
    fun Q_GALLERY_03_exactSevenTickRaceAndVictoryParadeCadence() {
        val race = fresh() ?: return
        race.start { runParade(race.m, race.assets, 0) }
        race.tickTo(693)
        assertEquals(0 to 0, race.m.rng.state(), "no draw in phase 1")
        race.tickTo(693 + 7 * 34)
        assertEquals(rngAfter(34), race.m.rng.state())
        assertEquals(1225, race.finish())
        assertEquals(rngAfter(34), race.m.rng.state(), "k > 4 from frame 35")
        assertEquals((99 + 76) % 5, race.brazier)
        assertEquals(listOf("play(2)", "stop"), race.music.events)
        assertEquals(0xFF, race.song)
        assertTrue(race.m.display.target === race.m.display.screen)

        val win = fresh(brazier = 2) ?: return
        win.start { runParade(win.m, win.assets, 1) }
        assertEquals(rngAfter(10), win.m.rng.state())
        win.tickTo(1323)
        assertEquals(rngAfter(10), win.m.rng.state())
        assertEquals(1855, win.finish())
        assertEquals(rngAfter(44), win.m.rng.state())
        assertEquals((2 + 189 + 76) % 5, win.brazier)
        assertEquals(listOf("play(0)"), win.music.events)
        assertEquals(0, win.song)
        assertTrue(win.m.display.target === win.m.display.screen)
    }

    /** `C10C jle C111` keeps the cut: a key on phase 1's last frame still skips phase 2. */
    @Test
    fun Q_GALLERY_03_keyOnTheLastPhase1FrameSkipsPhase2() {
        val s = fresh() ?: return
        s.start { runParade(s.m, s.assets, 0) }
        s.postAt(693, space)
        assertTrue(s.done)
        assertEquals(0 to 0, s.m.rng.state())
    }

    /** The frame a key cuts in phase 2 has had its `rand(15)` (`C1D0` before `C1F9`). */
    @Test
    fun Q_GALLERY_03_phase2KeyCutsAfterTheDraw() {
        for (mode in 0..1) {
            val s = fresh() ?: return
            val phase1 = if (mode == 1) 189 else 99
            s.start { runParade(s.m, s.assets, mode) }
            s.postAt(7 * (phase1 + 18), space)
            assertTrue(s.done)
            assertEquals(rngAfter(18 + 10 * mode), s.m.rng.state())
            assertEquals((phase1 + 18) % 5, s.brazier)
            assertEquals(if (mode == 1) listOf("play(0)") else listOf("play(2)", "stop"), s.music.events)
        }
    }

    @Test
    fun Q_GALLERY_03_mouseCutWaitsForTheRelease() {
        for (mode in 0..1) {
            val s = fresh() ?: return
            s.start { runParade(s.m, s.assets, mode) }
            s.postAt(14, button(true))
            s.tickTo(400)
            assertFalse(s.done)
            assertEquals(3, s.brazier)
            s.postAt(401, button(false))
            assertEquals(402, s.finish())
            assertEquals(if (mode == 1) listOf("play(0)") else listOf("play(2)", "stop"), s.music.events)
        }
    }

    /**
     * Seed 0/0 rolls bodies 1,1,1,2,2,0,0,2,0,2 (Q-RACE-04); the tenth is replaced by 0. Every phase 1 frame, drawn
     * from the listing's start positions, 6 px a frame, legs 0..3.
     */
    @Test
    fun Q_RACE_04_victoryParadeConsumesTenthRand3() {
        val s = fresh() ?: return
        val body = intArrayOf(1, 1, 1, 2, 2, 0, 0, 2, 0, 0)
        val start = intArrayOf(331, 421, 511, 601, 691, 781, 871, 961, 1051, 1186)
        s.start { runParade(s.m, s.assets, 1) }
        assertEquals(0xA14A to 0x6210, s.m.rng.state())
        for (f in 1..189) {
            s.tickTo(7 * f)
            s.assertScreen(s.render { phase1(s, 1, 0, f, 9, body, start) }, "frame $f")
        }
    }

    /** `BFD0..BFE2`: the race's own chariot types, the player's replaced by 0. */
    @Test
    fun raceParadeTakesTheChariotTypes() {
        val s = fresh() ?: return
        listOf(2, 0, 1, 2).forEachIndexed { i, t -> s.m.ds.setRaceType(i, t) }
        s.start { runParade(s.m, s.assets, 0) }
        for (f in 1..99) {
            s.tickTo(7 * f)
            s.assertScreen(s.render { phase1(s, 0, 0, f, 3, intArrayOf(2, 0, 1, 0), intArrayOf(331, 421, 511, 646)) }, "frame $f")
        }
    }

    /** The last frames up to [f] of phase 1; a chariot is drawn through the frame that takes it to -5Ah or less. */
    private fun GameMachine.phase1(s: Scene, mode: Int, brazier0: Int, f: Int, p: Int, body: IntArray, start: IntArray) {
        for (g in maxOf(1, f - 4)..f) {
            val alive = BooleanArray(start.size) { start[it] - 6 * (g - 1) > -0x5A }
            drawParadePhase1Frame(
                gfx, s.assets, mode, (brazier0 + g - 1) % 5, start.size, p, body,
                IntArray(start.size) { start[it] - 6 * g }, IntArray(start.size) { (g - 1) % 4 }, alive,
            )
        }
    }

    // ------------------------------------------------------------------ captures

    private fun inverse(a: Int): Int = (1..0xFFFF step 2).first { (it * a) and 0xFFFF == 1 }

    /** The RNG state [steps] draws before [state] (both LCGs of `017f:076B` run backwards). */
    private fun rngBefore(steps: Int, state: Pair<Int, Int>): Pair<Int, Int> {
        val ia = inverse(0x7ABD); val ib = inverse(0x1B0F)
        var (a, b) = state
        repeat(steps) { a = ((a - 0x1B0F) * ia) and 0xFFFF; b = ((b - 0x7ABD) * ib) and 0xFFFF }
        assertEquals(state, rngAfter(steps, a to b))
        return a to b
    }

    private fun captured(re: File, path: String) = DsImage(File(re, "captures/$path.bin").readBytes())
    private fun vga(re: File, path: String) = File(re, "captures/$path-vga.bin").readBytes().also { assertEquals(64000, it.size) }

    /** A scene on [dump]'s DS put back to its entry: [draws] RNG steps and [frames] brazier steps earlier, no song, its mouse. */
    private fun rewound(ready: LoadResult.Ready, dump: DsImage, frames: Int, draws: Int) =
        scene(ready, DsImage(dump.bytes.copyOf())).apply {
            val (a, b) = rngBefore(draws, dump.u16(0xC8) to dump.u16(0xCA))
            m.rng.seed(a, b)
            m.ds.w16(RACE_BRAZIER, (dump.u16(RACE_BRAZIER) - frames).mod(5))
            m.mouse.hostMove(dump.s16(MouseDriver.POS_X), dump.s16(MouseDriver.POS_Y))
            m.stopSong()
            music.events.clear()
        }

    /**
     * `captures/slice69`: `{key,mouse}-before.bin` at the parade's first frame, `-hit.bin` where the cut is seen.
     * The ten `rand(3)` are undone so that the scene rolls the recorded bodies itself (`[bp-14h]`, BP = CBCE).
     */
    @Test
    fun Q_GALLERY_03_slice69VictoryParadePhase1KeyAndMouseCut() {
        val re = TestData.reDirOrSkip() ?: return
        val ready = ready() ?: return
        val bp = 0xCBCE
        for ((tag, frames, endX) in listOf(Triple("key", 12, 1114), Triple("mouse", 15, 1096))) {
            val before = captured(re, "slice69/$tag-before")
            val hit = captured(re, "slice69/$tag-hit")
            val body = IntArray(10) { before.u8(bp - 0x14 + it) }
            val start = IntArray(10) { before.s16(bp - 0x28 + 2 * it) }
            assertEquals(listOf(1186, endX), listOf(start[9], hit.s16(bp - 0x28 + 18)))
            val s = rewound(ready, before, frames = 0, draws = 10)
            val rolls = Rng(DsImage()).apply { s.m.rng.state().let { (a, b) -> seed(a, b) } }
            assertEquals(List(10) { rolls.next(3) }.dropLast(1) + 0, body.toList(), "$tag: rolled bodies, the tenth zeroed")
            s.start { runParade(s.m, s.assets, 1) }
            assertEquals(before.u16(0xC8) to before.u16(0xCA), s.m.rng.state(), "$tag: ten rolls")
            if (tag == "key") {
                s.postAt(7 * frames, space)
                assertTrue(s.done)
            } else {
                s.postAt(7 * (frames - 1), button(true))
                s.tickTo(7 * frames)
                assertFalse(s.done, "the button is still down")
            }
            s.assertScreen(s.render { phase1(s, 1, 0, frames, 9, body, start) }, tag)
            assertEquals(List(10) { start[it] - 6 * frames }, List(10) { hit.s16(bp - 0x28 + 2 * it) }, "$tag: x")
            assertEquals(hit.u16(RACE_BRAZIER), s.brazier)
            assertEquals(0, s.song)
            assertEquals(listOf("play(0)"), s.music.events)
            // All of DS but the low bytes of the clock and mark 0, the ISR's divider, 6887's page flag (not modelled)
            // and the stack.
            val skip = setOf(0x42, 0x46, 0x8A, 0x4F96) + (0xCAE2..0xCBCD)
            assertEquals(emptyList(), s.m.ds.differences(hit, (0..0xFFFF).filter { it !in skip }), tag)
            if (tag == "mouse") {
                s.postAt(300, button(false))
                assertEquals(301, s.finish())
                assertEquals(0, s.song)
                assertEquals(listOf("play(0)"), s.music.events)
            }
            assertEquals(hit.u16(0xC8) to hit.u16(0xCA), s.m.rng.state(), "$tag: no phase 2 draw")
        }
    }

    /** The original's video memory, from the scene run live up to the dumped frame. */
    @Test
    fun liveFramesEqualTheVgaDumps() {
        val re = TestData.reDirOrSkip() ?: return
        val ready = ready() ?: return

        // slice18 race-gallop: ov4:BEBA, BP = CB96, x at [bp-4].
        captured(re, "slice18/panels/race-gallop").let { d ->
            val frames = (0x14B - d.s16(0xCB96 - 4)) / 6
            assertEquals(5, frames)
            val s = rewound(ready, d, frames, 0)
            s.start { runGallery(s.m, s.assets) }
            s.tickTo(7 * frames)
            s.assertScreen(vga(re, "slice18/panels/race-gallop"), "race-gallop")
        }

        // Phase 1 at ov4:C0F1, phase 2 at ov4:C1B1 with [bp-2] frames finished; the player's x is the last of the xs.
        class Dump(val path: String, val mode: Int, val bp: Int, val phase: Int)
        for (c in listOf(
            Dump("slice17/panels/race3-parade1", 0, 0xCB9C, 1), Dump("slice17/panels/race3-parade2", 0, 0xCB9C, 2),
            Dump("slice18/panels/victory-parade1", 1, 0xCBCE, 1), Dump("slice18/panels/victory-parade2", 1, 0xCBCE, 2),
        )) {
            val d = captured(re, c.path)
            assertEquals(c.mode, d.u8(c.bp + 4))
            val p = d.s16(c.bp - 0x54)
            val n = if (c.phase == 2) d.s8(c.bp - 2) else 0
            val x0 = 0x14B + 0x5A * p + 0x2D
            val frames = if (c.phase == 1) (x0 - d.s16(c.bp - 0x28 + 2 * p)) / 6 else (if (c.mode == 1) 189 else 99) + n + 1
            assertTrue(frames > 5)
            val s = rewound(ready, d, frames, n + 10 * c.mode)
            s.start { runParade(s.m, s.assets, c.mode) }
            s.tickTo(7 * frames)
            s.assertScreen(vga(re, c.path), c.path)
            assertEquals(rngAfter(c.phase - 1, d.u16(0xC8) to d.u16(0xCA)), s.m.rng.state(), "${c.path}: this frame's draw")
        }
    }

    /** slice17 gallery: ov4:BF14, BP = CB96; how long it had pawed is not recorded, so the frame is drawn from DS. */
    @Test
    fun pawingFrameEqualsTheVgaDump() {
        val re = TestData.reDirOrSkip() ?: return
        val s = scene(ready() ?: return, captured(re, "slice17/panels/gallery"))
        val x = s.m.ds.s16(0xCB96 - 4)
        val legs = s.m.ds.s16(0xCB96 - 2)
        val last = s.brazier + 4
        val drawn = s.render { for (b in last - 4..last) drawGalleryFrame(gfx, s.assets, b % 5, x, legs, true) }
        assertContentEquals(vga(re, "slice17/panels/gallery"), drawn)
    }

    @Test
    fun drawHelpersOnlyRead() {
        val s = fresh(brazier = 3) ?: return
        s.m.gfx.targetBack()
        val before = s.m.ds.bytes.copyOf()
        val xs = intArrayOf(-0x5A, 10, 20, 30); val legs = intArrayOf(3, 3, 3, 3)
        val body = IntArray(4); val alive = BooleanArray(4) { true }
        drawGalleryFrame(s.m.gfx, s.assets, 3, 100, 1, false)
        drawParadePhase1Frame(s.m.gfx, s.assets, 1, 3, 4, 3, body, xs, legs, alive)
        drawParadePhase2Frame(s.m.gfx, s.assets, 1, 3, 2, 56, 1)
        assertContentEquals(before, s.m.ds.bytes)
        assertEquals(listOf(-0x5A, 10, 20, 30), xs.toList())
        assertEquals(listOf(3, 3, 3, 3), legs.toList())
        assertTrue(alive.all { it })
    }

    // ------------------------------------------------------------------ cancellation

    private fun Scene.assertCancelled(label: String) {
        val depth = m.ds.u8(SoftwareCursor.DEPTH)
        assertFalse(done, label)
        cancel()
        assertIs<CancellationException>(failure, "$label: nothing waited during the cleanup")
        assertTrue(m.scheduler.isFinished, label)
        assertEquals("stop", music.events.last(), label)
        assertEquals(1, music.events.count { it == "stop" }, label)
        assertEquals(0xFF, song, label)
        assertTrue(m.display.target === m.display.screen, "$label: draws on the screen again")
        assertEquals(listOf(0, 0, 319, 199), List(4) { m.ds.s16(CLIP_RECT + 2 * it) }, "$label: clip")
        assertEquals(depth, m.ds.u8(SoftwareCursor.DEPTH), "$label: cursor stack")
        assertFalse(m.cursor.visible, label)
        val shown = m.display.screen.pixels.copyOf()
        m.cursor.show()
        assertFalse(shown.contentEquals(m.display.screen.pixels), "$label: the pointer can be shown")
        m.cursor.hide()
        assertContentEquals(shown, m.display.screen.pixels, label)
    }

    @Test
    fun galleryCancelStopsMusicAndRestoresScreen() {
        for (at in listOf(0, 3, 7, 200, 315, 330)) {
            val s = fresh() ?: return
            s.start { runGallery(s.m, s.assets) }
            s.tickTo(at)
            s.assertCancelled("tick $at")
        }
        for (press in listOf(0, 14)) { // held on entry, and held after a cut
            val s = fresh() ?: return
            if (press == 0) { s.m.post(button(true)); s.m.tick() }
            s.start { runGallery(s.m, s.assets) }
            if (press != 0) s.postAt(press, button(true))
            s.tickTo(500)
            s.assertCancelled("held from $press")
        }
    }

    @Test
    fun paradeCancelStopsMusicAndRestoresScreen() {
        for (mode in 0..1) {
            for (at in listOf(0, 3, 7, 690, 700, 1220)) {
                val s = fresh() ?: return
                s.start { runParade(s.m, s.assets, mode) }
                s.tickTo(at)
                s.assertCancelled("mode $mode tick $at")
            }
            for (press in listOf(0, 14)) {
                val s = fresh() ?: return
                if (press == 0) { s.m.post(button(true)); s.m.tick() }
                s.start { runParade(s.m, s.assets, mode) }
                if (press != 0) s.postAt(press, button(true))
                s.tickTo(500)
                s.assertCancelled("mode $mode held from $press")
            }
        }
    }

    @Test
    fun victoryParadeFreesTheGalleryHoweverItEnds() {
        fresh()?.let { s ->
            s.m.ds.w16(RACE_GALLERY_LOADED, 0)
            s.start { with(GameHooks()) { parade(s.m) } }
            assertEquals(0xFFFF, s.m.ds.u16(RACE_GALLERY_LOADED))
            assertEquals(1855, s.finish())
            assertEquals(0, s.m.ds.u16(RACE_GALLERY_LOADED))
            assertEquals(0, s.song)
        } ?: return
        for (at in listOf(0, 700, 1400)) {
            val s = fresh() ?: return
            s.start { victoryParade(s.m) }
            s.tickTo(at)
            assertEquals(0xFFFF, s.m.ds.u16(RACE_GALLERY_LOADED))
            s.assertCancelled("victory parade tick $at")
            assertEquals(0, s.m.ds.u16(RACE_GALLERY_LOADED))
        }
    }

    // ------------------------------------------------------------------ the caller

    /** `ov4:DF58` with the real hook: song 0 plays from the parade through the last credits page. */
    @Test
    fun songZeroCarriesOnIntoTheEndCredits() {
        for (cut in listOf("none", "key", "mouse")) {
            var done = false
            val run = mapHandoff { victory(it.m, GameHooks()); done = true } ?: return
            val m = run.m
            repeat(2) { repeat(5) { m.tick() }; m.click(160, 100) }
            assertEquals(0xFFFF, m.ds.u16(RACE_GALLERY_LOADED), "in the parade")
            assertEquals(0, run.songs.last())
            val map = run.songs.dropLast(1)
            assertNotEquals(emptyList(), map)
            repeat(100) { m.tick() }
            when (cut) {
                "key" -> m.post(space)
                "mouse" -> { m.post(button(true)); repeat(20) { m.tick() }; m.post(button(false)) }
            }
            var n = 0
            while (m.ds.u16(RACE_GALLERY_LOADED) != 0) { m.tick(); assertTrue(n++ < 2000) }
            if (cut == "none") assertTrue(n > 1700, "$n") else assertTrue(n <= 7, "$cut: $n")
            assertFalse(done)
            assertEquals(0, m.ds.u8(GameMachine.CURRENT_SONG_DS), "$cut: still playing at the first page")
            assertTrue(m.display.target === m.display.screen)
            while (!done) { m.tick(); assertTrue(n++ < 10_000) }
            assertEquals(0, m.ds.u8(GameMachine.CURRENT_SONG_DS), "$cut: still playing after the last page")
            assertEquals(map + 0, run.songs, "$cut: started once")
        }
    }
}

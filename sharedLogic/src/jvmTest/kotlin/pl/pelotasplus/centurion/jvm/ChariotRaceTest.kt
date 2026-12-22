package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.Bindings
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.race.F_LAPS
import pl.pelotasplus.centurion.race.MOUSE_DIR_BITS
import pl.pelotasplus.centurion.race.MSG_FAILED
import pl.pelotasplus.centurion.race.MSG_PLACES
import pl.pelotasplus.centurion.race.RACE_BACK_CLIP
import pl.pelotasplus.centurion.race.RACE_FRAMES
import pl.pelotasplus.centurion.race.RACE_GALLERY_LOADED
import pl.pelotasplus.centurion.race.RACE_LEAD
import pl.pelotasplus.centurion.race.RACE_MSG_PTRS
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.RaceAssets
import pl.pelotasplus.centurion.race.RaceRenderer
import pl.pelotasplus.centurion.race.RaceSim
import pl.pelotasplus.centurion.race.raceOrder
import pl.pelotasplus.centurion.race.raceState
import pl.pelotasplus.centurion.race.setRaceAcc
import pl.pelotasplus.centurion.race.setRaceAct
import pl.pelotasplus.centurion.race.setRaceLap
import pl.pelotasplus.centurion.race.setRaceLat
import pl.pelotasplus.centurion.race.setRacePos
import pl.pelotasplus.centurion.race.setRaceSpd
import pl.pelotasplus.centurion.race.setRaceState
import pl.pelotasplus.centurion.race.setRaceVel
import pl.pelotasplus.centurion.race.setRaceWrk
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.state.ptrStr
import pl.pelotasplus.centurion.strategic.CAREER_RACES
import pl.pelotasplus.centurion.strategic.CAREER_RACES_WON
import pl.pelotasplus.centurion.strategic.CLIP_RECT
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.LAST_RACE
import pl.pelotasplus.centurion.strategic.SCREEN_CLIP
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** `ov4:D08A..D179`, the live chariot race: its order, waits, music, medics (`D738`) and clean-up. */
class ChariotRaceTest {
    private fun ready(): LoadResult.Ready? {
        val dir = TestData.dataDirOrSkip() ?: return null
        return assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    }

    private val ready by lazy(::ready)

    /** `GameHooks.race` on `OVL0`'s state with 200 talents, at the chariot menu; the map's song is on, the pointer hidden. */
    private fun live(): LiveScene? {
        val ready = ready ?: return null
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 0)) }
        val music = SceneMusic()
        val m = GameMachine(ds, GameAssets.boot(ready), music, GameAssets.strategic(ready))
        return LiveScene(m, music).apply {
            m.context = InputContext.StrategicMap
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.push(false)
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            m.playSong(1)
            music.events.clear()
            m.rng.seed(0, 0)
            GameState(ds).treasury = 200
            GameState(ds).turn = 7
            start { with(GameHooks()) { race(m) } }
            tickTo(1)
        }
    }

    private val LiveScene.ds get() = m.ds
    private val LiveScene.frames get() = ds.u16(RACE_FRAMES)
    private val LiveScene.song get() = ds.u8(GameMachine.CURRENT_SONG_DS)
    private val space = GameAction.Char(' '.code)

    private fun LiveScene.type(vararg keys: Char) = keys.forEach { postAt(ticks + 1, GameAction.Char(it.code)); tickTo(ticks + 2) }

    /** A light chariot and no bet: 195 talents left, the gallery on. */
    private fun LiveScene.toGallery() = apply {
        type('l', 'x', 'r', 'y')
        assertEquals(2, song)
    }

    /** To the tick on which the gallery ends and the 18 ticks' wait starts. */
    private fun LiveScene.toStart() = apply {
        toGallery()
        postAt(ticks + 1, space)
        while (song != 3) tickTo(ticks + 1)
        assertEquals(0, frames)
    }

    /** To the tick of frame [n], from 1. */
    private fun LiveScene.toFrame(n: Int) = apply {
        toStart()
        tickTo(ticks + 18 + 7 * (n - 1))
        assertEquals(n, frames)
    }

    // ------------------------------------------------------------------ wiring

    @Test
    fun bindingsAndGameHooksCoverChariotRace() {
        val bindings = Bindings.forContext(InputContext.ChariotRace)
        assertEquals(
            listOf(
                "steer left / right, brake (down)", "lash left / lash right / whip", "steer left / right / brake",
                "whip / lash left / lash right", "chariot / prep / bet / skulduggery", "skip gallery / parade / boxes", "exit menu / skip medics",
            ),
            bindings.map { it.action },
        )
        val s = live() ?: return
        assertEquals(InputContext.ChariotRace, s.m.context)
    }

    // ------------------------------------------------------------------ waits

    @Test
    fun startWaitIsExact18TicksAndFrameCadenceIsExact7Ticks() {
        val s = live()?.toStart() ?: return
        assertEquals(7, s.ds.u16(LAST_RACE))
        val start = s.ticks
        val frames = List(18 + 70) { s.tickTo(start + it + 1); s.frames }
        assertEquals(List(17) { 0 } + List(71) { it / 7 + 1 }, frames)
    }

    /** `D0C5` jumps to the test: with `DS:C32C` set the race ends without a frame. */
    @Test
    fun raceOverIsTestedBeforeTheFirstFrame() {
        val s = live()?.toStart() ?: return
        s.ds.w16(RACE_OVER, 1)
        s.tickTo(s.ticks + 17)
        assertEquals(3, s.song)
        s.tickTo(s.ticks + 1)
        assertEquals(listOf(0, 0xFF), listOf(s.frames, s.song))
        s.m.assertBox(s.message(MSG_FAILED))
    }

    private fun LiveScene.message(i: Int) = ds.ptrStr(RACE_MSG_PTRS, i)

    // ------------------------------------------------------------------ music and results

    /** The player one step from the finish, the others still running. */
    private fun LiveScene.aboutToWin() {
        ds.w8(RACE_LEAD, 2)
        ds.setRaceLap(3, 2); ds.setRaceVel(3, 30); ds.setRaceAcc(3, 368 * 75 - 1); ds.setRacePos(3, 367)
    }

    @Test
    fun songScheduleMatchesListingForAWin() {
        val s = live()?.toFrame(3) ?: return
        val won = s.ds.u16(CAREER_RACES_WON)
        s.aboutToWin()
        s.tickTo(s.ticks + 7)
        assertEquals(0xFFFF, s.ds.u16(RACE_OVER))
        assertEquals(listOf("play(2)", "stop", "play(3)"), s.music.events, "the last frame is waited out")
        s.tickTo(s.ticks + 6)
        assertEquals(3, s.song)
        s.tickTo(s.ticks + 1)
        assertEquals(listOf("play(2)", "stop", "play(3)", "stop"), s.music.events)
        s.m.assertBox(s.message(MSG_PLACES))
        s.type('x')
        assertEquals(listOf("play(2)", "stop", "play(3)", "stop", "play(2)"), s.music.events)
        assertEquals(0xFFFF, s.ds.u16(RACE_GALLERY_LOADED), "freed after the results, D174")
        assertEquals(InputContext.ChariotRace, s.m.context)
        s.postAt(s.ticks + 1, space)
        s.finish(s.ticks + 7)
        assertEquals(listOf("play(2)", "stop", "play(3)", "stop", "play(2)", "stop"), s.music.events)
        assertEquals(listOf(0, won + 1), listOf(s.ds.u16(RACE_GALLERY_LOADED), s.ds.u16(CAREER_RACES_WON)))
        s.assertLeft("win")
    }

    /** `D745` and again `D162`. */
    @Test
    fun songScheduleMatchesListingForACrash() {
        val s = live()?.toMedics(0)?.s ?: return
        assertEquals(listOf("play(2)", "stop", "play(3)", "stop"), s.music.events)
        s.postAt(s.ticks + 1, GameAction.Cancel)
        s.tickTo(s.ticks + 13)
        assertEquals(listOf("play(2)", "stop", "play(3)", "stop", "stop"), s.music.events)
        s.m.assertBox(s.message(MSG_FAILED))
        s.type('x')
        assertTrue(s.done)
        assertEquals(listOf("play(2)", "stop", "play(3)", "stop", "stop"), s.music.events)
        s.assertLeft("crash")
    }

    /** `D099`, `C70F`: the map's song plays on, `DS:154E` stays, the chariot is not paid back. */
    @Test
    fun leavingThePreparationIsNoRace() {
        for (bought in listOf(false, true)) {
            val s = live() ?: return
            s.ds.w16(LAST_RACE, 0x1234)
            val races = s.ds.u16(CAREER_RACES)
            if (bought) s.type('l', 'x')
            s.type('e', 'y')
            assertTrue(s.done)
            assertEquals(emptyList(), s.music.events)
            assertEquals(listOf(1, 0x1234, races, 0), listOf(s.song, s.ds.u16(LAST_RACE), s.ds.u16(CAREER_RACES), s.ds.u16(RACE_GALLERY_LOADED)))
            assertEquals(if (bought) 195 else 200, GameState(s.ds).treasury)
            s.assertLeft("exit")
        }
    }

    private fun DsImage.clip(at: Int) = List(4) { s16(at + 2 * it) }

    /** The machine as the caller had it. */
    private fun LiveScene.assertLeft(label: String) {
        assertEquals(InputContext.StrategicMap, m.context, label)
        assertFalse(m.relativePointer, label)
        assertTrue(m.display.target === m.display.screen, "$label: target")
        for (at in listOf(CLIP_RECT, SCREEN_CLIP)) assertEquals(listOf(0, 0, 319, 199), ds.clip(at), "$label: %04X".format(at))
        // The port has no use for this one and starts it at 0.
        assertNotEquals(listOf(0, 61, 319, 170), ds.clip(RACE_BACK_CLIP), "$label: back clip")
        assertContentEquals(
            FontLoader.FONT0_DESCRIPTOR_DS.let { ds.bytes.copyOfRange(it, it + 10) }, ds.bytes.copyOfRange(0x9B56, 0x9B60), "$label: font",
        )
        assertEquals(0, ds.u16(RACE_GALLERY_LOADED), "$label: gallery")
    }

    // ------------------------------------------------------------------ Q-GALLERY-04, the medics

    /** The scene's first frame was drawn on tick [at] of [s]; [views] are the race view it shows after each frame. */
    private class Medics(val s: LiveScene, val at: Int, val views: List<ByteArray>, val phases: List<Int>) {
        /** Frames of phases 1 to [n]. */
        fun until(n: Int) = phases.count { it <= n }
    }

    private fun GameMachine.view() = display.screen.pixels.copyOfRange(61 * 320, 171 * 320)

    /** A copy of the machine's state, with the pictures but without a script. */
    private fun LiveScene.copy() = GameMachine(DsImage(ds.bytes.copyOf()), m.assets, strategic = m.strategic).also {
        m.display.screen.pixels.copyInto(it.display.screen.pixels)
        m.display.back.pixels.copyInto(it.display.back.pixels)
    }

    /**
     * Runs to the medics with ending [seq]: the player's driver lies alone at (50, 100), so the scene has 35 frames,
     * then 28 or 26, then 51 or 50 (`RaceSimTest`).
     */
    private fun LiveScene.toMedics(seq: Int, poke: DsImage.() -> Unit = {}): Medics {
        toFrame(3)
        for (i in 0..2) ds.setRaceAct(i, 0)
        ds.setRaceState(3, 5); ds.setRaceWrk(3, 23); ds.setRaceSpd(3, 75); ds.setRaceLat(3, 50)
        ds.poke()
        tickTo(ticks + 6)
        fun GameMachine.sim() = RaceSim(ds, rng, mouse, keyboard)
        val seed = (0..200).first { m.rng.seed(it, 0); copy().sim().stepFrame().medicsSeq == seq }
        m.rng.seed(seed, 0)
        val c = copy()
        val sim = c.sim()
        val assets = RaceAssets.load(GameMachine(DsImage(ds.bytes.copyOf()), m.assets, strategic = m.strategic))
        RaceRenderer.drawTrackBack(c.gfx, assets, sim.stepFrame())
        val state = sim.medicsInit(seq)
        val views = mutableListOf<ByteArray>()
        val phases = mutableListOf<Int>()
        while (!state.done) {
            phases += state.phase
            RaceRenderer.drawMedicsFrame(c.gfx, assets, sim.stepMedicsFrame(state))
            RaceRenderer.presentView(c.gfx)
            views += c.view()
        }
        tickTo(ticks + 1)
        assertEquals(listOf(4, 0xFF), listOf(frames, song), "the medics are on")
        return Medics(this, ticks, views, phases)
    }

    /** Ticks from the scene's start to the frame's end, which stops the song once more. */
    private fun Medics.end(limit: Int = 1000): Int {
        while (s.music.events.count { it == "stop" } < 3) { assertTrue(s.ticks < at + limit, "no end"); s.tickTo(s.ticks + 1) }
        return s.ticks - at
    }

    /** Every frame is shown 7 ticks after it was drawn; the frame's own wait has no mark of its own (`D12B`). */
    @Test
    fun Q_GALLERY_04_medicsExactSevenTickCadence() {
        for ((seq, lengths) in listOf(0 to listOf(35, 28, 51), 1 to listOf(35, 26, 50))) {
            val x = live()?.toMedics(seq) ?: return
            assertEquals(lengths, (1..3).map { n -> x.phases.count { it == n } })
            var last = x.s.m.view()
            for ((k, view) in x.views.withIndex()) {
                x.s.tickTo(x.at + 7 * k + 6)
                assertContentEquals(last, x.s.m.view(), "frame ${k + 1} of $seq is shown early")
                if (k == x.views.lastIndex) break
                x.s.tickTo(x.at + 7 * k + 7)
                assertContentEquals(view, x.s.m.view(), "frame ${k + 1} of $seq")
                assertFalse(x.s.m.relativePointer)
                last = view
            }
            assertEquals(7 * lengths.sum(), x.end())
            x.s.m.assertBox(x.s.message(MSG_FAILED))
            x.assertLastPicture(x.views.size)
        }
    }

    /** The picture of frame [n] stands, on the rows above and below the result box too: no empty view with dust. */
    private fun Medics.assertLastPicture(n: Int) {
        val got = s.m.view()
        val rows = (0 until 110).filter { y -> (0 until 320).all { got[y * 320 + it] == views[n - 1][y * 320 + it] } }
        assertTrue((0..5).all { it in rows } && (100..109).all { it in rows }, "picture $n, rows $rows")
    }

    /** `D87A`, `D927`: Esc is read before the wait and ends the scene there; the frame it was read in is shown at once. */
    @Test
    fun Q_GALLERY_04_escInPhases1And2CutsBeforeTheWaitAndSkipsTheRest() {
        for ((phase, step) in listOf(1 to 3, 1 to 35, 2 to 1, 2 to 5)) {
            val x = live()?.toMedics(0) ?: return
            val n = x.until(phase - 1) + step
            x.s.postAt(x.at + 7 * (n - 1), GameAction.Cancel)
            assertContentEquals(x.views[n - 1], x.s.m.view(), "phase $phase: frame $n is shown at once")
            assertEquals(listOf(0, 0, 319, 199), x.s.ds.clip(SCREEN_CLIP), "phase $phase: the scene is over")
            assertEquals(7 * n, x.end(), "phase $phase: the frame's wait runs from the last mark")
            assertEquals(4, x.s.frames)
        }
    }

    /** `D9D1`: in phase 3 the frame is waited out and copied first. */
    @Test
    fun Q_GALLERY_04_escInPhase3CutsAfterTheWaitAndCopy() {
        for (step in listOf(1, 4)) {
            val x = live()?.toMedics(0) ?: return
            val n = x.until(2) + step
            x.s.postAt(x.at + 7 * (n - 1), GameAction.Cancel)
            assertContentEquals(x.views[n - 2], x.s.m.view(), "the frame before is still shown")
            x.s.tickTo(x.at + 7 * n - 1)
            assertContentEquals(x.views[n - 2], x.s.m.view())
            assertEquals(listOf(0, 61, 319, 170), x.s.ds.clip(SCREEN_CLIP), "the scene is still on")
            assertEquals(7 * n, x.end())
            assertEquals(listOf(0, 0, 319, 199), x.s.ds.clip(SCREEN_CLIP))
            x.assertLastPicture(n)
        }
    }

    @Test
    fun Q_GALLERY_04_onlyEscCuts() {
        val x = live()?.toMedics(0) ?: return
        val button = { down: Boolean -> GameAction.PointerButton(1, down) }
        val others = listOf(space, GameAction.Confirm, GameAction.Char('e'.code), GameAction.Char('Q'.code), button(true), button(false), GameAction.PointerButton(2, true), GameAction.PointerButton(2, false))
        for (phase in 1..3) {
            val from = x.at + 7 * x.until(phase - 1) + 1
            others.forEachIndexed { k, a -> x.s.postAt(from + 7 * k, a) }
        }
        assertEquals(7 * (35 + 28 + 51), x.end())
    }

    /** One `03AA` a frame, and what is still waiting at the end is dropped (`DA25`): it does not close the result box. */
    @Test
    fun Q_GALLERY_04_oneKeyAFrameAndTheRestIsFlushed() {
        val x = live()?.toMedics(0) ?: return
        listOf(space, space, GameAction.Cancel, space, space).forEach { x.s.postAt(x.s.ticks + 1, it) }
        assertEquals(7 * 4, x.end())
        x.s.tickTo(x.s.ticks + 50)
        assertFalse(x.s.done)
        x.s.m.assertBox(x.s.message(MSG_FAILED))
        x.s.type('x')
        assertTrue(x.s.done)
    }

    /** `B2D3..B2FB` runs in the frame that brings the medics: its line must not be lost. */
    @Test
    fun aFinishLineDueInTheMedicsFrameIsDrawn() {
        val x = live()?.toMedics(0) {
            w8(RACE_LEAD, 1)
            setRaceLap(3, 1); setRaceVel(3, 30); setRaceAcc(3, 368 * 75 - 1); setRacePos(3, 367)
        } ?: return
        val line = { (0x16..0x1C).map { x.s.m.display.screen.get(0x78, it) } }
        assertEquals(2, x.s.ds.u8(RACE_LEAD))
        assertNotEquals(List(7) { 0x0F }, line())
        x.s.postAt(x.s.ticks + 1, GameAction.Cancel)
        x.s.tickTo(x.at + 7)
        assertEquals(List(7) { 0x0F }, line())
        assertEquals(0xFFFF, x.s.ds.u16(F_LAPS), "the panel is due after the wait")
        x.end()
        assertEquals(0, x.s.ds.u16(F_LAPS))
    }

    // ------------------------------------------------------------------ Q-RACE-06

    @Test
    fun Q_RACE_06_pointerIsRelativeOnTheTrackOnly() {
        val s = live() ?: return
        fun idle(what: String) {
            assertFalse(s.m.relativePointer, what)
            val at = s.m.mouse.x to s.m.mouse.y
            s.postAt(s.ticks + 1, GameAction.PointerDelta(-9, 4))
            assertEquals(at, s.m.mouse.x to s.m.mouse.y, what)
        }
        idle("chariots")
        s.type('l'); idle("box"); s.type('x'); idle("prepare")
        s.type('r', 'y'); idle("gallery")
        s.postAt(s.ticks + 1, space)
        while (s.song != 3) s.tickTo(s.ticks + 1)
        val start = s.ticks
        idle("start wait")
        s.tickTo(start + 17)
        assertFalse(s.m.relativePointer)
        s.tickTo(start + 18)
        assertTrue(s.m.relativePointer)

        // The first frame's own mouse move is from what DS held; the second's is what is posted here.
        s.postAt(s.ticks + 1, GameAction.PointerDelta(-9, 0))
        s.tickTo(start + 25)
        assertEquals(2, s.ds.u8(MOUSE_DIR_BITS), "left")
        s.postAt(s.ticks + 1, GameAction.PointerDelta(9, 0))
        s.tickTo(start + 32)
        assertEquals(1, s.ds.u8(MOUSE_DIR_BITS), "right")
        assertEquals(listOf(160, 160), listOf(s.m.mouse.x, s.ds.u16(MouseDriver.POS_X)))

        s.aboutToWin()
        s.tickTo(start + 39)
        assertEquals(0xFFFF, s.ds.u16(RACE_OVER))
        assertTrue(s.m.relativePointer, "until the frame's end")
        s.tickTo(start + 46)
        idle("results")
        s.type('x'); idle("parade")
        s.postAt(s.ticks + 1, space)
        s.finish(s.ticks + 7)
        assertFalse(s.m.relativePointer)
    }

    /** A lash in the last frame's wait, still down or still queued when the track ends, must not close the result box. */
    @Test
    fun Q_RACE_06_aButtonDownOverTheFinishDoesNotCloseTheBox() {
        val s = live()?.toFrame(3) ?: return
        s.aboutToWin()
        s.tickTo(s.ticks + 7)
        assertEquals(0xFFFF, s.ds.u16(RACE_OVER))
        s.tickTo(s.ticks + 6)
        s.m.post(GameAction.PointerButton(1, true))
        s.m.post(GameAction.PointerButton(2, true))
        s.tickTo(s.ticks + 1)
        assertFalse(s.m.relativePointer)
        s.tickTo(s.ticks + 50)
        assertEquals(0, s.m.mouse.buttons)
        s.m.assertBox(s.message(MSG_PLACES))
        // A click of its own does.
        s.postAt(s.ticks + 1, GameAction.PointerButton(1, true))
        s.postAt(s.ticks + 1, GameAction.PointerButton(1, false))
        s.tickTo(s.ticks + 2)
        assertEquals("play(2)", s.music.events.last(), "the parade")
    }

    /** The keypad steers with a mouse and without one. */
    @Test
    fun heldKeysSteerTheLiveRace() {
        for (mouse in listOf(true, false)) {
            val s = live()?.toStart() ?: return
            if (!mouse) s.ds.w16(MouseDriver.PRESENT, 0)
            s.tickTo(s.ticks + 18 + 7)
            for ((bits, direction) in listOf(2 to 2, 1 to 1, 4 to 8)) {
                s.m.post(GameAction.Direction(bits, true))
                s.tickTo(s.ticks + 7)
                assertEquals(direction, s.ds.u8(MOUSE_DIR_BITS), "mouse $mouse, $bits")
                s.m.post(GameAction.Direction(bits, false))
                s.tickTo(s.ticks + 7)
                assertEquals(0, s.ds.u8(MOUSE_DIR_BITS), "mouse $mouse, $bits up")
            }
        }
    }

    /** `CFA0..CFD5`, orders in `DS:C302`: the left button lashes left (2), the right one right (3), both whip (1). */
    @Test
    fun mouseButtonsLashAndWhipInTheLiveRace() {
        for ((buttons, order) in listOf(listOf(1) to 2, listOf(2) to 3, listOf(1, 2) to 1)) {
            // A race each: the order stands while the driver's arm is up.
            val s = live()?.toStart() ?: return
            s.tickTo(s.ticks + 18 + 7)
            assertEquals(0, s.ds.raceOrder(3))
            buttons.forEach { s.m.post(GameAction.PointerButton(it, true)) }
            s.tickTo(s.ticks + 7)
            assertEquals(order, s.ds.raceOrder(3), "buttons $buttons")
        }
    }

    // ------------------------------------------------------------------ cancellation

    @Test
    fun Q_RACE_06_cancelCleanup() {
        val gallery = listOf("play(2)", "stop")
        val stages: List<Triple<String, LiveScene.() -> Unit, List<String>>> = listOf(
            Triple("chariots", {}, emptyList()),
            Triple("leave?", { type('e') }, emptyList()),
            Triple("gallery", { toGallery() }, gallery),
            Triple("start wait", { toStart() }, gallery + "play(3)" + "stop"),
            Triple("track", { toFrame(5) }, gallery + "play(3)" + "stop"),
            // The medics have stopped the song.
            Triple("medics", { toMedics(0) }, gallery + "play(3)" + "stop"),
            Triple("results", { toFrame(3); aboutToWin(); tickTo(ticks + 14) }, gallery + "play(3)" + "stop"),
            Triple("parade", { toFrame(3); aboutToWin(); tickTo(ticks + 14); type('x') }, gallery + "play(3)" + "stop" + gallery),
        )
        // live() hid the pointer once; menus and boxes push it again.
        val depth = 1
        val pushed = mapOf("chariots" to 1, "leave?" to 2, "gallery" to 0, "track" to 0, "results" to 1)
        for ((label, run, events) in stages) {
            val s = live() ?: return
            s.run()
            pushed[label]?.let { assertEquals(depth + it, s.ds.u8(SoftwareCursor.DEPTH), label) }
            if (label == "medics") {
                assertTrue(s.m.display.target === s.m.display.back)
                assertEquals(listOf(0, 61, 319, 170), s.ds.clip(SCREEN_CLIP))
            }
            assertEquals(InputContext.ChariotRace, s.m.context, label)
            assertFalse(s.done, label)
            s.cancel()
            assertIs<CancellationException>(s.failure, label)
            assertTrue(s.m.scheduler.isFinished, label)
            assertEquals(events, s.music.events, label)
            assertEquals(if (events.isEmpty()) 1 else 0xFF, s.song, label)
            assertEquals(depth, s.ds.u8(SoftwareCursor.DEPTH), "$label: pointer depth")
            assertFalse(s.m.cursor.visible, "$label: pointer")
            s.assertLeft(label)
        }
    }

    // ------------------------------------------------------------------ from the map

    /** Map, Italia, Hold Games, Racing Chariots: `017f:3457`. Backing out leaves the race open, a race closes it for the turn. */
    @Test
    fun aRaceFromTheStrategicMapRunsOncePerTurn() {
        val r = mapLoop() ?: return
        val m = r.m
        val s = GameState(m.ds)
        s.treasury = 200
        m.ds.w16(LAST_RACE, 0xFFFF)
        fun toRace() { m.char('h'); m.char('r') }
        val depth = m.ds.u8(SoftwareCursor.DEPTH)
        m.click(145, 117)
        val italia = m.display.screen.pixels.copyOf()
        toRace()
        assertEquals(InputContext.ChariotRace, m.context)
        m.char('e'); m.char('y')
        assertEquals(InputContext.StrategicMap, m.context)
        assertEquals(0xFFFF, m.ds.u16(LAST_RACE))
        assertContentEquals(italia, m.display.screen.pixels, "Italia is drawn again")

        toRace()
        assertEquals(InputContext.ChariotRace, m.context, "open again on the same turn")
        m.char('l'); m.char('x'); m.char('r'); m.char('y')
        r.songs.clear()
        m.char(' ')
        var n = 0
        while (m.ds.u8(GameMachine.CURRENT_SONG_DS) != 3) { assertTrue(n++ < 10); m.tick() }
        // Whipped all the way, as in slice7/race1: the driver falls in a turn.
        m.post(GameAction.Direction(8, true))
        while (m.ds.u16(RACE_OVER) == 0) { assertTrue(n++ < 20_000, "the race does not end"); m.tick() }
        assertEquals(5, m.ds.raceState(3))
        m.post(GameAction.Direction(8, false))
        m.esc()
        repeat(14) { m.tick() }
        assertEquals(listOf(3), r.songs)
        assertEquals(s.turn, m.ds.u16(LAST_RACE))
        while (m.context == InputContext.ChariotRace) { assertTrue(n++ < 21_000, "the results do not end"); m.char('x') }
        assertFalse(m.relativePointer)

        // Back in Italia.
        m.char('h'); m.char('r')
        m.assertBox(m.ds.cstr(0x15DC))
        assertEquals("Only One Race Per Turn", m.ds.cstr(0x15DC))
        m.char('x')
        assertEquals(InputContext.StrategicMap, m.context)

        // The turn is all that closes it (3481..348D).
        s.turn++
        toRace()
        assertEquals(InputContext.ChariotRace, m.context, "open again on the next turn")
        m.char('e'); m.char('y')
        assertEquals(InputContext.StrategicMap, m.context)
        assertEquals(s.turn - 1, m.ds.u16(LAST_RACE))
        m.esc()
        assertEquals(depth, m.ds.u8(SoftwareCursor.DEPTH), "back on the map")
        assertTrue(m.cursor.visible)
    }
}

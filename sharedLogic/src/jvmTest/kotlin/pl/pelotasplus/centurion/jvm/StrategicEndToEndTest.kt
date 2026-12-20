package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.StrategicMapEntry
import pl.pelotasplus.centurion.boot.play
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.runReplay
import pl.pelotasplus.centurion.machine.snapshot
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.RecordingHooks
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Boot to the strategic map and through it, input only via `post` → `tick` (runReplay). Seed 4, Confirm at tick 100,
 * Skip at tick 3100 (title, t0 + 3000 as BootEndToEndTest), handoff and MAIN `07D0` map draw at tick 3100 + 0x2D0.
 * DS groups from `captures/slice15/panels/map-new.bin`; goldens per golden/README.md. The pointer is moved to the
 * golden's position before each compare: `map-new` (125,114), `control-menu` (155,92).
 */
class StrategicEndToEndTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private class Run(val hooks: RecordingHooks = RecordingHooks(), val songs: MutableList<Int> = mutableListOf()) {
        var outcome: BootOutcome? = null
        lateinit var m: GameMachine
    }

    private fun replay(dir: File, log: List<Pair<Long, GameAction>>, ticks: Long): Run {
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val r = Run()
        val sink = object : MusicSink {
            override fun play(song: Int) { r.songs += song }
            override fun stop() {}
        }
        r.m = runReplay(
            make = {
                val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
                GameMachine(ds, GameAssets.boot(ready), sink, GameAssets.strategic(ready))
            },
            script = { m -> r.outcome = play(m, StrategicMapEntry(r.hooks), onHandoff = { r.songs.clear() }) },
            log = log,
            ticks = ticks,
        )
        return r
    }

    private fun GameMachine.check(name: String) =
        assertNull(compareGolden(display.screen.toArgb(display.dac.toPalette()), File(goldenDir, "$name.png").path), name)

    private fun capture(path: String): DsImage? = TestData.reDirOrSkip()?.let { DsImage(File(it, "captures/$path").readBytes()) }

    @Test
    fun bootToMap() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT, MAP)
        val m = r.m
        val ds = m.ds
        assertEquals(InputContext.StrategicMap, m.context)
        assertNull(r.outcome)
        assertEquals(emptyList(), r.hooks.calls)
        assertEquals(listOf(1), r.songs)
        m.check("map-new")
        assertEquals(0x1B0F to 0xE6F9, m.rng.state())

        fun words(at: Int, n: Int) = (0 until n).map { ds.u16(at + 2 * it) }
        assertEquals(listOf(0x000F, 0x000F, 0, 0xFFFF), listOf(ds.u16(0x9AFA), ds.u16(0x9B69), ds.u8(0x9B6A), ds.u16(0x9B24)))
        assertEquals(listOf(125, 114, 125, 114, 0xFFFF), words(0xB6, 2) + words(0x680, 2) + ds.u16(0x686))
        assertEquals(listOf(0, 0, 0x0137, 0x00B9, 0xFFFF, 0x3E2E, 0xFFFF), words(0xBC, 4) + ds.u16(0xBA) + ds.u16(0x3E40) + ds.u16(0x254))
        assertEquals("275 BC", ds.cstr(0xAC60))
        val save = SaveChunks.gather(ds)
        val newGame = m.strategic.newGame
        assertEquals(newGame.size, save.size)
        assertEquals((0 until 4) + (12 until newGame.size), save.indices.filter { save[it] == newGame[it] })

        val cap = capture("slice15/panels/map-new.bin") ?: return
        val bytes = listOf(0x9AFA to 2, 0x9B69 to 2, 0x9B6A to 1, 0x9B24 to 2, 0xB6 to 4, 0x680 to 4, 0x686 to 2, 0xBA to 10, 0x3E40 to 2, 0x254 to 2, 0xAC60 to 7, 0xC8 to 4)
        for ((at, n) in bytes) {
            assertEquals((at until at + n).map(cap::u8), (at until at + n).map(ds::u8), "DS:%04X".format(at))
        }
        assertContentEquals(SaveChunks.gather(cap), save)
    }

    @Test
    fun nameBoxReplay() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT + NAME_BOX, MAP + 5)
        r.m.check("namebox-31")
        assertEquals("Mare Adriaticum", r.m.ds.cstr(0xAC60))
        val back = replay(dir, BOOT + NAME_BOX + NAME_BOX_CLOSE, MAP + 12)
        back.m.check("map-new")
        assertEquals(emptyList(), back.hooks.calls)
        assertNull(back.outcome)
    }

    @Test
    fun menuReplay() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT + MENU, MAP + 5)
        r.m.check("control-menu")
        assertEquals(155 to 92, r.m.ds.u16(0x680) to r.m.ds.u16(0x682))
        val back = replay(dir, BOOT + MENU + MENU_CLOSE, MAP + 12)
        back.m.check("map-new")
        // showMap's 494A(0) and the date redraw 494A(0xFF) after 1A8B each start song 1.
        assertEquals(listOf(1, 1), back.songs)
        assertNull(back.outcome)
    }

    @Test
    fun deterministic() {
        val dir = TestData.dataDirOrSkip() ?: return
        val log = BOOT + NAME_BOX + NAME_BOX_CLOSE + (MENU + MENU_CLOSE).map { (t, a) -> t + 12 to a }
        val a = replay(dir, log, MAP + 30)
        val b = replay(dir, log, MAP + 30)
        a.m.check("map-new")
        assertEquals(a.m.snapshot(), b.m.snapshot())
        assertEquals(listOf(1, 1), a.songs)
    }

    @Test
    fun quit() {
        val dir = TestData.dataDirOrSkip() ?: return
        val r = replay(dir, BOOT + listOf(MAP + 1 to GameAction.Char('q'.code), MAP + 5 to GameAction.Char('y'.code)), MAP + 9)
        assertEquals(BootOutcome.GameOver(MapOutcome.Quit), r.outcome)
        assertEquals(emptyList(), r.hooks.calls)
    }

    private companion object {
        const val MAP = 3100L + 0x2D0
        val BOOT = listOf(100L to GameAction.Confirm, 3100L to GameAction.Skip)

        /** Click (160,150): location 31 (sea, no fleet): `720B(31)`. */
        val NAME_BOX = listOf(
            MAP + 1 to GameAction.PointerMove(160, 150),
            MAP + 1 to GameAction.PointerButton(1, true),
            MAP + 2 to GameAction.PointerButton(1, false),
        )
        val NAME_BOX_CLOSE = listOf(
            MAP + 6 to GameAction.PointerButton(1, true),
            MAP + 7 to GameAction.PointerButton(1, false),
            MAP + 8 to GameAction.PointerMove(125, 114),
        )
        val MENU = listOf(MAP + 1 to GameAction.PointerMove(155, 92), MAP + 2 to GameAction.Cancel)
        val MENU_CLOSE = listOf(MAP + 6 to GameAction.Cancel, MAP + 7 to GameAction.PointerMove(125, 114))
    }
}

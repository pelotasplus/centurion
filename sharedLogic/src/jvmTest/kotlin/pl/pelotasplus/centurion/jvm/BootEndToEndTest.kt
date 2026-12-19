package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.play
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.OvlDgroup
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Real data, seed 4, Confirm at tick 100, boot to [pl.pelotasplus.centurion.boot.StrategicEntryStub]. */
class BootEndToEndTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private class Run(val m: GameMachine) {
        var handoff: IntArray? = null
        var handoffTick = -1L
        var t0 = -1L
        fun until(t: Long) { while (m.timer.now < t) m.tick() }
        fun toStub() { while (m.context != InputContext.StrategicMapStub) m.tick() }
    }

    private fun run(): Run? {
        val dir = TestData.dataDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val r = Run(GameMachine(ds, GameAssets.boot(ready)))
        r.m.start {
            play(r.m, onHandoff = { m ->
                r.handoffTick = m.timer.now
                r.handoff = m.display.screen.toArgb(m.display.dac.toPalette())
            })
        }
        while (r.m.ticks < 99) r.m.tick()
        r.m.post(GameAction.Confirm)
        r.m.tick()
        r.t0 = r.m.timer.now
        assertEquals(InputContext.Attract, r.m.context)
        return r
    }

    private fun Run.assertStub(golden: String) {
        assertEquals(m.timer.now, handoffTick)
        assertNull(compareGolden(assertNotNull(handoff), File(goldenDir, "$golden.png").path), golden)
        val screen = m.display.screen
        assertTrue((0 until 200).all { y -> (0 until 320).all { x -> screen.get(x, y) == 0 } }, "stub clear (DS:9AFA = DI = 0)")
        repeat(10) { m.tick() }
        assertEquals(InputContext.StrategicMapStub, m.context)
    }

    @Test
    fun noKeyReachesStubAtT0Plus6912() {
        val r = run() ?: return
        r.toStub()
        assertEquals(r.t0 + 6912, r.m.timer.now)
        r.assertStub("years-over-world")
    }

    @Test
    fun skipDuringTitleReachesStubOverTitle() {
        val r = run() ?: return
        r.until(r.t0 + 2999)
        r.m.post(GameAction.Skip)
        r.m.tick()
        r.toStub()
        // Box at the skip tick, then 0x2D0.
        assertEquals(r.t0 + 3000 + 0x2D0, r.m.timer.now)
        r.assertStub("years-over-title")
    }
}

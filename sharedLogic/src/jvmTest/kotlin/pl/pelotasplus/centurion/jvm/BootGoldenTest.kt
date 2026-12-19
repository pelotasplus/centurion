package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.picture.Palette
import pl.pelotasplus.centurion.render.toArgb
import pl.pelotasplus.centurion.state.OvlDgroup
import java.io.File
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Boot screens against `golden/` (provenance in golden/README.md); t0 = the tick the question's Enter is consumed. */
class BootGoldenTest {
    private val goldenDir = File(System.getProperty("centurion.golden.dir") ?: "golden")

    private class Boot(val m: GameMachine, val cmap: Palette) {
        var outcome: BootOutcome? = null
        var t0 = -1L
        fun answer() { m.post(GameAction.Confirm); m.tick(); t0 = m.timer.now }
        fun until(t: Long) { while (m.timer.now < t) m.tick() }
        fun key() { m.post(GameAction.Char('x'.code)); m.tick() }
        fun end() { while (outcome == null) m.tick(); assertEquals(BootOutcome.EnterStrategicMap, outcome) }
    }

    private fun boot(biosTicks: Long): Boot? {
        val dir = TestData.dataDirOrSkip() ?: return null
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks)) }
        val assets = GameAssets.boot(ready)
        return Boot(GameMachine(ds, assets), Palette.parseCmap(assets.cmap)).also { b -> b.m.start { b.outcome = bootInit(b.m) } }
    }

    private fun Boot.check(name: String, throughCmap: Boolean = false) {
        val argb = m.display.screen.toArgb(if (throughCmap) cmap else m.display.dac.toPalette())
        assertNull(compareGolden(argb, File(goldenDir, "$name.png").path), name)
        println("$name: %,d/%,d pixels equal".format(Locale.ROOT, argb.size, argb.size))
    }

    @Test
    fun questionAndTypedText() {
        (boot(4) ?: return).check("question-q65")
        val b = boot(3) ?: return
        b.check("question-q53")
        "xyzzy".forEach { b.m.post(GameAction.Char(it.code)); b.m.tick() }
        b.check("question-typed")
    }

    @Test
    fun attractWithoutKey() {
        val b = boot(3) ?: return
        b.answer()
        b.check("romulus")
        b.until(b.t0 + 1656)
        b.check("legend")
        b.until(b.t0 + 2664)
        b.check("title", throughCmap = true)
        for ((i, phase) in listOf(1, 2, 3, 4, 0).withIndex()) {
            b.until(b.t0 + 2664 + 5 * i)
            b.check("title-phase$phase")
        }
        b.until(b.t0 + 3024)
        b.check("credits-p1", throughCmap = true)
        b.end()
        assertEquals(b.t0 + 6912, b.m.timer.now)
        b.check("years-over-world")
    }

    @Test
    fun yearsOverRomulus() {
        val b = boot(3) ?: return
        b.answer()
        b.until(b.t0 + 10)
        b.key()
        b.end()
        b.check("years-over-romulus")
    }

    @Test
    fun yearsOverTitle() {
        val b = boot(4) ?: return
        b.answer()
        b.until(b.t0 + 2684)
        b.key()
        b.end()
        b.check("years-over-title")
    }
}

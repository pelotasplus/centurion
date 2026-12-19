package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.VgaDac
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AttractTest {
    private class Run(val m: GameMachine, val music: MutableList<String>) {
        var outcome: BootOutcome? = null
        var t0 = 0L
        val rel get() = m.timer.now - t0
        fun px(x: Int, y: Int) = m.display.screen.get(x, y)
        fun until(rel: Long) { while (this.rel < rel) m.tick() }
        /** The script sees [a] at [rel]. */
        fun at(rel: Long, a: GameAction) { until(rel - 1); m.post(a); m.tick() }
        fun dac(i: Int) = m.display.dac.get(i)
        fun slot(k: Int) = (m.ds.u16(0x46 + 4 * k + 2).toLong() shl 16) or m.ds.u16(0x46 + 4 * k).toLong()
    }

    private fun boot(): Run {
        val ds = SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val music = mutableListOf<String>()
        val sink = object : MusicSink {
            override fun play(song: Int) { music += "play($song)" }
            override fun stop() { music += "stop" }
        }
        val r = Run(GameMachine(ds, SyntheticBoot.assets(), sink), music)
        r.m.start { r.outcome = boot(r.m) }
        r.m.post(GameAction.Confirm)
        r.m.tick()
        r.t0 = r.m.timer.now
        return r
    }

    private val key = GameAction.Char('x'.code)
    private fun rgb(i: Int) = SyntheticBoot.ATTRACT_RGB.subList(3 * i, 3 * i + 3).let { Triple(it[0], it[1], it[2]) }
    private val cmap166 = Triple(498 % 64, 499 % 64, 500 % 64)

    // Legend line k: colour 6, x 5, y 5 + 8k (synthetic font 6 + 2).
    private fun Run.legend(k: Int) = px(5, 5 + 8 * k) == 6
    private fun Run.romulus() = px(0, 0) == SyntheticBoot.assets().romulus.pixels[0].toInt()
    private fun Run.world() = px(301, 10) == (10 * 320 + 301) % 250
    private fun Run.title() = px(0, 0x40) == SyntheticBoot.assets().title.pixels[0].toInt()
    // "Box line one": 12 glyphs of 5 → x 129; 2 lines of 8 centred on 99 → y 91; colour 15.
    private fun Run.box() = px(129, 91) == 15

    @Test
    fun qBoot08NoKeyTimeline() {
        val r = boot()
        assertEquals(InputContext.Attract, r.m.context)
        assertTrue(r.romulus())
        assertEquals(r.t0, r.slot(0))
        for (k in 0 until 8) {
            r.until(504L + 144 * k - 1)
            assertFalse(r.legend(k), "line $k early")
            r.m.tick()
            assertTrue(r.legend(k), "line $k")
            assertEquals(r.m.timer.now, r.slot(1))
        }
        r.until(2663)
        assertFalse(r.title())
        assertEquals(0, r.m.ds.u8(0x6AE6))
        r.m.tick()
        assertTrue(r.title() && r.world() && !r.legend(0))
        assertEquals(1, r.m.ds.u8(0x6AE6))
        for (n in 0 until 11) {
            r.until(3024L + 288 * n)
            assertEquals(r.m.timer.now, r.slot(1), "page $n")
            val w = 5 * "Role $n".length
            assertEquals(1, r.px(159 - w / 2, 0x2F), "page $n title")
            assertEquals(0, r.px(159 - 45 / 2, 91), "page $n names")
        }
        r.until(6191)
        assertFalse(r.box())
        r.m.tick()
        assertTrue(r.box())
        assertEquals(r.m.timer.now, r.slot(0))
        r.until(6911)
        assertNull(r.outcome)
        r.m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, r.outcome)
        assertEquals(InputContext.StrategicMapStub, r.m.context)
        assertEquals((0..4).map(::rgb), (162..166).map(r::dac))
        assertEquals(0, r.m.ds.u8(0x6AE6))
        assertEquals(r.t0 + 6909, (r.m.ds.u16(0x6AE4).toLong() shl 16) or r.m.ds.u16(0x6AE2).toLong())
        assertEquals(listOf("stop", "play(0)", "stop"), r.music)
    }

    @Test
    fun qBoot01PaletteStepsEvery5TicksMod4() {
        val r = boot()
        r.until(2664)
        val p1 = listOf(rgb(3), rgb(4), rgb(1), rgb(2), cmap166)
        val p2 = listOf(rgb(2), rgb(3), rgb(4), rgb(1), cmap166)
        val p3 = listOf(rgb(1), rgb(2), rgb(3), rgb(4), cmap166)
        val p0 = listOf(rgb(4), rgb(1), rgb(2), rgb(3), cmap166)
        for ((i, p) in listOf(p1, p2, p3, p0, p0).withIndex()) {
            r.until(2664L + 5 * i)
            assertEquals((i + 1) % 5, r.m.ds.u8(0x6AE6), "step $i")
            assertEquals(p, (162..166).map(r::dac), "step $i")
            r.m.tick()
            assertEquals((i + 1) % 5, r.m.ds.u8(0x6AE6), "no step at +1")
        }
    }

    @Test
    fun keyDuringRomulusShowsBoxOverRomulus() {
        val r = boot()
        r.at(10, key)
        assertTrue(r.box() && r.romulus())
        assertFalse(r.legend(0) || r.world())
        assertEquals(r.m.timer.now, r.slot(0))
        assertEquals(0L, r.slot(1)) // never marked
        r.until(729)
        assertNull(r.outcome)
        r.m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, r.outcome)
        assertEquals((0..4).map(::rgb), (162..166).map(r::dac))
    }

    @Test
    fun qBoot04KeyDuringLegendDrawsRemainingLinesAtOnce() {
        val r = boot()
        r.at(504L + 2 * 144 + 10, key)
        assertTrue((0 until 8).all { r.legend(it) })
        assertTrue(r.box() && !r.title())
        assertEquals(r.m.timer.now, r.slot(0))
    }

    @Test
    fun keyDuringTitleShowsBoxOverTitleWithoutCredits() {
        val r = boot()
        r.at(2700, key)
        assertTrue(r.box() && r.title())
        assertEquals(r.t0 + 1512, r.slot(1)) // last legend line; credits never marked slot 1
        r.until(2700 + 719)
        assertNull(r.outcome)
        r.m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, r.outcome)
        assertEquals((0..4).map(::rgb), (162..166).map(r::dac))
    }

    @Test
    fun keyDuringCreditsEndsPagesButNotTheBox() {
        val r = boot()
        val k = 3024L + 3 * 288 + 7
        r.at(k, key)
        assertTrue(r.box())
        assertEquals(r.t0 + 3024 + 3 * 288, r.slot(1))
        r.until(k + 719)
        assertNull(r.outcome)
        r.m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, r.outcome)
        assertEquals((0..4).map(::rgb), (162..166).map(r::dac))
    }

    @Test
    fun creditsPageFillClearsPreviousNames() {
        val r = boot()
        val ds = r.m.ds
        ds.w16(SyntheticBoot.CREDITS_DS + 2 * 3, ds.u16(SyntheticBoot.CREDITS_DS + 2 * 36)) // page 1 names = ""
        r.until(3024)
        assertEquals(0, r.px(159 - 45 / 2, 91))
        r.until(3024 + 288)
        assertEquals(1, r.px(159 - 5 * 6 / 2, 0x2F))
        assertEquals(0x1A, r.px(159 - 45 / 2, 91))
    }

    @Test
    fun paletteRestoreIsVgaOnly() {
        val ds = SyntheticBoot.ds()
        val dac = VgaDac.biosDefault()
        ds.w16(0x9B26, 1)
        PaletteCycle.restore(ds, dac)
        assertEquals(Triple(0, 0, 0), dac.get(162))
        ds.w16(0x9B26, 2)
        PaletteCycle.restore(ds, dac)
        assertEquals(rgb(0), dac.get(162))
    }

    @Test
    fun qBoot05ArrowDoesNotSkipClickDoes() {
        val r = boot()
        r.at(10, GameAction.Key(ScanCodes.KP8_UP, 0, true))
        r.m.post(GameAction.Key(ScanCodes.KP8_UP, 0, false))
        r.until(20)
        assertFalse(r.box())
        r.at(30, GameAction.PointerButton(1, true))
        assertTrue(r.box() && r.romulus())
        assertEquals(r.m.timer.now, r.slot(0))
    }

    @Test
    fun qBoot06TypeAheadSkipsRomulusAndBox() {
        val ds = SyntheticBoot.ds().also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val m = GameMachine(ds, SyntheticBoot.assets())
        var outcome: BootOutcome? = null
        m.start { outcome = boot(m) }
        for (c in "ab\rxy") m.keyboard.press(ScanCodes.A, c.code, 0)
        m.tick()
        assertEquals(BootOutcome.EnterStrategicMap, outcome)
        assertEquals(1L, m.timer.now)
        assertEquals(15, m.display.screen.get(129, 91))
    }
}

package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GameMachineTest {
    private fun startedDs(o: BootOptions = BootOptions(biosTicks = 4)) = SyntheticBoot.ds().also { MainStartup.apply(it, o) }

    @Test
    fun qBoot12SeedFromBiosTicks4() {
        val ds = startedDs()
        assertEquals(0 to 4, Rng(ds).state())
        assertEquals(65, Rng(ds).next(66))
        assertEquals(0x1B0F to 0xE6F9, Rng(ds).state())
    }

    @Test
    fun qBoot12SeedFromBiosTicks3() {
        val ds = startedDs(BootOptions(biosTicks = 3))
        assertEquals(53, Rng(ds).next(66))
        assertEquals(0x1B0F to 0xCBEA, Rng(ds).state())
    }

    @Test
    fun qBoot12SeedSplitsHighAndLowWords() {
        val ds = startedDs(BootOptions(biosTicks = 0x1800AF))
        assertEquals(0x18 to 0x00AF, Rng(ds).state())
    }

    @Test
    fun qBoot12BiosTicksFromLocalTime() {
        assertEquals(0, MainStartup.biosTicks(0))
        assertEquals(18, MainStartup.biosTicks(1_000))
        assertEquals(0xC0058, MainStartup.biosTicks(43_200_000))
        assertEquals(0x1800AF, MainStartup.biosTicks(86_399_999))
        assertEquals(0, MainStartup.biosTicks(86_400_000))
        assertEquals(0x1800AF, MainStartup.biosTicks(-1))
    }

    @Test
    fun mainPrologueDsWords() {
        val ds = startedDs()
        assertEquals(listOf(8, 0, 0xFF, 2, 0xA000, 0, 0), listOf(
            ds.u16(0x9AB2), ds.u16(0x9AB4), ds.u8(0x9AF8), ds.u16(0x9B26), ds.u16(0x9ABA), ds.u16(0x0698), ds.u16(0x0696),
        ))
        assertEquals(0xFFFF, ds.u16(0xBA))
        assertContentEquals(ds.bytes.copyOfRange(0x9AB6, 0x9AC8), ds.bytes.copyOfRange(0xC0D0, 0xC0E2))
        assertEquals(0, ds.u8(0x9AF9))
    }

    @Test
    fun mainPrologueRowTable() {
        val ds = startedDs()
        assertEquals(listOf(0, 0x140, 0xF8C0), listOf(ds.u16(0xAAD0), ds.u16(0xAAD2), ds.u16(0xAAD0 + 2 * 199)))
        assertEquals(0, ds.u16(0xAAD0 + 2 * 200))
    }

    @Test
    fun noMouseClearsDriverWord() {
        assertEquals(0, startedDs(BootOptions(biosTicks = 4, noMouse = true)).u16(0xBA))
    }

    private fun machine(o: BootOptions = BootOptions(biosTicks = 4)) = GameMachine(startedDs(o), SyntheticBoot.assets())

    @Test
    fun scriptFinishesAfterItsTicks() {
        val m = machine()
        m.start { repeat(3) { nextTick() } }
        m.tick(); m.tick()
        assertFalse(m.scheduler.isFinished)
        m.tick()
        assertTrue(m.scheduler.isFinished)
        assertEquals(3, m.ticks)
        assertEquals(3, m.timer.now)
    }

    @Test
    fun oneKeyEventPerTick() {
        val m = machine()
        val seen = mutableListOf<Pair<Long, Int>>()
        m.start { repeat(4) { nextTick(); m.keyboard.read().takeIf { it != 0 }?.let { seen += m.ticks to it } } }
        m.post(GameAction.Confirm); m.post(GameAction.Cancel)
        repeat(4) { m.tick() }
        assertEquals(listOf(1L to 0x0D, 2L to 0x1B), seen)
    }

    @Test
    fun pointerMovesCoalesceAndDoNotUseTheEventSlot() {
        val m = machine()
        m.post(GameAction.PointerMove(10, 10)); m.post(GameAction.Confirm); m.post(GameAction.PointerMove(30, 40))
        m.tick()
        m.mouse.poll()
        assertEquals(30 to 40, m.ds.u16(0xB6) to m.ds.u16(0xB8))
        assertEquals(0x0D, m.keyboard.read())
    }

    @Test
    fun cursorIsWiredToGfx() {
        val m = machine()
        assertSame(m.cursor, m.gfx.cursor)
    }

    @Test
    fun qBoot05ClickSkipsInAttractNotInCopyProtection() {
        val m = machine()
        assertEquals(InputContext.CopyProtection, m.context)
        m.post(GameAction.PointerButton(1, true)); m.post(GameAction.PointerButton(1, false))
        m.tick(); m.tick()
        assertEquals(0, m.keyboard.read())
        m.context = InputContext.Attract
        m.post(GameAction.PointerButton(1, true))
        m.tick()
        assertEquals(0x0D, m.keyboard.read())
        m.mouse.poll()
        assertEquals(1, m.ds.u16(0xB2))
    }

    @Test
    fun replayIsDeterministic() {
        val make = { machine().apply { context = InputContext.Attract } }
        val script: suspend GameScheduler.(GameMachine) -> Unit = { m ->
            while (true) {
                nextTick()
                val k = m.keyboard.read()
                if (k != 0) {
                    m.gfx.ds.w16(0x9AFA, m.rng.next(250))
                    m.gfx.fill(k, k, k + m.rng.next(40), k + 20)
                }
            }
        }
        val log = listOf(
            3L to GameAction.Char('a'.code), 3L to GameAction.Confirm,
            8L to GameAction.PointerMove(100, 50), 8L to GameAction.PointerButton(1, true),
            10L to GameAction.PointerButton(1, false), 10L to GameAction.Char('z'.code),
        )
        val a = runReplay(make, script, log, 40).snapshot()
        assertEquals(a, runReplay(make, script, log, 40).snapshot())
        assertNotEquals(a, runReplay(make, script, log + (4L to GameAction.Confirm), 40).snapshot())
    }

    @Test
    fun startupLeavesUnrelatedDsAlone() {
        val before = SyntheticBoot.ds()
        val after = DsImage(before.bytes.copyOf()).also { MainStartup.apply(it, BootOptions(biosTicks = 4)) }
        val changed = (0 until DsImage.SIZE).filter { before.bytes[it] != after.bytes[it] }
        assertTrue(changed.all { it in 0xC8..0xCB || it in 0x9AB2..0x9B27 || it in 0xAAD0..0xAC5F || it in 0xC0D0..0xC0E1 }, changed.map { it.toString(16) }.toString())
    }
}

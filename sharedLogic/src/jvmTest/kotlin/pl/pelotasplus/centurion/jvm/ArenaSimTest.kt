package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.ARENA_AI
import pl.pelotasplus.centurion.arena.ARENA_BLOCKS
import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_HITS
import pl.pelotasplus.centurion.arena.ARENA_MOOD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.ArenaSim
import pl.pelotasplus.centurion.arena.buyGladiators
import pl.pelotasplus.centurion.arena.fighterHp
import pl.pelotasplus.centurion.arena.fighterState
import pl.pelotasplus.centurion.arena.fighterX
import pl.pelotasplus.centurion.arena.loadShow
import pl.pelotasplus.centurion.arena.setFighterHp
import pl.pelotasplus.centurion.arena.setFighterState
import pl.pelotasplus.centurion.arena.setFighterX
import pl.pelotasplus.centurion.arena.setUpFighters
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.Rng
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `ov3:B7FE..BB3A`: scripted bouts between men bought on `slice63/up/entry.bin`; the numbers are `tools/arena.py`'s. */
class ArenaSimTest {
    private class CountingTimer(ds: DsImage) : PcTimer(ds) {
        /** How often the crowd's timer was started. */
        var crowdMarks = 0
        override fun mark(slot: Int) {
            if (slot == 1) crowdMarks++
            super.mark(slot)
        }
    }

    /** A pass and the tick it is on. */
    private data class At(val pass: Int, val tick: Int)

    /** A bout at 4 ticks a pass. [ticks] are those waited, [hits] (blocks too) come before the wait of their pass. */
    private class Bout(val ds: DsImage) {
        val songs = mutableListOf<Int>()
        private val timer = CountingTimer(ds)
        val sim = ArenaSim(ds, Rng(ds), timer) { songs += it }
        var passes = 0
        var ticks = 0
        var over = false
        val hits = mutableListOf<At>()
        val decays = mutableListOf<At>()

        val hp get() = ds.fighterHp(ARENA_P) to ds.fighterHp(ARENA_O)
        val x get() = ds.fighterX(ARENA_P) to ds.fighterX(ARENA_O)
        val close get() = abs(ds.fighterX(ARENA_P) - ds.fighterX(ARENA_O)) < 0x14
        val counts get() = ds.u16(ARENA_HITS) to ds.u16(ARENA_BLOCKS)

        private fun marked(at: At, into: MutableList<At>, step: () -> Boolean): Boolean {
            val before = timer.crowdMarks
            return step().also { repeat(timer.crowdMarks - before) { into += at } }
        }

        fun run(limit: Int, orders: () -> Int) = apply {
            while (!over && passes < limit) {
                passes++
                over = !sim.beginPass(orders)
                if (over) break
                marked(At(passes, ticks), hits) { sim.endPass(); true }
                repeat(4) { timer.tick() }
                ticks += 4
                over = !marked(At(passes, ticks), decays) { sim.cool() }
            }
        }
    }

    /** The bout after [player] and [opponent] (card slot, level) are bought; null (SKIPPED) without the data. */
    private fun bout(player: Pair<Int, Int>, opponent: Pair<Int, Int>): Bout? {
        val ready = readyOrSkip() ?: return null
        val ds = capture("slice63/up/entry.bin") ?: return null
        val scene = arenaScene(ready, ds)
        var bought = false
        val assets = loadShow(scene.m)
        scene.start { bought = buyGladiators(scene.m, assets) }
        scene.buy(ShowSpec("slice63/up", player, opponent))
        assertTrue(bought)
        setUpFighters(ds)
        return Bout(ds).apply { sim.start() }
    }

    private class Script(
        val player: Pair<Int, Int>, val opponent: Pair<Int, Int>, val attack: Int?,
        val passes: Int, val ticks: Int, val decays: Int, val start: Pair<Int, Int>, val end: Pair<Int, Int>, val crowd: Int,
        val counts: Pair<Int, Int>,
    )

    @Test
    fun scriptedBoutsEndAsInTheModel() {
        val scripts = listOf(
            Script(0 to 1, 4 to 0, 6, 187, 744, 2, 19 to 10, 18 to -2, 8, 7 to 0),
            Script(0 to 1, 4 to 0, 0x0A, 240, 960, 2, 19 to 10, 18 to 0, 7, 6 to 0),
            Script(0 to 3, 0 to 0, 6, 120, 480, 1, 23 to 10, 22 to -6, 9, 5 to 0),
            Script(0 to 3, 0 to 0, null, 1302, 5208, 4, 23 to 10, 0 to 10, 24, 23 to 0),
            Script(0 to 0, 4 to 3, 6, 235, 936, 2, 10 to 23, -2 to 19, 11, 7 to 1),
        )
        for ((n, s) in scripts.withIndex()) {
            val b = bout(s.player, s.opponent) ?: return
            assertEquals(s.start, b.hp, "bout $n: HP at the start")
            b.run(5000) { if (s.attack == null) 0 else if (b.close) s.attack else LEFT }
            assertTrue(b.over, "bout $n is over")
            assertEquals(
                listOf(s.passes, s.ticks, s.decays, s.end, s.crowd, s.counts),
                listOf(b.passes, b.ticks, b.decays.size, b.hp, b.ds.u16(ARENA_CROWD), b.counts),
                "bout $n: passes, ticks, decays, HP, crowd, hits and blocks",
            )
            assertEquals(s.counts.first + s.counts.second, b.hits.size, "bout $n: the crowd's timer starts at each")
        }
    }

    @Test
    fun Q_ARENA_08_theCrowdCoolsOnThe55thPass() {
        val b = bout(0 to 1, 4 to 0) ?: return
        val crowd = b.ds.u16(ARENA_CROWD)
        b.run(54) { 0 }
        assertEquals(emptyList(), b.decays)
        b.run(55) { 0 }
        assertEquals(listOf(At(55, 220)), b.decays)
        assertEquals(crowd - 1, b.ds.u16(ARENA_CROWD))
        assertEquals(0 to 0, b.counts)
    }

    @Test
    fun Q_ARENA_08_theCrowdCoolsOnThe54thPassAfterAHit() {
        val b = bout(0 to 3, 4 to 0) ?: return
        b.run(300) { if (b.hits.isNotEmpty()) RIGHT else if (b.close) SHORT else LEFT }
        assertEquals(300, b.passes)
        assertEquals(listOf(At(96, 380)), b.hits)
        assertEquals(listOf(At(55, 220), At(150, 600), At(205, 820), At(260, 1040)), b.decays)
        assertEquals(1 to 0, b.counts)
        assertEquals(23 to 6, b.hp)
        assertEquals(2, b.ds.u16(ARENA_CROWD))
    }

    /** Man 9 has personality 2: he guards while the player is far (`ov3:BD32`). */
    @Test
    fun Q_ARENA_09_anIdlePlayerIsLeftAlone() {
        val b = bout(0 to 1, 4 to 0) ?: return
        b.run(20_000) { 0 }
        assertEquals(20_000 to false, b.passes to b.over)
        assertEquals(192 to 127, b.x)
        assertEquals(19 to 10, b.hp)
        assertEquals(0 to 0, b.counts)
    }

    /** `ov3:BDDD`, never reached in play: a near cat walks (1), but beyond 122h it jumps (3), and draws no number. */
    @Test
    fun catTurnsAtTheWall() {
        fun stateAt(x: Int): Int? {
            val b = bout(0 to 3, 0 to 0) ?: return null
            b.ds.setFighterHp(ARENA_O, 10)
            b.ds.setFighterX(ARENA_O, x)
            b.ds.setFighterX(ARENA_P, x + 0x17)
            b.ds.w8(ARENA_AI, 0x1D) // the next look is a decision
            val rng = b.sim.rng.state()
            assertTrue(b.sim.beginPass { 0 })
            assertEquals(0, b.ds.u8(ARENA_AI))
            assertEquals(rng, b.sim.rng.state(), "no draw")
            return b.ds.fighterState(ARENA_O)
        }
        assertEquals(3, stateAt(0x123) ?: return)
        assertEquals(1, stateAt(0x122))
    }

    /** The first pass of a new bout with the men at these x, O ready to decide. */
    private fun firstPass(opponent: Pair<Int, Int>, xP: Int, xO: Int, held: Int = 0, hpO: Int = 10): DsImage? {
        val b = bout(0 to 3, opponent) ?: return null
        b.ds.setFighterX(ARENA_P, xP)
        b.ds.setFighterX(ARENA_O, xO)
        b.ds.setFighterHp(ARENA_O, hpO)
        b.ds.w8(ARENA_AI, 0x1D)
        assertTrue(b.sim.beginPass { held })
        return b.ds
    }

    /** `ov3:B937`, `B946`: at the wall itself an order out is refused. */
    @Test
    fun thePlayerStopsAtTheWalls() {
        fun state(x: Int, held: Int) = firstPass(4 to 0, x, 0x10, held)?.fighterState(ARENA_P)
        assertEquals(2, state(0x121, RIGHT) ?: return)
        assertEquals(0, state(0x122, RIGHT))
        assertEquals(1, state(0x1F, LEFT))
        assertEquals(0, state(0x1E, LEFT))
    }

    /** `ov3:BCA4`: man 9 (personality 2) advances from 24h on, farther away he guards. */
    @Test
    fun nearIsUpTo24h() {
        fun state(distance: Int) = firstPass(4 to 0, 0xC0, 0xC0 - distance)?.fighterState(ARENA_O)
        assertEquals(1, state(0x24) ?: return)
        assertTrue(state(0x25) in 5..7)
    }

    /** `ov3:BD58..BD77`: with 5 HP left a cat backs off, but not from beyond the wall. */
    @Test
    fun aHurtCatBacksOffToTheWall() {
        fun state(x: Int, hp: Int) = firstPass(0 to 0, 0xC0, x, hpO = hp)?.fighterState(ARENA_O)
        assertEquals(1, state(0x1E, 6) ?: return)
        assertEquals(2, state(0x1E, 5))
        assertEquals(3, state(0x1D, 5))
    }

    /** `ov3:B8CD` falls through to `B8D2`: the last pass still takes an order, but nobody moves. */
    @Test
    fun theLastPassStillTakesAnOrder() {
        val b = bout(0 to 1, 4 to 0) ?: return
        b.ds.setFighterState(ARENA_O, 0xFF)
        val x = b.x
        var asked = 0
        assertFalse(b.sim.beginPass { asked++; LEFT })
        assertEquals(1, asked)
        assertEquals(1, b.ds.fighterState(ARENA_P))
        assertEquals(x, b.x)
    }

    @Test
    fun crowdSongs() {
        val b = bout(0 to 1, 4 to 0) ?: return
        val ds = b.ds
        fun change(d: Int, times: Int, mood: Int, vararg songs: Int) {
            b.songs.clear()
            repeat(times) { b.sim.crowd(d) }
            assertEquals(mood to songs.toList(), ds.u16(ARENA_MOOD) to b.songs, "$times times $d")
        }
        assertEquals(1, ds.u16(ARENA_MOOD))
        change(1, 3, 1)
        change(-1, 1, 1) // one the other way: the rises count from 0 again
        change(1, 3, 1)
        change(1, 1, 2, 6)
        change(1, 4, 2, 6)
        change(-1, 3, 2)
        change(-1, 1, 1, 5)
        change(-1, 4, 0, 7)
        change(-1, 4, 0, 7)
        assertEquals(1, ds.u16(ARENA_CROWD)) // 3 + 11 - 13
        change(-1, 4, 0, 7)
        assertEquals(0, ds.u16(ARENA_CROWD))
        change(5, 4, 1, 5)
        change(5, 4, 2, 6)
        assertEquals(0x1E, ds.u16(ARENA_CROWD))
    }

    @Test
    fun aForkRunsOnItsOwn() {
        val b = bout(0 to 1, 4 to 0) ?: return
        b.run(100) { if (b.close) SHORT else LEFT }
        val before = b.ds.bytes.copyOf()
        val fork = b.sim.fork()
        fun ArenaSim.pass() {
            assertTrue(beginPass { LEFT })
            endPass()
            repeat(4) { timer.tick() }
            assertTrue(cool())
        }
        repeat(50) { fork.pass() }
        assertTrue(before.contentEquals(b.ds.bytes), "the fork does not touch the original")
        repeat(50) { b.sim.pass() }
        assertTrue(fork.ds.bytes.contentEquals(b.ds.bytes), "the timers outside DS are copied too")
    }

    private companion object {
        /** `DS:00A2`: back, advance, short attack. */
        const val RIGHT = 1
        const val LEFT = 2
        const val SHORT = 6
    }
}

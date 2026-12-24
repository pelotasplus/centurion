package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.battle.CAREER_ROMAN_LOST
import pl.pelotasplus.centurion.battle.GRID_SIZE
import pl.pelotasplus.centurion.battle.STATE_GONE
import pl.pelotasplus.centurion.battle.STATE_PANICKED
import pl.pelotasplus.centurion.battle.battleGridBase
import pl.pelotasplus.centurion.battle.battleUnitCount
import pl.pelotasplus.centurion.battle.landBattle
import pl.pelotasplus.centurion.battle.unitDepth
import pl.pelotasplus.centurion.battle.unitMen
import pl.pelotasplus.centurion.battle.unitState
import pl.pelotasplus.centurion.battle.unitType
import pl.pelotasplus.centurion.battle.unitWidth
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.debug.DebugMenu
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.naval.navalHullSigned
import pl.pelotasplus.centurion.naval.seaDuel
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.text.FontLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real battles on land and at sea come to their end with the helpers used at every point. */
class EventHelpersPlayTest {
    private class Game(ready: LoadResult.Ready, seed: Int) {
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 0)) }
        val m = GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready))
        val s = GameState(ds)
        val menu = DebugMenu(m)
        val used = mutableSetOf<String>()

        init {
            ds.w16(0x00C8, seed)
            ds.w16(0x00CA, 0xE6F9)
            for (k in 0 until 4) ds.w8(LEVELS + k, seed % 4)
            m.display.dac.loadCmap(m.assets.cmap)
            m.gfx.selectFont(FontLoader.FONT0_DESCRIPTOR_DS)
            m.cursor.setSprite(m.assets.init[0], 0)
            m.cursor.show()
            m.context = InputContext.StrategicMap
        }

        /** Each of [ids] that is not grey, once; all are looked at. */
        fun use(ids: Set<String>?) {
            val point = m.debugPoint ?: return
            val rng = m.rng.state()
            for (h in menu.helpers()) {
                h.value(ds, point, 0)
                if (ids != null && h.id !in ids || h.why(ds, point, 0) != null) continue
                menu.run(h)
                used += h.id
            }
            assertEquals(rng, m.rng.state())
        }

        fun until(what: String, limit: Int = 30_000, each: () -> Unit = {}, done: () -> Boolean) {
            var n = 0
            while (!done()) {
                assertTrue(n++ < limit, "$what: not after $limit ticks, in ${m.context}, '${ds.cstr(MESSAGE)}'")
                each()
                m.tick()
            }
        }

        fun u32(at: Int) = ds.u16(at).toLong() or (ds.u16(at + 2).toLong() shl 16)
    }

    private fun Game.goneMen() = (1 until ds.battleUnitCount()).filter { ds.unitState(it) == STATE_GONE }.associateWith(ds::unitMen)

    /** A unit that stands has all its cells: else nobody can hit or click it. */
    private fun Game.assertOnTheirCells(what: String) {
        val cells = (0 until GRID_SIZE).groupingBy { ds.u8(ds.battleGridBase() + it) }.eachCount()
        for (i in 1 until ds.battleUnitCount()) if (ds.unitMen(i) > 0 && ds.unitState(i) < STATE_PANICKED) {
            assertEquals(ds.unitWidth(ds.unitType(i)) * ds.unitDepth(ds.unitType(i)), cells[i], "$what: the cells of unit $i")
        }
    }

    /**
     * [ids]: the helpers used, null for all; [every]: at each point, or only at some. The legion attacks again and again:
     * refilled units that only stand there can hold out for ever.
     */
    private fun battle(ready: LoadResult.Ready, seed: Int, ids: Set<String>? = null, every: Int = 1): Set<String> {
        val g = Game(ready, seed)
        val m = g.m
        val s = g.s
        val what = "battle $seed, ${ids ?: "all"}, every $every"
        val (inf, cav) = listOf(4200 to 0, 3000 to 300, 5000 to 600, 1500 to 100)[seed % 4]
        s.setInfantry(LEGION, inf)
        s.setCavalry(LEGION, cav)
        s.setLegionCourage(LEGION, 40)
        val lost = g.u32(CAREER_ROMAN_LOST)
        var won: Boolean? = null
        m.start { won = landBattle(m, PROVINCES[seed % PROVINCES.size], LEGION, NONE) }
        m.tick()
        m.char('b')
        m.char('1')
        g.until("$what: the start") { m.debugPoint == DebugPoint.Battle(LEGION) }
        var n = 0
        g.until("$what: the end", each = {
            if (m.debugPoint == null) {
                m.click(160, 100) // the report
            } else {
                val gone = g.goneMen()
                if (++n % every == 0) g.use(ids)
                assertEquals(gone, g.goneMen(), what)
                g.assertOnTheirCells(what)
                if (n % 1200 == 0) {
                    m.char(' ')
                    g.until("$what: the bar", 100) { m.cursor.visible }
                    m.char('m')
                    m.click(160, 100)
                }
            }
        }) { won != null }
        val men = if (s.legionActive(LEGION)) s.infantry(LEGION) + s.cavalry(LEGION) else 0
        assertTrue(men == 0 || s.infantry(LEGION) <= inf && s.cavalry(LEGION) <= cav, what)
        assertEquals((inf + cav - men).toLong(), g.u32(CAREER_ROMAN_LOST) - lost, "$what: the casualties")
        assertTrue(s.legionCourage(LEGION) <= 99, what)
        return g.used
    }

    @Test
    fun battlesPlayToTheirEnd() {
        val ready = readyOrSkip() ?: return
        val used = (0 until 4).flatMap { battle(ready, it) }.toSet()
        assertEquals(setOf("steady", "reinforce", "shake"), used - "back")
        // With the best morale hardly anyone runs.
        for (every in listOf(1, 120)) {
            val back = (0 until 8).flatMap { battle(ready, it, setOf("back"), every) }
            assertTrue(back.isNotEmpty(), "nobody was brought back, every $every")
        }
    }

    private fun duel(ready: LoadResult.Ready, seed: Int, ids: Set<String>? = null): Set<String> {
        val g = Game(ready, seed)
        val what = "duel $seed, ${ids ?: "all"}"
        val m = g.m
        val s = g.s
        val aboard = seed % 2 == 0
        // The enemy sails one kind: the game's own rolls never sink the others.
        val fleets = mapOf(0 to listOf(4, 3, 2), 3 to List(3) { if (it == seed % 3) 6 else 0 })
        for ((f, ships) in fleets) {
            s.setFleetLoc(f, 33)
            s.setFleetHome(f, if (f == 0) 0 else 1)
            s.setFleetStatus(f, 0)
            s.setFleetLegion(f, NONE)
            ships.forEachIndexed { kind, n -> s.setShips(f, kind, n) }
        }
        s.setInfantry(LEGION, 800)
        s.setCavalry(LEGION, 0)
        if (aboard) {
            s.setFleetLegion(0, LEGION)
            s.setLegionFleet(LEGION, 0)
        }
        var outcome: Int? = null
        m.start { outcome = seaDuel(m, 0, 3) }
        m.char("tqg"[seed % 3])
        m.char(' ')
        g.until("$what: the start", 100) { m.debugPoint == DebugPoint.Sea(0) }
        var n = 0
        g.until("$what: the end", each = {
            val alive = (0..1).all { m.ds.navalHullSigned(it) > 0 }
            g.use(ids)
            assertEquals(alive, (0..1).all { m.ds.navalHullSigned(it) > 0 }, what)
            // Fire pots; again after the tides; and through every box.
            if (++n % 40 == 0) m.char(if (n % 80 == 0) 'y' else ' ')
        }) { outcome != null }
        assertTrue(outcome in 1..4, what)
        for ((f, ships) in fleets) ships.forEachIndexed { kind, before -> assertTrue(s.ships(f, kind) in 0..before, "$what: ships of $f") }
        assertTrue(s.infantry(LEGION) in 0..800, what)
        return g.used
    }

    @Test
    fun duelsPlayToTheirEnd() {
        val ready = readyOrSkip() ?: return
        val used = (0 until 6).flatMap { duel(ready, it) + duel(ready, it, setOf("damage")) }.toSet()
        assertEquals(setOf("repair", "fire", "crew", "damage"), used)
    }

    private companion object {
        const val LEGION = 0
        val PROVINCES = listOf(11, 5, 8, 14)
    }
}

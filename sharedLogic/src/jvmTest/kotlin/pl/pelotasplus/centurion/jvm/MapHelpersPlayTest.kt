package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.arena.MEN
import pl.pelotasplus.centurion.arena.manStatus
import pl.pelotasplus.centurion.arena.setManStatus
import pl.pelotasplus.centurion.debug.DebugMenu
import pl.pelotasplus.centurion.debug.DebugPoint
import pl.pelotasplus.centurion.debug.Helper
import pl.pelotasplus.centurion.debug.Pick
import pl.pelotasplus.centurion.debug.numeral
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveChunks
import pl.pelotasplus.centurion.state.SaveReadResult
import pl.pelotasplus.centurion.strategic.CAVALRY_CAP
import pl.pelotasplus.centurion.strategic.INFANTRY_CAP
import pl.pelotasplus.centurion.strategic.LAST_SHOW
import pl.pelotasplus.centurion.strategic.LEGION_SLOTS
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.ROME_FLEETS
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.romanNumeral
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Real games go on after the map's helpers. */
class MapHelpersPlayTest {
    private class Game(val m: GameMachine, val events: List<String>) {
        val s = GameState(m.ds)
        val menu = DebugMenu(m)
        val onMap get() = m.debugPoint == DebugPoint.Map

        /** Every record the helper may be used on. */
        fun records(h: Helper) = when (h.pick) {
            Pick.None -> 0..0
            Pick.Province -> 0 until GameState.PROVINCE_COUNT
            Pick.Legion -> 0 until LEGION_SLOTS
            Pick.Fleet -> 0 until ROME_FLEETS
        }.filter { h.why(m.ds, DebugPoint.Map, it) == null }

        /** Each helper on the first record that takes it; the ids of those that found one. */
        fun useAll(except: Set<String> = emptySet()): List<String> = menu.helpers().filter { it.id !in except }.mapNotNull { h ->
            val lines = menu.log.size
            records(h).firstOrNull()?.let { menu.run(h, it) }
            h.id.takeIf { menu.log.size > lines }
        }

        fun close() {
            menu.closed()
            repeat(10) { m.tick() }
        }

        fun type(keys: String) = keys.forEach { m.char(it) }

        /** End Turn and a click on each of its boxes. */
        fun endTurn() {
            m.char('E')
            var n = 0
            while (!onMap) {
                assertTrue(n++ < 200, "the turn does not end")
                m.click(160, 100)
                repeat(10) { m.tick() }
            }
        }

        fun assertConsistent(what: String) {
            for (k in 0 until LEGION_SLOTS) {
                if (!s.legionActive(k)) continue
                val type = s.legionType(k)
                assertTrue(type in 0..2 && s.legionStatus(k) in 0..2 && s.legionCourage(k) <= 99, "$what, legion $k")
                assertTrue(s.infantry(k) <= m.ds.u16(INFANTRY_CAP + 2 * type), "$what, infantry of $k")
                assertTrue(s.cavalry(k) <= m.ds.u16(CAVALRY_CAP + 2 * type), "$what, cavalry of $k")
                val f = s.legionFleet(k)
                if (f == NONE) {
                    assertTrue(s.provinceStatus(s.legionLoc(k)) != 0, "$what, legion $k is not in Rome's land")
                } else {
                    assertTrue(s.fleetActive(f), "$what, legion $k without its fleet")
                    assertEquals(k to s.fleetLoc(f), s.fleetLegion(f) to s.legionLoc(k), "$what, legion $k aboard")
                }
            }
            for (f in 0 until ROME_FLEETS) if (s.fleetActive(f)) {
                assertTrue(s.fleetLoc(f) in GameState.PROVINCE_COUNT..36 && s.fleetStatus(f) in 0..2, "$what, fleet $f")
                assertTrue((0..2).all { s.ships(f, it) <= 999 }, "$what, ships of $f")
            }
        }
    }

    /** The map of [save] (null: a new game), changed so that every helper has something to do. */
    private fun game(save: String?, saves: MemorySaveStorage = MemorySaveStorage()): Game? {
        var battles = 0
        val hooks = ScriptedHooks(land = { _, _, _ -> battles++ % 2 == 0 }, duel = { _, _ -> listOf(2, 4, 0)[battles++ % 3] })
        val run = mapLoop(hooks = hooks, saves = saves) { run ->
            if (save != null) run.loadSave(save)
            val ds = run.m.ds
            val s = GameState(ds)
            s.popularity = minOf(s.popularity, 80)
            ds.w16(LAST_SHOW, s.turn)
            for (p in s.foreign()) s.setRevolt(p, NONE)
            for (k in 0 until LEGION_SLOTS) if (s.legionActive(k)) {
                s.setLegionStatus(k, 1)
                s.setLegionCourage(k, 70)
                s.setInfantry(k, s.infantry(k) * 3 / 4)
            }
            for (f in 0 until ROME_FLEETS) if (s.fleetActive(f)) s.setFleetStatus(f, 1)
            for (man in 0 until MEN) ds.setManStatus(man, man % 2)
            redrawMap(run.m, NONE)
        } ?: return null
        return Game(run.m, hooks.calls).also { assertTrue(it.onMap) }
    }

    @Test
    fun anEditedGameSavesAndLoads() {
        val saves = MemorySaveStorage()
        val g = game("0.CSV", saves) ?: return
        assertEquals(ALL, g.useAll())
        assertTrue((0 until MEN).all { g.m.ds.manStatus(it) == 0 })
        g.close()
        val edited = SaveChunks.gather(g.m.ds)
        g.m.esc()
        g.type("s5Rich")
        g.m.key(GameAction.Confirm)
        repeat(20) { g.m.tick() }
        assertTrue(g.onMap)
        val saved = assertIs<SaveReadResult.Ok>(saves.read(4)).bytes
        assertContentEquals(edited.drop(DESCRIPTION_END), saved.drop(DESCRIPTION_END))

        g.m.esc()
        g.type("n")
        repeat(20) { g.m.tick() }
        assertFalse(g.m.debugModified)
        assertFalse(saved.contentEquals(SaveChunks.gather(g.m.ds)))
        g.m.esc()
        g.type("l5")
        repeat(20) { g.m.tick() }
        assertTrue(g.onMap)
        assertEquals(24, SaveChunks.table(g.m.ds).size)
        assertContentEquals(saved, SaveChunks.gather(g.m.ds))
        assertTrue(g.m.debugModified)
    }

    @Test
    fun anEditedGamePlaysTenTurns() {
        val events = mutableListOf<String>()
        for (save in listOf("0.CSV", "1.CSV", "2.CSV")) {
            val g = game(save) ?: return
            val used = g.useAll(except = PRESTIGE)
            if (save == "0.CSV") assertEquals(ALL - PRESTIGE, used)
            g.close()
            g.assertConsistent(save)
            assertTrue(g.s.foreign().isNotEmpty(), save)
            val turn = g.s.turn
            repeat(10) {
                g.endTurn()
                g.assertConsistent("$save, turn ${g.s.turn}")
            }
            assertEquals(turn + 10, g.s.turn, save)
            events += g.events
        }
        assertTrue(events.any { "landBattle" in it } && events.any { "seaDuel" in it }, "$events")
    }

    @Test
    fun noHelperWinsOrLosesTheGame() {
        for (oneLeft in listOf(false, true)) for (save in listOf(null, "0.CSV")) {
            val g = game(save) ?: return
            if (oneLeft) {
                for (p in g.s.foreign().dropLast(1)) g.s.setProvinceStatus(p, 1)
                g.s.rank = 6
                g.s.prestige = 185
            }
            val used = mutableSetOf<String>()
            for (h in g.menu.helpers()) for (i in g.records(h)) {
                if (h.why(g.m.ds, DebugPoint.Map, i) != null) continue // an earlier record has changed it
                g.menu.run(h, i)
                used += h.id
                g.close()
                assertTrue(g.onMap, "${h.id} on $i")
            }
            // A new game has no fleet, and with one province left nothing can be made Roman.
            val none = (if (save == null) setOf("ships", "fleet") else emptySet()) + if (oneLeft) setOf("roman") else emptySet()
            assertEquals(ALL.toSet() - none, used, "$save, one left $oneLeft")
        }
    }

    @Test
    fun theNumeralsAreTheGames() {
        val g = game(null) ?: return
        for (n in 0..255) assertEquals(romanNumeral(g.m.ds, n), numeral(n))
    }

    private companion object {
        val ALL = listOf(
            "money", "money1000", "popularity", "rank", "prestige", "games", "on", "back",
            "roman", "status", "calm", "manpower", "talk",
            "strength", "courage", "legion", "ships", "fleet", "free",
        )
        val PRESTIGE = setOf("rank", "prestige")

        fun GameState.foreign() = (0 until GameState.PROVINCE_COUNT).filter { provinceStatus(it) == 0 }

        /** The version and the save's name. */
        const val DESCRIPTION_END = 52
    }
}

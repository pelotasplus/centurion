package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.battle.BATTLE_COUNT
import pl.pelotasplus.centurion.battle.BATTLE_GRID
import pl.pelotasplus.centurion.battle.BATTLE_PENDING
import pl.pelotasplus.centurion.battle.BATTLE_UNITS
import pl.pelotasplus.centurion.battle.BattleSim
import pl.pelotasplus.centurion.battle.CAV
import pl.pelotasplus.centurion.battle.COHORT_MIN
import pl.pelotasplus.centurion.battle.ELE
import pl.pelotasplus.centurion.battle.END_COUNTER
import pl.pelotasplus.centurion.battle.GEN
import pl.pelotasplus.centurion.battle.GRID_SIZE
import pl.pelotasplus.centurion.battle.HEAP_GRID
import pl.pelotasplus.centurion.battle.HEAP_PENDING
import pl.pelotasplus.centurion.battle.HEAP_UNITS
import pl.pelotasplus.centurion.battle.INF
import pl.pelotasplus.centurion.battle.STATE_GONE
import pl.pelotasplus.centurion.battle.STATE_ORDERS
import pl.pelotasplus.centurion.battle.STATE_PANICKED
import pl.pelotasplus.centurion.battle.STATE_PLACED
import pl.pelotasplus.centurion.battle.STATE_RELEASED
import pl.pelotasplus.centurion.battle.UNIT_DEPTH
import pl.pelotasplus.centurion.battle.UNIT_WIDTH
import pl.pelotasplus.centurion.battle.U_MORALE
import pl.pelotasplus.centurion.battle.U_ORDER1
import pl.pelotasplus.centurion.battle.U_STATE
import pl.pelotasplus.centurion.battle.setUnitFacing
import pl.pelotasplus.centurion.battle.setUnitMen
import pl.pelotasplus.centurion.battle.setUnitMorale
import pl.pelotasplus.centurion.battle.setUnitOrder
import pl.pelotasplus.centurion.battle.setUnitSide
import pl.pelotasplus.centurion.battle.setUnitState
import pl.pelotasplus.centurion.battle.setUnitType
import pl.pelotasplus.centurion.battle.setUnitX
import pl.pelotasplus.centurion.battle.setUnitY
import pl.pelotasplus.centurion.battle.unitAddr
import pl.pelotasplus.centurion.battle.unitMen
import pl.pelotasplus.centurion.battle.unitMorale
import pl.pelotasplus.centurion.battle.unitSide
import pl.pelotasplus.centurion.battle.unitState
import pl.pelotasplus.centurion.battle.unitType
import pl.pelotasplus.centurion.battle.unitX
import pl.pelotasplus.centurion.naval.NAVAL_BASE_HULL
import pl.pelotasplus.centurion.naval.NAVAL_BURNING
import pl.pelotasplus.centurion.naval.NAVAL_CREW
import pl.pelotasplus.centurion.naval.NAVAL_HULL
import pl.pelotasplus.centurion.naval.NAVAL_KIND
import pl.pelotasplus.centurion.naval.navalCrew
import pl.pelotasplus.centurion.naval.navalHull
import pl.pelotasplus.centurion.naval.navalHullSigned
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHIP_MEN
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventHelpersTest {
    /** Bytes the helpers must leave alone are 5A. */
    private abstract class World(val point: DebugPoint, val helpers: List<Helper>) {
        val ds = DsImage(ByteArray(DsImage.SIZE) { 0x5A })
        val s = GameState(ds)

        fun helper(id: String) = helpers.singleOrNull { it.id == id } ?: error("no helper $id")
        fun why(id: String) = helper(id).why(ds, point, 0)
        fun value(id: String) = helper(id).value(ds, point, 0)
        fun refuses(id: String) = assertNotNull(why(id), id)

        fun click(id: String) {
            assertNull(why(id), id)
            helper(id).apply!!(ds, point, 0)
        }

        /** As the panel does it: only what is not grey. */
        fun clickAll(times: Int, after: (String) -> Unit) = repeat(times) {
            for (h in helpers) {
                if (why(h.id) == null) click(h.id)
                after(h.id)
            }
        }

        /** [writes]: address to the byte's old and new value. Nothing else may change. */
        fun writes(id: String, vararg writes: Pair<Int, Pair<Int, Int>>) {
            val expected = ds.bytes.copyOf()
            for ((at, w) in writes) {
                assertEquals(w.first, ds.u8(at), "$id: before at ${at.toString(16)}")
                expected[at] = w.second.toByte()
            }
            click(id)
            assertEquals(emptyList(), expected.indices.filter { expected[it] != ds.bytes[it] }.map { it.toString(16) }, id)
        }
    }

    /** Legion 3, 1000 + 200 men in units of at most 400 and 150, against elephants and infantry. */
    private class Land : World(DebugPoint.Battle(LEGION), BATTLE_HELPERS) {
        val sim = BattleSim(ds)

        init {
            for ((type, size) in listOf(CAV to (2 to 2), ELE to (2 to 3), INF to (2 to 2), GEN to (1 to 2))) {
                ds.w8(UNIT_WIDTH + type, size.first)
                ds.w8(UNIT_DEPTH + type, size.second)
            }
            ds.w16(BATTLE_UNITS, HEAP_UNITS)
            ds.w16(BATTLE_PENDING, HEAP_PENDING)
            ds.w16(BATTLE_GRID, HEAP_GRID)
            for (k in 0 until GRID_SIZE) ds.w8(HEAP_GRID + k, 0)
            ds.w8(END_COUNTER, 0)
            ds.w8(LEVELS, 1)
            ds.w16(COHORT_MIN + 2, 400)
            s.setInfantry(LEGION, 1000)
            s.setCavalry(LEGION, 200)
            s.setLegionCourage(LEGION, 60)
            ds.w16(BATTLE_COUNT, 8)
            unit(1, 0, CAV, 100)
            unit(2, 0, INF, 300)
            unit(3, 0, INF, 120)
            unit(4, 0, GEN, 5)
            unit(5, 1, ELE, 20)
            unit(6, 1, INF, 450)
            unit(7, 1, GEN, 5)
        }

        fun unit(i: Int, side: Int, type: Int, men: Int) {
            ds.setUnitSide(i, side)
            ds.setUnitType(i, type)
            ds.setUnitMen(i, men)
            ds.setUnitMorale(i, 60)
            ds.setUnitState(i, STATE_ORDERS)
            ds.setUnitFacing(i, 1)
            ds.setUnitX(i, 5 + 4 * i)
            ds.setUnitY(i, 20)
            sim.place(i)
        }

        fun at(i: Int, field: Int) = ds.unitAddr(i) + field
        fun men(vararg units: Int) = units.map(ds::unitMen)
        fun states(state: Int, vararg units: Int) = units.forEach { ds.setUnitState(it, state) }
        fun stand(side: Int) = (1..7).any {
            ds.unitSide(it) == side && ds.unitMen(it) > 0 && ds.unitType(it) != GEN && ds.unitState(it) < STATE_PANICKED
        }
    }

    /** Fleet 1 with a legion aboard: a quinquereme against a galleon. */
    private class Sea : World(DebugPoint.Sea(1), SEA_HELPERS) {
        init {
            for ((kind, hull) in listOf(30, 45, 60).withIndex()) ds.w8(NAVAL_BASE_HULL + kind, hull)
            for ((kind, men) in listOf(50, 100, 200).withIndex()) ds.w8(SHIP_MEN + kind, men)
            s.setFleetLegion(1, 2)
            ds.w8(NAVAL_KIND, 2)
            ds.w8(ROME + NAVAL_KIND, 1)
            hulls(20, 50)
            ds.w16(NAVAL_CREW, 200)
            ds.w16(NAVAL_CREW + 2, 33)
            ds.w8(ROME + NAVAL_BURNING, 17)
        }

        fun hulls(rome: Int, enemy: Int) {
            ds.w8(ROME + NAVAL_HULL, rome)
            ds.w8(NAVAL_HULL, enemy)
        }
    }

    private fun land(test: Land.() -> Unit) = Land().test()

    private fun sea(test: Sea.() -> Unit) = Sea().test()

    @Test
    fun steadyTheLegion() = land {
        ds.setUnitMorale(3, 0)
        states(STATE_PLACED, 1)
        states(STATE_RELEASED, 3)
        assertEquals("morale 0 to 60", value("steady"))
        writes("steady", at(1, U_MORALE) to (60 to 99), at(2, U_MORALE) to (60 to 99), at(3, U_MORALE) to (0 to 99), at(4, U_MORALE) to (60 to 99))
        assertEquals("morale 99", value("steady"))
        refuses("steady")
        states(STATE_PANICKED, 1)
        states(STATE_GONE, 2)
        ds.setUnitMen(3, 0)
        for (i in 1..3) ds.setUnitMorale(i, 10)
        refuses("steady")
    }

    @Test
    fun bringBackTheRunaways() = land {
        assertEquals("0 running", value("back"))
        refuses("back")
        states(STATE_PANICKED, 1, 2, 4, 6)
        states(STATE_GONE, 3)
        // Someone of Rome still stands.
        ds.w16(BATTLE_COUNT, 9)
        unit(8, 0, INF, 50)
        for (i in 1..4) ds.setUnitOrder(i, 0, 0x54)
        ds.setUnitMen(2, 0)
        assertEquals("2 running", value("back"))
        writes("back", at(1, U_STATE) to (3 to 1), at(1, U_ORDER1) to (0x54 to 0x40), at(4, U_STATE) to (3 to 1), at(4, U_ORDER1) to (0x54 to 0x40))
        refuses("back")
    }

    /** The runaways cross other units. Stopped there, a unit may lose its cells: nobody can hit or click it. */
    @Test
    fun aRunawayAmongOthersRunsOn() = land {
        states(STATE_PANICKED, 1, 2)
        sim.remove(2)
        ds.setUnitX(2, ds.unitX(3) + 1)
        sim.place(2)
        click("back")
        assertEquals(listOf(STATE_ORDERS, STATE_PANICKED), listOf(1, 2).map(ds::unitState))
        assertEquals("1 running", value("back"))
        assertEquals("They are among other units. Try again soon.", why("back"))
        sim.remove(2)
        ds.setUnitX(2, 40)
        assertNotNull(why("back"), "not in the field's cells yet")
        sim.place(2)
        click("back")
        assertEquals(STATE_ORDERS, ds.unitState(2))
    }

    @Test
    fun aDecidedBattleStaysDecided() {
        val decided = "The battle is decided."
        for (standing in listOf(emptyList(), listOf(3), listOf(6))) land {
            states(STATE_PANICKED, *(1..7).filter { it !in standing }.toIntArray())
            assertEquals(decided, why("back"), "$standing")
        }
        land {
            states(STATE_PANICKED, 1)
            ds.setUnitMen(2, 0)
            ds.setUnitMen(3, 0)
            assertEquals(decided, why("back"), "the general alone does not count")
        }
    }

    @Test
    fun reinforce() = land {
        assertEquals("520 of 1200 men", value("reinforce"))
        writes(
            "reinforce", at(1, 0) to (100 to 150),
            at(2, 0) to (0x2C to 0x90), // 300 to 400
            at(3, 0) to (120 to 0x90), at(3, 1) to (0 to 1), // 120 to 400
        )
        refuses("reinforce")
    }

    @Test
    fun aDyingUnitIsNotRefilled() = land {
        ds.setUnitMen(1, 0)
        ds.setUnitMen(3, 0)
        click("reinforce")
        assertEquals(listOf(0, 400, 0), men(1, 2, 3))
    }

    @Test
    fun reinforcementsNeverExceedTheLegion() {
        for (away in listOf(STATE_PANICKED, STATE_GONE)) land {
            ds.w16(BATTLE_COUNT, 10)
            unit(8, 0, INF, 350)
            unit(9, 0, CAV, 80)
            states(away, 8, 9)
            click("reinforce")
            // 1000 - 350 - 120 leaves room for 400 and 250; 200 - 80 for 120.
            assertEquals(listOf(120, 400, 250, 350, 80), men(1, 2, 3, 8, 9))
            refuses("reinforce")
        }
        land {
            s.setInfantry(LEGION, 420)
            s.setCavalry(LEGION, 90)
            refuses("reinforce")
            assertEquals(listOf(100, 300, 120), men(1, 2, 3))
        }
    }

    @Test
    fun onlyStandingUnitsAreReinforced() = land {
        states(STATE_PANICKED, 1)
        states(STATE_GONE, 2)
        click("reinforce")
        assertEquals(listOf(100, 300, 400, 5), men(1, 2, 3, 4))
    }

    @Test
    fun shakeTheEnemy() = land {
        ds.setUnitMorale(6, 15)
        assertEquals("morale 15 to 60", value("shake"))
        writes("shake", at(5, U_MORALE) to (60 to 40), at(6, U_MORALE) to (15 to 1))
        repeat(2) { click("shake") }
        assertEquals("morale 1", value("shake"))
        refuses("shake")
        ds.setUnitMorale(5, 50)
        states(STATE_PANICKED, 5)
        refuses("shake")
    }

    @Test
    fun aRomanDefeatHasNoValues() = land {
        states(STATE_GONE, 1, 2, 3, 4, 5, 6)
        assertEquals("nobody stands", value("steady"))
        assertEquals("nobody stands", value("shake"))
        for (h in helpers) refuses(h.id)
    }

    @Test
    fun repair() = sea {
        assertEquals("20 of 45", value("repair"))
        writes("repair", ROME + NAVAL_HULL to (20 to 30))
        repeat(2) { click("repair") }
        assertEquals(45, ds.navalHull(1))
        refuses("repair")
    }

    @Test
    fun putOutTheFire() = sea {
        assertEquals("burning", value("fire"))
        writes("fire", ROME + NAVAL_BURNING to (17 to 0))
        assertEquals("no fire", value("fire"))
        refuses("fire")
    }

    @Test
    fun fullCrew() {
        sea {
            assertEquals("33 of 100", value("crew"))
            writes("crew", NAVAL_CREW + 2 to (33 to 100))
            refuses("crew")
        }
        sea {
            s.setFleetLegion(1, NONE)
            writes("crew", NAVAL_CREW + 2 to (33 to 50))
            refuses("crew")
        }
    }

    @Test
    fun damageTheEnemy() = sea {
        assertEquals("50", value("damage"))
        writes("damage", NAVAL_HULL to (50 to 45))
        hulls(20, 4)
        click("damage")
        assertEquals(1, ds.navalHull(0))
        refuses("damage")
    }

    /** A hull can pass below 0, and the duel still waits once or twice until it is drawn. */
    @Test
    fun aNegativeHullIsRefused() {
        for ((rome, enemy) in listOf(0xFB to 50, 20 to 0xFB, 0 to 50, 20 to 0)) sea {
            hulls(rome, enemy)
            for (h in helpers) assertEquals("The duel is decided.", why(h.id), "${h.id} at $rome, $enemy")
        }
    }

    @Test
    fun aValueBeyondTheLimitStays() {
        for (low in 0..1) land {
            ds.setUnitMorale(5, low)
            click("shake")
            assertEquals(low, ds.unitMorale(5))
        }
        land {
            ds.setUnitMorale(1, 120)
            click("steady")
            assertEquals(120, ds.unitMorale(1))
            s.setInfantry(LEGION, 4000)
            ds.setUnitMen(2, 450)
            click("reinforce")
            assertEquals(listOf(450, 400), men(2, 3))
        }
        // A hard ram can wrap a hull to above its start (Q-NAVAL-04).
        sea {
            hulls(116, 50)
            refuses("repair")
            ds.w16(NAVAL_CREW + 2, 150)
            refuses("crew")
        }
    }

    @Test
    fun aHundredClicksNeverEndAnEvent() {
        land {
            clickAll(100) {
                assertTrue(stand(0) && stand(1), it)
                assertFalse(sim.isOver(), it)
                assertEquals(0, ds.u8(END_COUNTER), it)
            }
        }
        sea { clickAll(100) { assertTrue(ds.navalHullSigned(0) > 0 && ds.navalHullSigned(1) > 0, it) } }
        for ((running, win) in listOf(1..7 to false, 1..3 to false, 5..7 to true)) {
            fun result(clicks: Int) = Land().run {
                states(STATE_PANICKED, *running.toList().toIntArray())
                clickAll(clicks) {}
                sim.writeback(4, LEGION, NONE)
            }
            assertEquals(listOf(win, win), listOf(0, 100).map { result(it).win }, "$running run")
            assertTrue(result(100).romanCasualties in 0..1200)
        }
    }

    private companion object {
        const val LEGION = 3

        /** From the enemy's byte to Rome's. */
        const val ROME = 1
    }
}

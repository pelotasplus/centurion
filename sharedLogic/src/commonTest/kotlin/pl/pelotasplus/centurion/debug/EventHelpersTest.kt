package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.arena.ARENA_CROWD
import pl.pelotasplus.centurion.arena.ARENA_O
import pl.pelotasplus.centurion.arena.ARENA_P
import pl.pelotasplus.centurion.arena.FIGHTER_HP
import pl.pelotasplus.centurion.arena.fighterHp
import pl.pelotasplus.centurion.arena.setFighterHp
import pl.pelotasplus.centurion.arena.setFighterLevel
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
import pl.pelotasplus.centurion.race.CHARIOT_SIZE
import pl.pelotasplus.centurion.race.CH_CDMG
import pl.pelotasplus.centurion.race.CH_HORSE
import pl.pelotasplus.centurion.race.CH_TOP
import pl.pelotasplus.centurion.race.CRASH
import pl.pelotasplus.centurion.race.DOWN
import pl.pelotasplus.centurion.race.F_CDMG
import pl.pelotasplus.centurion.race.F_HORSE
import pl.pelotasplus.centurion.race.PLAYER
import pl.pelotasplus.centurion.race.RACE_CHARIOTS
import pl.pelotasplus.centurion.race.RACE_OVER
import pl.pelotasplus.centurion.race.T_C
import pl.pelotasplus.centurion.race.T_HORSE
import pl.pelotasplus.centurion.race.raceCdmg
import pl.pelotasplus.centurion.race.raceHorse
import pl.pelotasplus.centurion.race.raceTop
import pl.pelotasplus.centurion.race.setRaceAct
import pl.pelotasplus.centurion.race.setRaceCdmg
import pl.pelotasplus.centurion.race.setRaceHorse
import pl.pelotasplus.centurion.race.setRaceOrder
import pl.pelotasplus.centurion.race.setRaceState
import pl.pelotasplus.centurion.race.setRaceTop
import pl.pelotasplus.centurion.race.setRaceType
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.LOW
import pl.pelotasplus.centurion.strategic.NEGO_ACCEPT
import pl.pelotasplus.centurion.strategic.NEGO_ACTIONS
import pl.pelotasplus.centurion.strategic.NEGO_COLUMNS
import pl.pelotasplus.centurion.strategic.NEGO_LABELS
import pl.pelotasplus.centurion.strategic.NEGO_MATRIX
import pl.pelotasplus.centurion.strategic.NEGO_OPTIONS
import pl.pelotasplus.centurion.strategic.NEGO_ROW
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHIP_MEN
import pl.pelotasplus.centurion.strategic.TWO_ITEMS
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

    /** The player in a medium chariot, both conditions low, against three at the start's top speed. */
    private class Race : World(DebugPoint.Race, RACE_HELPERS) {
        init {
            for ((type, most) in listOf(10 to 40, 15 to 30, 20 to 20).withIndex()) {
                ds.w8(T_C + type, most.first)
                ds.w8(T_HORSE + type, most.second)
            }
            for (i in 0..PLAYER) {
                ds.setRaceTop(i, if (i == PLAYER) 100 else 110)
                ds.setRaceAct(i, 0xFFFF)
                ds.setRaceState(i, 0)
                ds.setRaceOrder(i, 0)
            }
            ds.setRaceType(PLAYER, 1)
            ds.setRaceCdmg(PLAYER, 4)
            ds.setRaceHorse(PLAYER, 0)
            for (at in listOf(RACE_OVER, F_CDMG, F_HORSE)) ds.w16(at, 0)
        }

        fun at(i: Int, field: Int) = RACE_CHARIOTS + CHARIOT_SIZE * i + field
        fun tops() = (0..PLAYER).map(ds::raceTop)
    }

    /** A man of level 1 against one of level 3. */
    private class Bout : World(DebugPoint.Bout, BOUT_HELPERS) {
        init {
            ds.setFighterLevel(ARENA_P, 1)
            ds.setFighterLevel(ARENA_O, 3)
            hp(8, 30)
            ds.w16(ARENA_CROWD, 6)
        }

        fun hp(player: Int, opponent: Int) {
            ds.setFighterHp(ARENA_P, player)
            ds.setFighterHp(ARENA_O, opponent)
        }

        fun hp() = listOf(ARENA_P, ARENA_O).map(ds::fighterHp)
    }

    /** The talk of legion 1 with [province] in state 1. [codes]: what each of its three answers leads to, see [setUp]. */
    private class Talk(val province: Int, codes: List<Int>) : World(DebugPoint.Talk(province, 1, 1), TALK_HELPERS) {
        init {
            ds.w16(NEGO_OPTIONS + 2 * province, OPTIONS)
            ds.w16(NEGO_MATRIX + 2 * province, MATRIX)
            codes.forEachIndexed { i, code -> ds.w8(OPTIONS + 3 + i, code) }
            // Codes 0 leave, 1 war, 2.. an action with column code - 2; LOW_CODE offers a low tribute.
            for (code in 0..9) {
                ds.w8(NEGO_ACTIONS + code, minOf(code, 2))
                ds.w8(NEGO_COLUMNS + code, maxOf(code - 2, 0))
            }
            ds.w8(NEGO_ACTIONS + LOW_CODE, LOW)
            for ((action, label) in listOf(0 to "Withdraw", 1 to "Go to War", 2 to "Friendly", LOW to "Low")) {
                val at = LABELS + 16 * action
                ds.w16(NEGO_LABELS + 2 * action, at)
                "$label\u0000".forEachIndexed { i, c -> ds.w8(at + i, c.code) }
            }
            ds.w8(NEGO_ROW + province, ROW)
            ds.w8(NEGO_ACCEPT + province, 1)
            s.popularity = 0
            s.setUnrest(province, 0)
            men(2000, 1000)
        }

        fun men(legion: Int, natives: Int) {
            s.setInfantry(1, legion)
            s.setCavalry(1, 0)
            s.setNativeInfantry(province, natives)
            s.setNativeCavalry(province, 0)
        }

        /** The state that column [column] leads to in [band]. */
        fun leads(column: Int, state: Int, band: Int = 0, weaker: Boolean = false) =
            ds.w8(MATRIX + 2 * ROW * band + (if (weaker) ROW else 0) + column, state)

        fun hint() = value("hint").lines()

        companion object {
            const val OPTIONS = 0xE000
            const val MATRIX = 0xE100
            const val LABELS = 0xE800
            const val ROW = 7
            const val LOW_CODE = 20
        }
    }

    private fun land(test: Land.() -> Unit) = Land().test()

    private fun sea(test: Sea.() -> Unit) = Sea().test()

    private fun race(test: Race.() -> Unit) = Race().test()

    private fun bout(test: Bout.() -> Unit) = Bout().test()

    private fun talk(province: Int, vararg codes: Int, test: Talk.() -> Unit) = Talk(province, codes.toList()).test()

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
        assertEquals("hull 20 of 45", value("repair"))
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
        assertEquals("hull 50", value("damage"))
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
        // The gods give more horses than the type has.
        race {
            ds.setRaceHorse(PLAYER, 47)
            ds.setRaceTop(0, 92)
            refuses("rest")
            assertEquals("47 of 30", value("rest"))
            click("slow")
            assertEquals(listOf(92, 105, 105, 100), tops())
        }
        bout {
            hp(25, 1)
            ds.w16(ARENA_CROWD, 40)
            for (h in helpers) refuses(h.id)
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
        race {
            clickAll(100) { assertTrue(ds.raceCdmg(PLAYER) in 4..15 && ds.raceHorse(PLAYER) in 0..30 && ds.u16(RACE_OVER) == 0, it) }
        }
        race {
            ds.w16(RACE_OVER, 0xFFFF)
            for (h in helpers) assertEquals("The race is over.", why(h.id), h.id)
        }
        bout { clickAll(100) { assertTrue(hp().all { hp -> hp > 0 } && ds.u16(ARENA_CROWD) in 6..30, it) } }
        for (hp in listOf(0, -5)) bout {
            hp(hp, 30)
            clickAll(100) { assertEquals(listOf(hp, 30), hp(), it) }
        }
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

    @Test
    fun mendTheChariot() = race {
        assertEquals("4 of 15", value("mend"))
        writes("mend", at(PLAYER, CH_CDMG) to (4 to 14), F_CDMG to (0 to 0xFF), F_CDMG + 1 to (0 to 0xFF))
        click("mend")
        assertEquals("15 of 15", value("mend"))
        refuses("mend")
    }

    @Test
    fun restTheHorses() = race {
        assertEquals("0 of 30", value("rest"))
        writes("rest", at(PLAYER, CH_HORSE) to (0 to 10), F_HORSE to (0 to 0xFF), F_HORSE + 1 to (0 to 0xFF))
        repeat(2) { click("rest") }
        assertEquals("30 of 30", value("rest"))
        refuses("rest")
    }

    @Test
    fun slowTheOthers() = race {
        ds.setRaceTop(1, 103)
        ds.setRaceTop(2, 97)
        assertEquals("top speed 110, 103, 97", value("slow"))
        writes("slow", at(0, CH_TOP) to (110 to 105), at(1, CH_TOP) to (103 to 98), at(2, CH_TOP) to (97 to 95))
        repeat(2) { click("slow") }
        assertEquals(listOf(95, 95, 95, 100), tops())
        refuses("slow")
    }

    /** The bars are not drawn while the player is down, and nothing may save him then. */
    @Test
    fun aWreckIsNotMended() {
        val wrecks = mapOf<String, Race.() -> Unit>(
            "will crash" to { ds.setRaceOrder(PLAYER, CRASH) },
            "crashes" to { ds.setRaceState(PLAYER, CRASH) },
            "is down" to { ds.setRaceState(PLAYER, DOWN) },
            "is out" to { ds.setRaceAct(PLAYER, 0) },
        )
        for ((what, wreck) in wrecks) race {
            wreck()
            for (id in listOf("mend", "rest")) assertEquals("You are out of the race.", why(id), "$id: $what")
            assertNull(why("slow"), what)
        }
        // Another's wreck is not the player's.
        race {
            ds.setRaceState(0, DOWN)
            click("mend")
        }
    }

    @Test
    fun heal() = bout {
        assertEquals("health 8 of 19", value("heal"))
        writes("heal", ARENA_P + FIGHTER_HP to (8 to 13))
        repeat(2) { click("heal") }
        assertEquals(19, ds.fighterHp(ARENA_P))
        refuses("heal")
        for ((level, most) in listOf(10, 19, 28, 37).withIndex()) {
            ds.setFighterLevel(ARENA_P, level)
            hp(1, 30)
            repeat(20) { if (why("heal") == null) click("heal") }
            assertEquals(most, ds.fighterHp(ARENA_P), "level $level")
        }
    }

    @Test
    fun weakenTheOpponent() = bout {
        assertEquals("health 30", value("weaken"))
        writes("weaken", ARENA_O + FIGHTER_HP to (30 to 25))
        hp(8, 3)
        click("weaken")
        assertEquals(listOf(8, 1), hp())
        refuses("weaken")
    }

    @Test
    fun pleaseTheCrowd() = bout {
        assertEquals("6 of 30", value("crowd"))
        writes("crowd", ARENA_CROWD to (6 to 11))
        repeat(4) { click("crowd") }
        assertEquals(30, ds.u16(ARENA_CROWD))
        refuses("crowd")
    }

    @Test
    fun aDecidedBoutStaysDecided() {
        for ((player, opponent) in listOf(0 to 20, -3 to 20, 8 to 0, 8 to -4, 0 to 0)) bout {
            hp(player, opponent)
            for (id in listOf("heal", "weaken")) assertEquals("The bout is decided.", why(id), "$id at $player, $opponent")
            assertNull(why("crowd"))
        }
    }

    @Test
    fun whatWillTheySay() {
        talk(11, 0, 1, 2) {
            leads(0, 5)
            assertEquals(listOf("Withdraw: leave", "Go to War: war", "Friendly: they go on talking"), hint())
            assertNull(helper("hint").apply)
            leads(0, 2)
            assertEquals("Friendly: alliance", hint().last())
            leads(0, 17)
            assertEquals("Friendly: they go on talking", hint().last(), "only Cleopatra has guards")
        }
        talk(11, Talk.LOW_CODE, 3, 4) {
            assertEquals("Low: alliance", hint().first())
            ds.w8(NEGO_ACCEPT + 11, 0)
            assertEquals("Low: they go on talking", hint().first())
        }
    }

    @Test
    fun theQueenHasMoreToSay() = talk(2, 2, 3, 4) {
        leads(0, 2)
        assertEquals("Friendly: alliance, and a banquet", hint().first())
        for (state in 0..24) {
            leads(1, state)
            val says = when (state) {
                2 -> "alliance, and a banquet"
                17, 18, 19, 21, 22 -> "the talk ends, the alliance stays"
                else -> "they go on talking"
            }
            assertEquals("Friendly: $says", hint()[1], "state $state")
        }
    }

    @Test
    fun theHintKnowsPopularityUnrestAndMen() = talk(11, 2, 3, 4) {
        leads(0, 5)
        leads(0, 2, band = 1)
        leads(0, 2, band = 2, weaker = true)
        leads(0, 5, band = 2)
        leads(0, 5, weaker = true)
        val talking = "Friendly: they go on talking"
        val alliance = "Friendly: alliance"
        assertEquals(talking, hint().first())
        s.popularity = 40
        assertEquals(alliance, hint().first())
        s.setUnrest(11, 80)
        assertEquals(talking, hint().first(), "unrest takes a band")
        s.popularity = 100
        assertEquals(alliance, hint().first())
        s.setUnrest(11, 0)
        assertEquals(talking, hint().first())
        men(1000, 2000)
        assertEquals(alliance, hint().first())
    }

    @Test
    fun aLeftOverThirdAnswerIsNotShown() = talk(11, 0, TWO_ITEMS, 1) {
        ds.w8(NEGO_ACTIONS + TWO_ITEMS, 1)
        assertEquals(listOf("Withdraw: leave", "Go to War: war"), hint())
    }

    @Test
    fun theHintWritesNothing() = talk(2, 0, 3, Talk.LOW_CODE) {
        val before = ds.bytes.copyOf()
        hint()
        assertNull(why("hint"))
        assertTrue(before.contentEquals(ds.bytes))
    }

    private companion object {
        const val LEGION = 3

        /** From the enemy's byte to Rome's. */
        const val ROME = 1
    }
}

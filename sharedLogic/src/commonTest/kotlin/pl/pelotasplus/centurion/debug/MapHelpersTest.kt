package pl.pelotasplus.centurion.debug

import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.strategic.opening
import pl.pelotasplus.centurion.strategic.revoltDue
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MapHelpersTest {
    /**
     * A new game's shape: Italia is Rome's, the rest is not. Bytes the helpers must leave alone are 5A.
     * Legions 0..2 are one of each type; 2 is aboard fleet 1. Fleet 0 carries nobody, fleet 2 is dead.
     */
    private class World {
        val ds = DsImage(ByteArray(DsImage.SIZE) { 0x5A })
        val s = GameState(ds)

        init {
            listOf(10, 30, 60, 90, 120, 150, 190, 255).forEachIndexed { i, v -> ds.w16(0x594E + 2 * i, v) }
            for (p in 0 until 27) {
                s.setProvinceStatus(p, if (p == 0) 4 else 0)
                s.setManpower(p, 300)
                ds.w16(prov(p) + 0x0A, 5200)
                ds.w8(prov(p) + 0x11, 10)
                s.setUnrest(p, 40)
                s.setLoyalty(p, 20)
                s.setRevolt(p, 0)
                s.setTurnsInStatus(p, 7)
                ds.w8(0x4092 + p, p % 7)
                ds.w8(0x40AE + p, 10 * (p % 9))
            }
            for (a in 0 until GameState.ARMY_COUNT) s.clearArmy(a)
            for (f in 0 until 6) {
                s.setFleetHome(f, if (f == 4) 1 else 3)
                s.setFleetStatus(f, 0)
            }
            for (i in 0..2) {
                ds.w16(0x1AAC + 2 * i, listOf(4200, 4200, 6000)[i])
                ds.w16(0x1AB2 + 2 * i, 300 * i)
                ds.w16(0x1B54 + 2 * i, 0) // no status names
            }
            ds.w8(0, 0)
            for (k in 0 until 12) s.setLegionType(k, 0xFF)
            for (k in 0..2) {
                s.setLegionType(k, k)
                s.setInfantry(k, 1000)
                s.setCavalry(k, 0)
                s.setLegionCourage(k, 60)
                s.setLegionStatus(k, k)
                s.setLegionFleet(k, if (k == 2) 1 else 0xFF)
            }
            for (f in 0..2) {
                s.setFleetStatus(f, if (f == 2) 0xFF else f)
                s.setFleetLegion(f, if (f == 1) 2 else 0xFF)
                for (kind in 0..2) s.setShips(f, kind, 10 * kind)
            }
            for (man in 0 until 13) ds.w8(man(man), 0)
            ds.w8(0x5FC0, 2)
            s.treasury = 120
            s.popularity = 50
            s.prestige = 20
            s.rank = 1
            s.turn = 30
            ds.w16(0x154C, 30)
            ds.w16(0x154E, 12)
        }

        fun why(id: String, p: Int = 0) = helper(id).why(ds, DebugPoint.Map, p)
        fun value(id: String, p: Int = 0) = helper(id).value(ds, DebugPoint.Map, p)
        fun note(id: String) = helper(id).note(ds)

        fun click(id: String, p: Int = 0) {
            assertNull(why(id, p), id)
            helper(id).apply!!(ds, DebugPoint.Map, p)
        }

        /** [writes]: address to the byte's old and new value. Nothing else may change. */
        fun writes(id: String, p: Int = 0, vararg writes: Pair<Int, Pair<Int, Int>>) {
            val expected = ds.bytes.copyOf()
            for ((at, w) in writes) {
                assertEquals(w.first, ds.u8(at), "$id: before at ${at.toString(16)}")
                expected[at] = w.second.toByte()
            }
            click(id, p)
            val wrong = expected.indices.filter { expected[it] != ds.bytes[it] }.map { it.toString(16) }
            assertEquals(emptyList(), wrong, id)
        }

        fun refuses(id: String, p: Int = 0) = assertNotNull(why(id, p), "$id on $p")
    }

    private fun world(test: World.() -> Unit) = World().test()

    @Test
    fun money() {
        world { writes("money", 0, 0x634A to (120 to 220)) }
        world { writes("money1000", 0, 0x634A to (0x78 to 0x60), 0x634B to (0 to 4)) }
        for (id in listOf("money", "money1000")) world {
            s.treasury = 9950
            click(id)
            assertEquals(9999, s.treasury)
            refuses(id)
        }
    }

    @Test
    fun popularity() = world {
        writes("popularity", 0, 0x634E to (50 to 100))
        refuses("popularity")
    }

    @Test
    fun nextRank() = world {
        writes("rank", 0, 0x594A to (20 to 31), 0x5971 to (1 to 2))
        for (rank in 3..7) {
            click("rank")
            assertEquals(rank, s.rank)
        }
        assertEquals(191, s.prestige)
        refuses("rank")
        s.rank = 6
        s.prestige = 255
        click("rank")
        assertEquals(7 to 255, s.rank to s.prestige)
        s.rank = 6
        s.prestige = 256
        refuses("rank")
    }

    /** With every province Rome's, rank 8 would be the end of the game. */
    @Test
    fun nextRankIsNeverCaesar() = world {
        for (p in 0 until 27) s.setProvinceStatus(p, 1)
        s.prestige = 255
        click("rank")
        assertEquals(7, s.rank)
        refuses("rank")
    }

    @Test
    fun prestige() = world {
        writes("prestige", 0, 0x594A to (20 to 30))
        s.prestige = 250
        click("prestige")
        assertEquals(255, s.prestige)
        refuses("prestige")
    }

    @Test
    fun theLastProvinceIsAnnouncedUnderPrestige() = world {
        assertNull(note("prestige"))
        for (p in 0 until 27) s.setProvinceStatus(p, 1)
        assertEquals("You hold every province: the next End Turn can win the game.", note("prestige"))
    }

    @Test
    fun tenYearsOn() = world {
        assertEquals("245 BC", value("on"))
        writes("on", 0, 0x634C to (30 to 40))
        assertEquals("235 BC", value("on"))
        s.turn = 395
        click("on")
        assertEquals(400, s.turn)
        assertEquals("125 AD", value("on"))
        refuses("on")
        assertTrue("invade" in note("on")!!)
    }

    @Test
    fun tenYearsBack() = world {
        writes(
            "back", 0, 0x634C to (30 to 20),
            0x154C to (30 to 0xFF), 0x154D to (0 to 0xFF), 0x154E to (12 to 0xFF), 0x154F to (0 to 0xFF),
        )
        s.turn = 4
        click("back")
        assertEquals(0, s.turn)
        refuses("back")
    }

    @Test
    fun gamesAgain() = world {
        assertEquals("show held", value("games"))
        writes("games", 0, 0x154C to (30 to 0xFF), 0x154D to (0 to 0xFF), 0x154E to (12 to 0xFF), 0x154F to (0 to 0xFF))
        assertEquals("both free", value("games"))
        refuses("games")
        ds.w16(0x154E, 30)
        assertEquals("race held", value("games"))
        ds.w16(0x154C, 30)
        assertEquals("both held", value("games"))
        click("games")
    }

    @Test
    fun makeRoman() = world {
        writes(
            "roman", 3, prov(3) + 0x19 to (0 to 1), prov(3) + 0x1D to (7 to 0), prov(3) + 0x16 to (0x5A to 2),
            fleet(3) + 8 to (0 to 0xFF), fleet(5) + 8 to (0 to 0xFF),
        )
        refuses("roman", 3)
        refuses("roman", 0)
        for (a in listOf(0, 10)) {
            s.setArmyLoc(a, 5)
            s.setArmyActive(a, 0xFFFF)
            refuses("roman", 5)
            s.clearArmy(a)
            assertNull(why("roman", 5))
        }
        // A navy's men: no army on the land.
        s.setArmyLoc(11, 5)
        s.setArmyActive(11, 0xFFFF)
        assertNull(why("roman", 5))
    }

    @Test
    fun theLastProvinceIsRefused() = world {
        for (p in 0 until 27) if (p != 9) s.setProvinceStatus(p, 1)
        refuses("roman", 9)
        s.setProvinceStatus(8, 0)
        assertNull(why("roman", 9))
    }

    @Test
    fun betterStatus() = world {
        refuses("status", 3)
        s.setProvinceStatus(3, 1)
        writes("status", 3, prov(3) + 0x19 to (1 to 2), prov(3) + 0x1D to (7 to 0))
        repeat(2) { click("status", 3) }
        assertEquals(4, s.provinceStatus(3))
        refuses("status", 3)
        s.setProvinceStatus(3, 5)
        refuses("status", 3)
    }

    @Test
    fun calm() = world {
        refuses("calm", 3)
        s.setProvinceStatus(3, 1)
        s.setRevolt(3, 0xFF)
        assertTrue(s.revoltDue(3))
        writes("calm", 3, prov(3) + 0x12 to (40 to 1), prov(3) + 0x14 to (20 to 99), prov(3) + 0x1B to (0xFF to 0))
        assertFalse(s.revoltDue(3))
        refuses("calm", 3)
        s.setRevolt(3, 1)
        assertNull(why("calm", 3))
    }

    @Test
    fun fullManpower() = world {
        refuses("manpower", 3)
        writes("manpower", 0, prov(0) + 0x08 to (0x2C to 0x50), prov(0) + 0x09 to (0x01 to 0x14))
        assertEquals(5200, s.manpower(0))
        refuses("manpower", 0)
    }

    @Test
    fun readyForATalk() = world {
        // Rank 5, popularity 50.
        s.setRevolt(5, 0xFF)
        s.popularity = 20
        assertEquals(0, s.opening(5))
        writes(
            "talk", 5, 0x594A to (20 to 121), 0x5971 to (1 to 5), 0x634E to (20 to 50), prov(5) + 0x1B to (0xFF to 0),
        )
        assertEquals(1, s.opening(5))
        refuses("talk", 5)
        refuses("talk", 0)
        s.prestige = 256
        assertNull(why("talk", 8), "the popularity alone")
        refuses("talk", 6)
    }

    @Test
    fun aValueBeyondTheLimitStays() = world {
        s.treasury = 12000
        s.popularity = 125
        s.prestige = 256
        s.turn = 450
        s.setManpower(0, 6000)
        for (id in listOf("money", "money1000", "popularity", "prestige", "rank", "on", "manpower")) refuses(id)
        s.setRevolt(3, 0xFF)
        s.rank = 7
        click("talk", 3)
        assertEquals(125, s.popularity)
        s.rank = 5
        s.prestige = 200
        click("rank")
        assertEquals(7 to 200, s.rank to s.prestige)
        s.setInfantry(0, 5000)
        s.setCavalry(0, 100)
        s.setLegionCourage(0, 120)
        refuses("strength")
        refuses("courage")
        s.setCavalry(1, 400)
        click("strength", 1)
        assertEquals(4200 to 400, s.infantry(1) to s.cavalry(1))
        // Less unrest and more loyalty than Calm gives.
        s.setUnrest(0, 0)
        s.setLoyalty(0, 100)
        s.setRevolt(0, 0xFF)
        writes("calm", 0, prov(0) + 0x1B to (0xFF to 0))
    }

    @Test
    fun aHundredClicksStayLegal() = world {
        repeat(100) {
            for (h in MAP_HELPERS) for (p in records(h.pick)) {
                val before = ds.bytes.copyOf()
                val old = (0 until 27).map { s.provinceStatus(it) }
                if (h.why(ds, DebugPoint.Map, p) == null) {
                    h.apply!!(ds, DebugPoint.Map, p)
                    assertFalse(before.contentEquals(ds.bytes), "${h.id} on $p does nothing and does not say why")
                }
                assertTrue((0 until 27).all { s.provinceStatus(it) in old[it]..4 }, h.id)
                assertTrue((0 until 27).any { s.provinceStatus(it) == 0 }, h.id)
                assertTrue(s.rank <= 7 && s.prestige <= 255 && s.popularity <= 100 && s.treasury <= 9999 && s.turn <= 400, h.id)
                assertTrue((0 until 27).all { s.manpower(it) <= s.maxManpower(it) }, h.id)
                assertTrue((0..2).all { s.infantry(it) <= 6000 && s.cavalry(it) <= 300 * it && s.legionCourage(it) <= 99 }, h.id)
                assertTrue((0..2).all { f -> (0..2).all { s.ships(f, it) <= 99 } }, h.id)
            }
        }
        assertEquals(1, (0 until 27).count { s.provinceStatus(it) == 0 })
        assertEquals(listOf(4200, 4200, 1000), (0..2).map { s.infantry(it) })
        assertEquals(listOf(99, 10, 10), (0..2).map { s.ships(it, 1) })
    }

    @Test
    fun fullStrength() = world {
        assertEquals("1000 + 0", value("strength", 1))
        writes(
            "strength", 1, legion(1) + 6 to (0xE8 to 0x68), legion(1) + 7 to (0x03 to 0x10),
            legion(1) + 8 to (0 to 0x2C), legion(1) + 9 to (0 to 1),
        )
        assertEquals(4200 to 300, s.infantry(1) to s.cavalry(1))
        refuses("strength", 1)
        // The first type has no cavalry.
        click("strength", 0)
        assertEquals(4200 to 0, s.infantry(0) to s.cavalry(0))
        // Its fleet knows how many men stand on each ship.
        assertEquals("It is aboard a fleet.", why("strength", 2))
        s.setLegionFleet(2, 0xFF)
        click("strength", 2)
        assertEquals(6000 to 600, s.infantry(2) to s.cavalry(2))
        refuses("strength", 3)
    }

    @Test
    fun bestCourage() = world {
        writes("courage", 2, legion(2) + 0x0B to (60 to 99))
        refuses("courage", 2)
        refuses("courage", 3)
    }

    @Test
    fun aLegionActsAgain() = world {
        refuses("legion", 0)
        writes("legion", 1, legion(1) + 0x0E to (1 to 0))
        writes("legion", 2, legion(2) + 0x0E to (2 to 0))
        refuses("legion", 2)
        refuses("legion", 3)
    }

    @Test
    fun moreShips() = world {
        assertEquals("0, 10, 20", value("ships", 0))
        writes("ships", 0, fleet(0) to (0 to 5), fleet(0) + 2 to (10 to 15), fleet(0) + 4 to (20 to 25))
        assertEquals("A legion is aboard.", why("ships", 1))
        refuses("ships", 2)
        for (kind in 0..2) s.setShips(0, kind, 97)
        click("ships")
        assertEquals(listOf(99, 99, 99), (0..2).map { s.ships(0, it) })
        refuses("ships")
    }

    /** The fleet keeps the number of a lost legion (Q-NAVAL-01), and another legion may get that number later. */
    @Test
    fun aLostLegionIsNotAboard() = world {
        val lost = "It still counts a lost legion as aboard."
        s.setLegionType(2, 0xFF)
        assertEquals(lost, why("ships", 1))
        s.setLegionType(2, 0)
        s.setLegionFleet(2, 0xFF)
        assertEquals(lost, why("ships", 1), "a new legion on land")
    }

    /** The shipyard builds up to 999. */
    @Test
    fun aBigFleetStays() = world {
        s.setShips(0, 1, 300)
        writes("ships", 0, fleet(0) to (0 to 5), fleet(0) + 4 to (20 to 25))
        for (kind in 0..2) s.setShips(0, kind, 300)
        refuses("ships")
    }

    @Test
    fun aFleetActsAgain() = world {
        refuses("fleet", 0)
        writes("fleet", 1, fleet(1) + 8 to (1 to 0))
        s.setFleetStatus(0, 2)
        writes("fleet", 0, fleet(0) + 8 to (2 to 0))
        refuses("fleet", 2)
    }

    @Test
    fun allGladiatorsFree() = world {
        refuses("free")
        for (man in listOf(0, 9, 10)) ds.w8(man(man), 1)
        ds.w8(man(4), 3)
        assertEquals("2 taken", value("free"))
        writes("free", 0, man(0) to (1 to 0), man(9) to (1 to 0))
        assertEquals(3 to 1, ds.u8(man(4)) to ds.u8(man(10)))
        refuses("free")
    }

    /** The rule of [DebugMenu]: a helper that says why must not be applied, and looking changes nothing. */
    @Test
    fun lookingChangesNothing() = world {
        val before = ds.bytes.copyOf()
        for (h in MAP_HELPERS) for (p in records(h.pick)) {
            h.value(ds, DebugPoint.Map, p)
            h.why(ds, DebugPoint.Map, p)
            h.note(ds)
        }
        assertContentEquals(before, ds.bytes)
    }

    private companion object {
        fun helper(id: String) = MAP_HELPERS.single { it.id == id }
        fun prov(p: Int) = 0x526C + 32 * p
        fun fleet(f: Int) = 0x110E + 12 * f
        fun legion(k: Int) = 0x1918 + 20 * k
        fun man(i: Int) = 0x7E43 + 10 * i

        /** The slots without a legion or fleet too. */
        fun records(pick: Pick) = 0 until when (pick) {
            Pick.None -> 1
            Pick.Province -> 27
            Pick.Legion -> 12
            Pick.Fleet -> 3
        }
    }
}

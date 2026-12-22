package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.machine.PcTimer
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_BATTLES
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_WON
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_LOST
import pl.pelotasplus.centurion.strategic.CAREER_SHIPS_SUNK
import pl.pelotasplus.centurion.strategic.EMPTY_TEXT
import pl.pelotasplus.centurion.strategic.FLEET_NAMES
import pl.pelotasplus.centurion.strategic.MESSAGE
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.PLACE_NAMES
import pl.pelotasplus.centurion.strategic.SHIP_MEN
import pl.pelotasplus.centurion.strategic.strcpy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavalLifecycleTest {

    private fun testDs(): DsImage = SyntheticBoot.ds().also { ds ->
        MainStartup.apply(ds, BootOptions(biosTicks = 4))
        ds.w8(GameMachine.CURRENT_SONG_DS, 0xFF)

        ds.w16(NAVAL_ACC_INIT, 0)
        ds.w16(NAVAL_ACC_INIT + 2, 0)

        listOf(50, 100, 200).forEachIndexed { i, v -> ds.w8(SHIP_MEN + i, v) }
        listOf(30, 45, 60).forEachIndexed { i, v -> ds.w8(NAVAL_BASE_HULL + i, v) }

        // DS:93E6 oar base by heading (0, 7, ..., 105)
        for (h in 0 until 16) ds.w8(NAVAL_OAR_BASE_BY_HEADING + h, 7 * h)

        // DS:971A starts
        ds.w16(NAVAL_START_POS, 280)
        ds.w16(NAVAL_START_POS + 2, 160)
        ds.w16(NAVAL_START_POS + 4, 40)
        ds.w16(NAVAL_START_POS + 6, 40)

        // DS:9818 speeds
        listOf(0, 2, 3, 5, 6, 0, 2, 3, 4, 5, 0, 1, 2, 3, 4).forEachIndexed { i, v ->
            ds.w8(NAVAL_SPEED_TABLE + i, v)
        }

        // DS:9932 wreck rects: 3 × 4 × s16
        listOf(
            -28, -19, 19, 17,
            -27, -21, 21, 20,
            -28, -18, 25, 18,
        ).forEachIndexed { i, v -> ds.w16(NAVAL_WRECK_RECTS + 2 * i, v) }

        // DS:994A sink frames: 22, 27, 24
        listOf(22, 27, 24).forEachIndexed { i, v -> ds.w16(NAVAL_SINK_FRAMES + 2 * i, v) }

        // DS:9958 nudge X, DS:9968 nudge Y
        listOf(0, -1, -1, -1, -1, -1, -1, -1, 0, 1, 1, 1, 1, 1, 1, 1).forEachIndexed { i, v ->
            ds.w8(NAVAL_NUDGE_X + i, v)
        }
        listOf(1, 1, 1, 1, 0, -1, -1, -1, -1, -1, -1, -1, 0, 1, 1, 1).forEachIndexed { i, v ->
            ds.w8(NAVAL_NUDGE_Y + i, v)
        }

        // DS:99BC..99D7 fleet roll tables
        listOf(12, 16, 20, 10, 14, 18, 8, 12, 16, 6, 10, 14).forEachIndexed { i, v ->
            ds.w8(NAVAL_ROLL_WITH_FLAGSHIP + i, v)
        }
        listOf(6, 8, 10, 5, 7, 9, 4, 6, 8, 3, 5, 7).forEachIndexed { i, v ->
            ds.w8(NAVAL_ROLL_NO_FLAGSHIP + i, v)
        }
        listOf(4, 3, 2, 1).forEachIndexed { i, v -> ds.w8(NAVAL_FLAGSHIP_EXTRA_ROLLS + i, v) }

        // Populate exact OVL0 strings for result & boarding texts
        ds.strcpy(EMPTY_TEXT, "")
        ds.strcpy(0x8EAE, " met the ")
        ds.strcpy(0x8EB8, " on the gently\nrolling waves of ")
        ds.strcpy(0x8ED9, ".\n\n")
        ds.w16(NAVAL_RESULT_PTRS + 2, 0x8EAE)
        ds.w16(NAVAL_RESULT_PTRS + 6, 0x8EB8)
        ds.w16(NAVAL_RESULT_PTRS + 10, 0x8ED9)

        ds.strcpy(
            NAVAL_RESULT_FLAG_ENEMY_SUNK,
            "Neptune and Mars smile, and you destroy the enemy\nflagship, sending your foes to a watery death.\n\n",
        )
        ds.strcpy(
            NAVAL_RESULT_FLAG_ROME_SUNK,
            "The Sea and War Gods frown, and your\nflagship sinks beneath you.\n\n",
        )
        ds.strcpy(
            NAVAL_RESULT_FLAG_BOTH_SUNK,
            "Such commanders lead these fleets, that Neptune calls\nthem both to his underwater realm.\n\n",
        )
        ds.strcpy(
            NAVAL_RESULT_FLAG_ENEMY_FLED,
            "The enemy admiral, recognizing your superiority,\nflees for the safety of his home port.\n\n",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_WON_ENEMY_FLED,
            "Their leader's flight from battle disheartens\nthe enemy, and your brave crews destroy them easily.",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_LOST_ENEMY_FLED,
            "In spite of their admiral's cowardly flight,\nthe enemy fleet overwhelms your ships.",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_WON_FLAG_SUNK,
            "In spite of their admiral's bath,\nyour fleet prevails.",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_LOST_FLAG_SUNK,
            "With the sinking of the flagship, your sailors lose\nheart and the Roman fleet is defeated.",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_WON_FLAG_OK,
            "The enemy force is disheartened when their leader\nis sent to Neptune's locker without a sword, and\nyour ships make quick work of them.",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_LOST_FLAG_OK,
            "Alas, your ship duel was with the witless commander\nof the enemy fleet, and his more competent mates\nhave swept the seas clean of Roman vessels.",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_BOTH_LOST,
            "The fleets fight until sunset, when the last two\nvessels sink, together forever in a deadly embrace.",
        )
        ds.strcpy(
            NAVAL_RESULT_FLEET_RETREAT,
            "You retreat to safety with your remaining ships.",
        )

        // Boarding text table DS:96C4..96D3
        ds.strcpy(0x9406, "Your sailors cheer lustily as they swing\nacross and board the enemy flagship.\n")
        ds.strcpy(0x9455, "The enemy swarms across the gangplanks.\n")
        ds.strcpy(0x947E, "the last of your men are thrown overboard,\nand the scurrilous enemy scuttles your flagship.")
        ds.strcpy(0x94DA, "your axemen chop gaping holes in the enemy\nvessel, allowing Neptune to claim the hulk.")
        ds.strcpy(
            0x9531,
            "they are each too damaged to stay afloat,\nand the two flagships sink together, bound\neternally in Neptune's playground.",
        )
        ds.strcpy(0x95A9, "After fierce combat aboard both ships,\n")
        ds.w16(NAVAL_BOARD_TEXTS + 0, 0x9406)
        ds.w16(NAVAL_BOARD_TEXTS + 2, 0x9455)
        ds.w16(NAVAL_BOARD_TEXTS + 4, 0x947E)
        ds.w16(NAVAL_BOARD_TEXTS + 6, 0x94DA)
        ds.w16(NAVAL_BOARD_TEXTS + 8, 0x9531)
        ds.w16(NAVAL_BOARD_TEXTS + 12, 0x95A9)

        // Fleet names & sea name
        ds.strcpy(0x102C, "Classis I")
        ds.strcpy(0x1047, "Carthaginian Fleet")
        ds.strcpy(0x5214, "Mare Internum")
        ds.w16(FLEET_NAMES + 0, 0x102C)
        ds.w16(FLEET_NAMES + 2 * 3, 0x1047)
        ds.w16(FLEET_NAMES + 2 * 6, 0x1047)
        ds.w16(PLACE_NAMES + 2 * 30, 0x5214)

        ds.w8(NAVAL_DIFFICULTY, 1)
    }

    private fun testSim(
        ds: DsImage,
        player: Int = 0,
        ai: Int = 3,
        hullBounds: List<List<HullBounds>> = List(3) { List(16) { HullBounds(40, 20, 20, 10) } },
        oarBounds: List<List<HullBounds>> = List(2) { List(56) { HullBounds(44, 24, 22, 12) } },
    ): NavalSim = NavalSim(
        ds = ds,
        rng = Rng(ds),
        timer = PcTimer(ds),
        collide = CollideTable(ByteArray(CollideTable.EXPECTED_SIZE)),
        hullBounds = hullBounds,
        arrowBounds = List(16) { HullBounds(16, 16, 8, 8) },
        player = player,
        ai = ai,
        oarBounds = oarBounds,
    )

    private fun u32(ds: DsImage, addr: Int): Long =
        ds.u16(addr).toLong() or (ds.u16(addr + 2).toLong() shl 16)

    private fun advanceTicks(timer: PcTimer, ticks: Int) {
        repeat(ticks) { timer.tick() }
    }

    @Test
    fun Q_NAVAL_06_sameKindBothSunkSkipsEnemySharkInit() {
        val ds = testDs()
        val sim = testSim(ds)

        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 80)
        ds.setNavalShipX(1, 200)
        ds.setNavalShipY(1, 110)

        // Pre-seed enemy shark slot (AACA/AACE/AAC7) with recognizable sentinels
        ds.w16(SHARK_X + 2, 42)
        ds.w16(SHARK_Y + 2, 55)
        ds.w8(SHARK_FRAME + 1, 5)

        // Same kind (0 == 0), both sunk (bits == 3): enemy shark init is SKIPPED (ov5:D6DD..D6E3)
        ds.setNavalKind(0, 0)
        ds.setNavalKind(1, 0)
        val sameKind = sim.initSinking(bits = 3)
        assertTrue(sameKind.sinksRome)
        assertTrue(sameKind.sinksEnemy)
        assertEquals(22, sameKind.romeFrameCount)
        assertEquals(22, sameKind.enemyFrameCount)
        // Rome shark initialized: x = 200 + (-28) = 172, y = 110 + 17 + 4 = 131 (< 0xB9), frame = 0
        assertEquals(172, ds.s16(SHARK_X))
        assertEquals(131, ds.s16(SHARK_Y))
        assertEquals(0, ds.u8(SHARK_FRAME))
        // Enemy shark untouched!
        assertEquals(42, ds.s16(SHARK_X + 2))
        assertEquals(55, ds.s16(SHARK_Y + 2))
        assertEquals(5, ds.u8(SHARK_FRAME + 1))

        // Different kinds (enemy kind 1, Rome kind 0), both sunk: enemy shark IS initialized with frame 1 (NOT 2!)
        ds.setNavalKind(0, 1)
        ds.setNavalKind(1, 0)
        val diffKind = sim.initSinking(bits = 3)
        assertEquals(22, diffKind.romeFrameCount)
        assertEquals(27, diffKind.enemyFrameCount)
        // Enemy shark: x = 100 + (-27) = 73, y = 80 + 20 + 4 = 104 (< 0xB9), frame = 1
        assertEquals(73, ds.s16(SHARK_X + 2))
        assertEquals(104, ds.s16(SHARK_Y + 2))
        assertEquals(1, ds.u8(SHARK_FRAME + 1))

        // y2 + 4 >= 0xB9 clamps shark Y to y1 - 2 (both Rome and enemy)
        ds.setNavalShipY(1, 170) // wreck[1].y1 = 151, y2 = min(187, 0xB9=185) = 185, y2+4 = 189 >= 0xB9 -> 151 - 2 = 149
        ds.setNavalShipY(0, 165) // wreck[0].y1 = 144, y2 = min(185, 185) = 185, y2+4 = 189 >= 0xB9 -> 144 - 2 = 142
        sim.initSinking(bits = 3)
        assertEquals(149, ds.s16(SHARK_Y))
        assertEquals(142, ds.s16(SHARK_Y + 2))

        // bits == 0 does nothing and starts done
        ds.w16(SHARK_X, 999)
        val none = sim.initSinking(bits = 0)
        assertTrue(none.done)
        assertEquals(999, ds.s16(SHARK_X))
    }

    @Test
    fun stepSharkAdvancesFrameAndPreservesFrame5WhenRand10IsZero() {
        val ds = testDs()
        val sim = testSim(ds)

        ds.w16(SHARK_X, 50)
        ds.w16(SHARK_Y, 100)
        ds.w8(SHARK_FRAME, 0)

        // Frames 0 -> 1 -> 2 -> 3 -> 4
        for (expected in 1..4) {
            sim.stepShark(0)
            assertEquals(expected, ds.u8(SHARK_FRAME))
        }
        assertEquals(54, ds.s16(SHARK_X))

        // Find a seed where rng.next(10) != 0 and one where rng.next(10) == 0
        var seedNonZero = 0
        var seedZero = 0
        for (s in 1..500) {
            ds.w16(0x00C8, s)
            ds.w16(0x00CA, s * 7)
            val r = Rng(ds).next(10)
            if (r != 0 && seedNonZero == 0) seedNonZero = s
            if (r == 0 && seedZero == 0) seedZero = s
            if (seedNonZero != 0 && seedZero != 0) break
        }
        assertTrue(seedNonZero != 0 && seedZero != 0)

        // When rng.next(10) != 0 at f==5 -> resets to 2
        ds.w16(0x00C8, seedNonZero)
        ds.w16(0x00CA, seedNonZero * 7)
        ds.w8(SHARK_FRAME, 4)
        sim.stepShark(0)
        assertEquals(2, ds.u8(SHARK_FRAME))

        // When rng.next(10) == 0 at f==5 -> stays at 5 (ov5:D8FC jz 0D911h), NOT 6!
        ds.w16(0x00C8, seedZero)
        ds.w16(0x00CA, seedZero * 7)
        ds.w8(SHARK_FRAME, 4)
        sim.stepShark(0)
        assertEquals(5, ds.u8(SHARK_FRAME))

        // Then 5 -> 6 -> 7 -> 8 wraps to 0
        sim.stepShark(0)
        assertEquals(6, ds.u8(SHARK_FRAME))
        sim.stepShark(0)
        assertEquals(7, ds.u8(SHARK_FRAME))
        sim.stepShark(0)
        assertEquals(0, ds.u8(SHARK_FRAME))
    }

    @Test
    fun Q_NAVAL_08_edge12TidesNoSkipsEnemyFlightZero() {
        val ds = testDs()
        val gs = GameState(ds)
        gs.setShips(0, 0, 5)
        gs.setShips(3, 0, 5)
        gs.setFleetLoc(3, 30)
        ds.setNavalHull(0, 40)
        ds.setNavalHull(1, 50)

        val sim = testSim(ds)
        val tidesNo = sim.applyTidesChoice(reengage = false, edgeBits = 12)
        assertTrue(tidesNo.end)
        assertEquals(12, tidesNo.edgeBits)

        val outcome12 = sim.resolveOutcome(duelBits = 0, edgeBits = tidesNo.edgeBits)
        assertEquals(4, outcome12)
        assertEquals(40, ds.navalHull(0), "edge == 12 must NOT zero enemy hull (Q-NAVAL-08)")

        // Contrast: edge == 8 DOES zero enemy hull (ov5:B493)
        sim.resolveOutcome(duelBits = 0, edgeBits = 8)
        assertEquals(0, ds.navalHull(0), "edge == 8 must zero enemy hull")

        // Tides Yes resets round and clears edgeBits
        ds.setNavalHeading(1, 3)
        ds.setNavalHeading(0, 11)
        ds.w16(NAVAL_ROLLT, 5)
        val tidesYes = sim.applyTidesChoice(reengage = true, edgeBits = 4)
        assertFalse(tidesYes.end)
        assertEquals(0, tidesYes.edgeBits)
        assertEquals(12, ds.navalHeading(1))
        assertEquals(4, ds.navalHeading(0))
        assertEquals(0xD8, ds.u16(NAVAL_ROLLT))
    }

    @Test
    fun Q_NAVAL_08_bothSunkZeroShipsStillRunsOneFleetRoll() {
        val ds = testDs()
        val gs = GameState(ds)
        gs.setShips(0, 0, 0)
        gs.setShips(0, 1, 0)
        gs.setShips(0, 2, 0)
        gs.setShips(3, 0, 0)
        gs.setShips(3, 1, 0)
        gs.setShips(3, 2, 0)
        gs.setFleetLoc(3, 30)
        gs.setFleetLegion(0, 0)
        gs.setLegionType(0, 0)
        gs.setInfantry(0, 600)
        gs.setCavalry(0, 0)
        gs.setFleetLegion(3, NONE)
        ds.setNavalHull(0, 0)
        ds.setNavalHull(1, 0)
        ds.w16(CAREER_FLEET_WON, 7)

        val rngBefore = ds.u16(0x00C8) to ds.u16(0x00CA)
        val sim = testSim(ds)
        assertTrue(sim.shouldRunPostDuelFleetRolls())

        var rolls = 0
        do {
            rolls++
            val done = sim.fleetRoll()
        } while (!done)
        assertEquals(1, rolls, "do..while must execute 1 fleet roll even with 0 ships on both sides")
        assertNotEquals(rngBefore, ds.u16(0x00C8) to ds.u16(0x00CA), "embarked legion must have rolled RNG")

        val outcome3 = sim.resolveOutcome(duelBits = 3, edgeBits = 0)
        assertEquals(3, outcome3)
        assertEquals(7, ds.u16(CAREER_FLEET_WON), "outcome 3 must NOT increment CAREER_FLEET_WON")

        // Contrast: outcome 2 DOES increment CAREER_FLEET_WON
        gs.setShips(0, 0, 2)
        val outcome2 = sim.resolveOutcome(duelBits = 2, edgeBits = 0)
        assertEquals(2, outcome2)
        assertEquals(8, ds.u16(CAREER_FLEET_WON), "outcome 2 MUST increment CAREER_FLEET_WON")
    }

    @Test
    fun outcomeWritebackDisbandsLegionAndClearsRidingArmy() {
        // Outcome 1 disbands riding legion (keeping fleet.legion and legion.fleet per Q-NAVAL-01)
        run {
            val ds = testDs()
            val gs = GameState(ds)
            gs.setShips(0, 0, 0)
            gs.setShips(3, 0, 4)
            gs.setFleetStatus(0, 1)
            gs.setFleetLegion(0, 2)
            gs.setFleetLoc(3, 30)
            gs.setLegionType(2, 1)
            gs.setLegionLoc(2, 30)
            gs.setLegionFleet(2, 0)
            gs.setCommander(2, 5)
            gs.setCommanderState(5, 0)

            val sim = testSim(ds, player = 0, ai = 3)
            val outcome = sim.resolveOutcome(duelBits = 1, edgeBits = 0)
            assertEquals(1, outcome)
            assertEquals(NONE, gs.fleetStatus(0))
            assertEquals(NONE, gs.legionType(2))
            assertEquals(NONE, gs.legionLoc(2))
            assertEquals(1, gs.commanderState(5), "living commander freed to 1")
            assertEquals(2, gs.fleetLegion(0), "Q-NAVAL-01: fleet.legion stays intact")
            assertEquals(0, gs.legionFleet(2), "Q-NAVAL-01: legion.fleet stays intact")
        }

        // Outcome 2 clears slot-6 MARAUDERS riding army (and non-6 slot with army != NONE per ov5:B542)
        run {
            val ds = testDs()
            val gs = GameState(ds)
            gs.setShips(0, 0, 3)
            gs.setShips(6, 0, 0)
            gs.setFleetStatus(6, 1)
            gs.setFleetLegion(6, 4)
            gs.setFleetLoc(6, 30)
            gs.setArmyActive(4, 0xFFFF)

            val sim = testSim(ds, player = 0, ai = 6)
            val outcome = sim.resolveOutcome(duelBits = 2, edgeBits = 0)
            assertEquals(2, outcome)
            assertEquals(NONE, gs.fleetStatus(6))
            assertFalse(gs.armyActive(4), "riding enemy army must be cleared")
        }
    }

    @Test
    fun Q_NAVAL_05_shortCircuitZeroShipOutcomes() {
        // ai 0/0/0 -> outcome 2, C0FE += 1, C0FC unchanged, MESSAGE untouched
        run {
            val ds = testDs()
            val gs = GameState(ds)
            gs.setShips(0, 0, 4)
            gs.setShips(6, 0, 0)
            gs.setFleetStatus(6, 1)
            gs.setFleetLegion(6, 2)
            gs.setArmyActive(2, 0xFFFF)
            ds.w16(CAREER_FLEET_BATTLES, 10)
            ds.w16(CAREER_FLEET_WON, 3)
            ds.strcpy(MESSAGE, "KEEP")

            val sim = testSim(ds, player = 0, ai = 6)
            assertEquals(2, sim.resolveOutcome(duelBits = 0, edgeBits = 8, shortCircuitZeroShip = true))
            assertEquals(4, ds.u16(CAREER_FLEET_WON))
            assertEquals(10, ds.u16(CAREER_FLEET_BATTLES))
            assertEquals(NONE, gs.fleetStatus(6))
            assertFalse(gs.armyActive(2))
            assertEquals("KEEP", ds.cstr(MESSAGE))
        }

        // player 0/0/0 -> outcome 1, legion disbanded, C0FE unchanged
        run {
            val ds = testDs()
            val gs = GameState(ds)
            gs.setShips(0, 0, 0)
            gs.setShips(3, 0, 5)
            gs.setFleetStatus(0, 1)
            gs.setFleetLegion(0, 1)
            gs.setLegionType(1, 0)
            gs.setCommander(1, 2)
            gs.setCommanderState(2, 0)
            ds.w16(CAREER_FLEET_BATTLES, 10)
            ds.w16(CAREER_FLEET_WON, 3)

            val sim = testSim(ds, player = 0, ai = 3)
            assertEquals(1, sim.resolveOutcome(duelBits = 0, edgeBits = 0, shortCircuitZeroShip = true))
            assertEquals(3, ds.u16(CAREER_FLEET_WON))
            assertEquals(10, ds.u16(CAREER_FLEET_BATTLES))
            assertEquals(NONE, gs.fleetStatus(0))
            assertEquals(NONE, gs.legionType(1))
        }

        // both 0/0/0 -> outcome 3, C0FE unchanged
        run {
            val ds = testDs()
            val gs = GameState(ds)
            gs.setShips(0, 0, 0)
            gs.setShips(3, 0, 0)
            ds.w16(CAREER_FLEET_BATTLES, 10)
            ds.w16(CAREER_FLEET_WON, 3)

            val sim = testSim(ds, player = 0, ai = 3)
            assertEquals(3, sim.resolveOutcome(duelBits = 0, edgeBits = 0, shortCircuitZeroShip = true))
            assertEquals(3, ds.u16(CAREER_FLEET_WON))
            assertEquals(10, ds.u16(CAREER_FLEET_BATTLES))
            assertEquals(NONE, gs.fleetStatus(0))
            assertEquals(NONE, gs.fleetStatus(3))
        }
    }

    @Test
    fun boardingInitStepFinishAndResultText() {
        val ds = testDs()
        ds.setNavalRate(0, 50)
        ds.setNavalRate(1, 60)
        ds.setNavalOarFrame(0, 2)
        ds.setNavalOarFrame(1, 4)
        ds.w8(NAVAL_HUDMSG, 7)
        // Negative sum (-3) / 2 truncated toward zero == -1 (whereas arithmetic shr 1 gives -2!)
        ds.setNavalShipX(0, -5)
        ds.setNavalShipX(1, 2)
        ds.setNavalShipY(0, 81)
        ds.setNavalShipY(1, 100)
        ds.setNavalHull(0, 45)
        ds.setNavalHull(1, 60)
        ds.setNavalCrew(0, 30)
        ds.setNavalCrew(1, 0) // already 0 crew so loop runs exactly 20 steps then zeroes hull[1]

        val sim = testSim(ds)
        val st = sim.initBoarding(bits = 2)
        assertEquals(20, st.count)
        assertEquals(0, ds.u8(NAVAL_HUDMSG))
        assertEquals(60, ds.u8(NAVAL_RATE), "bits & 2 adds +10 to RATE[0]")
        assertEquals(60, ds.u8(NAVAL_RATE + 1), "bits & 1 clear -> RATE[1] unchanged")
        assertEquals(6, ds.navalOarFrame(0))
        assertEquals(6, ds.navalOarFrame(1))
        assertEquals(0x48, ds.u16(NAVAL_ROLLT))
        assertEquals(-1, st.midX, "(-5 + 2) / 2 truncated toward 0 must be -1")
        assertEquals(90, st.midY)

        // Run 19 steps -> not over yet
        repeat(19) {
            val r = sim.boardingStep()
            assertFalse(r.over)
            assertTrue(r.smokeFrame in 0..2)
        }
        assertEquals(60, ds.navalHull(1), "hull not zeroed before final step")

        // Step 20 -> over, hull[1] zeroed since crew[1] == 0
        val last = sim.boardingStep()
        assertTrue(last.over)
        assertEquals(0, ds.navalHull(1))
        assertEquals(45, ds.navalHull(0))

        // Build boarding result text: Roman board (bits=2), Rome lost
        val textRomeLost = sim.buildBoardingResultText(bits = 2)
        assertEquals(
            "Your sailors cheer lustily as they swing\nacross and board the enemy flagship.\n" +
                "After fierce combat aboard both ships,\n" +
                "the last of your men are thrown overboard,\nand the scurrilous enemy scuttles your flagship.",
            textRomeLost,
        )
        assertEquals(textRomeLost, ds.cstr(MESSAGE))

        // Enemy board (bits=1), both lost
        ds.setNavalCrew(0, 0)
        ds.setNavalCrew(1, 0)
        val textBothLost = sim.buildBoardingResultText(bits = 1)
        assertEquals(
            "The enemy swarms across the gangplanks.\n" +
                "After fierce combat aboard both ships,\n" +
                "they are each too damaged to stay afloat,\nand the two flagships sink together, bound\neternally in Neptune's playground.",
            textBothLost,
        )

        // Roman board (bits=2), enemy lost
        ds.setNavalCrew(0, 0)
        ds.setNavalCrew(1, 25)
        ds.setNavalHull(1, 50)
        val textEnemyLost = sim.buildBoardingResultText(bits = 2)
        assertEquals(
            "Your sailors cheer lustily as they swing\nacross and board the enemy flagship.\n" +
                "After fierce combat aboard both ships,\n" +
                "your axemen chop gaping holes in the enemy\nvessel, allowing Neptune to claim the hulk.",
            textEnemyLost,
        )

        // Verify boarding kill roll triggers when elapsed(8) > ROLLT
        ds.setNavalCrew(0, 50)
        ds.setNavalCrew(1, 50)
        ds.setNavalRate(0, 100)
        ds.setNavalRate(1, 100)
        sim.initBoarding(bits = 3)
        sim.timer.mark(8)
        advanceTicks(sim.timer, 0x49)
        sim.boardingStep()
        assertTrue(ds.navalCrew(0) < 50 || ds.navalCrew(1) < 50)
    }

    @Test
    fun finishDuelShipsAndWreckTurnLifecycle() {
        val ds = testDs()
        val gs = GameState(ds)
        gs.setShips(0, 2, 3)
        gs.setShips(3, 1, 5)
        ds.setNavalKind(1, 2)
        ds.setNavalKind(0, 1)
        ds.setNavalHull(1, 0)
        ds.setNavalHull(0, 20)
        ds.w8(NAVAL_HUDMSG, 4)

        val sim = testSim(ds)
        val bits = sim.finishDuelShips()
        assertEquals(1, bits)
        assertEquals(1L, u32(ds, CAREER_SHIPS_LOST))
        assertEquals(0L, u32(ds, CAREER_SHIPS_SUNK))
        assertEquals(3, gs.ships(0, 2), "sunk Roman flagship NOT returned")
        assertEquals(6, gs.ships(3, 1), "surviving enemy flagship returned")
        assertEquals(0, ds.u8(NAVAL_HUDMSG))

        // Wreck turn: bits == 0 -> null; bits == 3 -> BothSunk
        assertNull(sim.initWreckTurn(0))
        assertIs<WreckTurnState.BothSunk>(sim.initWreckTurn(3))

        // bits == 1 (Rome sunk): heading 6 -> step -1 toward 4, overlapping survivor nudged
        ds.setNavalHeading(1, 6)
        ds.setNavalHeading(0, 8)
        ds.setNavalShipX(1, 150)
        ds.setNavalShipY(1, 100)
        ds.setNavalShipX(0, 150)
        ds.setNavalShipY(0, 100)
        val turn = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(1))
        assertEquals(1, turn.wreck)
        assertEquals(0, turn.surv)
        assertEquals(-1, turn.step)
        assertEquals(6, ds.navalOarFrame(0))
        assertEquals(3, ds.navalOarFrame(1))
        // Overlapping initial rects -> smoke at midpoint (150, 100)
        assertEquals(150, turn.smokeX)
        assertEquals(100, turn.smokeY)

        var steps = 0
        while (!turn.done) {
            sim.stepWreckTurn(turn)
            steps++
            assertTrue(steps < 200, "wreck turn must terminate")
        }
        sim.finishWreckTurn(turn)
        assertEquals(4, ds.navalHeading(1))
        assertEquals(6, ds.navalOarFrame(1))
        assertTrue(ds.navalShipY(0) < 100, "survivor heading 8 nudges Y by -1 each overlap frame")
    }

    @Test
    fun buildResultTextAllOutcomesAndEnemyFlight() {
        val ds = testDs()
        val gs = GameState(ds)
        gs.setFleetLoc(3, 30)
        val sim = testSim(ds, player = 0, ai = 3)
        val header = "Classis I met the Carthaginian Fleet on the gently\nrolling waves of Mare Internum.\n\n"

        // Outcome 4 (retreat / tides No), duelBits = 0 (empty flagship para 0x3E02)
        assertEquals(
            header + "You retreat to safety with your remaining ships.",
            sim.buildResultText(duelBits = 0, edgeBits = 4, outcome = 4),
        )
        assertEquals(EMPTY_TEXT, ds.u16(NAVAL_RESULT_PTRS + 12))
        assertEquals(NAVAL_RESULT_FLEET_RETREAT, ds.u16(NAVAL_RESULT_PTRS + 14))

        // Outcome 1, duelBits = 1 (Rome flagship sunk)
        assertEquals(
            header +
                "The Sea and War Gods frown, and your\nflagship sinks beneath you.\n\n" +
                "With the sinking of the flagship, your sailors lose\nheart and the Roman fleet is defeated.",
            sim.buildResultText(duelBits = 1, edgeBits = 0, outcome = 1),
        )

        // Outcome 1, duelBits = 2 (enemy flagship sunk, Rome still lost fleet battle)
        assertEquals(
            header +
                "Neptune and Mars smile, and you destroy the enemy\nflagship, sending your foes to a watery death.\n\n" +
                "Alas, your ship duel was with the witless commander\nof the enemy fleet, and his more competent mates\nhave swept the seas clean of Roman vessels.",
            sim.buildResultText(duelBits = 2, edgeBits = 0, outcome = 1),
        )

        // Outcome 2, duelBits = 1 (Rome flagship sunk, Rome won fleet battle)
        assertEquals(
            header +
                "The Sea and War Gods frown, and your\nflagship sinks beneath you.\n\n" +
                "In spite of their admiral's bath,\nyour fleet prevails.",
            sim.buildResultText(duelBits = 1, edgeBits = 0, outcome = 2),
        )

        // Outcome 2, duelBits = 2 (enemy flagship sunk, Rome won fleet battle)
        assertEquals(
            header +
                "Neptune and Mars smile, and you destroy the enemy\nflagship, sending your foes to a watery death.\n\n" +
                "The enemy force is disheartened when their leader\nis sent to Neptune's locker without a sword, and\nyour ships make quick work of them.",
            sim.buildResultText(duelBits = 2, edgeBits = 0, outcome = 2),
        )

        // Outcome 3, duelBits = 3 (both sunk, both fleets lost)
        assertEquals(
            header +
                "Such commanders lead these fleets, that Neptune calls\nthem both to his underwater realm.\n\n" +
                "The fleets fight until sunset, when the last two\nvessels sink, together forever in a deadly embrace.",
            sim.buildResultText(duelBits = 3, edgeBits = 0, outcome = 3),
        )

        // Enemy flight (edgeBits == 8): outcome 2 and outcome 1
        assertEquals(
            header +
                "The enemy admiral, recognizing your superiority,\nflees for the safety of his home port.\n\n" +
                "Their leader's flight from battle disheartens\nthe enemy, and your brave crews destroy them easily.",
            sim.buildResultText(duelBits = 0, edgeBits = 8, outcome = 2),
        )
        assertEquals(
            header +
                "The enemy admiral, recognizing your superiority,\nflees for the safety of his home port.\n\n" +
                "In spite of their admiral's cowardly flight,\nthe enemy fleet overwhelms your ships.",
            sim.buildResultText(duelBits = 0, edgeBits = 8, outcome = 1),
        )
        assertEquals(ds.cstr(MESSAGE), sim.buildResultText(duelBits = 0, edgeBits = 8, outcome = 1))
    }
}

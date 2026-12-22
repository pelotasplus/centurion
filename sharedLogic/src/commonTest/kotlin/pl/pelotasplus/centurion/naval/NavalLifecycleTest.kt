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

        // Step 20 -> over, but hull[1] stays intact for final HUD frame until finishBoarding() (ov5:BCA0..BCA9)
        val last = sim.boardingStep()
        assertTrue(last.over)
        assertNull(last.burnFrame1)
        assertNull(last.burnFrame0)
        assertEquals(60, ds.navalHull(1), "boardingStep must NOT zero hull[1] before finishBoarding()")
        assertEquals(45, ds.navalHull(0))

        // finishBoarding() (ov5:BCA9..BCD9) zeroes hull[1] and sets DS:96D2 outcome pointer
        sim.finishBoarding()
        assertEquals(0, ds.navalHull(1))
        assertEquals(45, ds.navalHull(0))
        assertEquals(ds.u16(NAVAL_BOARD_TEXTS + 4), ds.u16(NAVAL_BOARD_TEXTS + 14))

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
        ds.setNavalShipX(1, 140)
        ds.setNavalShipY(1, 90)
        ds.setNavalShipX(0, 155)
        ds.setNavalShipY(0, 101)
        val turn = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(1))
        assertEquals(1, turn.wreck)
        assertEquals(0, turn.surv)
        assertEquals(-1, turn.step)
        assertEquals(6, ds.navalOarFrame(0))
        assertEquals(3, ds.navalOarFrame(1))
        // Overlapping initial rects -> smoke at midpoint ((140+155)/2=147, (90+101)/2=95)
        assertEquals(147, turn.smokeX)
        assertEquals(95, turn.smokeY)

        var steps = 0
        while (!turn.done) {
            val stepRes = sim.stepWreckTurn(turn)
            assertNull(stepRes.survBurnFrame)
            assertNull(stepRes.wreckBurnFrame)
            steps++
            assertTrue(steps < 200, "wreck turn must terminate")
        }
        assertNull(sim.finishWreckTurn(turn))
        assertEquals(4, ds.navalHeading(1))
        assertEquals(6, ds.navalOarFrame(1))
        assertTrue(ds.navalShipY(0) < 101, "survivor heading 8 nudges Y by -1 each overlap frame")
    }

    @Test
    fun stepSinkingSharkSuppressedInsideOpposingWreckRectVsOutside() {
        val ds = testDs()
        val sim = testSim(ds)

        // Enemy (side 0, kind 1: -27,-21,21,20) at (100, 80) -> enemyRect = (73, 59, 121, 100)
        // Rome  (side 1, kind 0: -28,-19,19,17) at (110, 60) -> romeRect  = (82, 41, 129, 77)
        ds.setNavalKind(0, 1)
        ds.setNavalKind(1, 0)
        ds.setNavalShipX(0, 100)
        ds.setNavalShipY(0, 80)
        ds.setNavalShipX(1, 110)
        ds.setNavalShipY(1, 60)

        val sink = sim.initSinking(bits = 3)
        assertEquals(NavalRect(82, 41, 129, 77), sink.romeRect)
        assertEquals(NavalRect(73, 59, 121, 100), sink.enemyRect)
        // Rome shark at (82, 81) is INSIDE enemyRect (73..121, 59..100); enemy shark at (73, 104) is OUTSIDE romeRect
        assertEquals(82, ds.s16(SHARK_X))
        assertEquals(81, ds.s16(SHARK_Y))
        assertEquals(73, ds.s16(SHARK_X + 2))
        assertEquals(104, ds.s16(SHARK_Y + 2))

        // Set Rome shark frame to 4 so calling stepShark(0) would advance to 5 and consume RNG
        ds.w8(SHARK_FRAME, 4)
        val rngBefore = ds.u16(0x00C8) to ds.u16(0x00CA)

        val r0 = sim.stepSinking(sink)
        assertEquals(0, r0.frame)
        assertEquals(0, r0.drawRomeFrame)
        assertEquals(0, r0.drawEnemyFrame)
        assertNull(r0.shark0, "Rome shark inside enemyRect must be suppressed (ov5:D7AE..D7C5)")
        assertEquals(82, ds.s16(SHARK_X), "suppressed Rome shark X unchanged")
        assertEquals(4, ds.u8(SHARK_FRAME), "suppressed Rome shark frame unchanged")
        assertEquals(rngBefore, ds.u16(0x00C8) to ds.u16(0x00CA), "suppressed shark must not draw RNG")
        assertEquals(
            SharkDrawInfo(oldX = 73, newX = 74, y = 104, frameDrawn = 1),
            r0.shark1,
            "enemy shark outside romeRect must step",
        )
        assertEquals(74, ds.s16(SHARK_X + 2))
        assertEquals(2, ds.u8(SHARK_FRAME + 1))

        // Exact inclusive boundary of enemyRect (x2=121, y2=100) still suppresses Rome shark (017f:8238 jl/jg)
        ds.w16(SHARK_X, 121)
        ds.w16(SHARK_Y, 100)
        ds.w8(SHARK_FRAME, 4)
        // Place enemy shark on exact inclusive corner of romeRect (x1=82, y1=41) -> suppressed too!
        ds.w16(SHARK_X + 2, 82)
        ds.w16(SHARK_Y + 2, 41)
        ds.w8(SHARK_FRAME + 1, 4)
        val rngBeforeBoundary = ds.u16(0x00C8) to ds.u16(0x00CA)

        val r1 = sim.stepSinking(sink)
        assertNull(r1.shark0, "Rome shark on inclusive enemyRect corner (121, 100) must be suppressed")
        assertNull(r1.shark1, "enemy shark on inclusive romeRect corner (82, 41) must be suppressed")
        assertEquals(121, ds.s16(SHARK_X))
        assertEquals(82, ds.s16(SHARK_X + 2))
        assertEquals(4, ds.u8(SHARK_FRAME))
        assertEquals(4, ds.u8(SHARK_FRAME + 1))
        assertEquals(rngBeforeBoundary, ds.u16(0x00C8) to ds.u16(0x00CA))

        // 1 pixel outside each opposing rect -> BOTH step and draw RNG (frame 4 -> 5)
        ds.w16(SHARK_X, 122)
        ds.w16(SHARK_Y, 100)
        ds.w16(SHARK_X + 2, 81)
        ds.w16(SHARK_Y + 2, 41)

        val r2 = sim.stepSinking(sink)
        assertEquals(SharkDrawInfo(oldX = 122, newX = 123, y = 100, frameDrawn = 4), r2.shark0)
        assertEquals(SharkDrawInfo(oldX = 81, newX = 82, y = 41, frameDrawn = 4), r2.shark1)
        assertEquals(123, ds.s16(SHARK_X))
        assertEquals(82, ds.s16(SHARK_X + 2))
        assertNotEquals(rngBeforeBoundary, ds.u16(0x00C8) to ds.u16(0x00CA), "stepping frame 4->5 must draw RNG")
    }

    @Test
    fun Q_NAVAL_06_stepSinkingAfterSameKindBothSunkAndAsymmetricFrames() {
        // Case 1: Q-NAVAL-06 same-kind both-sunk (kind 0 == kind 0, 22 frames -> 23 loop iterations 0..22)
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalKind(0, 0)
            ds.setNavalKind(1, 0)
            ds.setNavalShipX(0, 100)
            ds.setNavalShipY(0, 80) // enemyRect = (72, 61, 119, 97)
            ds.setNavalShipX(1, 200)
            ds.setNavalShipY(1, 110) // romeRect = (172, 91, 219, 127)
            // Pre-seeded enemy shark outside romeRect (x=42 < 172)
            ds.w16(SHARK_X + 2, 42)
            ds.w16(SHARK_Y + 2, 55)
            ds.w8(SHARK_FRAME + 1, 3)

            val sink = sim.initSinking(bits = 3)
            val results = mutableListOf<SinkingStepResult>()
            while (!sink.done) {
                results += sim.stepSinking(sink)
                assertTrue(results.size <= 40, "sinking must terminate")
            }

            // ov5:D7CD / D827 uses cmp frameCount, si; jle done -> 22 frames runs si = 0..22 (23 iterations)
            assertEquals(23, results.size)
            assertEquals(0, results.first().frame)
            assertEquals(0, results.first().drawRomeFrame)
            assertEquals(0, results.first().drawEnemyFrame)
            assertEquals(SharkDrawInfo(oldX = 172, newX = 173, y = 131, frameDrawn = 0), results.first().shark0)
            assertEquals(SharkDrawInfo(oldX = 42, newX = 43, y = 55, frameDrawn = 3), results.first().shark1)
            assertFalse(results.first().done)

            for (i in 0 until 22) {
                assertEquals(i, results[i].drawRomeFrame)
                assertEquals(i, results[i].drawEnemyFrame)
                assertFalse(results[i].done)
            }
            val last = results.last()
            assertEquals(22, last.frame)
            assertNull(last.drawRomeFrame)
            assertNull(last.drawEnemyFrame)
            assertTrue(last.done)
            assertEquals(195, ds.s16(SHARK_X), "Rome shark advances 23 pixels (172 + 23)")
            assertEquals(65, ds.s16(SHARK_X + 2), "Q-NAVAL-06 enemy shark still advances 23 pixels from pre-seeded X (42 + 23)")
        }

        // Case 2: Asymmetric kinds (Rome kind 0 = 22 frames, enemy kind 1 = 27 frames -> 28 iterations 0..27)
        // ov5:D7A8 checks sinksRome (not romeDone), so Rome's shark keeps stepping on frames 22..27!
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalKind(1, 0) // 22 frames
            ds.setNavalKind(0, 1) // 27 frames
            ds.setNavalShipX(0, 60)
            ds.setNavalShipY(0, 60) // enemyRect = (33, 39, 81, 80)
            ds.setNavalShipX(1, 220)
            ds.setNavalShipY(1, 100) // romeRect = (192, 81, 239, 117)

            val sink = sim.initSinking(bits = 3)
            val results = mutableListOf<SinkingStepResult>()
            while (!sink.done) {
                results += sim.stepSinking(sink)
            }
            assertEquals(28, results.size)
            for (i in 22 until 27) {
                assertNull(results[i].drawRomeFrame, "Rome finished drawing at frame 22")
                assertEquals(i, results[i].drawEnemyFrame, "enemy keeps drawing through frame 26")
                assertEquals(192 + i, results[i].shark0?.oldX, "Rome shark keeps stepping while enemy sinks (ov5:D7A8)")
                assertFalse(results[i].done)
            }
            assertTrue(results[27].done)
            assertNull(results[27].drawEnemyFrame)
            assertEquals(192 + 28, ds.s16(SHARK_X))
            assertEquals(33 + 28, ds.s16(SHARK_X + 2))
        }
    }

    @Test
    fun burningDuringBoardingWreckTurnAndFinishWreckTurn() {
        // 1. Boarding (ov5:BC7B..BC81): stepBurning(1) then stepBurning(0), exposing drawn fire frames 0..2 / null
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalCrew(0, 40)
            ds.setNavalCrew(1, 40)
            ds.setNavalHull(1, 40)
            ds.setNavalHull(0, 50)
            ds.setNavalBurning(1, 1) // BURN 1 -> 0: (0 & 0xF) == 0 -> hull 40 -> 39, BURNF 2 -> 0, draws frame 0!
            ds.w8(NAVAL_BURN_FRAME + 1, 2)
            ds.setNavalBurning(0, 17) // BURN 17 -> 16: (16 & 0xF) == 0 -> hull 50 -> 49, BURNF 0 -> 1, draws frame 1
            ds.w8(NAVAL_BURN_FRAME + 0, 0)

            sim.initBoarding(bits = 2)
            sim.timer.mark(8)

            val step1 = sim.boardingStep()
            assertEquals(0, step1.burnFrame1, "BURN: 1 -> 0 MUST still report drawn fire frame 0 (ov5:CD61..CD75)")
            assertEquals(1, step1.burnFrame0)
            assertEquals(0, ds.navalBurning(1))
            assertEquals(39, ds.navalHull(1))
            assertEquals(0, ds.u8(NAVAL_BURN_FRAME + 1))
            assertEquals(16, ds.navalBurning(0))
            assertEquals(49, ds.navalHull(0))
            assertEquals(1, ds.u8(NAVAL_BURN_FRAME + 0))

            val step2 = sim.boardingStep()
            assertNull(step2.burnFrame1, "BURN == 0 returns null fire frame")
            assertEquals(2, step2.burnFrame0)
            assertEquals(39, ds.navalHull(1))
            assertEquals(15, ds.navalBurning(0))
            assertEquals(49, ds.navalHull(0), "(15 & 0xF) != 0 must not decrement hull")
            assertEquals(2, ds.u8(NAVAL_BURN_FRAME + 0))
        }

        // 2. Wreck turn (ov5:D5A6..D5AF) and finishWreckTurn (ov5:D601, Ruling 3)
        run {
            val ds = testDs()
            val sim = testSim(ds)
            // bits = 1 -> wreck = 1 (Rome), surv = 0 (enemy), non-overlapping, heading 5 -> 4
            ds.setNavalKind(0, 0)
            ds.setNavalKind(1, 0)
            ds.setNavalHeading(1, 5)
            ds.setNavalHeading(0, 8)
            ds.setNavalShipX(1, 50)
            ds.setNavalShipY(1, 50)
            ds.setNavalShipX(0, 250)
            ds.setNavalShipY(0, 150)
            ds.setNavalHull(0, 40)
            ds.setNavalHull(1, 10)
            ds.setNavalBurning(0, 3) // step1: 3->2 (f=2), step2: 2->1 (f=0), finishWreckTurn: 1->0 (f=1, hull 40->39!)
            ds.w8(NAVAL_BURN_FRAME + 0, 1)
            ds.setNavalBurning(1, 1) // step1: 1->0 (f=0, hull 10->9), step2: null
            ds.w8(NAVAL_BURN_FRAME + 1, 2)

            val turn = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))

            val s1 = sim.stepWreckTurn(turn)
            assertFalse(s1.done)
            assertEquals(2, s1.survBurnFrame)
            assertEquals(0, s1.wreckBurnFrame, "wreck BURN: 1 -> 0 must report drawn fire frame 0")
            assertEquals(2, ds.navalBurning(0))
            assertEquals(40, ds.navalHull(0))
            assertEquals(0, ds.navalBurning(1))
            assertEquals(9, ds.navalHull(1))

            val s2 = sim.stepWreckTurn(turn)
            assertTrue(s2.done)
            assertEquals(0, s2.survBurnFrame)
            assertNull(s2.wreckBurnFrame)
            assertEquals(1, ds.navalBurning(0))
            assertEquals(40, ds.navalHull(0))

            // Seed wreck BURN = 5 to prove finishWreckTurn (ov5:D601) steps ONLY surv, NOT wreck
            ds.setNavalBurning(1, 5)
            val finishBurn = sim.finishWreckTurn(turn)
            assertEquals(1, finishBurn, "finishWreckTurn must step surv BURN: 1 -> 0 and return frame 1")
            assertEquals(0, ds.navalBurning(0))
            assertEquals(39, ds.navalHull(0), "(0 & 0xF) == 0 decrements surv hull in finishWreckTurn")
            assertEquals(6, ds.navalOarFrame(1), "OAR_FRAME[wreck] reset to 6")
            assertEquals(5, ds.navalBurning(1), "finishWreckTurn must NOT step wreck burning")

            // When surv BURN == 0, finishWreckTurn returns null and leaves hull untouched
            assertNull(sim.finishWreckTurn(turn))
            assertEquals(39, ds.navalHull(0))
        }
    }

    @Test
    fun wreckTurnSmokeMidpointDistinctOddNegativeAndNonOverlapping() {
        // 1. Overlapping distinct ships with positive odd sums: (140+155)/2 = 147, (90+101)/2 = 95
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalKind(0, 0)
            ds.setNavalKind(1, 0)
            ds.setNavalHeading(1, 6)
            ds.setNavalHeading(0, 8)
            ds.setNavalShipX(1, 140)
            ds.setNavalShipY(1, 90)
            ds.setNavalShipX(0, 155)
            ds.setNavalShipY(0, 101)
            val turn = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))
            assertEquals(147, turn.smokeX, "(140 + 155) / 2 = 147")
            assertEquals(95, turn.smokeY, "(90 + 101) / 2 = 95")
        }

        // 2. Overlapping distinct ships with negative odd sums: cwd; idiv 2 truncates toward 0 (-7/2=-3, -5/2=-2)
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalKind(0, 0)
            ds.setNavalKind(1, 0)
            ds.setNavalHeading(1, 6)
            ds.setNavalHeading(0, 8)
            ds.setNavalShipX(1, -10)
            ds.setNavalShipY(1, -7)
            ds.setNavalShipX(0, 3)
            ds.setNavalShipY(0, 2)
            val turn = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))
            assertEquals(-3, turn.smokeX, "(-10 + 3) / 2 truncated toward 0 must be -3 (not -4)")
            assertEquals(-2, turn.smokeY, "(-7 + 2) / 2 truncated toward 0 must be -2 (not -3)")
        }

        // 3. Non-overlapping ships: smoke stays at wreck (x, y), NOT midpoint (ov5:D4D2 jz D4FE)
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalKind(0, 0)
            ds.setNavalKind(1, 0)
            ds.setNavalHeading(1, 6)
            ds.setNavalHeading(0, 8)
            ds.setNavalShipX(1, 50)
            ds.setNavalShipY(1, 50)
            ds.setNavalShipX(0, 250)
            ds.setNavalShipY(0, 150)
            val turn = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))
            assertEquals(50, turn.smokeX, "non-overlapping smokeX must stay at wreck X")
            assertEquals(50, turn.smokeY, "non-overlapping smokeY must stay at wreck Y")
        }
    }

    @Test
    fun lifecycleTimerMarksSetExactSlots() {
        fun writeSlot(ds: DsImage, slot: Int, value: Long) {
            val off = 0x46 + 4 * slot
            ds.w16(off, (value and 0xFFFFL).toInt())
            ds.w16(off + 2, ((value ushr 16) and 0xFFFFL).toInt())
        }

        // 1. boardingStep timer.mark(8) (ov5:BC20)
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalCrew(0, 30)
            ds.setNavalCrew(1, 30)
            ds.setNavalRate(0, 50)
            ds.setNavalRate(1, 50)
            sim.initBoarding(bits = 2)
            for (s in 0 until 16) writeSlot(ds, s, 100L + s)
            // Set now = 108 + 0x48 (elapsed(8) == 0x48 <= ROLLT -> must NOT mark slot 8)
            ds.w16(0x42, 108 + 0x48)
            ds.w16(0x44, 0)
            sim.boardingStep()
            assertEquals(108L, u32(ds, 0x46 + 4 * 8), "elapsed(8) == ROLLT must NOT re-mark slot 8")
            assertEquals(0x48, ds.u16(NAVAL_ROLLT))

            // Advance 1 tick -> elapsed(8) == 0x49 > ROLLT -> MUST call timer.mark(8) and roll new ROLLT
            val expectedRollt = Rng(DsImage(ds.bytes.copyOf())).next(0x6C)
            sim.timer.tick()
            val markTick = sim.timer.now
            sim.boardingStep()
            assertEquals(markTick, u32(ds, 0x46 + 4 * 8), "boardingStep must mark slot 8 (ov5:BC20)")
            assertEquals(0, sim.timer.elapsed(8))
            assertEquals(expectedRollt, ds.u16(NAVAL_ROLLT))
            assertEquals(100L, u32(ds, 0x46), "other slots must stay untouched")
        }

        // 2. applyTidesChoice(true) timer.markAll() (ov5:BEB3); false must not mark
        run {
            val ds = testDs()
            val sim = testSim(ds)
            for (s in 0 until 16) writeSlot(ds, s, 200L + s)
            ds.w16(0x42, 500)
            ds.w16(0x44, 0)

            sim.applyTidesChoice(reengage = false, edgeBits = 4)
            for (s in 0 until 16) {
                assertEquals(200L + s, u32(ds, 0x46 + 4 * s), "Tides No must not modify slot $s")
            }

            sim.applyTidesChoice(reengage = true, edgeBits = 4)
            for (s in 0 until 16) {
                assertEquals(500L, u32(ds, 0x46 + 4 * s), "Tides Yes must markAll() slot $s (ov5:BEB3)")
                assertEquals(0, sim.timer.elapsed(s))
            }
        }

        // 3. stepWreckTurn timer.mark0() (ov5:D507)
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalKind(1, 0)
            ds.setNavalKind(0, 0)
            ds.setNavalHeading(1, 6)
            ds.setNavalHeading(0, 8)
            ds.setNavalShipX(1, 50)
            ds.setNavalShipY(1, 50)
            ds.setNavalShipX(0, 250)
            ds.setNavalShipY(0, 150)
            val turn = assertIs<WreckTurnState.Turning>(sim.initWreckTurn(bits = 1))
            for (s in 0 until 16) writeSlot(ds, s, 300L + s)
            ds.w16(0x42, 700)
            ds.w16(0x44, 0)

            sim.stepWreckTurn(turn)
            assertEquals(700L, u32(ds, 0x46), "stepWreckTurn must mark0() (ov5:D507)")
            assertEquals(0, sim.timer.elapsed0())
            for (s in 1 until 16) {
                assertEquals(300L + s, u32(ds, 0x46 + 4 * s), "stepWreckTurn must not modify slot $s")
            }
        }

        // 4. stepSinking timer.mark0() (ov5:D7A5)
        run {
            val ds = testDs()
            val sim = testSim(ds)
            ds.setNavalKind(1, 0)
            ds.setNavalShipX(1, 150)
            ds.setNavalShipY(1, 100)
            val sink = sim.initSinking(bits = 1)
            for (s in 0 until 16) writeSlot(ds, s, 400L + s)
            ds.w16(0x42, 900)
            ds.w16(0x44, 0)

            sim.stepSinking(sink)
            assertEquals(900L, u32(ds, 0x46), "stepSinking must mark0() (ov5:D7A5)")
            assertEquals(0, sim.timer.elapsed0())
            for (s in 1 until 16) {
                assertEquals(400L + s, u32(ds, 0x46 + 4 * s), "stepSinking must not modify slot $s")
            }
        }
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

package pl.pelotasplus.centurion.naval

import pl.pelotasplus.centurion.boot.SyntheticBoot
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.cstr
import pl.pelotasplus.centurion.strategic.CAREER_FLEET_BATTLES
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.SHIP_MEN
import pl.pelotasplus.centurion.strategic.strcpy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class NavalSetupTest {
    private fun navalDs(): DsImage = SyntheticBoot.ds().also { ds ->
        MainStartup.apply(ds, BootOptions(biosTicks = 4))
        // Populate OVL0 naval tables with exact shipped values from OVL0.OVL.
        // DS:56FE..5701 acc init (0, 0)
        ds.w16(NAVAL_ACC_INIT, 0)
        ds.w16(NAVAL_ACC_INIT + 2, 0)

        // DS:8EDE crew (50, 100, 200), DS:8EE2 hull (30, 45, 60)
        listOf(50, 100, 200).forEachIndexed { i, v -> ds.w8(SHIP_MEN + i, v) }
        listOf(30, 45, 60).forEachIndexed { i, v -> ds.w8(NAVAL_BASE_HULL + i, v) }

        // DS:8EE6 enemy rate mod (-5, -2, 0, 5), DS:8EEA Rome rate mod (5, 3, 0, -5)
        listOf(-5, -2, 0, 5).forEachIndexed { i, v -> ds.w8(NAVAL_RATE_MOD_ENEMY + i, v) }
        listOf(5, 3, 0, -5).forEachIndexed { i, v -> ds.w8(NAVAL_RATE_MOD_ROME + i, v) }

        // DS:971A starts (280, 160, 40, 40)
        ds.w16(NAVAL_START_POS, 280)
        ds.w16(NAVAL_START_POS + 2, 160)
        ds.w16(NAVAL_START_POS + 4, 40)
        ds.w16(NAVAL_START_POS + 6, 40)

        // Flagship strings, ptrs, hotkeys, items, menu descriptor (DS:96D4..9761)
        ds.strcpy(0x96D4, "Trireme")
        ds.strcpy(0x96DC, "Quinquereme")
        ds.strcpy(0x96E8, "Galleon")
        ds.strcpy(0x96F0, "Choose a flag ship:")
        ds.w16(NAVAL_FLAGSHIP_NAMES, 0x96D4)
        ds.w16(NAVAL_FLAGSHIP_NAMES + 2, 0x96DC)
        ds.w16(NAVAL_FLAGSHIP_NAMES + 4, 0x96E8)
        ds.w8(NAVAL_FLAGSHIP_HOTKEYS, 'T'.code)
        ds.w8(NAVAL_FLAGSHIP_HOTKEYS + 1, 'Q'.code)
        ds.w8(NAVAL_FLAGSHIP_HOTKEYS + 2, 'G'.code)

        for (i in 0 until 3) {
            val base = NAVAL_FLAGSHIP_ITEMS + 12 * i
            ds.w16(base, 0x3E02)
            ds.w8(base + 2, 0)
            ds.w8(base + 3, 0)
            ds.w16(base + 4, 7)
            ds.w16(base + 6, 0x12 + 13 * i)
            ds.w16(base + 8, 0x5D)
            ds.w16(base + 10, 0x1C + 13 * i)
        }
        ds.w16(NAVAL_FLAGSHIP_MENU, 110)
        ds.w16(NAVAL_FLAGSHIP_MENU + 2, 70)
        ds.w16(NAVAL_FLAGSHIP_MENU + 4, 210)
        ds.w16(NAVAL_FLAGSHIP_MENU + 6, 0x76)
        ds.w16(NAVAL_FLAGSHIP_MENU + 8, 0)
        ds.w16(NAVAL_FLAGSHIP_MENU + 10, NAVAL_FLAGSHIP_ITEMS)
        ds.w16(NAVAL_FLAGSHIP_MENU + 12, 0x96F0)
        ds.w8(NAVAL_FLAGSHIP_MENU + 14, 3)
        ds.w8(NAVAL_FLAGSHIP_MENU + 15, 0xFF)
        ds.w16(NAVAL_FLAGSHIP_MENU + 16, 0xFFFF)

        // DS:9818 speed by kind × oar (3 × 5)
        val speeds = listOf(
            0, 2, 3, 5, 6,
            0, 2, 3, 4, 5,
            0, 1, 2, 3, 4,
        )
        speeds.forEachIndexed { i, v -> ds.w8(NAVAL_SPEED_TABLE + i, v) }
    }

    private fun setFleetShips(gs: GameState, fleet: Int, tri: Int, quin: Int, gal: Int) {
        gs.setShips(fleet, 0, tri)
        gs.setShips(fleet, 1, quin)
        gs.setShips(fleet, 2, gal)
    }

    @Test
    fun Q_NAVAL_05_zeroShipAiReturnsVictoryWithoutWrap() {
        val ds = navalDs()
        val gs = GameState(ds)
        setFleetShips(gs, fleet = 0, tri = 1, quin = 0, gal = 0)
        setFleetShips(gs, fleet = GameState.MARAUDERS, tri = 0, quin = 0, gal = 0)

        assertEquals(EntryCheck.AiEmpty, checkZeroShipEntry(ds, player = 0, ai = GameState.MARAUDERS))
        assertEquals(0, gs.ships(GameState.MARAUDERS, 0))
        assertEquals(0, gs.ships(GameState.MARAUDERS, 1))
        assertEquals(0, gs.ships(GameState.MARAUDERS, 2))
        assertEquals(1, gs.ships(0, 0))
    }

    @Test
    fun Q_NAVAL_05_zeroShipPlayerReturnsDefeatWithoutStackRead() {
        val ds = navalDs()
        val gs = GameState(ds)
        setFleetShips(gs, fleet = 0, tri = 0, quin = 0, gal = 0)
        setFleetShips(gs, fleet = 3, tri = 0, quin = 2, gal = 0)

        assertEquals(EntryCheck.PlayerEmpty, checkZeroShipEntry(ds, player = 0, ai = 3))
    }

    @Test
    fun Q_NAVAL_05_bothZeroShipsReturns3() {
        val ds = navalDs()
        val gs = GameState(ds)
        setFleetShips(gs, fleet = 0, tri = 0, quin = 0, gal = 0)
        setFleetShips(gs, fleet = 3, tri = 0, quin = 0, gal = 0)

        assertEquals(EntryCheck.BothEmpty, checkZeroShipEntry(ds, player = 0, ai = 3))

        // Non-zero on kind 2 only (separates summing all 3 kinds from checking kind 0 only)
        setFleetShips(gs, fleet = 0, tri = 0, quin = 0, gal = 1)
        setFleetShips(gs, fleet = 3, tri = 0, quin = 0, gal = 4)
        assertEquals(EntryCheck.Proceed, checkZeroShipEntry(ds, player = 0, ai = 3))

        // u16 width & 16-bit wrap: 0x0100 is non-zero (fails u8 truncation), 0x8000 + 0x8000 wraps to 0
        setFleetShips(gs, fleet = 0, tri = 0x0100, quin = 0, gal = 0)
        setFleetShips(gs, fleet = 3, tri = 0x0100, quin = 0, gal = 0)
        assertEquals(EntryCheck.Proceed, checkZeroShipEntry(ds, player = 0, ai = 3))
        setFleetShips(gs, fleet = 0, tri = 0x8000, quin = 0x8000, gal = 0)
        setFleetShips(gs, fleet = 3, tri = 0x0100, quin = 0, gal = 0)
        assertEquals(EntryCheck.PlayerEmpty, checkZeroShipEntry(ds, player = 0, ai = 3))
    }

    @Test
    fun flagshipMenuPatchingForOneTwoAndThreeKinds() {
        // 1 kind (Galleon only): Auto(2), DS:975E = 1, item 0 patched, DS:9756 untouched
        val ds1 = navalDs()
        ds1.w16(NAVAL_FLAGSHIP_MENU + 6, 0x82)
        setFleetShips(GameState(ds1), fleet = 0, tri = 0, quin = 0, gal = 5)
        val c1 = assertIs<FlagshipChoice.Auto>(prepareFlagshipMenu(ds1, player = 0))
        assertEquals(2, c1.kind)
        assertEquals(1, ds1.u8(NAVAL_FLAGSHIP_MENU + 0x0E))
        assertEquals(0x82, ds1.u16(NAVAL_FLAGSHIP_MENU + 6))
        assertEquals("Galleon", ds1.cstr(ds1.u16(NAVAL_FLAGSHIP_ITEMS)))
        assertEquals('G'.code, ds1.u8(NAVAL_FLAGSHIP_ITEMS + 2))

        // 2 kinds (Trireme + Galleon): Menu([0, 2]), DS:975E = 2, DS:9756 = 0x76 (118)
        val ds2 = navalDs()
        ds2.w16(NAVAL_FLAGSHIP_MENU + 6, 0x82)
        setFleetShips(GameState(ds2), fleet = 0, tri = 3, quin = 0, gal = 2)
        val c2 = assertIs<FlagshipChoice.Menu>(prepareFlagshipMenu(ds2, player = 0))
        assertEquals(listOf(0, 2), c2.kinds)
        assertEquals(2, ds2.u8(NAVAL_FLAGSHIP_MENU + 0x0E))
        assertEquals(0x76, ds2.u16(NAVAL_FLAGSHIP_MENU + 6))
        assertEquals("Trireme", ds2.cstr(ds2.u16(NAVAL_FLAGSHIP_ITEMS)))
        assertEquals('T'.code, ds2.u8(NAVAL_FLAGSHIP_ITEMS + 2))
        assertEquals("Galleon", ds2.cstr(ds2.u16(NAVAL_FLAGSHIP_ITEMS + 12)))
        assertEquals('G'.code, ds2.u8(NAVAL_FLAGSHIP_ITEMS + 12 + 2))

        // 3 kinds: Menu([0, 1, 2]), DS:975E = 3, DS:9756 = 0x82 (130), matching flagship-menu.bin (110,70)-(210,130)
        val ds3 = navalDs()
        setFleetShips(GameState(ds3), fleet = 0, tri = 1, quin = 2, gal = 3)
        val c3 = assertIs<FlagshipChoice.Menu>(prepareFlagshipMenu(ds3, player = 0))
        assertEquals(listOf(0, 1, 2), c3.kinds)
        assertEquals(3, ds3.u8(NAVAL_FLAGSHIP_MENU + 0x0E))
        assertEquals(110, ds3.s16(NAVAL_FLAGSHIP_MENU))
        assertEquals(70, ds3.s16(NAVAL_FLAGSHIP_MENU + 2))
        assertEquals(210, ds3.s16(NAVAL_FLAGSHIP_MENU + 4))
        assertEquals(0x82, ds3.s16(NAVAL_FLAGSHIP_MENU + 6))
        assertEquals("Trireme", ds3.cstr(ds3.u16(NAVAL_FLAGSHIP_ITEMS)))
        assertEquals('T'.code, ds3.u8(NAVAL_FLAGSHIP_ITEMS + 2))
        assertEquals("Quinquereme", ds3.cstr(ds3.u16(NAVAL_FLAGSHIP_ITEMS + 12)))
        assertEquals('Q'.code, ds3.u8(NAVAL_FLAGSHIP_ITEMS + 12 + 2))
        assertEquals("Galleon", ds3.cstr(ds3.u16(NAVAL_FLAGSHIP_ITEMS + 24)))
        assertEquals('G'.code, ds3.u8(NAVAL_FLAGSHIP_ITEMS + 24 + 2))

        // u16 ship count 0x0100 must be recognized as non-zero (catches u8 truncation)
        val dsU16 = navalDs()
        setFleetShips(GameState(dsU16), fleet = 0, tri = 0, quin = 0x0100, gal = 0)
        val cU16 = assertIs<FlagshipChoice.Auto>(prepareFlagshipMenu(dsU16, player = 0))
        assertEquals(1, cU16.kind)
    }

    @Test
    fun pickFlagshipAutoSelectsAndEscRefusalLeavesEnemyAndRemaindersUntouched() {
        // 1 kind: auto-selects without waiting for menu input
        val dsAuto = navalDs()
        setFleetShips(GameState(dsAuto), fleet = 0, tri = 0, quin = 4, gal = 0)
        val mAuto = GameMachine(dsAuto, SyntheticBoot.assets())
        var pickedAuto: Int? = -1
        mAuto.start { pickedAuto = pickFlagship(mAuto, player = 0) }
        mAuto.tick()
        assertEquals(1, pickedAuto)

        // 2 kinds (Trireme + Galleon): pressing 'g' picks menu item 1 -> kind 2
        val dsPick = navalDs()
        setFleetShips(GameState(dsPick), fleet = 0, tri = 2, quin = 0, gal = 3)
        val mPick = GameMachine(dsPick, SyntheticBoot.assets())
        var pickedKind: Int? = -1
        mPick.start { pickedKind = pickFlagship(mPick, player = 0) }
        mPick.post(GameAction.Char('g'.code))
        repeat(4) { mPick.tick() }
        assertEquals(2, pickedKind)

        // 2 kinds: Esc refusal returns null and leaves DS:C37A, DS:C3BE..C3C3, and C0FC untouched
        val dsEsc = navalDs()
        setFleetShips(GameState(dsEsc), fleet = 0, tri = 2, quin = 0, gal = 3)
        dsEsc.w8(NAVAL_KIND, 0x5A)
        dsEsc.w16(NAVAL_LOSS_REM, 0x1111)
        dsEsc.w16(NAVAL_LOSS_REM + 2, 0x2222)
        dsEsc.w16(NAVAL_LOSS_REM + 4, 0x3333)
        dsEsc.w16(CAREER_FLEET_BATTLES, 7)
        val mEsc = GameMachine(dsEsc, SyntheticBoot.assets())
        var pickedEsc: Int? = -1
        mEsc.start { pickedEsc = pickFlagship(mEsc, player = 0) }
        mEsc.post(GameAction.Cancel)
        repeat(4) { mEsc.tick() }
        assertNull(pickedEsc)
        assertEquals(0x5A, dsEsc.u8(NAVAL_KIND))
        assertEquals(0x1111, dsEsc.u16(NAVAL_LOSS_REM))
        assertEquals(0x2222, dsEsc.u16(NAVAL_LOSS_REM + 2))
        assertEquals(0x3333, dsEsc.u16(NAVAL_LOSS_REM + 4))
        assertEquals(7, dsEsc.u16(CAREER_FLEET_BATTLES))
    }

    @Test
    fun initEnemyAndHullsZeroesThreeWordsAndPicksHighestEnemyKind() {
        val ds = navalDs()
        val gs = GameState(ds)
        setFleetShips(gs, fleet = 3, tri = 5, quin = 2, gal = 0)
        ds.w16(NAVAL_LOSS_REM, 0xAAAA)
        ds.w16(NAVAL_LOSS_REM + 2, 0xBBBB)
        ds.w16(NAVAL_LOSS_REM + 4, 0xCCCC)
        ds.w16(NAVAL_ARANGE, 0xDDDD) // DS:C3C4 immediately after the 3 loss-remainder words

        initEnemyAndHulls(ds, ai = 3, playerKind = 2)

        assertEquals(2, ds.navalKind(1))
        assertEquals(1, ds.navalKind(0))
        assertEquals(0, ds.navalLossRem(0))
        assertEquals(0, ds.navalLossRem(1))
        assertEquals(0, ds.navalLossRem(2))
        assertEquals(0xDDDD, ds.u16(NAVAL_ARANGE)) // must not zero beyond 3 words (6 bytes)
        assertEquals(60, ds.navalHull(1))
        assertEquals(45, ds.navalHull(0))
    }

    @Test
    fun resetRoundInitializesPositionsHeadingsSpeedsAndZeroesTransientState() {
        val ds = navalDs()
        ds.setNavalKind(0, 1) // Quinquereme: cruising speed = 2
        ds.setNavalKind(1, 2) // Galleon: cruising speed = 1
        // Pre-seed transient fields with non-zero sentinels
        for (a in listOf(
            NAVAL_BURNING, NAVAL_BURNING + 1,
            NAVAL_GRAPPLE_REQ, NAVAL_GRAPPLE_REQ + 1,
            NAVAL_HUDMSG,
            NAVAL_POAR, NAVAL_POAR + 1,
            NAVAL_PTURN, NAVAL_PTURN + 1,
            NAVAL_POT, NAVAL_POT + 1,
            NAVAL_ARROW, NAVAL_ARROW + 1,
        )) {
            ds.w8(a, 0x77)
        }
        ds.setNavalAccX(0, 0x1234)
        ds.setNavalAccY(0, 0x5678)
        ds.setNavalAccX(1, 0x9ABC)
        ds.setNavalAccY(1, 0xDEF0)

        resetRound(ds)

        assertEquals(40, ds.navalShipX(0))
        assertEquals(40, ds.navalShipY(0))
        assertEquals(280, ds.navalShipX(1))
        assertEquals(160, ds.navalShipY(1))
        assertEquals(4, ds.navalHeading(0))
        assertEquals(12, ds.navalHeading(1))
        assertEquals(6, ds.navalOarFrame(0))
        assertEquals(6, ds.navalOarFrame(1))
        assertEquals(1, ds.navalOar(0))
        assertEquals(1, ds.navalOar(1))
        assertEquals(2, ds.navalSpeed(0))
        assertEquals(1, ds.navalSpeed(1))
        assertEquals(0, ds.navalAccX(0))
        assertEquals(0, ds.navalAccY(0))
        assertEquals(0, ds.navalAccX(1))
        assertEquals(0, ds.navalAccY(1))
        assertEquals(0, ds.navalBurning(0))
        assertEquals(0, ds.navalBurning(1))
        assertEquals(0, ds.navalGrappleReq(0))
        assertEquals(0, ds.navalGrappleReq(1))
        assertEquals(0, ds.u8(NAVAL_HUDMSG))
        assertEquals(0, ds.navalPoar(0))
        assertEquals(0, ds.navalPoar(1))
        assertEquals(0, ds.navalPturn(0))
        assertEquals(0, ds.navalPturn(1))
        assertEquals(0, ds.navalPot(0))
        assertEquals(0, ds.navalPot(1))
        assertEquals(0, ds.navalArrow(0))
        assertEquals(0, ds.navalArrow(1))
        assertEquals(1, ds.u16(NAVAL_RAMMER))
        assertEquals(0x00D8, ds.u16(NAVAL_ROLLT))
    }

    @Test
    fun initDuelCountersNoLegionHalvesRomanCrewAndIncrementsC0FC() {
        val ds = navalDs()
        val gs = GameState(ds)
        // Player fleet 0: 3 Triremes, no legion, home province 0 (Italia, courage = 60)
        setFleetShips(gs, fleet = 0, tri = 3, quin = 0, gal = 0)
        gs.setFleetLegion(0, NONE)
        gs.setFleetHome(0, 0)
        ds.w8(GameState.PROVINCES + 32 * 0 + 0x0E, 60)

        // Enemy fleet 3: 5 Quinqueremes, no army, home province 1 (Carthage, courage = 50)
        setFleetShips(gs, fleet = 3, tri = 0, quin = 5, gal = 0)
        gs.setFleetLegion(3, NONE)
        gs.setFleetHome(3, 1)
        ds.w8(GameState.PROVINCES + 32 * 1 + 0x0E, 50)

        // Sea difficulty = 0 -> enemy mod = -5, Rome mod = +5
        ds.w8(NAVAL_DIFFICULTY, 0)
        ds.w16(CAREER_FLEET_BATTLES, 4)

        initEnemyAndHulls(ds, ai = 3, playerKind = 0)
        initDuelCounters(ds, player = 0, ai = 3)

        assertEquals(5, ds.u16(CAREER_FLEET_BATTLES))
        assertEquals(2, gs.ships(0, 0))
        assertEquals(4, gs.ships(3, 1))
        assertEquals(100, ds.navalCrew(0)) // enemy crew NOT halved when no army
        assertEquals(25, ds.navalCrew(1)) // 50 shr 1 = 25 when Roman fleet has no legion
        assertEquals(45, ds.navalRate(0)) // 50 + (-5)
        assertEquals(65, ds.navalRate(1)) // 60 + 5
    }

    @Test
    fun initDuelCountersWithLegionAndArmyUsesFullCrewAndUnitCourage() {
        val ds = navalDs()
        val gs = GameState(ds)
        // Player fleet 1: 2 Galleons, legion 2 (courage 80)
        setFleetShips(gs, fleet = 1, tri = 0, quin = 0, gal = 2)
        gs.setFleetLegion(1, 2)
        gs.setLegionCourage(2, 80)

        // Enemy fleet 6 (Marauders): 10 Triremes, army 4 (courage 70)
        setFleetShips(gs, fleet = GameState.MARAUDERS, tri = 10, quin = 0, gal = 0)
        gs.setFleetLegion(GameState.MARAUDERS, 4)
        gs.setArmyCourage(4, 70)

        // Sea difficulty = 3 -> enemy mod = +5, Rome mod = -5
        ds.w8(NAVAL_DIFFICULTY, 3)
        ds.w16(CAREER_FLEET_BATTLES, 0)

        initEnemyAndHulls(ds, ai = GameState.MARAUDERS, playerKind = 2)
        initDuelCounters(ds, player = 1, ai = GameState.MARAUDERS)

        assertEquals(1, ds.u16(CAREER_FLEET_BATTLES))
        assertEquals(1, gs.ships(1, 2))
        assertEquals(9, gs.ships(GameState.MARAUDERS, 0))
        assertEquals(50, ds.navalCrew(0))
        assertEquals(200, ds.navalCrew(1)) // full Galleon crew with legion aboard
        assertEquals(75, ds.navalRate(0)) // 70 + 5
        assertEquals(75, ds.navalRate(1)) // 80 + (-5)
    }

    @Test
    fun initDuelCountersHandlesNegativeRateHighByteCrewHalvingAndU16ShipDecrement() {
        val ds = navalDs()
        val gs = GameState(ds)
        // Player fleet 0: 0x0100 Galleons, no legion -> crew 200 ushr 1 = 100 (catches signed s8 shift), ships -> 0x00FF
        setFleetShips(gs, fleet = 0, tri = 0, quin = 0, gal = 0x0100)
        gs.setFleetLegion(0, NONE)
        gs.setFleetHome(0, 0)
        ds.w8(GameState.PROVINCES + 32 * 0 + 0x0E, 1) // courage 1 + (-5 at diff 3) = -4 (s8)

        // Enemy fleet 3: 0x0100 Triremes, no army, courage 2 at diff 0 -> rate = 2 + (-5) = -3 (s8)
        setFleetShips(gs, fleet = 3, tri = 0x0100, quin = 0, gal = 0)
        gs.setFleetLegion(3, NONE)
        gs.setFleetHome(3, 1)
        ds.w8(GameState.PROVINCES + 32 * 1 + 0x0E, 2)

        ds.w8(NAVAL_DIFFICULTY, 0)
        initEnemyAndHulls(ds, ai = 3, playerKind = 2)
        initDuelCounters(ds, player = 0, ai = 3)

        assertEquals(0x00FF, gs.ships(0, 2))
        assertEquals(0x00FF, gs.ships(3, 0))
        assertEquals(100, ds.navalCrew(1)) // 200 ushr 1 = 100 (not signed -56 shr 1)
        assertEquals(-3, ds.navalRate(0)) // s8: 2 + (-5) = -3 (catches u8 read -> 253)
        assertEquals(6, ds.navalRate(1)) // 1 + 5 = 6

        // Diff 3 gives negative Rome rate: 1 + (-5) = -4
        ds.w8(NAVAL_DIFFICULTY, 3)
        initDuelCounters(ds, player = 0, ai = 3)
        assertEquals(-4, ds.navalRate(1))
    }

    @Test
    fun clampHullsTickHudUpdateCountsAndShipRect() {
        val ds = navalDs()
        val gs = GameState(ds)
        setFleetShips(gs, fleet = 0, tri = 2, quin = 3, gal = 4)
        setFleetShips(gs, fleet = 3, tri = 1, quin = 5, gal = 0)

        // Signed byte negative hull (0xFD = -3) clamps hull and crew to 0; positive hull stays
        ds.setNavalHull(0, 0xFD)
        ds.setNavalCrew(0, 42)
        ds.setNavalHull(1, 1)
        ds.setNavalCrew(1, 99)
        ds.w8(NAVAL_HUDMSG, 3)

        clampHullsAndTickHud(ds)
        assertEquals(0, ds.navalHull(0))
        assertEquals(0, ds.navalCrew(0))
        assertEquals(1, ds.navalHull(1))
        assertEquals(99, ds.navalCrew(1))
        assertEquals(2, ds.u8(NAVAL_HUDMSG))

        // Boundary branches: hull == 0 still zeroes crew (<= 0, not < 0), hudMsg == 0 stays 0 (no 0xFF underflow)
        ds.setNavalHull(0, 0)
        ds.setNavalCrew(0, 77)
        ds.setNavalHull(1, 0)
        ds.setNavalCrew(1, 88)
        ds.w8(NAVAL_HUDMSG, 0)
        clampHullsAndTickHud(ds)
        assertEquals(0, ds.navalHull(0))
        assertEquals(0, ds.navalCrew(0))
        assertEquals(0, ds.navalHull(1))
        assertEquals(0, ds.navalCrew(1))
        assertEquals(0, ds.u8(NAVAL_HUDMSG))

        updateShipCounts(ds, player = 0, ai = 3)
        assertEquals(9, ds.u16(SHIPS_PL))
        assertEquals(6, ds.u16(SHIPS_AI))

        // u16 sums & 16-bit wrap in updateShipCounts
        setFleetShips(gs, fleet = 0, tri = 0x0100, quin = 0x0002, gal = 0)
        setFleetShips(gs, fleet = 3, tri = 0x8000, quin = 0x8000, gal = 1)
        updateShipCounts(ds, player = 0, ai = 3)
        assertEquals(0x0102, ds.u16(SHIPS_PL))
        assertEquals(1, ds.u16(SHIPS_AI))

        // Headless shipRect (ov5:CF7F) with distinct HullBounds per [kind][heading] to separate indexing/side swaps
        val bounds = List(3) { k ->
            List(16) { h ->
                HullBounds(
                    width = 30 + k * 10 + h,
                    height = 10 + k * 5 + h,
                    hotspotX = 12 + k * 3 + h,
                    hotspotY = 5 + k * 2 + h,
                )
            }
        }
        // Side 0: kind=1, heading=4 -> w=44, h=19, hotX=19, hotY=11
        ds.setNavalKind(0, 1)
        ds.setNavalHeading(0, 4)
        ds.setNavalShipX(0, 40)
        ds.setNavalShipY(0, 40)
        // Side 1: kind=2, heading=12 -> w=62, h=32, hotX=30, hotY=21, with negative shipX/shipY
        ds.setNavalKind(1, 2)
        ds.setNavalHeading(1, 12)
        ds.setNavalShipX(1, -10)
        ds.setNavalShipY(1, -5)

        updateShipRect(ds, side = 0, hullBounds = bounds)
        updateShipRect(ds, side = 1, hullBounds = bounds)
        assertEquals(listOf(21, 29, 65, 48), ds.navalShipRect(0))
        assertEquals(listOf(-40, -26, 22, 6), ds.navalShipRect(1))
    }
}

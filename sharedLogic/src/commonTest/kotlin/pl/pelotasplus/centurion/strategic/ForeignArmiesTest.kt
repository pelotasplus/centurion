package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.timing.GameScheduler
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Foreign armies `4C24` lines 2–5, `4DB5`, `4E2D`, `4EC1` on [SyntheticMap] with the listing tables poked (THE FOREIGN
 * ARMIES / INVASION / REBEL ARMY): `3D2E` era rows, `3D52`, `3D58`, `3D60`, `3D90`, `3D96`, `8EDE`.
 * RNG draws (`076B`): 1B0F/E6F9 → rand(100) 49, 50 → F729/75A9; 8534/CFFA → rand(26) 5, rand(10) 4 → 0FF6/698A;
 * 0375/958F → rand(26) 5, rand(10) 5 → 0FBF/837F.
 */
class ForeignArmiesTest {
    private val music = mutableListOf<String>()
    private val m = SyntheticMap.machine(object : MusicSink {
        override fun play(song: Int) { music += "play($song)" }
        override fun stop() { music += "stop" }
    })
    private val ds = m.ds
    private val s = GameState(ds)
    private val hooks = RecordingHooks()
    private val turn = EndTurn(m, hooks)

    init {
        listOf(
            30, 40, 0, 0, 0, 0, 30,
            13, 25, 5, 5, 35, 5, 12,
            5, 10, 70, 5, 5, 0, 5,
            12, 10, 20, 30, 10, 5, 13,
            15, 0, 0, 30, 30, 10, 15,
        ).forEachIndexed { i, v -> ds.w8(INVASION_WEIGHTS + i, v) }
        listOf(10, 20, 40, 60, 80, 0).forEachIndexed { i, v -> ds.w8(REBEL_ODDS + i, v) }
        listOf(1, 3, 10, 4, 12, 2, 15).forEachIndexed { i, v -> ds.w8(INVADER_STARTS + i, v) }
        listOf(1, 3, 10, 4, 12, 2, 1).forEachIndexed { i, v -> ds.w8(INVADER_NATIONS + i, v) }
        listOf(1, 2, 1).forEachIndexed { i, v -> ds.w16(NAVY_KINDS + 2 * i, v) }
        listOf(50, 100, 30).forEachIndexed { i, v -> ds.w16(NAVY_SHIPS + 2 * i, v) }
        listOf(50, 100, 200).forEachIndexed { i, v -> ds.w8(SHIP_MEN + i, v) }
        repeat(GameState.PROVINCE_COUNT) { s.setProvinceStatus(it, 0) }
        repeat(GameState.ARMY_COUNT) { s.setArmyActive(it, 0) }
    }

    private fun province(p: Int, inf: Int, cav: Int, courage: Int, discipline: Int, elephants: Int) {
        val at = GameState.PROVINCES + 32 * p
        ds.w16(at + 0x00, inf)
        ds.w16(at + 0x02, cav)
        ds.w8(at + 0x0E, courage)
        ds.w8(at + 0x0F, discipline)
        ds.w8(at + 0x10, elephants)
    }

    private fun assertFilled(a: Int, loc: Int, nation: Int, inf: Int, cav: Int, courage: Int, discipline: Int, elephants: Int) {
        assertEquals(loc, s.armyLoc(a))
        assertEquals(nation, s.armyNation(a))
        assertEquals(inf, s.armyInfantry(a))
        assertEquals(cav, s.armyCavalry(a))
        assertEquals(courage, s.armyCourage(a))
        assertEquals(discipline, s.armyDiscipline(a))
        assertEquals(elephants, s.armyElephants(a))
        assertEquals(0xFFFF, ds.u16(GameState.ARMIES + 14 * a + 8))
    }

    private fun invasionPose() {
        s.turn = 37
        ds.w8(INVASION_ODDS, 40)
        province(12, 4321, 765, 7, 8, 9)
        s.setArmyWanders(4, 1)
        m.rng.seed(0x1B0F, 0xE6F9)
    }

    /** 3D9C 40 → 50; rand(100) 49 < 50; era min(32 >> 3, 4) = 4; rand(100) 50 → 15, 15, 15, 45, 75 → army 4. */
    @Test
    fun raiseArmiesInvasionEra4() {
        invasionPose()
        turn.raiseArmies()
        assertFilled(4, 12, 12, 4321, 765, 7, 8, 9)
        assertEquals(0, s.armyWanders(4))
        assertEquals(10, ds.u8(INVASION_ODDS))
        assertEquals(0xF729 to 0x75A9, m.rng.state())
        assertEquals(listOf("invasion: army 4"), turn.trace)
    }

    /** Province 12 Rome's: `4EC1` places nothing, `+00` is still cleared and `3D9C` still reset. */
    @Test
    fun raiseArmiesHeldStart() {
        invasionPose()
        s.setProvinceStatus(12, 1)
        s.setArmyLoc(4, 0x33)
        turn.raiseArmies()
        assertEquals(0, s.armyWanders(4))
        assertEquals(0x33, s.armyLoc(4))
        assertFalse(s.armyActive(4))
        assertEquals(10, ds.u8(INVASION_ODDS))
        assertEquals(0xF729 to 0x75A9, m.rng.state())
        assertEquals(emptyList(), turn.trace)
    }

    /** Era (21 − 5) >> 3 = 2, rand(100) 50 → 5, 15, 85 → army 2 from Cilicia (10). */
    @Test
    fun invasionEra2() {
        m.rng.seed(0x1B0F, 0xE6F9)
        assertEquals(49, m.rng.next(100))
        s.turn = 21
        province(10, 3000, 200, 4, 5, 6)
        turn.invasion()
        assertFilled(2, 10, 10, 3000, 200, 4, 5, 6)
        assertEquals(0xF729 to 0x75A9, m.rng.state())
        assertEquals(listOf("invasion: army 2"), turn.trace)
    }

    /** Army 4 busy → `4E2D`; slots 7..10 busy and DX FFFF → nothing more is drawn. */
    @Test
    fun invasionBusy() {
        invasionPose()
        assertEquals(49, m.rng.next(100))
        for (a in listOf(4, 7, 8, 9, 10)) s.setArmyActive(a, 0xFFFF)
        turn.dx = 0xFFFF
        turn.invasion()
        assertEquals(0xF729 to 0x75A9, m.rng.state())
        assertEquals(listOf("invasion: army 4 busy"), turn.trace)
    }

    @Test
    fun rebelsWander() {
        m.rng.seed(0x8534, 0xCFFA)
        province(6, 1500, 100, 1, 2, 3)
        turn.rebels()
        assertFilled(7, 6, 6, 1500, 100, 1, 2, 3)
        assertEquals(1, s.armyWanders(7))
        assertEquals(0x0FF6 to 0x698A, m.rng.state())
        assertEquals(listOf("rebels: army 7 in 6"), turn.trace)
    }

    @Test
    fun rebelsMarch() {
        m.rng.seed(0x0375, 0x958F)
        s.setArmyWanders(7, 1)
        province(6, 1500, 100, 1, 2, 3)
        turn.rebels()
        assertFilled(7, 6, 6, 1500, 100, 1, 2, 3)
        assertEquals(0, s.armyWanders(7))
        assertEquals(0x0FBF to 0x837F, m.rng.state())
    }

    /** Draws until the province is not Rome's; with 1..26 all Rome's nothing is drawn. */
    @Test
    fun rebelsAllHeld() {
        m.rng.seed(0x8534, 0xCFFA)
        for (p in 1 until GameState.PROVINCE_COUNT) s.setProvinceStatus(p, 1)
        turn.rebels()
        assertFalse(s.armyActive(7))
        assertEquals(0x8534 to 0xCFFA, m.rng.state())
        assertEquals(emptyList(), turn.trace)
    }

    private fun slotsFull() {
        for (a in 7..10) s.setArmyActive(a, 0xFFFF)
    }

    @Test
    fun Q_TURN_07_staleSlot() {
        slotsFull()
        m.rng.seed(0x8534, 0xCFFA)
        province(6, 1500, 100, 1, 2, 3)
        turn.dx = 5
        turn.rebels()
        assertFilled(5, 6, 6, 1500, 100, 1, 2, 3)
        assertEquals(1, s.armyWanders(5))
        assertEquals(0x0FF6 to 0x698A, m.rng.state())
        assertEquals(listOf("the stale slot 5", "rebels: army 5 in 6"), turn.trace)
    }

    @Test
    fun Q_TURN_07_staleFFFF() {
        slotsFull()
        m.rng.seed(0x8534, 0xCFFA)
        turn.dx = 0xFFFF
        turn.rebels()
        assertEquals(0x8534 to 0xCFFA, m.rng.state())
        assertEquals(emptyList(), turn.trace)
        assertTrue((0..6).none { s.armyActive(it) })
    }

    @Test
    fun Q_TURN_07_staleWordSeam() {
        slotsFull()
        m.rng.seed(0x8534, 0xCFFA)
        turn.dx = 5
        turn.staleWord = 640
        turn.rebels()
        assertEquals(640, turn.dx)
        assertEquals(0x8534 to 0xCFFA, m.rng.state())
        assertEquals(listOf("stale word 640 read live"), turn.trace)
        assertTrue((0..6).none { s.armyActive(it) })
    }

    /** `4CC8` / `4CDD` 16-bit adds: 65500 + 100 wraps to 64 under a 65535 cap; cavalry 10 + 20 capped at 25. */
    @Test
    fun armiesGrowWraps() {
        province(3, 65535, 25, 0, 0, 0)
        s.setArmyActive(1, 0xFFFF)
        s.setArmyNation(1, 3)
        s.setArmyInfantry(1, 65500)
        s.setArmyCavalry(1, 10)
        s.setArmyNation(2, 3)
        s.setArmyInfantry(2, 7)
        s.armiesGrow()
        assertEquals(64, s.armyInfantry(1))
        assertEquals(25, s.armyCavalry(1))
        assertEquals(7, s.armyInfantry(2))
    }

    /** `4D33` cap and `4D70` mul are 16-bit: 700·100 = 70000 → 4464, not 70000 (capped 8000). */
    @Test
    fun naviesGrow16() {
        s.setFleetStatus(3, 0)
        s.setShips(3, 1, 700)
        s.setArmyInfantry(11, 7950)
        s.setFleetStatus(4, 0)
        s.setShips(4, 2, 99)
        s.setArmyInfantry(12, 7950)
        s.setFleetStatus(5, NONE)
        s.setShips(5, 1, 3)
        s.setArmyInfantry(13, 5)
        s.naviesGrow()
        assertEquals(100, s.ships(4, 2))
        assertEquals(8000, s.armyInfantry(12))
        assertEquals(80, s.menPerShip(4))
        assertEquals(700, s.ships(3, 1))
        assertEquals(4464, s.armyInfantry(11))
        assertEquals(6, s.menPerShip(3))
        assertEquals(3, s.ships(5, 1))
        assertEquals(5, s.armyInfantry(13))
    }

    @Test
    fun fillArmyHeld() {
        s.setProvinceStatus(9, 2)
        assertFalse(s.fillArmy(3, 9, 9))
        assertFalse(s.armyActive(3))
    }

    /** Army 0 marching (`+00` 0) in Italia, alive, the turn's first move; fleets 0..2 off sea 30. */
    private fun ghostPose() {
        s.setArmyWanders(0, 0)
        s.setArmyLoc(0, 0)
        s.setArmyActive(0, 0xFFFF)
        for (f in 0 until ROME_FLEETS) s.setFleetLoc(f, 27)
    }

    /** `4F27(a)` run to its end; no box may wait. */
    private fun march(a: Int) {
        var done = false
        m.start {
            with(turn) { march(a) }
            done = true
        }
        m.tick()
        assertTrue(done, "march waited")
    }

    /**
     * Q-TURN-06 (slice38/first): `4FE5` writes `+08` 0, dest = `[bp-0Ah]` = the default 0x0FE2 (4066); `4FEE`
     * `cmp si,1Bh; jb` unsigned → the sea path, `51CA` writes the low byte E2 to `+01`; no battle.
     */
    @Test
    fun Q_TURN_06_ghostFirstMove() {
        ghostPose()
        march(0)
        assertFalse(s.armyActive(0))
        assertEquals(0xE2, s.armyLoc(0))
        assertEquals(emptyList(), hooks.calls)
        assertEquals(listOf("army 0: the ghost, to 4066"), turn.trace)
    }

    /** The [EndTurn.ghostDest] seam is read: 30 → the sea path, `+01` 30, no fleet there, no hook call. */
    @Test
    fun Q_TURN_06_ghostSeam() {
        ghostPose()
        turn.ghostDest = 30
        march(0)
        assertFalse(s.armyActive(0))
        assertEquals(30, s.armyLoc(0))
        assertEquals(emptyList(), hooks.calls)
        assertEquals(listOf("army 0: the ghost, to 30"), turn.trace)
    }

    /**
     * Q-TURN-06 DFAA (`ov2:DF24..DFAA`) after the ghost path: `df31` 5D20 (song stop), `df3f` `C28C` = legion `+10`,
     * `df46` `inc word [C0F8]` (FFFF wraps to 0), `df92..dfa8` copies 6 words `+02..+0D` → `C29A..C2A5` (`C2A6`
     * untouched), `C2A0` (`+08`) 0 → `dfb4` returns a win; DX 0 (`df37` mul, `1D55(0)`); no hook call.
     */
    @Test
    fun Q_TURN_06_dfaaCopy() {
        ghostPose()
        s.setArmyActive(0, 0)
        val army = GameState.ARMIES
        for (i in 2 until 14) if (i != 8 && i != 9) ds.w8(army + i, 0x30 + i)
        ds.w8(army + 14, 0xEE)
        ds.w8(BATTLE_ENEMY + 12, 0x5A)
        s.setLegionLoc(3, 7)
        s.setCommander(3, 0x11)
        ds.w16(BATTLES_WON, 0xFFFF)
        turn.dx = 0x1234
        var won = false
        m.start { won = with(turn) { battle(7, 3, 0, "army 0 meets legion 3 in 7") } }
        m.tick()
        assertTrue(won)
        assertEquals(listOf("stop"), music)
        assertEquals(0, ds.u16(BATTLES_WON))
        assertEquals(0x11, ds.u8(BATTLE_COMMANDER))
        assertEquals((2 until 14).map { ds.u8(army + it) }, (0 until 12).map { ds.u8(BATTLE_ENEMY + it) })
        assertEquals(0, ds.u16(BATTLE_ENEMY + 6))
        assertEquals(0x5A, ds.u8(BATTLE_ENEMY + 12))
        assertEquals(0, turn.dx)
        assertEquals(emptyList(), hooks.calls)
        assertEquals(listOf("army 0 meets legion 3 in 7: won, the army has ended (DFAA)"), turn.trace)
    }

    /**
     * 51F4..51FA: the fleet's `+06` byte is zero-extended and compared with the 16-bit dest, so the first-move ghost's
     * 4066 (0x0FE2) never meets a fleet on sea 0xE2 (an 8-bit compare would); with the seam at 30 fleet 2 there fights.
     */
    @Test
    fun Q_TURN_06_ghostSeaFleet() {
        ghostPose()
        SyntheticMap.fleet(ds, 2, 0xE2)
        march(0)
        assertEquals(emptyList(), hooks.calls)
        assertEquals(listOf("army 0: the ghost, to 4066"), turn.trace)

        val other = ForeignArmiesTest()
        other.ghostPose()
        SyntheticMap.fleet(other.ds, 2, 30)
        other.turn.ghostDest = 30
        other.drive(clicks = 1) { other.turn.run { march(0) } }
        assertEquals(listOf("seaDuel(2,6)"), other.hooks.calls)
    }

    /** Runs [block] to its end, dismissing each `59D4` box with a key (else a click); exactly [clicks] boxes. */
    private fun drive(clicks: Int, key: Boolean = false, block: suspend GameScheduler.() -> Unit) {
        var done = false
        m.start {
            block()
            done = true
        }
        m.tick()
        var n = 0
        while (!done) {
            assertTrue(n++ < 10, "stalled after ${n - 1} boxes")
            if (key) {
                m.post(GameAction.Char('x'.code))
                repeat(3) { m.tick() }
            } else {
                m.post(GameAction.PointerMove(160, 100))
                m.post(GameAction.PointerButton(1, true))
                m.tick()
                m.post(GameAction.PointerButton(1, false))
                repeat(3) { m.tick() }
            }
        }
        assertEquals(clicks, n, "boxes")
    }

    /** Sea 30's `50EC` row [row] (FF-padded) and `3D55` weights. */
    private fun seaRow(row: List<Int>, weights: Map<Int, Int>) {
        for (i in 0 until 8) ds.w8(NEIGHBOURS + 8 * 30 + i, row.getOrElse(i) { NONE })
        for ((x, w) in weights) ds.w8(SEA_WEIGHTS + x, w)
    }

    /** `5244`: 29 (weight 2 ≤ 2) holds navy 3 alive → skipped; 31 (1) taken; legion 1 (type FF: no check) follows. */
    @Test
    fun retreatSkipsNavy() {
        seaRow(listOf(29, 31), mapOf(30 to 2, 29 to 2, 31 to 1))
        SyntheticMap.fleet(ds, 0, 30)
        s.setFleetLegion(0, 1)
        SyntheticMap.fleet(ds, 3, 29)
        turn.dx = 0x1234
        drive(clicks = 0) { turn.run { retreat(0) } }
        assertEquals(31, s.fleetLoc(0))
        assertEquals(31, s.legionLoc(1))
        assertEquals(NONE, s.legionType(1))
        assertEquals(0x1234, turn.dx)
        assertEquals(listOf("fleet 0 retreats to 31"), turn.trace)
    }

    /** `5284..5297`: land 5 (< 27), 32 (weight 3 > 2) skipped; 29 of equal weight taken, navy 4 there dead (`+08` FF). */
    @Test
    fun retreatEqualWeight() {
        seaRow(listOf(5, 32, 29, 31), mapOf(30 to 2, 32 to 3, 29 to 2, 31 to 1))
        SyntheticMap.fleet(ds, 0, 30)
        s.setFleetLegion(0, NONE)
        s.setFleetLoc(4, 29)
        drive(clicks = 0) { turn.run { retreat(0) } }
        assertEquals(29, s.fleetLoc(0))
        assertEquals(listOf("fleet 0 retreats to 29"), turn.trace)
    }

    private val nowhere = "Your fleet has\nnowhere to retreat\nand is destroyed!"

    /** `52F4..5314`: `59D4(3DCE)`; `+08` FF, ships kept, legion 1 aboard disbanded (`4816`: commander 3 freed); DX 0. */
    @Test
    fun retreatNowhere() {
        nowhere.forEachIndexed { i, c -> ds.w8(0x3DCE + i, c.code) }
        ds.w8(0x3DCE + nowhere.length, 0)
        seaRow(listOf(5, 32, 29), mapOf(30 to 2, 32 to 3, 29 to 2))
        SyntheticMap.fleet(ds, 3, 29)
        SyntheticMap.fleet(ds, 0, 30)
        listOf(5, 6, 7).forEachIndexed { k, n -> s.setShips(0, k, n) }
        s.setFleetLegion(0, 1)
        s.setLegionType(1, 0)
        s.setLegionLoc(1, 30)
        s.setCommander(1, 3)
        s.setCommanderState(3, 0)
        turn.dx = 0x1234
        val twin = SyntheticMap.machine()
        twin.start { messageBox(twin, nowhere) }
        twin.tick()
        m.start { turn.run { retreat(0) } }
        m.tick()
        assertContentEquals(twin.display.screen.pixels, m.display.screen.pixels)
        m.post(GameAction.PointerMove(160, 100))
        m.post(GameAction.PointerButton(1, true))
        m.tick()
        m.post(GameAction.PointerButton(1, false))
        repeat(3) { m.tick() }
        assertEquals(NONE, s.fleetStatus(0))
        assertEquals(30, s.fleetLoc(0))
        assertEquals(listOf(5, 6, 7), (0 until 3).map { s.ships(0, it) })
        assertEquals(NONE, s.legionType(1))
        assertEquals(NONE, s.legionLoc(1))
        assertEquals(1, s.commanderState(3))
        assertEquals(0, turn.dx)
        assertEquals(listOf("fleet 0 has nowhere to retreat"), turn.trace)
    }

    private val q = 7
    private val p = 9

    /**
     * Turn 5; only provinces [q] and [p] Rome's. [q]: rate 4 (unrest 60 + 20 = 80, awe 0, loyalty 1 after step 5) with
     * legion 2 → revolt. Army 0 marching at 12 (rows: 14 weight 9, sea 30 weight 2; 12 weighs 5) → sea 30, fleet 2
     * alive there, fleets 0, 1 at 31. Army 1 marching at 13 (9 weight 1, 15 weight 8) onto [p] with legion 4.
     */
    private fun defaultHooksPose(mouse: Int) {
        ds.w16(MouseDriver.PRESENT, mouse)
        s.turn = 5
        m.rng.seed(0x1B0F, 0xE6F9)
        for (x in listOf(q, p)) {
            s.setProvinceStatus(x, 1)
            ds.w16(GameState.PROVINCES + 32 * x + 0x0A, 1000)
            s.setManpower(x, 500)
        }
        s.setUnrest(q, 60)
        s.setTributeRate(q, 4)
        ds.w8(GameState.PROVINCES + 32 * q + 0x17, 4)
        ds.w8(GameState.PROVINCES + 32 * p + 0x11, 50)
        for ((x, w) in listOf(12 to 5, 13 to 5, 14 to 9, 15 to 8, p to 1)) ds.w8(GameState.PROVINCES + 32 * x + 0x1E, w)
        ds.w8(SEA_WEIGHTS + 30, 2)
        for ((x, row) in listOf(12 to listOf(14, 30), 13 to listOf(15, p))) {
            for (i in 0 until 8) ds.w8(NEIGHBOURS + 8 * x + i, row.getOrElse(i) { NONE })
        }
        for ((k, loc) in listOf(2 to q, 4 to p)) {
            s.setLegionType(k, 0)
            s.setLegionLoc(k, loc)
            s.setCommander(k, k)
        }
        for ((a, loc) in listOf(0 to 12, 1 to 13)) {
            s.setArmyActive(a, 0xFFFF)
            s.setArmyWanders(a, 0)
            s.setArmyLoc(a, loc)
            s.setArmyNation(a, 1)
            s.setArmyInfantry(a, 1000)
        }
        SyntheticMap.fleet(ds, 0, 31)
        SyntheticMap.fleet(ds, 1, 31)
        SyntheticMap.fleet(ds, 2, 30)
    }

    /**
     * Review Focus "default hooks": `landBattle` false, `seaDuel` 0 through a whole End Turn — the revolt loses [q],
     * the refused duel leaves fleet 2 on 30, army 1 takes [p]; every box dismissed by a click.
     */
    @Test
    fun defaultHooksTurn() {
        defaultHooksPose(0xFFFF)
        drive(clicks = 4) { turn.run { play() } }
        assertEquals(listOf("landBattle($q,2,255)", "seaDuel(2,6)", "landBattle($p,4,1)"), hooks.calls)
        assertEquals(0, s.provinceStatus(q))
        assertEquals(0, s.provinceStatus(p))
        assertEquals(30, s.fleetLoc(2))
        assertEquals(0, s.fleetStatus(2))
        assertEquals(30, s.armyLoc(0))
        assertEquals(p, s.armyLoc(1))
        assertEquals(6, s.turn)
        assertTrue("army 0 meets fleet 2 at sea 30: outcome 0" in turn.trace)
        assertTrue("army 1 takes province $p" in turn.trace)
        // Step 12 ran (`21E0..2201`: ED4/ED5 0 → 5) and, seeded, drew no demand (odds 0) and no event (rand(100) ≥ 20).
        assertEquals(listOf(5, 5), listOf(SHOW_ODDS, DEMAND_CHANCE).map { ds.u8(it) })
        assertEquals(listOf(0, 0), listOf(SHOW_DEMAND, DEMAND).map { ds.u16(it) })
        assertTrue(turn.trace.none { it == "show" || it == "governor" || it.startsWith("event ") })
    }

    /** `5224`: a refused duel (0) with fleet 2, the last iteration, leaves B0C2's DX: 1 with a mouse (slice45), 0 without (slice49). */
    @Test
    fun atSeaRefusedDx() {
        for ((mouse, dx) in listOf(0xFFFF to 1, 0 to 0)) {
            val t = ForeignArmiesTest()
            t.defaultHooksPose(mouse)
            t.turn.dx = 0x1234
            t.drive(clicks = 1, key = true) { t.turn.run { atSea(0, 30) } }
            assertEquals(dx, t.turn.dx, "00BA $mouse")
            assertEquals(30, t.s.armyLoc(0))
            assertEquals(30, t.turn.lastDest)
            assertEquals(listOf("seaDuel(2,6)"), t.hooks.calls)
            assertEquals(listOf("army 0 meets fleet 2 at sea 30: outcome 0"), t.turn.trace)
        }
    }
}

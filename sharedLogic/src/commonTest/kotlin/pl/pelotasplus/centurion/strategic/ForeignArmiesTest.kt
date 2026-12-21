package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.state.GameState
import kotlin.test.Test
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
}

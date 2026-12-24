package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.battle.BattleCommand
import pl.pelotasplus.centurion.battle.BattleSim
import pl.pelotasplus.centurion.battle.ENEMY_FORMATION
import pl.pelotasplus.centurion.battle.ENEMY_TACTIC
import pl.pelotasplus.centurion.battle.GEN
import pl.pelotasplus.centurion.battle.TacticsTable
import pl.pelotasplus.centurion.battle.battleUnitCount
import pl.pelotasplus.centurion.battle.unitMen
import pl.pelotasplus.centurion.battle.unitSide
import pl.pelotasplus.centurion.battle.unitState
import pl.pelotasplus.centurion.battle.unitType
import pl.pelotasplus.centurion.battle.unitX
import pl.pelotasplus.centurion.battle.unitY
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.LEVELS
import pl.pelotasplus.centurion.strategic.NONE
import pl.pelotasplus.centurion.strategic.strategic
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real battles, Melee every 100 battle ticks, that came to a deadlock. */
class StuckRetreatDataTest {
    private fun battle(ready: LoadResult.Ready, tactics: TacticsTable, seed: Int): Pair<BattleSim, Int> {
        val r = Random(seed * 7919L + 5)
        val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL")).also { MainStartup.apply(it, BootOptions(biosTicks = 0)) }
        val rng = Rng(ds).apply { seed(r.nextInt(65536), r.nextInt(65536)) }
        val level = r.nextInt(4)
        for (k in 0 until 4) ds.w8(LEVELS + k, level)
        val s = GameState(ds)
        s.setInfantry(0, 1000 + 100 * r.nextInt(42))
        s.setCavalry(0, 50 * r.nextInt(13))
        s.setLegionCourage(0, 40 + r.nextInt(50))
        val province = 1 + r.nextInt(26)
        val formation = r.nextInt(5)
        val tactic = r.nextInt(5)
        val sim = BattleSim(ds)
        sim.enter(province, 0, NONE)
        sim.initGrid()
        sim.buildRoster(0)
        sim.pickEnemyFormation(rng)
        sim.deploy(formation, 0)
        sim.deploy(ds.u8(ENEMY_FORMATION), 1)
        sim.pickEnemyTactic(formation, rng)
        sim.assignOrders(formation, tactic, 0, tactics)
        sim.assignOrders(ds.u8(ENEMY_FORMATION), ds.u8(ENEMY_TACTIC), 1, tactics)
        sim.afterSetup(0)
        return sim to province
    }

    private fun BattleSim.picture() = (1 until ds.battleUnitCount()).map { listOf(ds.unitMen(it), ds.unitX(it), ds.unitY(it), ds.unitState(it)) }

    /** Plays until the battle is over (true) or nothing has changed for 600 battle ticks (false). */
    private fun BattleSim.play(order: BattleCommand): Boolean {
        val rng = Rng(ds)
        var last = picture()
        var quiet = 0
        var t = 0
        while (quiet < 600 && t < 5000) {
            if (advanceOneTick(rng, if (t++ % 100 == 60) listOf(order) else emptyList())) return true
            val now = picture()
            if (now == last) quiet++ else quiet = 0
            last = now
        }
        return false
    }

    /** The Romans stand for more than 60 battle ticks while enemies are on their way; Rome won before the fix too. */
    @Test
    fun Q_LAND_08_aRetreatThatIsNotStuckIsLeftAlone() {
        val ready = readyOrSkip() ?: return
        val tactics = TacticsTable(GameAssets.strategic(ready).batlBlock("TACTICS.LZW"))
        val (sim, province) = battle(ready, tactics, 166)
        val rng = Rng(sim.ds)
        var t = 0
        while (!sim.advanceOneTick(rng, if (t == 167) listOf(BattleCommand.Retreat) else emptyList())) t++
        assertTrue(sim.writeback(province, 0, NONE).win)
        assertEquals(668, t, "as before the fix")
    }

    @Test
    fun Q_LAND_08_realDeadlocksEndWithRetreat() {
        val ready = readyOrSkip() ?: return
        val tactics = TacticsTable(GameAssets.strategic(ready).batlBlock("TACTICS.LZW"))
        // Seed to the commander's state: 0 lives, 2 fell.
        // In 4335 enemy elephants walk about for ever.
        for ((seed, commander) in mapOf(4335 to 0, 3787 to 0, 17887 to 0, 4437 to 2, 8240 to 2, 9596 to 2, 17242 to 2)) {
            val (sim, province) = battle(ready, tactics, seed)
            val ds = sim.ds
            val st = GameState(ds)
            val before = st.infantry(0) + st.cavalry(0)
            assertFalse(sim.play(BattleCommand.Melee), "seed $seed: no deadlock")
            assertEquals(commander, st.commanderState(ds.u8(BATTLE_COMMANDER)), "seed $seed")
            val men = (1 until ds.battleUnitCount())
                .filter { ds.unitSide(it) == 0 && ds.unitType(it) != GEN }.sumOf { ds.unitMen(it) }

            assertTrue(sim.play(BattleCommand.Retreat), "seed $seed: still stuck")
            val result = sim.writeback(province, 0, NONE)
            assertFalse(result.win, "seed $seed")
            assertEquals(men, result.romanSurvivors, "seed $seed")
            assertEquals(before - men, result.romanCasualties, "seed $seed")
            assertEquals(men, st.infantry(0) + st.cavalry(0), "seed $seed")
        }
    }
}

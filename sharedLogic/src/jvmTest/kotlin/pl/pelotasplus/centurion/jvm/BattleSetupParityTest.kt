package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.battle.BATTLE_GRID
import pl.pelotasplus.centurion.battle.BattleSim
import pl.pelotasplus.centurion.battle.END_COUNTER
import pl.pelotasplus.centurion.battle.ENEMY_FORMATION
import pl.pelotasplus.centurion.battle.ENEMY_TACTIC
import pl.pelotasplus.centurion.battle.ENEMY_UNITS_COUNT
import pl.pelotasplus.centurion.battle.GRID_SIZE
import pl.pelotasplus.centurion.battle.IDLE_TICKS
import pl.pelotasplus.centurion.battle.PLAYER_FORMATION
import pl.pelotasplus.centurion.battle.PLAYER_TACTIC
import pl.pelotasplus.centurion.battle.SIDE_MOVED
import pl.pelotasplus.centurion.battle.TACTICS_PTR
import pl.pelotasplus.centurion.battle.TacticsTable
import pl.pelotasplus.centurion.battle.UNIT_SIZE
import pl.pelotasplus.centurion.battle.battleGridBase
import pl.pelotasplus.centurion.battle.battlePendingBase
import pl.pelotasplus.centurion.battle.battleUnitCount
import pl.pelotasplus.centurion.battle.battleUnitsBase
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.strategic.BATTLES_FOUGHT
import pl.pelotasplus.centurion.strategic.BATTLE_COMMANDER
import pl.pelotasplus.centurion.strategic.BATTLE_ENEMY
import pl.pelotasplus.centurion.strategic.strategic
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BattleSetupParityTest {
    private val battleDirs = listOf(
        "slice5/alpes",
        "slice14/asia1",
        "slice14/asia2",
        "slice14/asia3",
        "slice20/war",
        "slice20/revolt",
        "slice22/revolt/t037-battle1",
        "slice22/legion/t037-battle1",
        "slice22/garrison/t037-battle1",
        "slice23/revolt-lost/t037-battle1",
        "slice23/garrison-lost/t037-battle1",
        "slice23/two-legions/t037-battle1",
        "slice23/two-legions/t037-battle2",
        "slice24/ghost/t037-battle1",
        "slice24/revolt-two/t037-battle1",
        "slice24/revolt-two/t037-battle2",
        "slice25/revolt-won/battle",
        "slice25/war-lost/battle",
        "slice26/cmds/battle",
        "slice26/cmds2/battle",
        "slice27/m1/battle",
        "slice27/k1/battle",
        "slice28/k2/battle",
        "slice28/k3/battle",
        "slice28/k4/battle",
        "slice29/e1/battle",
        "slice71/wiped/t037-battle1",
    )

    private fun parseArg(json: String, key: String): Int {
        val m = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(json)
            ?: error("Missing $key in $json")
        return m.groupValues[1].toInt()
    }

    private fun diffSlice(label: String, model: DsImage, game: DsImage, addr: Int, size: Int, diffs: MutableList<String>) {
        for (k in 0 until size) {
            val a = model.u8(addr + k)
            val b = game.u8(addr + k)
            if (a != b) {
                diffs += "$label+${k.toString(16)}: model=${a.toString(16)} game=${b.toString(16)}"
            }
        }
    }

    @Test
    fun setupMatchesAll27Captures() {
        val dataDir = TestData.dataDirOrSkip() ?: return
        val reDir = TestData.reDirOrSkip() ?: return
        val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dataDir)))
        val assets = GameAssets.strategic(ready)
        val tactics = TacticsTable(assets.batlBlock("TACTICS.LZW"))
        assertEquals(27, battleDirs.size)

        for (rel in battleDirs) {
            val dir = File(reDir, "captures/$rel")
            val entry = DsImage(File(dir, "entry.bin").readBytes())
            val tick0 = DsImage(File(dir, "tick0.bin").readBytes())
            val argsJson = File(dir, "args.json").readText()
            val province = parseArg(argsJson, "province")
            val legion = parseArg(argsJson, "legion")
            val enemy = parseArg(argsJson, "enemy")

            val sim = BattleSim(entry)
            val rng = Rng(entry)

            assertTrue(sim.enter(province, legion, enemy), "$rel: enter returned false")

            val gridAddr = tick0.battleGridBase()
            val unitsAddr = tick0.battleUnitsBase()
            val pendingAddr = tick0.battlePendingBase()
            val tacticsAddr = tick0.u16(TACTICS_PTR)

            sim.initGrid(gridAddr)
            for (k in tactics.raw.indices) entry.w8(tacticsAddr + k, tactics.raw[k].toInt())
            entry.w16(TACTICS_PTR, tacticsAddr)

            sim.buildRoster(legion, unitsAddr, pendingAddr)
            sim.pickEnemyFormation(rng)

            val playerForm = tick0.u8(PLAYER_FORMATION)
            entry.w8(PLAYER_FORMATION, playerForm)
            sim.deploy(playerForm, 0)
            sim.deploy(entry.u8(ENEMY_FORMATION), 1)

            sim.pickEnemyTactic(playerForm, rng)

            val playerTac = tick0.u8(PLAYER_TACTIC)
            entry.w8(PLAYER_TACTIC, playerTac)
            sim.assignOrders(playerForm, playerTac, 0, tactics)
            sim.assignOrders(entry.u8(ENEMY_FORMATION), entry.u8(ENEMY_TACTIC), 1, tactics)

            sim.afterSetup(legion)

            val diffs = mutableListOf<String>()
            val n = tick0.battleUnitCount()
            if (entry.battleUnitCount() != n) {
                diffs += "count: model=${entry.battleUnitCount()} game=$n"
            }
            diffSlice("units", entry, tick0, unitsAddr, n * UNIT_SIZE, diffs)
            diffSlice("pending", entry, tick0, pendingAddr, n * 2, diffs)
            diffSlice("grid", entry, tick0, gridAddr, GRID_SIZE, diffs)
            diffSlice("rng", entry, tick0, 0x00C8, 4, diffs)
            diffSlice("enemy(C29A..C2A5)", entry, tick0, BATTLE_ENEMY, 12, diffs)
            diffSlice("forms/tacs/aggr(C2A9..C2AD)", entry, tick0, ENEMY_FORMATION, 5, diffs)
            diffSlice("C28C..C298", entry, tick0, BATTLE_COMMANDER, 13, diffs)
            diffSlice("counts(73FE..7401)", entry, tick0, ENEMY_UNITS_COUNT, 4, diffs)
            diffSlice("battles(C0F8)", entry, tick0, BATTLES_FOUGHT, 2, diffs)
            diffSlice("legion", entry, tick0, GameState.LEGIONS + 20 * legion, 20, diffs)
            diffSlice("endCounter(AA4C)", entry, tick0, END_COUNTER, 1, diffs)
            diffSlice("idle(AA4E..AA4F)", entry, tick0, IDLE_TICKS, 2, diffs)
            diffSlice("moved(C2B0..C2B3)", entry, tick0, SIDE_MOVED, 4, diffs)
            diffSlice("tacticsPtr(76EA)", entry, tick0, TACTICS_PTR, 2, diffs)
            diffSlice("tactics", entry, tick0, tacticsAddr, tactics.raw.size, diffs)
            diffSlice("gridPtr(C2AE)", entry, tick0, BATTLE_GRID, 2, diffs)

            assertEquals(emptyList(), diffs, "$rel had ${diffs.size} diffs (first 10: ${diffs.take(10)})")
        }
    }
}

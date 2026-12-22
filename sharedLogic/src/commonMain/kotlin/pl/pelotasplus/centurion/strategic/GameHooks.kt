package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.arena.gladiatorShow as runGladiatorShow
import pl.pelotasplus.centurion.battle.landBattle as runLandBattle
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.naval.seaDuel as runSeaDuel
import pl.pelotasplus.centurion.race.race as runChariotRace
import pl.pelotasplus.centurion.race.victoryParade
import pl.pelotasplus.centurion.timing.GameScheduler

/** The hooks implemented so far; later sub-plans subclass or extend it. */
open class GameHooks : StrategicHooks {
    override suspend fun GameScheduler.italia(m: GameMachine) = italiaPanel(m, this@GameHooks)

    override suspend fun GameScheduler.province(m: GameMachine, loc: Int) = provincePanel(m, loc, this@GameHooks)

    override suspend fun GameScheduler.legionList(m: GameMachine) = showLegionList(m)

    override suspend fun GameScheduler.fleetList(m: GameMachine) = showFleetList(m)

    override suspend fun GameScheduler.fleet(m: GameMachine, loc: Int, slot: Int) = fleetClick(m, loc, this@GameHooks)

    override suspend fun GameScheduler.provinceList(m: GameMachine) = showProvinceList(m)

    override suspend fun GameScheduler.localLegions(m: GameMachine, loc: Int) = localLegionMove(m, loc, this@GameHooks)

    override suspend fun GameScheduler.legionCommand(m: GameMachine) = legionMenu(m, this@GameHooks)

    override suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) = shipyardPanel(m, loc)

    override suspend fun GameScheduler.endTurn(m: GameMachine) = with(EndTurn(m, this@GameHooks)) { play() }

    override suspend fun GameScheduler.victory(m: GameMachine) = victory(m, this@GameHooks)

    override suspend fun GameScheduler.parade(m: GameMachine) = victoryParade(m)

    override suspend fun GameScheduler.race(m: GameMachine) = runChariotRace(m)

    override suspend fun GameScheduler.gladiatorShow(m: GameMachine) = runGladiatorShow(m)

    override suspend fun GameScheduler.parley(m: GameMachine, p: Int, legion: Int) =
        with(Parley(m, p, legion, this@GameHooks)) { talk() }

    override suspend fun GameScheduler.save(m: GameMachine) = saveGame(m)

    override suspend fun GameScheduler.load(m: GameMachine) = loadGame(m)

    override suspend fun GameScheduler.landBattle(m: GameMachine, p: Int, legion: Int, enemy: Int): Boolean =
        runLandBattle(m, p, legion, enemy)

    override suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int =
        runSeaDuel(m, player, ai)
}

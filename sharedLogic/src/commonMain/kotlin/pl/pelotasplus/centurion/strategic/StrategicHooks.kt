package pl.pelotasplus.centurion.strategic

import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.timing.GameScheduler

/** Original routines owned by later sub-plans (owner in brackets); each defaults to a no-op. */
interface StrategicHooks {
    /** Italia's panel `017f:7366` [3b]. */
    suspend fun GameScheduler.italia(m: GameMachine) {}

    /** A province's panel `017f:6CB8(loc)` [3b]. */
    suspend fun GameScheduler.province(m: GameMachine, loc: Int) {}

    /** Local legions, the `017f:08EF` chain [3c]. */
    suspend fun GameScheduler.localLegions(m: GameMachine, loc: Int) {}

    /** A fleet at sea, `017f:2C6F` / `3F23` / `2F5A` / `2B40` [3c]. */
    suspend fun GameScheduler.fleet(m: GameMachine, loc: Int, slot: Int) {}

    /** End Turn `017f:09BA` [3d]. */
    suspend fun GameScheduler.endTurn(m: GameMachine) {}

    /** Fleet list `017f:2FD6` [3c]. */
    suspend fun GameScheduler.fleetList(m: GameMachine) {}

    /** Legion list `017f:4280` [3b]. */
    suspend fun GameScheduler.legionList(m: GameMachine) {}

    /** Province list `017f:69CC` [3b]. */
    suspend fun GameScheduler.provinceList(m: GameMachine) {}

    /** Save Game `017f:762D` [3f]. */
    suspend fun GameScheduler.save(m: GameMachine) {}

    /** Load Game `017f:76C2` [3f]. */
    suspend fun GameScheduler.load(m: GameMachine) {}

    /** Victory `017f:1E21` + `B092` [3d]. */
    suspend fun GameScheduler.victory(m: GameMachine) {}

    /** The victory parade `ov4:BDA4`, `BF6A(1)`, `C2C2` [Plan 4]; also owns `ov4:DF58`'s song-0 preload `5D73(0)`. */
    suspend fun GameScheduler.parade(m: GameMachine) {}

    /** Legion command `017f:4065` for `DS:C080` [3c]; true leaves the panel. */
    suspend fun GameScheduler.legionCommand(m: GameMachine): Boolean = false

    /** Build Fleet `017f:2458(loc)` [3c]. */
    suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) {}

    /** Chariot race `017f:1E21` + `B0AA` [Plan 4]. */
    suspend fun GameScheduler.race(m: GameMachine) {}

    /** Gladiator show `017f:1E21` + `B0B6` [Plan 4]. */
    suspend fun GameScheduler.gladiatorShow(m: GameMachine) {}

    /** Land battle `017f:1E21` + `B06E(p, legion, enemy)` [Plan 4]; enemy 0xFF = rebels. */
    suspend fun GameScheduler.landBattle(m: GameMachine, p: Int, legion: Int, enemy: Int): Boolean = false

    /** Sea duel `B0C2` / `ov5:B12A` [Plan 4]; returns the outcome in al; `and 2` (value 2) = enemy sunk, player won. */
    suspend fun GameScheduler.seaDuel(m: GameMachine, player: Int, ai: Int): Int = 0

    /** Parley `017f:5F82` from `602E` [3e]; non-zero = province entered. */
    suspend fun GameScheduler.parley(m: GameMachine, p: Int, legion: Int): Int = 0
}

object NoHooks : StrategicHooks

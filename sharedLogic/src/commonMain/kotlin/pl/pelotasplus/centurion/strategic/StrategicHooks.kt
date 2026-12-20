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

    /** Legion command `017f:4065` for `DS:C080` [3c]; true leaves the panel. */
    suspend fun GameScheduler.legionCommand(m: GameMachine): Boolean = false

    /** Build Fleet `017f:2458(loc)` [3c]. */
    suspend fun GameScheduler.buildFleet(m: GameMachine, loc: Int) {}

    /** Chariot race `017f:1E21` + `B0AA` [Plan 4]. */
    suspend fun GameScheduler.race(m: GameMachine) {}

    /** Gladiator show `017f:1E21` + `B0B6` [Plan 4]. */
    suspend fun GameScheduler.gladiatorShow(m: GameMachine) {}
}

object NoHooks : StrategicHooks

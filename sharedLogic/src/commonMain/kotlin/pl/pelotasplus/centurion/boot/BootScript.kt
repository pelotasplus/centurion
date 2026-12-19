package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.timing.GameScheduler

/** MAIN from the `ov1:B18A` call to the strategic map; contexts CopyProtection -> Attract -> StrategicMapStub. */
suspend fun GameScheduler.boot(m: GameMachine): BootOutcome =
    bootInit(m).also { if (it == BootOutcome.EnterStrategicMap) m.context = InputContext.StrategicMapStub }

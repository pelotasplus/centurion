package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.timing.GameScheduler

/**
 * MAIN after `B07A` (`017f:07D0`); Plan 3 replaces [StrategicEntryStub]. Contract at entry: DS as BootStateTest,
 * RNG one draw past the seed, screen = last attract frame with the DAC restored, cursor hidden with the INIT sprite
 * set and the mouse at (160,100), no song playing. Plan 3 starts with MAIN's `fill(0,0,319,199)` (colour
 * `DS:9AFA` = 0x1A), the `494A(0)` map draw and `1CCE` show pointer (chani L4081–4093).
 */
fun interface StrategicEntry {
    suspend fun GameScheduler.run(m: GameMachine)
}

/** Clears the screen like MAIN, then idles forever. */
object StrategicEntryStub : StrategicEntry {
    override suspend fun GameScheduler.run(m: GameMachine) {
        m.context = InputContext.StrategicMapStub
        m.gfx.fill(0, 0, 319, 199)
        while (true) nextTick()
    }
}

/** [boot], then [entry]; [onHandoff] sees the machine at the handoff tick, before [entry] runs. */
suspend fun GameScheduler.play(
    m: GameMachine,
    entry: StrategicEntry = StrategicEntryStub,
    onHandoff: (GameMachine) -> Unit = {},
): BootOutcome {
    val outcome = boot(m)
    if (outcome != BootOutcome.EnterStrategicMap) return outcome
    onHandoff(m)
    with(entry) { run(m) }
    return outcome
}

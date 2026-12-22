package pl.pelotasplus.centurion.boot

import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.nextTick
import pl.pelotasplus.centurion.strategic.GameHooks
import pl.pelotasplus.centurion.strategic.StrategicHooks
import pl.pelotasplus.centurion.strategic.showMap
import pl.pelotasplus.centurion.strategic.strategicLoop
import pl.pelotasplus.centurion.timing.GameScheduler

/**
 * MAIN after `B07A` (`017f:07D0`), implemented by [StrategicMapEntry]. Contract at entry: DS as BootStateTest,
 * RNG one draw past the seed, screen = last attract frame with the DAC restored, cursor hidden with the INIT sprite
 * set and the mouse at (160,100) (INFERRED: Spice86 reported y 99), no song playing; `DS:9AFA` = 0x1A;
 * context `StrategicMap`; back buffer = WORLD.LZW; the BIOS ring may still hold keys (Q-BOOT-06) that
 * the map's first read will see. Sprite pointers in DS (`6350` table, `C0F6`, `C28A`) are OVL values, not
 * handles: take sprites from `BootAssets`.
 * [StrategicMapEntry] starts with MAIN's `DS:9AFA = DI` (0, from `07A6`; listing `exe_code:07d0`), `fill(0,0,319,199)`,
 * the `494A(0)` map draw and `1CCE` show pointer (chani L4081–4093, L4168).
 */
fun interface StrategicEntry {
    suspend fun GameScheduler.run(m: GameMachine)
}

/** Clears the screen like MAIN (colour 0), then idles forever. */
object StrategicEntryStub : StrategicEntry {
    override suspend fun GameScheduler.run(m: GameMachine) {
        m.context = InputContext.StrategicMap
        m.ds.w16(0x9AFA, 0)
        m.gfx.fill(0, 0, 319, 199)
        while (true) nextTick()
    }
}

/**
 * MAIN `07D0..09B1`: [showMap], then [strategicLoop] until it ends; the outcome goes to [GameMachine.gameOver].
 * However it ended, `0EE7` stops the song (`0EEF` -> `5D20`) before it exits the program.
 */
class StrategicMapEntry(private val hooks: StrategicHooks = GameHooks()) : StrategicEntry {
    override suspend fun GameScheduler.run(m: GameMachine) {
        m.context = InputContext.StrategicMap
        showMap(m)
        m.gameOver = strategicLoop(m, hooks)
        m.stopSong()
    }
}

/**
 * [boot], then [entry]; [onHandoff] sees the machine at the handoff tick, before [entry] runs.
 * [BootOutcome.GameOver] when [entry] ended the game, else [BootOutcome.EnterStrategicMap].
 */
suspend fun GameScheduler.play(
    m: GameMachine,
    entry: StrategicEntry = StrategicEntryStub,
    onHandoff: (GameMachine) -> Unit = {},
): BootOutcome {
    val outcome = boot(m)
    if (outcome != BootOutcome.EnterStrategicMap) return outcome
    onHandoff(m)
    with(entry) { run(m) }
    return m.gameOver?.let { BootOutcome.GameOver(it) } ?: outcome
}

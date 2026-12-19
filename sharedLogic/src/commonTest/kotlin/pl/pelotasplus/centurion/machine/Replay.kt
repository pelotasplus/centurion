package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.timing.GameScheduler

/** Machine state compared across replay runs; lists so `equals` compares contents. */
data class Snapshot(val ds: List<Byte>, val rng: Pair<Int, Int>, val dac: List<Int>, val screen: List<Byte>, val back: List<Byte>)

fun GameMachine.snapshot(): Snapshot = Snapshot(
    ds = ds.bytes.toList(),
    rng = rng.state(),
    dac = (0..255).flatMap { display.dac.get(it).toList() },
    screen = display.screen.pixels.toList(),
    back = display.back.pixels.toList(),
)

/** Starts [script] on a fresh machine, posts each logged action just before its 1-based tick, and runs [ticks] ticks. */
fun runReplay(
    make: () -> GameMachine,
    script: suspend GameScheduler.(GameMachine) -> Unit,
    log: List<Pair<Long, GameAction>>,
    ticks: Long,
): GameMachine {
    require(log.all { it.first in 1..ticks }) { "Replay event outside ticks 1..$ticks" }
    val byTick = log.groupBy({ it.first }, { it.second })
    return make().apply {
        start { script(this@apply) }
        for (t in 1..ticks) {
            byTick[t]?.forEach(::post)
            tick()
        }
    }
}

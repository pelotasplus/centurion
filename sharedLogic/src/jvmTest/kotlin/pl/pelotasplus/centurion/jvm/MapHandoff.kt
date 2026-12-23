package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.strategic.showMap
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A stop in [MapRun.events]. */
internal const val STOP = -1

/** A machine handed to the strategic map; [events] records what the player was told after `bootInit`: a song or [STOP]. */
internal class MapRun(val m: GameMachine, val dir: File, val events: MutableList<Int>) {
    /** The songs started, without the stops. */
    val songs: List<Int> get() = events.filter { it != STOP }
}

/**
 * As BootStateTest (seed 4, Enter at tick 100, no other key) with strategic assets, then as `StrategicMapEntry`
 * (context, [showMap]) and the first `359B` iteration's `1BE6(B6, B8)`, then [after].
 * [after] runs to its first wait before this returns. Null when game data is absent.
 */
internal fun mapHandoff(
    noMouse: Boolean = false,
    saves: SaveStorage = MemorySaveStorage(),
    after: suspend GameScheduler.(MapRun) -> Unit = {},
): MapRun? {
    val dir = TestData.dataDirOrSkip() ?: return null
    val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
        .also { MainStartup.apply(it, BootOptions(biosTicks = 4, noMouse = noMouse)) }
    val events = mutableListOf<Int>()
    val sink = object : MusicSink {
        override fun play(song: Int) { events += song }
        override fun stop() { events += STOP }
    }
    val m = GameMachine(ds, GameAssets.boot(ready), sink, GameAssets.strategic(ready), saves = saves)
    val r = MapRun(m, dir, events)
    var outcome: BootOutcome? = null
    m.start {
        outcome = bootInit(m)
        events.clear()
        m.context = InputContext.StrategicMap
        showMap(m)
        m.cursor.move(m.ds.u16(0xB6), m.ds.u16(0xB8))
        after(r)
    }
    while (m.ticks < 99) m.tick()
    m.post(GameAction.Confirm)
    m.tick()
    while (outcome == null) m.tick()
    assertEquals(BootOutcome.EnterStrategicMap, outcome)
    return r
}

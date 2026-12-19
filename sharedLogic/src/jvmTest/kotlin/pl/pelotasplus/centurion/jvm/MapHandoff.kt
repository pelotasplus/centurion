package pl.pelotasplus.centurion.jvm

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.bootInit
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.strategic.redrawMap
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.timing.GameScheduler
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** A machine handed to the strategic map; [songs] records `5D29` calls made after `bootInit`. */
internal class MapRun(val m: GameMachine, val dir: File, val songs: MutableList<Int>)

/**
 * As BootStateTest (seed 4, Enter at tick 100, no other key) with strategic assets, then MAIN `07D0`
 * (`DS:9AFA = DI = 0`, fill, `494A(0)`, `1CCE`) and the first `359B` iteration's `1BE6(B6, B8)`, then [after].
 * [after] runs to its first wait before this returns. Null when game data is absent.
 */
internal fun mapHandoff(noMouse: Boolean = false, after: suspend GameScheduler.(MapRun) -> Unit = {}): MapRun? {
    val dir = TestData.dataDirOrSkip() ?: return null
    val ready = assertIs<LoadResult.Ready>(GameDataLoader.validate(TestData.source(dir)))
    val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
        .also { MainStartup.apply(it, BootOptions(biosTicks = 4, noMouse = noMouse)) }
    val songs = mutableListOf<Int>()
    val sink = object : MusicSink {
        override fun play(song: Int) { songs += song }
        override fun stop() {}
    }
    val m = GameMachine(ds, GameAssets.boot(ready), sink, GameAssets.strategic(ready))
    val r = MapRun(m, dir, songs)
    var outcome: BootOutcome? = null
    m.start {
        outcome = bootInit(m)
        songs.clear()
        m.ds.w16(0x9AFA, 0)
        m.gfx.fill(0, 0, 319, 199)
        redrawMap(m, 0)
        m.cursor.show()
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

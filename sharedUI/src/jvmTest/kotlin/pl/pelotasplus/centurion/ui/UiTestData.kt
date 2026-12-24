package pl.pelotasplus.centurion.ui

import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.boot.StrategicEntry
import pl.pelotasplus.centurion.boot.StrategicMapEntry
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.GameDataLoader
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.GameState
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.util.findCaseInsensitive
import java.io.File
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** The game data in `CENTURION_DATA_DIR`, or null without it: the test then returns early. */
internal fun readyOrSkip(): LoadResult.Ready? {
    val path = System.getenv("CENTURION_DATA_DIR")
    if (path.isNullOrBlank()) {
        println("SKIPPED: CENTURION_DATA_DIR not set")
        return null
    }
    val dir = File(path)
    val source = object : DataSource {
        override fun list() = dir.list()?.toList().orEmpty()
        override fun read(name: String) = findCaseInsensitive(list(), name)?.let { File(dir, it).readBytes() }
    }
    return assertIs<LoadResult.Ready>(GameDataLoader.validate(source))
}

/** The whole game after its boot: on the map, 200 talents, an amphitheatre, no games held this turn. */
internal fun mapSession(
    ready: LoadResult.Ready, music: MusicPlayer = MusicPlayer.silent(), saves: SaveStorage = MemorySaveStorage(),
) = GameSession(
    ready, BootOptions(biosTicks = 4),
    entry = StrategicEntry { m ->
        GameState(m.ds).treasury = 200
        m.ds.w16(0x154A, 0xFFFF) // amphitheatre
        for (last in listOf(0x154C, 0x154E)) m.ds.w16(last, 0xFFFF)
        with(StrategicMapEntry()) { run(m) }
    },
    music = music, saves = saves,
)

/** "Hold Games" in Italia's menu, in game pixels. */
internal val HOLD_GAMES = 46 to 127

/** From the start of [mapSession] to Italia's panel, the pointer off its menu; [ticks] runs the session. */
internal fun GameSession.toItalia(ticks: (Int) -> Unit) {
    var n = 0
    while (machine.context != InputContext.StrategicMap) {
        assertTrue(n++ < 100, "no map")
        post(GameAction.Confirm)
        ticks(20)
    }
    ticks(5)
    hostPointer(GameAction.PointerMove(145, 117))
    for (down in listOf(true, false)) { hostPointer(GameAction.PointerButton(1, down)); ticks(3) }
    hostPointer(GameAction.PointerMove(300, 20))
    ticks(1)
}

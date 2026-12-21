package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootAssets
import pl.pelotasplus.centurion.input.ActionInjector
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.MouseDriver
import pl.pelotasplus.centurion.input.PcKeyboard
import pl.pelotasplus.centurion.input.SoftwareCursor
import pl.pelotasplus.centurion.picture.PaletteTables
import pl.pelotasplus.centurion.render.Gfx
import pl.pelotasplus.centurion.state.DsImage
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.Rng
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.strategic.MapOutcome
import pl.pelotasplus.centurion.strategic.PictureCache
import pl.pelotasplus.centurion.strategic.StrategicAssets
import pl.pelotasplus.centurion.timing.GameScheduler

/**
 * Composition root. Input reaches the DS-backed PC models only in [tick], in this order: the last
 * posted `PointerMove`, then one queued key/button action, then `timer.tick`, then the scheduler.
 * A press and release are separate actions, so a tap is never dropped. A replay is `(tick, GameAction)` pairs.
 */
class GameMachine(
    val ds: DsImage,
    val assets: BootAssets,
    val music: MusicSink = MusicSink.None,
    val strategic: StrategicAssets = StrategicAssets.Missing,
    val saves: SaveStorage = MemorySaveStorage(),
) {
    val rng = Rng(ds)
    val timer = PcTimer(ds)
    val display = Display()
    val tables = PaletteTables.fromDs(ds)
    val gfx = Gfx(ds, display, tables)
    val pictures = PictureCache(ds, tables, strategic)
    val keyboard = PcKeyboard(ds)
    val mouse = MouseDriver(ds)
    val cursor = SoftwareCursor(ds, gfx).also { gfx.cursor = it }
    val scheduler = GameScheduler()

    private val injector = ActionInjector(keyboard, mouse).apply { context = InputContext.CopyProtection }
    private val events = ArrayDeque<GameAction>()
    private var move: GameAction.PointerMove? = null

    var context: InputContext
        get() = injector.context!!
        set(value) { injector.context = value }

    var ticks = 0L
        private set

    /** `StrategicMapEntry`'s result, carried past the frozen `StrategicEntry.run` (returns Unit) to `play`. */
    var gameOver: MapOutcome? = null
        internal set

    /** True once a debug edit ran or a debug-tagged save was loaded; cleared by New Game. */
    var debugModified: Boolean = false

    /** Active `readLine`'s `maxChars`: 20 copy protection, 48 save description, 0 when inactive. */
    var lineMaxChars: Int = 0
        internal set

    /** Buffer of the active `readLine`, set by it. */
    internal var lineBuffer: StringBuilder? = null

    /** Text of the active `readLine` field, or null. */
    val lineInput: String? get() = lineBuffer?.toString()

    /** No queued key/button action and an empty type-ahead ring. */
    val inputIdle: Boolean get() = events.isEmpty() && keyboard.pending() == 0

    fun post(a: GameAction) {
        if (a is GameAction.PointerMove) move = a else events.addLast(a)
    }

    fun tick() {
        move?.let(injector::apply)
        move = null
        events.removeFirstOrNull()?.let(injector::apply)
        timer.tick()
        ticks++
        scheduler.tick(1)
    }

    fun start(script: suspend GameScheduler.() -> Unit) = scheduler.start(script)

    /** `017f:5D29`: deduplicates against `DS:3EEE` ([CURRENT_SONG_DS]) before calling `music.play`. */
    fun playSong(song: Int) {
        val s = song and 0xFF
        if (ds.u8(CURRENT_SONG_DS) == s) return
        ds.w8(CURRENT_SONG_DS, s)
        music.play(s)
    }

    /** `017f:5D20`: resets `DS:3EEE` ([CURRENT_SONG_DS]) to `0xFF` and calls `music.stop`. */
    fun stopSong() {
        ds.w8(CURRENT_SONG_DS, 0xFF)
        music.stop()
    }

    companion object {
        /** Current song byte in DS (`017f:5D20`, `5D29`; initialised `0xFF` in `OVL0.OVL`). */
        const val CURRENT_SONG_DS = 0x3EEE
    }
}

suspend fun GameScheduler.nextTick() = waitTicks(1)

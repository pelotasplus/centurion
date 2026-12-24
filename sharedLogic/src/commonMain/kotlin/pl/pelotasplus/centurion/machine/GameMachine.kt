package pl.pelotasplus.centurion.machine

import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootAssets
import pl.pelotasplus.centurion.debug.DebugPoint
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
 * posted `PointerMove`, then the sum of the `PointerDelta`s posted after it, then one queued key/button
 * action, then `timer.tick`, then the scheduler.
 * A press and release are separate actions, so a tap is never dropped. A replay is `(tick, GameAction)` pairs.
 */
class GameMachine(
    val ds: DsImage,
    val assets: BootAssets,
    private val music: MusicSink = MusicSink.None,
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
    private var deltaX = 0
    private var deltaY = 0

    /**
     * True while the player steers by held directions: on the race track and in the bout. Switching it off lets go of
     * the mouse buttons and drops queued ones, queued key presses and the typed-ahead keys: any of them would close the
     * box that follows on the same tick. Queued key releases stay.
     */
    var live: Boolean = false
        internal set(value) {
            if (field && !value) dropPresses()
            field = value
        }

    /** How often [endHolds] was called. The host compares it after each tick. */
    var holdsEnded: Int = 0
        private set

    /**
     * Nothing pressed so far may count from here on, as when [live] goes off. Only the host knows what is still down (a
     * key repeat looks like a press here), so it lets go of that after this tick.
     */
    internal fun endHolds() {
        dropPresses()
        holdsEnded++
    }

    private fun dropPresses() {
        events.removeAll { it is GameAction.PointerButton || it.isKeyPress }
        keyboard.flush()
        for (button in 0..2) mouse.hostButton(button, down = false)
    }

    /**
     * True only during the live race loop (Q-RACE-06); sets [live] too. While false, a posted `PointerDelta` is ignored;
     * switching it off drops the pending one, so a late delta cannot move the pointer in a menu.
     */
    var relativePointer: Boolean = false
        internal set(value) {
            field = value
            live = value
            if (!value) clearPendingPointerDelta()
        }

    var context: InputContext
        get() = injector.context!!
        set(value) { injector.context = value }

    var ticks = 0L
        private set

    /** `StrategicMapEntry`'s result, carried past the frozen `StrategicEntry.run` (returns Unit) to `play`. */
    var gameOver: MapOutcome? = null
        internal set

    /** True once a debug edit ran or a debug-tagged save was loaded; cleared by New Game, unless [debugOutlives]. */
    var debugModified: Boolean = false

    /** A byte was changed that no save holds: New Game and Load leave it, so they must leave the mark too. */
    internal var debugOutlives = false

    /** Where the script waits, if the debug menu may change the game there; else null. */
    var debugPoint: DebugPoint? = null
        internal set

    /** How often Load or New Game put another game into [ds]. */
    var gamesReplaced: Int = 0
        internal set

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
        when (a) {
            is GameAction.PointerMove -> {
                move = a
                clearPendingPointerDelta()
            }
            is GameAction.PointerDelta -> if (relativePointer) {
                deltaX += a.dx
                deltaY += a.dy
            }
            else -> events.addLast(a)
        }
    }

    /** [a] before what is still queued: that may open a menu, where [a] would act. */
    internal fun postFirst(a: GameAction) = events.addFirst(a)

    /** Drops movement posted but not yet applied, for pause and focus loss. */
    fun clearPendingPointerDelta() {
        deltaX = 0
        deltaY = 0
    }

    fun tick() {
        move?.let(injector::apply)
        move = null
        if (deltaX != 0 || deltaY != 0) {
            injector.apply(GameAction.PointerDelta(deltaX, deltaY))
            clearPendingPointerDelta()
        }
        events.removeFirstOrNull()?.let(injector::apply)
        timer.tick()
        ticks++
        scheduler.tick(1)
    }

    fun start(script: suspend GameScheduler.() -> Unit) = scheduler.start(script)

    /** The sound switch, set by `bootInit` whether or not there are music files (Q-AUDIO-06). */
    val soundOn: Boolean get() = ds.u8(SOUND_ON_DS) == 0xFF

    /**
     * `017f:5D29`: deduplicates against `DS:3EEE` ([CURRENT_SONG_DS]) before calling `music.play`.
     *
     * `DS:3EEE` must start as `0xFF`, as in `OVL0.OVL`. A synthetic `DsImage` is zeroed, so tests must
     * set it, or `playSong(0)` is taken for the song already playing and skipped.
     */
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

        /** Sound switch byte in DS: `FF` on, 0 off; Ctrl+S flips it (`017f:0428`). */
        const val SOUND_ON_DS = 0x3EE9
    }
}

/** Whether it puts a key into the type-ahead ring. */
private val GameAction.isKeyPress: Boolean
    get() = when (this) {
        is GameAction.Key -> pressed
        is GameAction.Direction -> pressed
        is GameAction.Char, is GameAction.Hotkey, GameAction.Confirm, GameAction.Skip, GameAction.Cancel, GameAction.Backspace -> true
        GameAction.ToggleSound, is GameAction.PointerMove, is GameAction.PointerDelta, is GameAction.PointerButton -> false
    }

suspend fun GameScheduler.nextTick() = waitTicks(1)

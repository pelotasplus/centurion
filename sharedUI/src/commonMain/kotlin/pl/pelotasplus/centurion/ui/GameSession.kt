package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.StrategicEntry
import pl.pelotasplus.centurion.boot.StrategicMapEntry
import pl.pelotasplus.centurion.boot.play
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.MemorySaveStorage
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.state.SaveStorage
import pl.pelotasplus.centurion.strategic.strategic
import pl.pelotasplus.centurion.timing.GameScheduler
import pl.pelotasplus.centurion.timing.VirtualClock

/**
 * One running game: frame clock -> virtual ticks, host input -> [GameMachine.post]; boot, then [entry].
 * [entry] is used only by the default [script]; its result is [outcome], after which ticks stop, mid-frame
 * included, and host input is dropped (Q-EXIT-01).
 */
class GameSession(
    ready: LoadResult.Ready,
    options: BootOptions,
    private val clock: VirtualClock = VirtualClock(),
    machineFactory: ((LoadResult.Ready, BootOptions) -> GameMachine)? = null,
    entry: StrategicEntry = StrategicMapEntry(),
    script: suspend GameScheduler.(GameMachine) -> BootOutcome = { play(it, entry) },
    saves: SaveStorage = MemorySaveStorage(),
) {
    enum class Pause { FocusLost, HelpOpen, DebugOpen, SettingsOpen, UserPaused }

    /** The script's result; declared before [machine], whose start may finish the script at once. */
    var outcome by mutableStateOf<BootOutcome?>(null)
        private set

    val machine: GameMachine =
        (machineFactory?.invoke(ready, options) ?: bootMachine(ready, options, saves)).also { m ->
            m.start { outcome = script(m) }
        }

    /** Canvas re-upload key; equals [GameMachine.ticks] after each frame. */
    var frameVersion by mutableStateOf(machine.ticks)
        private set

    var pauses by mutableStateOf(emptySet<Pause>())
        private set
    val paused: Boolean get() = pauses.isNotEmpty()
    private val accepting: Boolean get() = !paused && outcome == null

    private var lastMillis: Long? = null
    private val heldKeys = LinkedHashSet<Int>()
    private val heldButtons = LinkedHashSet<Int>()

    /** [totalMillis]: integer frame time from any fixed origin; only deltas are used. */
    fun onFrame(totalMillis: Long) {
        if (outcome != null) return
        val delta = totalMillis - (lastMillis ?: totalMillis)
        lastMillis = totalMillis
        repeat(clock.advanceMillis(delta)) { if (outcome == null) machine.tick() }
        frameVersion = machine.ticks
    }

    fun setPaused(reason: Pause, on: Boolean) {
        if (on == reason in pauses) return
        val was = paused
        pauses = if (on) pauses + reason else pauses - reason
        clock.paused(paused)
        // Paused wall time never counts; the clock remainder holds only running time.
        if (was != paused) lastMillis = null
        if (on) releaseHeld()
    }

    fun togglePaused(reason: Pause) = setPaused(reason, reason !in pauses)

    fun hostKey(a: GameAction.Key) {
        if (!accepting) return
        if (a.pressed) heldKeys += a.scan else if (!heldKeys.remove(a.scan)) return
        machine.post(a)
    }

    /** [GameAction.PointerMove] or [GameAction.PointerButton]. */
    fun hostPointer(a: GameAction) {
        if (!accepting) return
        if (a is GameAction.PointerButton) {
            if (a.pressed) heldButtons += a.button else if (!heldButtons.remove(a.button)) return
        }
        machine.post(a)
    }

    /** Semantic actions (overlays, touch). */
    fun post(a: GameAction) {
        if (accepting) machine.post(a)
    }

    /** Releases are queued; [GameMachine.tick] applies one event per tick, so N held keys drain over N ticks. */
    private fun releaseHeld() {
        if (outcome == null) {
            heldKeys.forEach { machine.post(GameAction.Key(it, 0, pressed = false)) }
            heldButtons.forEach { machine.post(GameAction.PointerButton(it, pressed = false)) }
        }
        heldKeys.clear()
        heldButtons.clear()
    }

    companion object {
        fun bootMachine(
            ready: LoadResult.Ready,
            options: BootOptions,
            saves: SaveStorage = MemorySaveStorage(),
        ): GameMachine {
            val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
            MainStartup.apply(ds, options)
            return GameMachine(ds, GameAssets.boot(ready), strategic = GameAssets.strategic(ready), saves = saves)
        }
    }
}

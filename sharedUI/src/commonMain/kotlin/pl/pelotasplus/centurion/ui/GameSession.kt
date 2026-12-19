package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.StrategicEntry
import pl.pelotasplus.centurion.boot.StrategicEntryStub
import pl.pelotasplus.centurion.boot.play
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.machine.GameMachine
import pl.pelotasplus.centurion.machine.MainStartup
import pl.pelotasplus.centurion.state.OvlDgroup
import pl.pelotasplus.centurion.timing.GameScheduler
import pl.pelotasplus.centurion.timing.VirtualClock

/**
 * One running game: frame clock -> virtual ticks, host input -> [GameMachine.post]; boot, then [entry] (Plan 3).
 * [entry] is used only by the default [script].
 */
class GameSession(
    ready: LoadResult.Ready,
    options: BootOptions,
    private val clock: VirtualClock = VirtualClock(),
    machineFactory: (LoadResult.Ready, BootOptions) -> GameMachine = ::bootMachine,
    entry: StrategicEntry = StrategicEntryStub,
    script: suspend GameScheduler.(GameMachine) -> Unit = { play(it, entry) },
) {
    enum class Pause { FocusLost, HelpOpen, DebugOpen, SettingsOpen, UserPaused }

    val machine: GameMachine = machineFactory(ready, options).also { m -> m.start { script(m) } }

    /** Canvas re-upload key; equals [GameMachine.ticks] after each frame. */
    var frameVersion by mutableStateOf(machine.ticks)
        private set

    var pauses by mutableStateOf(emptySet<Pause>())
        private set
    val paused: Boolean get() = pauses.isNotEmpty()

    private var lastMillis: Long? = null
    private val heldKeys = LinkedHashSet<Int>()
    private val heldButtons = LinkedHashSet<Int>()

    /** [totalMillis]: integer frame time from any fixed origin; only deltas are used. */
    fun onFrame(totalMillis: Long) {
        val delta = totalMillis - (lastMillis ?: totalMillis)
        lastMillis = totalMillis
        repeat(clock.advanceMillis(delta)) { machine.tick() }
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
        if (paused) return
        if (a.pressed) heldKeys += a.scan else if (!heldKeys.remove(a.scan)) return
        machine.post(a)
    }

    /** [GameAction.PointerMove] or [GameAction.PointerButton]. */
    fun hostPointer(a: GameAction) {
        if (paused) return
        if (a is GameAction.PointerButton) {
            if (a.pressed) heldButtons += a.button else if (!heldButtons.remove(a.button)) return
        }
        machine.post(a)
    }

    /** Semantic actions (overlays, touch). */
    fun post(a: GameAction) {
        if (!paused) machine.post(a)
    }

    /** Releases are queued; [GameMachine.tick] applies one event per tick, so N held keys drain over N ticks. */
    private fun releaseHeld() {
        heldKeys.forEach { machine.post(GameAction.Key(it, 0, pressed = false)) }
        heldButtons.forEach { machine.post(GameAction.PointerButton(it, pressed = false)) }
        heldKeys.clear()
        heldButtons.clear()
    }

    companion object {
        fun bootMachine(ready: LoadResult.Ready, options: BootOptions): GameMachine {
            val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
            MainStartup.apply(ds, options)
            return GameMachine(ds, GameAssets.boot(ready))
        }
    }
}

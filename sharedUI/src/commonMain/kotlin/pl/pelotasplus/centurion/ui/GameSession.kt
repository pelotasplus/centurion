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
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.ScanCodes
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
    private var lastContext: InputContext = machine.context
    /** Physical raw scan -> emitted PC scan chosen on first press, kept across auto-repeats until key-up. */
    private val heldKeys = LinkedHashMap<Int, Int>()
    private val heldButtons = LinkedHashSet<Int>()
    private val heldDirections = LinkedHashSet<Int>()
    /** Keys (raw scans) down when the track ended: silent until let go, as their repeats would close the result box. */
    private val spentKeys = HashSet<Int>()

    /** [GameMachine.relativePointer]; a test may set its own. */
    internal var relativePointerProvider: () -> Boolean = { machine.relativePointer }

    /** On the race track (Q-RACE-06): the mouse and touch steer by their moves, and W/A/S/D steer. */
    internal val relativePointer: Boolean get() = relativePointerProvider()

    /** [relativePointer] after the last tick, as Compose state for the touch buttons. */
    var onTrack by mutableStateOf(false)
        private set

    /** [totalMillis]: integer frame time from any fixed origin; only deltas are used. */
    fun onFrame(totalMillis: Long) {
        if (outcome != null) return
        checkContextExit()
        val delta = totalMillis - (lastMillis ?: totalMillis)
        lastMillis = totalMillis
        repeat(clock.advanceMillis(delta)) {
            if (outcome == null) {
                machine.tick()
                checkContextExit()
            }
        }
        frameVersion = machine.ticks
    }

    private fun checkContextExit() {
        val cur = machine.context
        val left = cur != lastContext && (lastContext == InputContext.SeaDuel || lastContext == InputContext.ChariotRace)
        val relative = relativePointer
        val trackOver = onTrack && !relative
        if (trackOver) spentKeys += heldKeys.keys
        if (left || trackOver) {
            releaseHeld()
            machine.clearPendingPointerDelta()
        }
        lastContext = cur
        onTrack = relative
    }

    fun setPaused(reason: Pause, on: Boolean) {
        if (on == reason in pauses) return
        val was = paused
        pauses = if (on) pauses + reason else pauses - reason
        clock.paused(paused)
        // Paused wall time never counts; the clock remainder holds only running time.
        if (was != paused) lastMillis = null
        if (on) {
            releaseHeld()
            machine.clearPendingPointerDelta()
            // Without the focus the releases go elsewhere.
            if (reason == Pause.FocusLost) spentKeys.clear()
        }
    }

    fun togglePaused(reason: Pause) = setPaused(reason, reason !in pauses)

    fun hostKey(a: GameAction.Key) {
        if (a.scan in spentKeys) {
            if (!a.pressed) spentKeys -= a.scan // also while paused
            return
        }
        if (!accepting) return
        val mapped = wasdDirectionRemap(machine.context, relativePointer, a, heldKeys)
        if (a.pressed) {
            heldKeys[a.scan] = mapped.scan
            machine.post(mapped)
        } else {
            if (a.scan !in heldKeys) return
            heldKeys.remove(a.scan)
            if (!isScanHeld(mapped.scan)) machine.post(mapped)
        }
    }

    /** [GameAction.PointerMove], [GameAction.PointerDelta] or [GameAction.PointerButton]. */
    fun hostPointer(a: GameAction) {
        if (!accepting) return
        if (a is GameAction.PointerButton) {
            if (a.pressed) heldButtons += a.button else if (!heldButtons.remove(a.button)) return
        }
        machine.post(a)
    }

    /** Semantic actions (overlays, touch). */
    fun post(a: GameAction) {
        if (!accepting) return
        if (a is GameAction.Direction) {
            if (a.pressed) {
                heldDirections += a.bits
            } else {
                if (!heldDirections.remove(a.bits)) return
                val scan = machine.keyboard.keypadScanFor(a.bits)
                if (scan != null && isScanHeld(scan)) return
            }
        }
        machine.post(a)
        // A diagonal key's release clears both its bits, also one that another button or key still holds.
        if (a is GameAction.Direction && !a.pressed) {
            heldKeys.values.filter { machine.keyboard.keypadBits(it) and a.bits != 0 }.distinct()
                .forEach { machine.post(GameAction.Key(it, 0, pressed = true)) }
            heldDirections.filter { it and a.bits != 0 }.forEach { machine.post(GameAction.Direction(it, pressed = true)) }
        }
    }

    private fun isScanHeld(scan: Int): Boolean =
        scan in heldKeys.values || heldDirections.any { machine.keyboard.keypadScanFor(it) == scan }

    /** Releases are queued; [GameMachine.tick] applies one event per tick, so N held keys drain over N ticks. */
    private fun releaseHeld() {
        if (outcome == null) {
            val releasedScans = LinkedHashSet<Int>()
            for (scan in heldKeys.values) {
                if (releasedScans.add(scan)) {
                    machine.post(GameAction.Key(scan, 0, pressed = false))
                }
            }
            heldButtons.forEach { machine.post(GameAction.PointerButton(it, pressed = false)) }
            for (bits in heldDirections) {
                val scan = machine.keyboard.keypadScanFor(bits)
                if (scan == null || releasedScans.add(scan)) {
                    machine.post(GameAction.Direction(bits, pressed = false))
                }
            }
        }
        heldKeys.clear()
        heldButtons.clear()
        heldDirections.clear()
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

private val WASD_SCANS: Map<Int, Int> = mapOf(
    ScanCodes.of('w')!! to ScanCodes.KP8_UP,
    ScanCodes.of('s')!! to ScanCodes.KP2_DOWN,
    ScanCodes.of('a')!! to ScanCodes.KP4_LEFT,
    ScanCodes.of('d')!! to ScanCodes.KP6_RIGHT,
)

/**
 * Resolves the emitted key action for a physical key event [a]:
 * - If [a.scan] is already held in [heldKeys] (raw scan -> emitted scan), reuses its initial emitted scan
 *   (with `ascii = 0` when remapped), regardless of later Ctrl/Alt or context changes.
 * - On a first press in [InputContext.SeaDuel], or on the race track ([InputContext.ChariotRace] while
 *   [relativePointer]; its menus need `S` and `D`), without Ctrl/Alt, remaps `W/A/S/D` to keypad direction scans
 *   with `ascii = 0` (preserving `Ctrl+S` sound toggle).
 * - Otherwise returns [a] unchanged.
 */
internal fun wasdDirectionRemap(
    context: InputContext,
    relativePointer: Boolean,
    a: GameAction.Key,
    heldKeys: Map<Int, Int> = emptyMap(),
): GameAction.Key {
    val existing = heldKeys[a.scan]
    if (existing != null) {
        return if (existing != a.scan) a.copy(scan = existing, ascii = 0) else a
    }
    val steering = context == InputContext.SeaDuel || (context == InputContext.ChariotRace && relativePointer)
    if (!a.pressed || !steering) return a
    if ((a.biosFlags and (HostKeys.FLAG_CTRL or HostKeys.FLAG_ALT)) != 0) return a
    val remappedScan = WASD_SCANS[a.scan] ?: return a
    return a.copy(scan = remappedScan, ascii = 0)
}

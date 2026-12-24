package pl.pelotasplus.centurion.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicSink
import pl.pelotasplus.centurion.boot.BootOutcome
import pl.pelotasplus.centurion.boot.GameAssets
import pl.pelotasplus.centurion.boot.StrategicEntry
import pl.pelotasplus.centurion.boot.StrategicMapEntry
import pl.pelotasplus.centurion.boot.play
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.input.Steering
import pl.pelotasplus.centurion.input.rules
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
 *
 * [music] is where the machine's songs go; a [machineFactory] must give it to its machine. It is reset for this game,
 * and stays the caller's to close. [startPaused]: the reasons to pause that hold from the start, before the first song.
 */
class GameSession(
    ready: LoadResult.Ready,
    options: BootOptions,
    private val clock: VirtualClock = VirtualClock(),
    machineFactory: ((LoadResult.Ready, BootOptions) -> GameMachine)? = null,
    entry: StrategicEntry = StrategicMapEntry(),
    script: suspend GameScheduler.(GameMachine) -> BootOutcome = { play(it, entry) },
    saves: SaveStorage = MemorySaveStorage(),
    private val music: MusicPlayer = MusicPlayer.silent(),
    startPaused: Set<Pause> = emptySet(),
) {
    enum class Pause { HelpOpen, DebugOpen, SettingsOpen, UserPaused }

    /** The script's result; declared before [machine], whose start may finish the script at once. */
    var outcome by mutableStateOf<BootOutcome?>(null)
        private set

    var pauses by mutableStateOf(startPaused)
        private set
    val paused: Boolean get() = pauses.isNotEmpty()

    init {
        // Before the machine starts: its script may play a song at once.
        clock.paused(paused)
        music.reset()
        pauseMusic()
    }

    val machine: GameMachine =
        (machineFactory?.invoke(ready, options) ?: bootMachine(ready, options, saves, music)).also { m ->
            m.start {
                outcome = script(m)
                m.stopSong()
            }
        }

    /** Canvas re-upload key; equals [GameMachine.ticks] after each frame. */
    var frameVersion by mutableStateOf(machine.ticks)
        private set

    private val accepting: Boolean get() = !paused && outcome == null

    private var lastMillis: Long? = null
    private var lastContext: InputContext = machine.context
    /** Physical raw scan -> emitted PC scan chosen on first press, kept across auto-repeats until key-up. */
    private val heldKeys = LinkedHashMap<Int, Int>()
    private val heldButtons = LinkedHashSet<Int>()
    private val heldDirections = LinkedHashSet<Int>()
    /**
     * Keys (raw scans) down when [live] went off, at [GameMachine.endHolds] or at the end of the race or the arena: silent
     * until let go, as their repeats would close the box after the bout, vote, or act on the map. Also keys pressed in the
     * debug panel.
     */
    private val spentKeys = HashSet<Int>()

    /** Counts the moments that fill [spentKeys]: a finger down on the canvas since before one is no click ([gamePointer]). */
    internal var holdsSpent = 0
        private set

    /** On the race track (Q-RACE-06): the mouse and touch steer by their moves. */
    internal val relativePointer: Boolean get() = machine.relativePointer

    /** [GameMachine.live]; a test may set its own. */
    internal var liveProvider: () -> Boolean = { machine.live }

    /** On the race track and in the bout: held directions steer, W/A/S/D among them. */
    internal val live: Boolean get() = liveProvider()

    /** [live] after the last tick. */
    private var wasLive = false

    /** [GameMachine.holdsEnded] after the last tick. */
    private var holdsEnded = machine.holdsEnded

    /**
     * From the first [live] until the context ends, the medics, result box and parade of the race included. Compose
     * state for the steering buttons: they must not move away from under a finger at the finish.
     */
    var actionStarted by mutableStateOf(false)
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
        music.muted = !machine.soundOn
        frameVersion = machine.ticks
    }

    /** Lets go of what is held when a context that steers ends, [live] goes off or the machine asks for it. */
    private fun checkContextExit() {
        val cur = machine.context
        val changed = cur != lastContext
        val nowLive = live
        val holdsOver = (wasLive && !nowLive) || machine.holdsEnded != holdsEnded
        // The sea duel only lets go.
        if (holdsOver || (changed && lastContext.rules.steering == Steering.WhileLive)) {
            spentKeys += heldKeys.keys
            holdsSpent++
        }
        if (holdsOver || (changed && lastContext.rules.steering != Steering.Never)) {
            releaseHeld()
            machine.clearPendingPointerDelta()
        }
        lastContext = cur
        wasLive = nowLive
        holdsEnded = machine.holdsEnded
        actionStarted = cur.rules.steering == Steering.WhileLive && (nowLive || (actionStarted && !changed))
    }

    fun setPaused(reason: Pause, on: Boolean) {
        if (on == reason in pauses) return
        val was = paused
        pauses = if (on) pauses + reason else pauses - reason
        clock.paused(paused)
        pauseMusic()
        // Paused wall time never counts; the clock remainder holds only running time.
        if (was != paused) lastMillis = null
        if (on) {
            releaseHeld()
            machine.clearPendingPointerDelta()
        }
    }

    /** The game runs on behind other windows, but the releases go to them: lets go of what is held. */
    fun focusLost() {
        releaseHeld()
        machine.clearPendingPointerDelta()
        spentKeys.clear()
    }

    /** Settings alone does not silence it: the volume is set there. */
    private fun pauseMusic() {
        music.paused = pauses.any { it != Pause.SettingsOpen }
    }

    fun togglePaused(reason: Pause) = setPaused(reason, reason !in pauses)

    fun hostKey(a: GameAction.Key) {
        if (a.scan in spentKeys) {
            if (!a.pressed) spentKeys -= a.scan // also while paused
            return
        }
        if (!accepting) {
            if (a.pressed && Pause.DebugOpen in pauses) spentKeys += a.scan
            return
        }
        val mapped = wasdDirectionRemap(machine.context, live, a, heldKeys)
        if (a.pressed) {
            heldKeys[a.scan] = mapped.scan
            machine.post(mapped)
        } else {
            if (a.scan !in heldKeys) return
            heldKeys.remove(a.scan)
            if (isScanHeld(mapped.scan)) return
            // Between two keys the original's handler decides, and the sea duel is left as it was.
            val buttons = if (machine.context.rules.keepsSharedBits) heldButtonPresses() else emptyList()
            postRelease(mapped, machine.keyboard.keypadBits(mapped.scan), buttons)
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
                val keys = heldKeys.values.distinct().map { machine.keyboard.keypadBits(it) to GameAction.Key(it, 0, pressed = true) }
                postRelease(a, a.bits, keys + heldButtonPresses())
                return
            }
        }
        machine.post(a)
    }

    /** `DS:00A2` bits to the press that sets them, for each touch direction still down. */
    private fun heldButtonPresses(): List<Pair<Int, GameAction>> =
        heldDirections.map { it to GameAction.Direction(it, pressed = true) }

    /**
     * Posts [release], which clears [bits] in `DS:00A2`, and presses again those of [stillHeld] that share a bit with it.
     * With `keepsSharedBits` a release whose bits are all still held is left out: for the tick between the two a lash
     * would be a whip.
     */
    private fun postRelease(release: GameAction, bits: Int, stillHeld: List<Pair<Int, GameAction>>) {
        val sharing = stillHeld.filter { (held, _) -> held and bits != 0 }
        val covered = sharing.fold(0) { all, (held, _) -> all or held }
        if (machine.context.rules.keepsSharedBits && bits != 0 && covered and bits == bits) return
        machine.post(release)
        sharing.forEach { (_, press) -> machine.post(press) }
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
            music: MusicSink = MusicSink.None,
        ): GameMachine {
            val ds = OvlDgroup.load(ready.files.getValue("OVL0.OVL"))
            MainStartup.apply(ds, options)
            return GameMachine(ds, GameAssets.boot(ready), music, strategic = GameAssets.strategic(ready), saves = saves)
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
 * - On a first press where [context] steers ([Steering]; [live]: [GameSession.live]), without Ctrl/Alt, remaps
 *   `W/A/S/D` to keypad direction scans with `ascii = 0` (preserving `Ctrl+S` sound toggle).
 * - Otherwise returns [a] unchanged.
 */
internal fun wasdDirectionRemap(
    context: InputContext,
    live: Boolean,
    a: GameAction.Key,
    heldKeys: Map<Int, Int> = emptyMap(),
): GameAction.Key {
    val existing = heldKeys[a.scan]
    if (existing != null) {
        return if (existing != a.scan) a.copy(scan = existing, ascii = 0) else a
    }
    val steering = when (context.rules.steering) {
        Steering.Never -> false
        Steering.Always -> true
        Steering.WhileLive -> live
    }
    if (!a.pressed || !steering) return a
    if ((a.biosFlags and (HostKeys.FLAG_CTRL or HostKeys.FLAG_ALT)) != 0) return a
    val remappedScan = WASD_SCANS[a.scan] ?: return a
    return a.copy(scan = remappedScan, ascii = 0)
}

package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.Placeholder
import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.audio.MusicPlayer
import pl.pelotasplus.centurion.audio.MusicStatus
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions
import pl.pelotasplus.centurion.state.SaveStorage
import kotlin.math.roundToInt

/** Placeholder for targets without a data source yet (web, Android). */
@Composable
fun App() {
    MaterialTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(Placeholder.NAME)
        }
    }
}

/**
 * [load]: what the check of [dataSource] gave; if it is not usable, a [SetupScreen] without a button says why.
 * [canvasPointerIcon]: shown over the canvas (desktop passes a blank one). [settings]: read at the start, kept up to date.
 * Q-EXIT-01: Restart boots a new [GameSession] with [newOptions]; [onClose] null hides Close.
 * [music] belongs to the app from here on, for all its games: it is closed when the app leaves the composition.
 * [musicMaker]: for the button in Settings that makes the music when it is missing. The work ends with the app.
 * [onToggleFullScreen]: null where there is no window; then nothing offers it. [about]: null hides its button.
 */
@Composable
fun CenturionApp(
    dataSource: DataSource,
    dataLocationLabel: String,
    load: LoadResult,
    options: BootOptions = BootOptions(biosTicks = 0),
    canvasPointerIcon: PointerIcon = PointerIcon.Default,
    newOptions: () -> BootOptions = { options },
    onClose: (() -> Unit)? = null,
    saves: SaveStorage? = null,
    music: MusicPlayer = remember { MusicPlayer.silent() },
    musicMaker: MusicMaker? = null,
    settings: SettingsStore = remember { MemorySettingsStore() },
    onToggleFullScreen: (() -> Unit)? = null,
    about: AboutInfo? = null,
) {
    val saveStorage = remember(saves) { saves ?: platformSaveStorage() }
    // Not the panel's: closing Settings must not stop the work.
    val scope = rememberCoroutineScope()
    val state = remember(dataSource, dataLocationLabel, load, saveStorage, music, musicMaker, settings) {
        ShellState(dataSource, dataLocationLabel, load, settings, saves = saveStorage, music = music, maker = musicMaker, scope = scope)
    }
    DisposableEffect(music) { onDispose { music.close() } }
    val focused = LocalWindowInfo.current.isWindowFocused
    var generation by remember { mutableStateOf(0) }
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            when (load) {
                is LoadResult.Invalid -> SetupScreen(SetupReason.Unusable(dataLocationLabel, load.missing, load.wrong))
                is LoadResult.Ready -> {
                    val session = remember(load, options, generation, saveStorage, music) {
                        try {
                            Result.success(
                                GameSession(
                                    load,
                                    if (generation == 0) options else newOptions(),
                                    saves = saveStorage,
                                    music = music,
                                    // The effects in Shell report these only after the game has started.
                                    startPaused = state.pauses(focused),
                                ),
                            )
                        } catch (e: ArchiveFormatException) {
                            Result.failure(e)
                        }
                    }
                    session.fold(
                        onSuccess = { Shell(state, it, canvasPointerIcon, onRestart = { generation++ }, onClose, onToggleFullScreen, about) },
                        onFailure = { ErrorText("Could not load game data: ${it.message}") },
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorText(message: String) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Text(message, color = Color.White, modifier = Modifier.padding(24.dp))
    }
}

@Composable
internal fun Shell(
    state: ShellState,
    session: GameSession,
    pointerIcon: PointerIcon,
    onRestart: () -> Unit,
    onClose: (() -> Unit)?,
    onToggleFullScreen: (() -> Unit)? = null,
    about: AboutInfo? = null,
) {
    val machine = session.machine
    val focused = LocalWindowInfo.current.isWindowFocused
    val shellKeys = remember(session) { KeyRepeatFilter() }
    LaunchedEffect(session, focused) {
        session.setPaused(GameSession.Pause.FocusLost, !focused)
        if (!focused) shellKeys.clear()
    }
    LaunchedEffect(session, state.helpOpen, state.debugOpen, state.settingsOpen) { session.syncOverlays(state) }
    LaunchedEffect(session) { while (true) withFrameNanos { session.onFrame(it / 1_000_000) } }

    val frame = session.frameVersion
    val context = machine.context
    // The game switches its sound on only after the question; before that Ctrl+S is not to blame.
    val soundOn = machine.soundOn || context == InputContext.CopyProtection
    val showTextEntry = textEntryVisible(context, state.touchControls)
    var textFocused by remember(session) { mutableStateOf(false) }
    val textFocus = remember { FocusRequester() }

    val focus = remember { FocusRequester() }
    // Also on launch: with touch controls on, the first context already shows the field.
    LaunchedEffect(session, showTextEntry) {
        if (!showTextEntry) textFocused = false
        focus.requestFocus()
    }
    val pointer = remember(session) { CanvasPointer() }
    // Paused sessions release held buttons; releases missed meanwhile must not swallow the next press.
    // Pausing disables the field, which drops focus entirely: hand it back to the shell so Pause/F-keys still work.
    LaunchedEffect(session, session.paused) {
        if (session.paused) {
            pointer.clear()
            textFocused = false
            focus.requestFocus()
        }
    }
    // A control in Settings may hold the focus when the panel closes or is laid out anew: the keys come back here.
    LaunchedEffect(session, state.settingsOpen, state.touchControls, state.aboutOpen) {
        if (!state.aboutOpen) focus.requestFocus()
    }
    // Entering a direct-drag context drops any pending map long-press so it cannot fire into LandBattle.
    LaunchedEffect(session, context) {
        if (touchUsesDirectDrag(context)) pointer.touch.clear()
    }

    // Its button leaves with the focus on it: the keys come back here.
    fun makeMusic() {
        state.makeMusic()
        focus.requestFocus()
    }

    fun onKey(e: KeyEvent): Boolean {
        val pressed = when (e.type) {
            KeyEventType.KeyDown -> true
            KeyEventType.KeyUp -> false
            else -> return false
        }
        val firstPress = shellKeys.firstPress(e.key, pressed)
        if (pressed && shellKeys.isTaken(e.key)) return true
        if (textFocused && isTextEditKey(e.key, e.utf16CodePoint, e.isCtrlPressed, e.isAltPressed)) return false
        if (state.aboutOpen && e.key == Key.Escape) {
            if (pressed) state.closeAbout()
            return true
        }
        when (val r = HostKeys.map(e.key, e.utf16CodePoint, pressed, e.isShiftPressed, e.isCtrlPressed, e.isAltPressed, e.isMetaPressed)) {
            null -> return false
            is HostInput.Game -> {
                session.hostKey(r.key)
                // The game is paused and drops them: Tab, arrows and the rest work the panel.
                if (state.settingsOpen) return false
            }
            is HostInput.Shell -> {
                if (r.action == ShellAction.FullScreen) {
                    if (onToggleFullScreen == null) return false // the browser's own F11
                    shellKeys.take(e.key)
                }
                // Out of sight behind About.
                if (state.aboutOpen && (r.action == ShellAction.Help || r.action == ShellAction.Debug)) return true
                if (firstPress) when (r.action) {
                    ShellAction.Help -> state.toggleHelp()
                    ShellAction.Settings -> state.toggleSettings()
                    ShellAction.Debug -> state.toggleDebug()
                    ShellAction.Pause -> session.togglePaused(GameSession.Pause.UserPaused)
                    ShellAction.FullScreen -> onToggleFullScreen?.invoke()
                }
            }
        }
        return true
    }

    val settingsPanel: @Composable () -> Unit = {
        if (state.settingsOpen && !state.aboutOpen) {
            SettingsPanel(
                state, ::makeMusic, offerDebug = debugInSettings(context), soundOn = soundOn,
                onToggleFullScreen = onToggleFullScreen, onAbout = state::openAbout.takeIf { about != null },
            )
        }
    }

    val palette = remember(session, frame) { machine.display.dac.toPalette() }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent(::onKey),
    ) {
        GameCanvas(
            machine.display.screen,
            palette,
            Modifier.fillMaxSize().pointerHoverIcon(pointerIcon).gamePointer(session, pointer),
            frameVersion = frame,
        )
        ShellChrome(
            context = context,
            touchControls = state.touchControls,
            showTextEntry = showTextEntry,
            touchPress = pointer.touch,
            actionStarted = session.actionStarted,
            post = session::post,
            onTypeAnswer = { textFocus.requestFocus() },
            onToggleHelp = state::toggleHelp,
            onToggleDebug = state::toggleDebug,
            onToggleSettings = state::toggleSettings,
            panels = {
                if (GameSession.Pause.UserPaused in session.pauses) Panel("Paused", "Press Pause to continue.")
                // Above the help and the debug panel: by touch, only its button opens and closes Debug.
                if (debugInSettings(context)) settingsPanel()
                if (state.helpOpen) KeyboardHelpOverlay(context, helpBindings(context, window = onToggleFullScreen != null))
                if (state.debugOpen) {
                    Panel(
                        "Debug",
                        "tick $frame\ncontext $context" + if (machine.debugModified) "\ndebug-modified" else "",
                    )
                }
                if (!debugInSettings(context)) settingsPanel()
            },
            textEntry = { TextEntryOverlay(session, frame, textFocus, onFocused = { textFocused = it }) },
        )
        session.outcome?.let { GameOverOverlay(it, onRestart, onClose, Modifier.align(Alignment.Center)) }
        if (about != null && state.aboutOpen) AboutPanel(about, state::closeAbout, Modifier.align(Alignment.Center))
    }
}

@Composable
internal fun BoxScope.ShellChrome(
    context: InputContext,
    touchControls: Boolean,
    showTextEntry: Boolean,
    touchPress: TouchPress,
    actionStarted: Boolean,
    post: (GameAction) -> Unit,
    onTypeAnswer: () -> Unit,
    onToggleHelp: () -> Unit,
    onToggleDebug: () -> Unit,
    onToggleSettings: () -> Unit,
    panels: @Composable () -> Unit = {},
    textEntry: @Composable () -> Unit = {},
) {
    val shellButtons = buildList {
        add("Help" to onToggleHelp)
        if (!debugInSettings(context)) add("Debug" to onToggleDebug)
        add("Settings" to onToggleSettings)
    }
    val shellBar: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((label, onClick) in shellButtons) Button(onClick) { Text(label, maxLines = 1, softWrap = false) }
        }
    }
    if (!showTextEntry && !touchControls) {
        Column(
            Modifier.align(Alignment.BottomEnd).padding(8.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                panels()
            }
            shellBar()
        }
    } else {
        // The shell's buttons stay at BottomEnd, in a row, or in the right bar where it has room for them too. Touch
        // controls (+ text entry) sit directly above them, centred (the arena's on the left until the bout) or in the
        // bars beside the picture, while open panels sit at BottomEnd above the same buttons and draw on top of the
        // touch controls.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val windowWidth = maxWidth
            val windowHeight = maxHeight
            val withShell = if (touchControls) {
                sideColumns(
                    context, actionStarted, windowWidth, windowHeight, room = windowHeight - COLUMN_GAP * 2, below = shellButtons.map { it.first },
                )
            } else {
                null
            }
            Column(Modifier.align(Alignment.BottomEnd).fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.End) {
                // Its maxHeight is what the shell's buttons leave.
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    val columns = withShell
                        ?: if (touchControls) sideColumns(context, actionStarted, windowWidth, windowHeight, maxHeight) else null
                    // A safeguard: the buttons move when the shell's come or go below, and a held one must let go.
                    if (columns != null) key(withShell != null) {
                        TouchColumn(
                            columns.left, columns, context, post, onTypeAnswer, touchPress, Modifier.align(Alignment.BottomStart),
                        )
                        TouchColumn(
                            columns.right, columns, context, post, onTypeAnswer, touchPress, Modifier.align(Alignment.BottomEnd),
                        )
                    }
                    // Centred, the arena's Cancel would cover the training menu, where a tap on it loses the man (Q-ARENA-01).
                    val rowsAt = if (context == InputContext.Arena && !actionStarted) Alignment.BottomStart else Alignment.BottomCenter
                    Column(
                        Modifier.align(rowsAt).padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (showTextEntry) textEntry()
                        if (columns == null) {
                            TouchControls(context, touchControls, post, onTypeAnswer = onTypeAnswer, touchPress, actionStarted)
                        }
                    }
                    Column(
                        Modifier.align(Alignment.BottomEnd).padding(horizontal = 8.dp).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        panels()
                    }
                }
                if (withShell != null) ShellColumn(shellButtons, withShell) else Box(Modifier.padding(8.dp)) { shellBar() }
            }
        }
    }
}

/** Feeds [pointer] and passes on what it makes of the canvas's pointer events. */
internal fun Modifier.gamePointer(session: GameSession, pointer: CanvasPointer): Modifier =
    pointerInput(session, pointer) {
        var lastUptime = 0L
        var holdsSpent = session.holdsSpent
        awaitPointerEventScope {
            while (true) {
                val due = pointer.touch.dueAt
                val e = if (due == null) {
                    awaitPointerEvent()
                } else {
                    withTimeoutOrNull((due - lastUptime).coerceAtLeast(1)) { awaitPointerEvent() }
                }
                // Read for every event: they change on the game's tick and are no Compose state.
                val relative = session.relativePointer
                val live = session.live
                val context = session.machine.context
                if (session.holdsSpent != holdsSpent) {
                    // Before the event is looked at: a new press counts.
                    holdsSpent = session.holdsSpent
                    pointer.touch.clear()
                }
                if (e == null) {
                    // Held without events until the long-press deadline.
                    lastUptime = due!!
                    pointer.timeout(relative, context, due, live).forEach(session::hostPointer)
                    continue
                }
                val c = e.changes.firstOrNull() ?: continue
                lastUptime = c.uptimeMillis
                val event = CanvasEvent(
                    kind = when (e.type) {
                        PointerEventType.Press -> CanvasEvent.Kind.Press
                        PointerEventType.Enter -> CanvasEvent.Kind.Enter
                        PointerEventType.Exit -> CanvasEvent.Kind.Exit
                        else -> CanvasEvent.Kind.Other
                    },
                    mouse = c.type == PointerType.Mouse,
                    buttons = (if (e.buttons.isPrimaryPressed) 1 else 0) or (if (e.buttons.isSecondaryPressed) 2 else 0),
                    uptime = c.uptimeMillis,
                    width = size.width.toFloat(),
                    height = size.height.toFloat(),
                    pointers = e.changes.map {
                        CanvasEvent.Pointer(it.id.value, it.position.x, it.position.y, it.pressed, it.previousPressed)
                    },
                )
                pointer.update(relative, context, event, live).forEach(session::hostPointer)
            }
        }
    }

@Composable
internal fun SettingsPanel(
    state: ShellState, onMakeMusic: () -> Unit = state::makeMusic, offerDebug: Boolean = false, soundOn: Boolean = true,
    onToggleFullScreen: (() -> Unit)? = null, onAbout: (() -> Unit)? = null,
) {
    val hasShipped = remember(state) { state.hasShippedSaves() }
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Settings", style = MaterialTheme.typography.titleMedium)
            Text("Game data: ${state.dataLocationLabel}")
            state.settingsProblem?.let { Text(it) }
            // Debug wraps to a line of its own where the text is too large.
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(state.touchControls, { state.toggleTouchControls() })
                Text("Touch controls")
                if (offerDebug) {
                    Button(state::debugFromSettings) {
                        Text(if (state.debugOpen) "Close debug" else "Debug", maxLines = 1, softWrap = false)
                    }
                }
            }
            if (hasShipped) {
                Button({ state.importShipped() }) { Text("Import shipped saves") }
            }
            state.importStatus?.let { Text(it) }
            MusicSettings(state, onMakeMusic, soundOn)
            // Last: on a phone the volume must show without scrolling.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                onToggleFullScreen?.let { Button(it) { Text("Full screen", maxLines = 1, softWrap = false) } }
                onAbout?.let { Button(it) { Text("About", maxLines = 1, softWrap = false) } }
            }
        }
    }
}

/** The slider stays while the music is off: at 0 it is the way back, and after Ctrl+S it sets the volume for later. */
@Composable
private fun MusicSettings(state: ShellState, onMakeMusic: () -> Unit, soundOn: Boolean) {
    val volume = state.musicVolume
    Text(musicLine(state.musicStatus, soundOn, volume, state.musicWork, state.canMakeMusic))
    if (state.offersMusic) {
        Button(onMakeMusic) { Text(if (state.musicStatus == MusicStatus.Unusable) "Make the music again" else "Make the music") }
    }
    if (state.musicStatus == MusicStatus.Ready) {
        Slider(
            value = volume.toFloat(),
            onValueChange = { state.changeMusicVolume(it.roundToInt()) },
            modifier = Modifier.semantics {
                contentDescription = "Music volume"
                stateDescription = "$volume%"
            },
            valueRange = 0f..100f,
            steps = 9, // between the ends: every 10
        )
    }
}

@Composable
internal fun Panel(title: String, body: String) {
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body)
        }
    }
}

package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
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
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.Placeholder
import pl.pelotasplus.centurion.archive.ArchiveFormatException
import pl.pelotasplus.centurion.data.DataSource
import pl.pelotasplus.centurion.data.LoadResult
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.machine.BootOptions

/** Placeholder for targets without a data source yet (web, Android). */
@Composable
fun App() {
    MaterialTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(Placeholder.NAME)
        }
    }
}

/** [canvasPointerIcon]: shown over the canvas (desktop passes a blank one). [touchControls]: initial setting. */
@Composable
fun CenturionApp(
    dataSource: DataSource,
    dataLocationLabel: String,
    options: BootOptions = BootOptions(biosTicks = 0),
    canvasPointerIcon: PointerIcon = PointerIcon.Default,
    touchControls: Boolean = false,
) {
    val state = remember(dataSource, dataLocationLabel) { ShellState(dataSource, dataLocationLabel, touchControls) }
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            when (val load = state.load) {
                is LoadResult.Invalid -> SetupScreen(load, dataLocationLabel)
                is LoadResult.Ready -> {
                    val session = remember(load, options) {
                        try {
                            Result.success(GameSession(load, options))
                        } catch (e: ArchiveFormatException) {
                            Result.failure(e)
                        }
                    }
                    session.fold(
                        onSuccess = { Shell(state, it, canvasPointerIcon) },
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
private fun Shell(state: ShellState, session: GameSession, pointerIcon: PointerIcon) {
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
    val showTextEntry = textEntryVisible(context, state.touchControls)
    var textFocused by remember(session) { mutableStateOf(false) }
    val textFocus = remember { FocusRequester() }

    val focus = remember { FocusRequester() }
    // Also on launch: with touch controls on, the first context already shows the field.
    LaunchedEffect(session, showTextEntry) {
        if (!showTextEntry) textFocused = false
        focus.requestFocus()
    }
    val buttons = remember(session) { PointerButtons() }
    // Paused sessions release held buttons; releases missed meanwhile must not swallow the next press.
    // Pausing disables the field, which drops focus entirely: hand it back to the shell so Pause/F-keys still work.
    LaunchedEffect(session, session.paused) {
        if (session.paused) {
            buttons.clear()
            textFocused = false
            focus.requestFocus()
        }
    }

    fun onKey(e: KeyEvent): Boolean {
        val pressed = when (e.type) {
            KeyEventType.KeyDown -> true
            KeyEventType.KeyUp -> false
            else -> return false
        }
        if (textFocused && isTextEditKey(e.key, e.utf16CodePoint, e.isCtrlPressed, e.isAltPressed)) return false
        val firstPress = shellKeys.firstPress(e.key, pressed)
        when (val r = HostKeys.map(e.key, e.utf16CodePoint, pressed, e.isShiftPressed, e.isCtrlPressed, e.isAltPressed)) {
            null -> return false
            is HostInput.Game -> session.hostKey(r.key)
            is HostInput.Shell -> if (firstPress) when (r.action) {
                ShellAction.Help -> state.toggleHelp()
                ShellAction.Settings -> state.toggleSettings()
                ShellAction.Debug -> state.toggleDebug()
                ShellAction.Pause -> session.togglePaused(GameSession.Pause.UserPaused)
            }
        }
        return true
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
            Modifier.fillMaxSize().pointerHoverIcon(pointerIcon).gamePointer(session, buttons),
            frameVersion = frame,
        )
        Column(
            Modifier.align(Alignment.TopEnd).padding(8.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(state::toggleHelp) { Text("Help") }
                Button(state::toggleDebug) { Text("Debug") }
                Button(state::toggleSettings) { Text("Settings") }
            }
            if (GameSession.Pause.UserPaused in session.pauses) Panel("Paused", "Press Pause to continue.")
            if (state.helpOpen) KeyboardHelpOverlay(context)
            if (state.debugOpen) Panel("Debug", "tick $frame\ncontext $context")
            if (state.settingsOpen) SettingsPanel(state)
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (context == InputContext.StrategicMapStub) Panel("Strategic map: Plan 3", "Boot complete.")
            if (showTextEntry) TextEntryOverlay(session, frame, textFocus, onFocused = { textFocused = it })
            TouchControls(context, state.touchControls, session::post, onTypeAnswer = { textFocus.requestFocus() })
        }
    }
}

/** Canvas pointer -> game pixels and buttons; a touch counts as the left button. */
private fun Modifier.gamePointer(session: GameSession, buttons: PointerButtons): Modifier = pointerInput(session, buttons) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent()
            val c = e.changes.firstOrNull() ?: continue
            val at = CanvasMapping.toGame(c.position.x, c.position.y, size.width.toFloat(), size.height.toFloat())
            at?.let { (x, y) -> session.hostPointer(GameAction.PointerMove(x, y)) }
            val now = if (c.type == PointerType.Mouse) {
                (if (e.buttons.isPrimaryPressed) 1 else 0) or (if (e.buttons.isSecondaryPressed) 2 else 0)
            } else {
                if (c.pressed) 1 else 0
            }
            buttons.update(now, inside = at != null).forEach(session::hostPointer)
        }
    }
}

@Composable
private fun SettingsPanel(state: ShellState) {
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Settings", style = MaterialTheme.typography.titleMedium)
            Text("Game data: ${state.dataLocationLabel}")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(state.touchControls, { state.toggleTouchControls() })
                Text("Touch controls")
            }
        }
    }
}

@Composable
private fun Panel(title: String, body: String) {
    Surface(Modifier.widthIn(max = 320.dp), tonalElevation = 4.dp, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body)
        }
    }
}

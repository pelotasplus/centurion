package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext

fun textEntryVisible(context: InputContext, touch: Boolean): Boolean =
    touch && (context == InputContext.CopyProtection || context == InputContext.SaveDescription)

/** Paused sessions drop posts, so the field would drift. */
fun textEntryEnabled(session: GameSession): Boolean = !session.paused

/** Field edit -> backspaces down to the common prefix, then the new characters. */
fun textEntryActions(old: String, new: String): List<GameAction> {
    val common = old.commonPrefixWith(new).length
    return List(old.length - common) { GameAction.Backspace } + new.drop(common).map { GameAction.Char(it.code) }
}

/** readLine's maxChars on the copy-protection question (QuestionScreen). */
const val MAX_FIELD_CHARS = 20

/** readLine's maxChars on save description entry (`017f:78B4` = `0x30`). */
const val MAX_SAVE_DESC_CHARS = 48

fun maxFieldChars(context: InputContext): Int =
    if (context == InputContext.SaveDescription) MAX_SAVE_DESC_CHARS else MAX_FIELD_CHARS

fun textEntryLabel(context: InputContext): String =
    if (context == InputContext.SaveDescription) "Save description" else "Answer"

/** Only what the game can take: printable ASCII (others are dropped by ActionInjector and would desync) and a bounded paste. */
fun sanitizeFieldEdit(v: TextFieldValue, maxChars: Int = MAX_FIELD_CHARS): TextFieldValue {
    val clean = v.text.filter { it.code in 0x20..0x7E }.take(maxChars)
    return if (clean == v.text) v else TextFieldValue(clean, TextRange(clean.length))
}

/** The game's line is the truth: once queued input has drained, snap to it (caret at end); never mid-IME-composition. */
fun reconcileField(field: TextFieldValue, game: String?, idle: Boolean): TextFieldValue =
    if (!idle || game == null || field.composition != null || field.text == game) field
    else TextFieldValue(game, TextRange(game.length))

/** Keys a focused field consumes; the rest (Esc, Enter, arrows, Ctrl/Alt chords, shell keys) still reach the game/shell. */
fun isTextEditKey(key: Key, codePoint: Int, ctrl: Boolean, alt: Boolean): Boolean {
    if (ctrl || alt) return false
    if (key == Key.Backspace) return true
    return when (val r = HostKeys.map(key, codePoint, pressed = true)) {
        is HostInput.Game -> r.key.ascii in 0x20..0x7E
        else -> false
    }
}

/**
 * Mirrors edits into the game as [GameAction]s and follows the game's `readLine` buffer ([lineInput]) after
 * every [frame]. The canvas still shows the original field. Does not pause.
 */
@Composable
fun TextEntryOverlay(
    session: GameSession,
    frame: Long,
    focusRequester: FocusRequester,
    onFocused: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val m = session.machine
    val maxChars = m.lineMaxChars.takeIf { it > 0 } ?: maxFieldChars(m.context)
    var field by remember(session) { mutableStateOf(reconcileField(TextFieldValue(), m.lineInput, idle = true)) }
    LaunchedEffect(frame) { field = reconcileField(field, m.lineInput, m.inputIdle) }
    TextField(
        value = field,
        onValueChange = { raw ->
            val v = sanitizeFieldEdit(raw, maxChars)
            textEntryActions(field.text, v.text).forEach(session::post)
            field = v
        },
        modifier = modifier.widthIn(max = 280.dp).focusRequester(focusRequester).onFocusChanged { onFocused(it.isFocused) },
        enabled = textEntryEnabled(session),
        singleLine = true,
        label = { Text(textEntryLabel(m.context)) },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { session.post(GameAction.Confirm) }),
    )
}

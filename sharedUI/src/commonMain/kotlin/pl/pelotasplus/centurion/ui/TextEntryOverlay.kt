package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext

/** `readLine(..., maxChars = 20, ...)` in QuestionScreen; the 120 px cap is not mirrored. */
private const val MAX_CHARS = 20

fun textEntryVisible(context: InputContext, touch: Boolean): Boolean = touch && context == InputContext.CopyProtection

/** Field edit -> backspaces down to the common prefix, then the new characters. */
fun textEntryActions(old: String, new: String): List<GameAction> {
    val common = old.commonPrefixWith(new).length
    return List(old.length - common) { GameAction.Backspace } + new.drop(common).map { GameAction.Char(it.code) }
}

/** Keys a focused field consumes; the rest (Esc, Enter, arrows, Ctrl/Alt chords, shell keys) still reach the game/shell. */
fun isTextEditKey(key: Key, ctrl: Boolean, alt: Boolean): Boolean {
    if (ctrl || alt) return false
    if (key == Key.Backspace) return true
    return when (val r = HostKeys.map(key, 0, pressed = true)) {
        is HostInput.Game -> r.key.ascii in 0x20..0x7E
        else -> false
    }
}

/** Mirrors typing into the game as [GameAction]s; the canvas still shows the original field. Does not pause. */
@Composable
fun TextEntryOverlay(
    post: (GameAction) -> Unit,
    focusRequester: FocusRequester,
    onFocused: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var text by remember { mutableStateOf("") }
    TextField(
        value = text,
        onValueChange = { v ->
            val n = v.filter { it.code in 0x20..0x7E }.take(MAX_CHARS)
            textEntryActions(text, n).forEach(post)
            text = n
        },
        modifier = modifier.widthIn(max = 280.dp).focusRequester(focusRequester).onFocusChanged { onFocused(it.isFocused) },
        singleLine = true,
        label = { Text("Answer") },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { post(GameAction.Confirm) }),
    )
}

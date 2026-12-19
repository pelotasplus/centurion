package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext

const val SKIP = "Skip"
const val TYPE_ANSWER = "Type answer"
const val OK = "OK"

/** Touch buttons for [context]; none unless the touch-controls setting is on. */
fun overlayActions(context: InputContext, touch: Boolean): List<String> = if (!touch) emptyList() else when (context) {
    InputContext.Attract -> listOf(SKIP)
    InputContext.CopyProtection -> listOf(TYPE_ANSWER, OK)
    InputContext.StrategicMapStub -> emptyList()
}

/** [onTypeAnswer] focuses the text field (shows the soft keyboard). */
@Composable
fun TouchControls(
    context: InputContext,
    touch: Boolean,
    post: (GameAction) -> Unit,
    onTypeAnswer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions = overlayActions(context, touch)
    if (actions.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { a ->
            Button({
                when (a) {
                    SKIP -> post(GameAction.Skip)
                    TYPE_ANSWER -> onTypeAnswer()
                    OK -> post(GameAction.Confirm)
                }
            }) { Text(a) }
        }
    }
}

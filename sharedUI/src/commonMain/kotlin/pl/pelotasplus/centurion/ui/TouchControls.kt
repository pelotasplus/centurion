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
import pl.pelotasplus.centurion.input.ScanCodes

const val SKIP = "Skip"
const val TYPE_ANSWER = "Type answer"
const val TYPE_DESCRIPTION = "Type description"
const val OK = "OK"
const val CANCEL = "Cancel"
const val RIGHT_CLICK = "Right click"
const val MENU = "Menu"
const val COMMAND = "Command"
const val ORDERS = "Orders"
const val MELEE = "Melee"
const val RETREAT = "Retreat"
const val DONE = "Done"

/** Touch buttons for [context]; none unless the touch-controls setting is on. */
fun overlayActions(context: InputContext, touch: Boolean): List<String> = if (!touch) emptyList() else when (context) {
    InputContext.Attract -> listOf(SKIP)
    InputContext.CopyProtection -> listOf(TYPE_ANSWER, OK)
    InputContext.StrategicMap -> listOf(RIGHT_CLICK, MENU)
    InputContext.SaveDescription -> listOf(TYPE_DESCRIPTION, OK, CANCEL)
    InputContext.LandBattle -> listOf(COMMAND, ORDERS, MELEE, RETREAT, DONE)
    InputContext.SeaDuel -> emptyList()
}

/** Semantic [GameAction] emitted by a LandBattle touch button, or null for non-battle buttons. */
internal fun landBattleTouchAction(action: String): GameAction? = when (action) {
    COMMAND -> GameAction.Char(' '.code)
    ORDERS -> GameAction.Hotkey('S')
    MELEE -> GameAction.Hotkey('M')
    RETREAT -> GameAction.Hotkey('R')
    DONE -> GameAction.Hotkey('D')
    else -> null
}

/** [onTypeAnswer] focuses the text field (shows the soft keyboard); "Right click" arms [touchPress]'s next tap. */
@Composable
fun TouchControls(
    context: InputContext,
    touch: Boolean,
    post: (GameAction) -> Unit,
    onTypeAnswer: () -> Unit,
    touchPress: TouchPress,
    modifier: Modifier = Modifier,
) {
    val actions = overlayActions(context, touch)
    if (actions.isEmpty()) return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        actions.forEach { a ->
            Button({
                when (a) {
                    SKIP -> post(GameAction.Skip)
                    TYPE_ANSWER, TYPE_DESCRIPTION -> onTypeAnswer()
                    OK -> post(GameAction.Confirm)
                    CANCEL -> post(GameAction.Cancel)
                    RIGHT_CLICK -> touchPress.rightNext = !touchPress.rightNext
                    MENU -> {
                        post(GameAction.Key(ScanCodes.ESC, 0x1B, pressed = true))
                        post(GameAction.Key(ScanCodes.ESC, 0x1B, pressed = false))
                    }
                    else -> landBattleTouchAction(a)?.let(post)
                }
            }) { Text(if (a == RIGHT_CLICK && touchPress.rightNext) "$a (next tap)" else a) }
        }
    }
}

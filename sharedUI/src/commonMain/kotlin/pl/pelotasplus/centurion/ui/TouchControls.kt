package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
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
const val OAR_UP = "Oar +"
const val OAR_DOWN = "Oar -"
const val TURN_LEFT = "Left"
const val TURN_RIGHT = "Right"
const val FIRE_POT = "Fire"
const val GRAPPLE = "Grapple"

/** Touch buttons for [context]; none unless the touch-controls setting is on. */
fun overlayActions(context: InputContext, touch: Boolean): List<String> = if (!touch) emptyList() else when (context) {
    InputContext.Attract -> listOf(SKIP)
    InputContext.CopyProtection -> listOf(TYPE_ANSWER, OK)
    InputContext.StrategicMap -> listOf(RIGHT_CLICK, MENU)
    InputContext.SaveDescription -> listOf(TYPE_DESCRIPTION, OK, CANCEL)
    InputContext.LandBattle -> listOf(COMMAND, ORDERS, MELEE, RETREAT, DONE)
    InputContext.SeaDuel -> listOf(OAR_UP, OAR_DOWN, TURN_LEFT, TURN_RIGHT, FIRE_POT, GRAPPLE, RETREAT)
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

/** `DS:00A2` direction bitmask for a holdable SeaDuel steering/oar button, or null for tap buttons. */
internal fun seaDuelDirectionBits(action: String): Int? = when (action) {
    OAR_UP -> 8
    OAR_DOWN -> 4
    TURN_LEFT -> 2
    TURN_RIGHT -> 1
    else -> null
}

/** Semantic [GameAction] emitted by a tap SeaDuel touch button (`'r'` lowercase per Q-NAVAL-08), or null. */
internal fun seaDuelTapAction(action: String): GameAction? = when (action) {
    FIRE_POT -> GameAction.Char(' '.code)
    GRAPPLE -> GameAction.Confirm
    RETREAT -> GameAction.Char('r'.code)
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
            val dirBits = if (context == InputContext.SeaDuel) seaDuelDirectionBits(a) else null
            if (dirBits != null) {
                HoldableDirectionButton(a, dirBits, post)
            } else {
                Button({
                    if (context == InputContext.SeaDuel) {
                        seaDuelTapAction(a)?.let(post)
                    } else {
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
                    }
                }) { Text(if (a == RIGHT_CLICK && touchPress.rightNext) "$a (next tap)" else a) }
            }
        }
    }
}

/**
 * Holdable button styled like a Material3 [Button], using [pointerInput] directly (no competing `clickable`)
 * so down/up edges drive [GameAction.Direction] cleanly. Pause and context-exit release live in [GameSession].
 */
@Composable
private fun HoldableDirectionButton(
    label: String,
    bits: Int,
    post: (GameAction) -> Unit,
) {
    val currentPost by rememberUpdatedState(post)
    DisposableEffect(bits) {
        onDispose { currentPost(GameAction.Direction(bits, pressed = false)) }
    }
    Surface(
        shape = ButtonDefaults.shape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.pointerInput(bits) {
            awaitEachGesture {
                awaitFirstDown()
                currentPost(GameAction.Direction(bits, pressed = true))
                try {
                    waitForUpOrCancellation()
                } finally {
                    currentPost(GameAction.Direction(bits, pressed = false))
                }
            }
        },
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge) {
            Box(
                Modifier
                    .defaultMinSize(minWidth = ButtonDefaults.MinWidth, minHeight = ButtonDefaults.MinHeight)
                    .padding(ButtonDefaults.ContentPadding),
                contentAlignment = Alignment.Center,
            ) {
                Text(label)
            }
        }
    }
}

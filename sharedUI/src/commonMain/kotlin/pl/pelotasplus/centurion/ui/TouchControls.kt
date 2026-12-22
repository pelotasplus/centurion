package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
const val BRAKE = "Brake"
const val WHIP = "Whip"
const val LASH_LEFT = "Lash L"
const val LASH_RIGHT = "Lash R"

/** Touch buttons for [context]; none unless the touch-controls setting is on. [actionStarted]: [GameSession.actionStarted]. */
fun overlayActions(context: InputContext, touch: Boolean, actionStarted: Boolean = false): List<String> = if (!touch) emptyList() else when (context) {
    InputContext.Attract -> listOf(SKIP)
    InputContext.CopyProtection -> listOf(TYPE_ANSWER, OK)
    InputContext.StrategicMap -> listOf(RIGHT_CLICK, MENU)
    InputContext.SaveDescription -> listOf(TYPE_DESCRIPTION, OK, CANCEL)
    InputContext.LandBattle -> listOf(COMMAND, ORDERS, MELEE, RETREAT, DONE)
    InputContext.SeaDuel -> listOf(OAR_UP, OAR_DOWN, TURN_LEFT, TURN_RIGHT, FIRE_POT, GRAPPLE, RETREAT)
    // Before the track the steering buttons would cover the menus in landscape. After it they do nothing, but stay in
    // place: the next tap, still meant for the track, would otherwise close the result box or cut the medics.
    InputContext.ChariotRace ->
        if (actionStarted) listOf(TURN_LEFT, TURN_RIGHT, BRAKE, WHIP, LASH_LEFT, LASH_RIGHT, CANCEL) else listOf(CANCEL)
    InputContext.Arena -> listOf(CANCEL)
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

/** `DS:00A2` bits for a holdable ChariotRace button (`ov4:CFF6..D04F`), or null for [CANCEL]. */
internal fun chariotRaceDirectionBits(action: String): Int? = when (action) {
    TURN_LEFT -> 2
    TURN_RIGHT -> 1
    BRAKE -> 4
    WHIP -> 8
    LASH_LEFT -> 8 or 2
    LASH_RIGHT -> 8 or 1
    else -> null
}

/** Semantic [GameAction] emitted by a tap SeaDuel touch button (`'r'` lowercase per Q-NAVAL-08), or null. */
internal fun seaDuelTapAction(action: String): GameAction? = when (action) {
    FIRE_POT -> GameAction.Char(' '.code)
    GRAPPLE -> GameAction.Confirm
    RETREAT -> GameAction.Char('r'.code)
    else -> null
}

private val TOUCH_BUTTON_PADDING = PaddingValues(horizontal = 14.dp, vertical = 8.dp)

/** [onTypeAnswer] focuses the text field (shows the soft keyboard); "Right click" arms [touchPress]'s next tap. */
@Composable
fun TouchControls(
    context: InputContext,
    touch: Boolean,
    post: (GameAction) -> Unit,
    onTypeAnswer: () -> Unit,
    touchPress: TouchPress,
    actionStarted: Boolean,
    modifier: Modifier = Modifier,
) {
    val actions = overlayActions(context, touch, actionStarted)
    if (actions.isEmpty()) return
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { a ->
            val dirBits = when (context) {
                InputContext.SeaDuel -> seaDuelDirectionBits(a)
                InputContext.ChariotRace -> chariotRaceDirectionBits(a)
                else -> null
            }
            if (dirBits != null) {
                HoldableDirectionButton(a, dirBits, post)
            } else {
                Button(
                    onClick = {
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
                    },
                    contentPadding = TOUCH_BUTTON_PADDING,
                ) {
                    Text(
                        if (a == RIGHT_CLICK && touchPress.rightNext) "$a (next tap)" else a,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * Holdable button styled like a Material3 [Button], using [pointerInput] directly (no competing `clickable`)
 * so down/up edges drive [GameAction.Direction] cleanly. Enforces a >= 48 dp touch target and shows a visible
 * pressed state while held. Pause and context-exit release live in [GameSession].
 */
@Composable
private fun HoldableDirectionButton(
    label: String,
    bits: Int,
    post: (GameAction) -> Unit,
) {
    val currentPost by rememberUpdatedState(post)
    var pressed by remember(bits) { mutableStateOf(false) }
    DisposableEffect(bits) {
        onDispose {
            pressed = false
            currentPost(GameAction.Direction(bits, pressed = false))
        }
    }
    val containerColor =
        if (pressed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.primary
    val contentColor =
        if (pressed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onPrimary
    val border = if (pressed) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .pointerInput(bits) {
                awaitEachGesture {
                    awaitFirstDown()
                    pressed = true
                    currentPost(GameAction.Direction(bits, pressed = true))
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                        currentPost(GameAction.Direction(bits, pressed = false))
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = ButtonDefaults.shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
        ) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                Box(
                    Modifier
                        .defaultMinSize(minWidth = ButtonDefaults.MinWidth, minHeight = ButtonDefaults.MinHeight)
                        .padding(TOUCH_BUTTON_PADDING),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

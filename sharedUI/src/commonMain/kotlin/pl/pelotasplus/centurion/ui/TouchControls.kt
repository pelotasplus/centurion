package pl.pelotasplus.centurion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.pelotasplus.centurion.input.GameAction
import pl.pelotasplus.centurion.input.InputContext
import pl.pelotasplus.centurion.input.ScanCodes
import pl.pelotasplus.centurion.input.rules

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
const val ADVANCE = "Advance"
const val BACK = "Back"
const val LONG = "Long"
const val SHORT = "Short"
const val HIGH = "High"
const val LOW = "Low"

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
    // As in the race. In the vote High and Low are the thumbs.
    InputContext.Arena -> if (actionStarted) listOf(ADVANCE, BACK, LONG, SHORT, HIGH, LOW, CANCEL) else listOf(CANCEL)
}

/** The buttons of [overlayActions] that stand left and right of the picture where there is room; null: always in rows. */
internal fun columnActions(context: InputContext): Pair<List<String>, List<String>>? = when (context) {
    InputContext.ChariotRace -> listOf(TURN_LEFT, TURN_RIGHT, CANCEL) to listOf(WHIP, LASH_LEFT, LASH_RIGHT, BRAKE)
    InputContext.Arena -> listOf(ADVANCE, BACK, CANCEL) to listOf(LONG, SHORT, HIGH, LOW)
    else -> null
}

/** The race and the arena keep Debug in the Settings panel: their bars are at the bottom of the picture. */
internal fun debugInSettings(context: InputContext): Boolean = context.rules.sideColumns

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

/** `DS:00A2` bits for a holdable Arena button (`ov3:B909`), or null for [CANCEL]. */
internal fun arenaDirectionBits(action: String): Int? = when (action) {
    ADVANCE -> 2
    BACK -> 1
    LONG -> 8 or 2
    SHORT -> 4 or 2
    HIGH -> 8
    LOW -> 4
    else -> null
}

/** Semantic [GameAction] emitted by a tap SeaDuel touch button (`'r'` lowercase per Q-NAVAL-08), or null. */
internal fun seaDuelTapAction(action: String): GameAction? = when (action) {
    FIRE_POT -> GameAction.Char(' '.code)
    GRAPPLE -> GameAction.Confirm
    RETREAT -> GameAction.Char('r'.code)
    else -> null
}

private val BUTTON_PADDING_Y = 8.dp
private val TOUCH_BUTTON_PADDING = PaddingValues(horizontal = 14.dp, vertical = BUTTON_PADDING_Y)
private val COLUMN_TEXT_MARGIN = 4.dp
private val COLUMN_BUTTON_PADDING = PaddingValues(horizontal = COLUMN_TEXT_MARGIN, vertical = BUTTON_PADDING_Y)
private val COLUMN_MARGIN = 4.dp
internal val COLUMN_GAP = 8.dp
private val COLUMN_BUTTON_HEIGHT = 48.dp
private val MIN_COLUMN_BAR = 76.dp

/** Touch buttons in the bars of [bar] beside the picture, all labels at [fontSize]. */
internal class SideColumns(val left: List<String>, val right: List<String>, val bar: Dp, val fontSize: TextUnit)

/**
 * The side columns in a window of [width] x [height] with [room] for them, or null where they do not fit: too narrow a
 * bar for the labels, or too little room for every button of the longer column. [below]: the shell's buttons that stand
 * in the right bar under the column, and count as its own. Before the action the columns hold what [overlayActions]
 * shows, each button where it will stay.
 */
@Composable
internal fun sideColumns(context: InputContext, actionStarted: Boolean, width: Dp, height: Dp, room: Dp, below: List<String> = emptyList()): SideColumns? {
    val (left, right) = columnActions(context) ?: return null
    val bar = (width - height * 4 / 3) / 2
    if (!context.rules.sideColumns || bar < MIN_COLUMN_BAR) return null
    // The arena's Cancel stands in its column before the bout too, so it does not move when the bout starts.
    if (!actionStarted && context != InputContext.Arena) return null
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    // Remembered: the game's every frame comes through here.
    val fontSize = remember(context, bar, room, below, density, style, measurer) {
        with(density) {
            val textRoom = (bar - COLUMN_MARGIN * 2).roundToPx() - COLUMN_TEXT_MARGIN.roundToPx() * 2
            // The left column ends level with the right one, so what is below counts for both.
            val count = maxOf(left.size, right.size) + below.size
            listOf(14.sp, 13.sp, 12.sp).firstOrNull { size ->
                val labels = (left + right + below).map { measurer.measure(it, style.copy(fontSize = size), softWrap = false, maxLines = 1).size }
                val button = maxOf(COLUMN_BUTTON_HEIGHT.roundToPx(), labels.maxOf { it.height } + BUTTON_PADDING_Y.roundToPx() * 2)
                labels.all { it.width <= textRoom } && button * count + COLUMN_GAP.roundToPx() * (count - 1) <= room.roundToPx()
            }
        }
    } ?: return null
    val shown = overlayActions(context, touch = true, actionStarted)
    return SideColumns(left.filter(shown::contains), right.filter(shown::contains), bar, fontSize)
}

/** One of the [SideColumns]. A touch between its buttons goes no further: on the track the canvas takes drags in the bars too. */
@Composable
internal fun TouchColumn(
    actions: List<String>,
    columns: SideColumns,
    context: InputContext,
    post: (GameAction) -> Unit,
    onTypeAnswer: () -> Unit,
    touchPress: TouchPress,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.width(columns.bar).pointerInput(Unit) {}.padding(horizontal = COLUMN_MARGIN),
        verticalArrangement = Arrangement.spacedBy(COLUMN_GAP),
    ) {
        val style = MaterialTheme.typography.labelLarge.copy(fontSize = columns.fontSize)
        val button = Modifier.fillMaxWidth().heightIn(min = COLUMN_BUTTON_HEIGHT)
        actions.forEach { TouchButton(it, context, post, onTypeAnswer, touchPress, button, COLUMN_BUTTON_PADDING, style) }
    }
}

/** The shell's [buttons], each a label and its click, in the right bar under the right [TouchColumn], from its gap to the window's edge. */
@Composable
internal fun ShellColumn(buttons: List<Pair<String, () -> Unit>>, columns: SideColumns) {
    Column(
        Modifier.width(columns.bar).pointerInput(Unit) {}.padding(horizontal = COLUMN_MARGIN, vertical = COLUMN_GAP),
        verticalArrangement = Arrangement.spacedBy(COLUMN_GAP),
    ) {
        val style = MaterialTheme.typography.labelLarge.copy(fontSize = columns.fontSize)
        for ((label, onClick) in buttons) {
            Button(onClick, Modifier.fillMaxWidth().heightIn(min = COLUMN_BUTTON_HEIGHT), contentPadding = COLUMN_BUTTON_PADDING) {
                Text(label, maxLines = 1, softWrap = false, style = style)
            }
        }
    }
}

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
        // In the arena a touch between the buttons goes no further: it would close a box or vote.
        modifier = if (context == InputContext.Arena) modifier.pointerInput(Unit) {} else modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { TouchButton(it, context, post, onTypeAnswer, touchPress) }
    }
}

/** The button for [a]; [modifier] sizes its visible shape. */
@Composable
private fun TouchButton(
    a: String,
    context: InputContext,
    post: (GameAction) -> Unit,
    onTypeAnswer: () -> Unit,
    touchPress: TouchPress,
    modifier: Modifier = Modifier,
    padding: PaddingValues = TOUCH_BUTTON_PADDING,
    style: TextStyle = MaterialTheme.typography.labelLarge,
) {
    val dirBits = when (context) {
        InputContext.SeaDuel -> seaDuelDirectionBits(a)
        InputContext.ChariotRace -> chariotRaceDirectionBits(a)
        InputContext.Arena -> arenaDirectionBits(a)
        else -> null
    }
    if (dirBits != null) {
        HoldableDirectionButton(a, dirBits, post, modifier, padding, style)
        return
    }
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
        modifier = modifier,
        contentPadding = padding,
    ) {
        Text(
            if (a == RIGHT_CLICK && touchPress.rightNext) "$a (next tap)" else a,
            maxLines = 1,
            softWrap = false,
            style = style,
        )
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
    modifier: Modifier,
    padding: PaddingValues,
    style: TextStyle,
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
            modifier = modifier,
            shape = ButtonDefaults.shape,
            color = containerColor,
            contentColor = contentColor,
            border = border,
        ) {
            ProvideTextStyle(style) {
                Box(
                    Modifier
                        .defaultMinSize(minWidth = ButtonDefaults.MinWidth, minHeight = ButtonDefaults.MinHeight)
                        .padding(padding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

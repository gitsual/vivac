package dev.vivac.launcher.pc

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.ui.AwakeColor
import dev.vivac.launcher.ui.awakeHalo

/** The space between the card's edge and what it holds. */
private val EDGE = 4.dp
private val GAP = 6.dp
/** The side of a button, and the height of the row the buttons keep under a long text. */
private val BUTTON = 48.dp
/** What the field takes from its width before the text: its two side paddings and the cursor. */
private val FIELD_INSET = 30.dp
/** Text longer than this never fits beside the buttons, so it stacks without being measured. */
private const val SURELY_LONG = 80
/** The least the terminal or the conversation keeps under a long text. */
private val TERMINAL_MIN = 96.dp
/** The card with one line of text and its button row. */
private val CARD_MIN = 104.dp

/**
 * Whether the screen gives up its secondary rows to the text: more than six [lines] with the keyboard up. Never while
 * a question is waiting ([asking]), whose answers have to stay in reach.
 */
internal fun isLong(lines: Int, keyboard: Boolean, asking: Boolean) = keyboard && !asking && lines > 6

/**
 * For the composer of a column: of the height left to it, leaves [TERMINAL_MIN] and the column's [gap] to the terminal
 * above, so a long text scrolls inside the card instead of pushing the terminal out.
 */
internal fun Modifier.leavingRoomForTerminal(gap: Dp) = layout { measurable, constraints ->
    val most = (constraints.maxHeight - (TERMINAL_MIN + gap).roundToPx()).coerceAtLeast(minOf(CARD_MIN.roundToPx(), constraints.maxHeight))
    val card = measurable.measure(constraints.copy(minHeight = 0, maxHeight = most))
    layout(card.width, card.height) { card.place(0, 0) }
}

/**
 * The bordered card of the message field and its buttons. While [text] takes one line beside them, [attach], [field],
 * [mic] and [send] share a row; from two lines the field takes the whole width and the buttons sit in a row below it.
 * The card is meant to be anchored at its bottom, so the buttons stay on the same spot of the screen in both forms.
 * The same children are only placed differently, so the field keeps its focus and cursor. Without a [field], [strip]
 * takes its place between the buttons; with one, [strip] sits in the button row under it. [awake], the agent waits for
 * the person to write here: the card's edge is lit and has a halo.
 */
@Composable
internal fun ComposerCard(
    text: String,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    attach: (@Composable () -> Unit)? = null,
    field: (@Composable (Modifier) -> Unit)? = null,
    strip: (@Composable () -> Unit)? = null,
    mic: @Composable () -> Unit,
    send: @Composable () -> Unit,
    awake: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    Layout(
        content = {
            if (attach != null) Box(Modifier.layoutId("attach")) { attach() }
            if (field != null) field(Modifier.layoutId("field"))
            if (strip != null) Box(Modifier.layoutId("strip"), propagateMinConstraints = true) { strip() }
            Box(Modifier.layoutId("mic")) { mic() }
            Box(Modifier.layoutId("send")) { send() }
        },
        modifier = modifier.awakeHalo(awake, 24.dp).clip(Round).border(if (awake) 1.5.dp else 1.dp, if (awake) AwakeColor else Ink.borderControl, Round),
    ) { measurables, constraints ->
        fun child(id: String) = measurables.firstOrNull { it.layoutId == id }
        val edge = EDGE.roundToPx()
        val gap = GAP.roundToPx()
        val button = BUTTON.roundToPx()
        val width = constraints.maxWidth
        val inner = width - 2 * edge
        val square = Constraints.fixed(button, button)
        val attachAt = child("attach")?.measure(square)
        val micAt = child("mic")!!.measure(square)
        val sendAt = child("send")!!.measure(square)
        val sendX = width - edge - button
        val micX = sendX - gap - button
        val afterAttach = edge + if (attachAt != null) button + gap else 0
        val between = micX - gap - afterAttach
        val input = child("field")
        val stripChild = child("strip")
        val stacked = input != null && (stripChild != null || text.length > SURELY_LONG ||
            measurer.measure(text, textStyle, constraints = Constraints(maxWidth = (between - FIELD_INSET.roundToPx()).coerceAtLeast(0))).lineCount > 1)
        val fieldWidth = if (stacked) inner else between
        val room = if (constraints.hasBoundedHeight) (constraints.maxHeight - 2 * edge - if (stacked) button else 0).coerceAtLeast(button) else Constraints.Infinity
        val typed = input?.measure(Constraints(minWidth = fieldWidth, maxWidth = fieldWidth, maxHeight = room))
        val stripAt = stripChild?.measure(Constraints.fixed(between, button))
        val body = typed?.height ?: 0
        val height = 2 * edge + if (stacked) body + button else maxOf(body, button)
        layout(width, height) {
            val row = height - edge - button
            typed?.place(if (stacked) edge else afterAttach, edge)
            stripAt?.place(afterAttach, row)
            attachAt?.place(edge, row)
            micAt.place(micX, row)
            sendAt.place(sendX, row)
        }
    }
}

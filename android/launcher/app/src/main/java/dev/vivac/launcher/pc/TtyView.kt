package dev.vivac.launcher.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type

/** The ground a terminal is drawn on, for the tests: the computer's, or the phone's. */
val TtyGroundKey = SemanticsPropertyKey<Color>("TtyGround")

/** The phone's colours, for a computer that does not say its terminal's. */
private val THEME = TtyPalette(Ink.text.toArgb(), Ink.deep.toArgb(), Ansi.FALLBACK)

/** How much of its colour dim text keeps. */
private const val DIM = 0.6f

/** One line as the terminal draws it: its text, with the colours and the weight of each stretch. */
internal fun ttyText(line: AnsiLine, pal: TtyPalette): AnnotatedString = buildAnnotatedString {
    append(line.text)
    for (run in line.runs) {
        val ink = Color(run.fg ?: pal.fg)
        addStyle(
            SpanStyle(
                color = if (run.dim) ink.copy(alpha = DIM) else ink,
                background = run.bg?.let(::Color) ?: Color.Unspecified,
                fontWeight = if (run.bold) FontWeight.Bold else null,
                fontStyle = if (run.italic) FontStyle.Italic else null,
                textDecoration = if (run.underline) TextDecoration.Underline else null,
            ),
            run.start, run.end,
        )
    }
}

/**
 * A terminal as the computer shows it: every line it sent, scrollback included, in the terminal's own colours and on
 * its ground, mono 12/16, long lines wrapped. It rests on the newest line and follows the output; scrolled up, it
 * stays on the rows being read while more arrives, and follows again once back at the bottom. A horizontal swipe asks
 * for the next or previous session, and a long press copies the text, as on the plain terminal.
 */
@Composable
internal fun TtyView(tty: Tty, modifier: Modifier, swiped: (Int) -> Unit, onCopy: ((String) -> Unit)? = null) {
    val pal = tty.pal ?: THEME
    val rows = remember(tty.lines, pal) { tty.lines.map { Ansi.parse(it, pal) } }
    val list = rememberLazyListState()
    // The newest row is the list's first: at rest there it shows whatever arrives. Further up, the rows in sight are
    // looked for in the new lines, which push them away from the end.
    val shown = remember { arrayOf(tty.lines) }
    if (shown[0] !== tty.lines) {
        if (list.canScrollBackward) list.requestScrollToItem(ttyShift(shown[0], tty.lines, list.firstVisibleItemIndex), list.firstVisibleItemScrollOffset)
        shown[0] = tty.lines
    }
    var drag by remember { mutableStateOf(0f) }
    // The sessions to either side change while this terminal stays: the gesture asks whoever is there now.
    val turn by rememberUpdatedState(swiped)
    val reach = with(LocalDensity.current) { 64.dp.toPx() }
    val ground = Color(pal.bg)
    val style = Type.mono.copy(color = Color(pal.fg))
    LazyColumn(
        modifier
            .fillMaxWidth()
            .testTag("terminal")
            .semantics { this[TtyGroundKey] = ground }
            .copyOnLongPress(rows.joinToString("\n") { it.text }, onCopy)
            .clip(RoundedCornerShape(18.dp))
            .background(ground)
            .border(1.dp, Brand.noche850, RoundedCornerShape(18.dp))
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = { if (drag <= -reach) turn(1) else if (drag >= reach) turn(-1) },
                ) { _, delta -> drag += delta }
            },
        state = list,
        reverseLayout = true,
        contentPadding = PaddingValues(10.dp),
    ) {
        items(rows.size) { Text(ttyText(rows[rows.size - 1 - it], pal), Modifier.fillMaxWidth(), style = style) }
    }
}

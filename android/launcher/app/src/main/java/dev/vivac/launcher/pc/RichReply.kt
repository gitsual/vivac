package dev.vivac.launcher.pc

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Faces
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type

/**
 * A Claude reply drawn from its parsed [blocks], one node per block. A tapped link shows where it goes first;
 * only "Abrir" hands it to [open], by default the phone's browser.
 */
@Composable
internal fun RichReply(blocks: List<MdBlock>, modifier: Modifier = Modifier, open: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf<String?>(null) }
    Blocks(blocks, Ink.text, modifier.fillMaxWidth()) { asked = it }
    asked?.let { url ->
        LinkPrompt(url, onCancel = { asked = null }) {
            asked = null
            if (open != null) open(url) else view(context, url)
        }
    }
}

/** The system's viewer for a web address; a phone with no browser does nothing. */
private fun view(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url).normalizeScheme()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Composable
private fun Blocks(blocks: List<MdBlock>, color: Color, modifier: Modifier, tap: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { Block(it, color, tap) }
    }
}

@Composable
private fun Block(block: MdBlock, color: Color, tap: (String) -> Unit) {
    val body = Type.body.copy(color = color)
    when (block) {
        is MdBlock.Para -> Spans(block.spans, body, tap)
        is MdBlock.Heading -> Spans(block.spans, headingStyle(block.level, color), tap, Modifier.semantics { heading() })
        // Never wrapped: a wide line scrolls inside its own box, and only then does it take the sideways drag.
        is MdBlock.Code -> {
            val scroll = rememberScrollState()
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Brand.noche900)
                    .testTag("md-code").horizontalScroll(scroll, enabled = scroll.maxValue > 0).padding(10.dp),
            ) {
                Text(block.text, style = Type.mono.copy(color = Brand.papel300), softWrap = false)
            }
        }
        is MdBlock.Quote -> Blocks(
            block.blocks, Ink.textMuted,
            Modifier.fillMaxWidth().drawBehind { drawRect(Brand.noche500, size = Size(3.dp.toPx(), size.height)) }.padding(start = 11.dp),
            tap,
        )
        is MdBlock.Items -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            block.items.forEachIndexed { i, item ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Marker(item.checked, block.start?.plus(i), body)
                    Blocks(item.blocks, color, Modifier.weight(1f), tap)
                }
            }
        }
        is MdBlock.Table -> Table(block, color, tap)
        MdBlock.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(Brand.noche850).testTag("md-rule"))
    }
}

/** A task's box says its state to TalkBack too; otherwise the number, or a bullet. */
@Composable
private fun Marker(checked: Boolean?, number: Int?, style: TextStyle) {
    val state = when (checked) {
        true -> "☑" to "Hecho"
        false -> "☐" to "Pendiente"
        null -> null
    }
    Text(
        state?.first ?: number?.let { "$it." } ?: "•",
        Modifier.widthIn(min = 16.dp).then(if (state == null) Modifier else Modifier.semantics { contentDescription = state.second }),
        style = style,
    )
}

private fun headingStyle(level: Int, color: Color): TextStyle = when (level) {
    1 -> Type.section.copy(color = color, fontSize = 18.sp, lineHeight = 24.sp)
    2 -> Type.section.copy(color = color)
    else -> Type.body.copy(color = color, fontWeight = FontWeight.Bold)
}

@Composable
private fun Spans(spans: List<MdSpan.Run>, style: TextStyle, tap: (String) -> Unit, modifier: Modifier = Modifier) {
    Text(annotated(spans, tap), modifier, style = style)
}

/** The runs as one string; consecutive runs of one destination are one link. */
private fun annotated(spans: List<MdSpan.Run>, tap: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < spans.size) {
        val url = spans[i].link
        var end = i + 1
        while (end < spans.size && spans[end].link == url) end++
        val group = spans.subList(i, end)
        if (url == null) group.forEach { styled(it) }
        else withLink(LinkAnnotation.Clickable(url, TextLinkStyles(SpanStyle(color = Brand.frontal300, textDecoration = TextDecoration.Underline))) { tap(url) }) {
            group.forEach { styled(it) }
        }
        i = end
    }
}

private fun AnnotatedString.Builder.styled(run: MdSpan.Run) {
    var style = SpanStyle(
        fontWeight = if (run.bold) FontWeight.Bold else null,
        fontStyle = if (run.italic) FontStyle.Italic else null,
        textDecoration = if (run.strike) TextDecoration.LineThrough else null,
    )
    if (run.code) style = style.copy(fontFamily = Faces.mono, fontSize = 14.sp, background = Brand.noche900)
    withStyle(style) { append(run.text) }
}

/** Narrower than this a column cannot hold a word: the table is then drawn row by row. */
private val MIN_COLUMN = 64.dp
private val CELL_PAD = 8.dp

/**
 * A table that always fits the width it is given, whatever its size: columns share the width by what they hold and
 * their text wraps; with more columns than fit, every row becomes a card of "head: value" lines.
 */
@Composable
private fun Table(table: MdBlock.Table, color: Color, tap: (String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / table.head.size < MIN_COLUMN) Records(table, color, tap) else Grid(table, color, tap)
    }
}

@Composable
private fun Grid(table: MdBlock.Table, color: Color, tap: (String) -> Unit) {
    val columns = table.head.size
    val cell = Type.small.copy(color = color)
    Layout(
        content = {
            Box(Modifier.background(Brand.noche900))
            table.head.forEach { Spans(it, cell.copy(fontWeight = FontWeight.Bold), tap, Modifier.padding(CELL_PAD)) }
            table.rows.forEach { row -> row.forEach { Spans(it, cell, tap, Modifier.padding(CELL_PAD)) } }
            repeat(table.rows.size) { Box(Modifier.background(Brand.noche850)) }
        },
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).testTag("md-table"),
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val cells = measurables.subList(1, 1 + columns * (table.rows.size + 1))
        val wanted = IntArray(columns) { c -> cells.filterIndexed { i, _ -> i % columns == c }.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) } }
        val widths = shareWidth(wanted, width)
        val placed = cells.mapIndexed { i, m -> m.measure(Constraints.fixedWidth(widths[i % columns])) }
        val heights = placed.chunked(columns).map { row -> row.maxOf { it.height } }
        val line = 1.dp.roundToPx()
        val head = measurables.first().measure(Constraints.fixed(width, heights.first()))
        val rules = measurables.drop(1 + cells.size).map { it.measure(Constraints.fixed(width, line)) }
        layout(width, heights.sum()) {
            head.place(0, 0)
            var y = 0
            placed.chunked(columns).forEachIndexed { r, row ->
                var x = 0
                row.forEachIndexed { c, p -> p.place(x, y); x += widths[c] }
                y += heights[r]
                rules.getOrNull(r)?.takeIf { r < heights.lastIndex }?.place(0, y - line)
            }
        }
    }
}

/**
 * The columns' widths, summing [total]: a column that wants less than an even share keeps what it wants, and the
 * others split the rest by what they want; when everything fits, the spare width is split the same way.
 */
internal fun shareWidth(wanted: IntArray, total: Int): IntArray {
    val out = IntArray(wanted.size)
    var open = wanted.indices.toList()
    var left = total
    while (open.isNotEmpty()) {
        val even = left / open.size
        val small = open.filter { wanted[it] <= even }
        if (small.isEmpty() || small.size == open.size) break
        small.forEach { out[it] = wanted[it]; left -= wanted[it] }
        open = open - small.toSet()
    }
    val sum = open.sumOf { wanted[it].toLong() }.coerceAtLeast(1)
    var given = 0
    open.forEachIndexed { i, c ->
        out[c] = if (i == open.lastIndex) left - given else (left * wanted[c].toLong() / sum).toInt()
        given += out[c]
    }
    return out
}

@Composable
private fun Records(table: MdBlock.Table, color: Color, tap: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("md-table-rows"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        table.rows.forEach { row ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Brand.noche900).padding(CELL_PAD),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                row.forEachIndexed { c, value ->
                    if (value.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spans(table.head[c], Type.small, tap, Modifier.weight(1f))
                        Spans(value, Type.small.copy(color = color), tap, Modifier.weight(2f))
                    }
                }
            }
        }
    }
}

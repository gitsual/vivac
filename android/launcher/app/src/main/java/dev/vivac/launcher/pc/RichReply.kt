package dev.vivac.launcher.pc

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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

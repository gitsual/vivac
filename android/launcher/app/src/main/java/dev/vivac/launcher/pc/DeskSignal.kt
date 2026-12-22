package dev.vivac.launcher.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/** The shape at a desktop's corner, so that no signal is told by colour alone. */
enum class DeskMark { NONE, NEEDS, DOT }

/** How a desktop chip, pill or header is drawn. */
data class DeskStyle(
    val kind: Attention,
    val selected: Boolean,
    val fill: Color,
    val content: Color,
    val border: Color?,
    val borderWidth: Dp,
    val mark: DeskMark,
)

/** The style of a desktop with signal [kind]; [target] is a pill a window is held over, which wins over both. */
fun deskStyle(kind: Attention, selected: Boolean, target: Boolean = false): DeskStyle {
    val ask = kind == Attention.ASK
    return when {
        target -> DeskStyle(kind, selected, Brand.noche850, Brand.papel100, Brand.frontal400, 2.dp, if (ask) DeskMark.NEEDS else DeskMark.NONE)
        selected && ask -> DeskStyle(kind, true, Brand.papel100, Brand.noche900, Brand.frontal400, 2.dp, DeskMark.DOT)
        selected -> DeskStyle(kind, true, Brand.papel100, Brand.noche900, null, 0.dp, DeskMark.NONE)
        ask -> DeskStyle(kind, false, Brand.frontal400, Brand.noche900, null, 0.dp, DeskMark.NEEDS)
        else -> DeskStyle(kind, false, Brand.noche800, Brand.papel100, null, 0.dp, DeskMark.NONE)
    }
}

/** Publishes the [DeskStyle] a node is drawn with, for tests; screen readers do not speak it. */
val DeskStyleKey = SemanticsPropertyKey<DeskStyle>("DeskStyle")

/** What a desktop's description ends with, for the screen reader. */
fun deskSuffix(kind: Attention): String = if (kind == Attention.ASK) ", necesita atención" else ""

/** A chip's or pill's outline in [shape]: its fill and, when the style has one, its border. */
fun Modifier.deskFrame(style: DeskStyle, shape: Shape): Modifier {
    val filled = clip(shape).background(style.fill)
    return if (style.border == null) filled else filled.border(style.borderWidth, style.border, shape)
}

/** The mark of a chip or pill: the hand on a lit one, the coral dot on the papel one. */
@Composable
fun DeskMarkIcon(style: DeskStyle, modifier: Modifier = Modifier) {
    when (style.mark) {
        DeskMark.NEEDS -> LineIcon(Glyph.NEEDS, style.content, 12.dp, modifier.testTag("needs-mark"))
        DeskMark.DOT -> Box(modifier.size(8.dp).testTag("needs-dot").clip(CircleShape).background(Brand.frontal400))
        DeskMark.NONE -> Unit
    }
}

/** The "Escritorio N" line over its sessions: plain text, or a coral block when one of them needs you. */
@Composable
fun DeskHeader(ws: Int, kind: Attention) {
    if (kind == Attention.NONE) {
        Text("Escritorio $ws", style = Type.cota, modifier = Modifier.padding(top = 4.dp))
        return
    }
    val style = deskStyle(kind, selected = false)
    Row(
        Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(style.fill)
            .semantics(mergeDescendants = true) {
                contentDescription = "Escritorio $ws" + deskSuffix(kind)
                this[DeskStyleKey] = style
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(Glyph.NEEDS, style.content, 12.dp, Modifier.testTag("needs-mark"))
        Text("Escritorio $ws", style = Type.cota.copy(color = style.content))
        Text("te necesita", style = Type.cota.copy(color = style.content))
    }
}

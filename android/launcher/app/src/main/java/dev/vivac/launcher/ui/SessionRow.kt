package dev.vivac.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

private val RowShape = RoundedCornerShape(24.dp)

/**
 * One agent session of the computer: tile, title, the state as a WORD (never colour alone) and, when there is one, the
 * agent's last line. The whole row is the button. A [mirror] row (the phone's own screen on the computer) has a dashed
 * border and says "espejo". An [offline] row mutes only the tile and the border; its text keeps full contrast, it shows
 * "sin conexión" instead of a state, and it can not be clicked.
 */
@Composable
fun SessionRow(
    agent: String,
    title: String,
    state: AgentState?,
    last: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    mirror: Boolean = false,
    offline: Boolean = false,
) {
    val word = when {
        offline -> "sin conexión"
        mirror -> "espejo"
        else -> state?.word
    }
    val needs = state == AgentState.NEEDS && !offline
    val borderColor = if (offline) Ink.borderControl else state?.border ?: Brand.noche800
    val frame = if (mirror) Modifier.drawBehind { dashedFrame(Ink.borderControl) }
    else Modifier.border(1.dp, borderColor, RowShape)
    Row(
        modifier
            .testTag("session-row")
            .fillMaxWidth()
            .heightIn(min = if (mirror) 72.dp else 80.dp)
            .clip(RowShape)
            .background(Ink.surface)
            .then(frame)
            .then(if (offline) Modifier.semantics(mergeDescendants = true) {} else Modifier.clickable(role = Role.Button, onClick = onClick))
            .semantics { contentDescription = listOfNotNull(title, word).joinToString(", ") }
            .padding(start = 12.dp, top = 12.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentTile(agent, if (mirror) null else state, muted = offline)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (mirror) LineIcon(Glyph.EYE, Ink.textMuted, 16.dp)
                if (word != null) Text(word, style = Type.cota.copy(color = if (needs) Ink.accentText else Ink.textMuted))
            }
            if (last.isNotEmpty()) {
                Text(
                    last,
                    style = Type.small.copy(color = if (needs) Ink.text else Ink.textMuted),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("row-last"),
                )
            }
        }
    }
}

/** The mirror row's border: a rounded rectangle of dashes, 1 dp wide. */
internal fun DrawScope.dashedFrame(color: Color) {
    drawRoundRect(color, cornerRadius = CornerRadius(24.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
}

package dev.vivac.launcher.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
 * "sin conexión" instead of a state, and it can not be clicked. A session whose turn it is to hear from the person is
 * awake: a lit border with a halo, a lifted fill and its word in the same light; one that works stays as it was.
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
    /** Closes the session; null, the row has no cross. */
    onClose: (() -> Unit)? = null,
) {
    val word = when {
        offline -> "sin conexión"
        mirror -> "espejo"
        else -> state?.word
    }
    val needs = state == AgentState.NEEDS && !offline
    val awake = state == AgentState.TURN && !offline && !mirror
    val borderColor = if (offline) Ink.borderControl else if (awake) AwakeColor else state?.border ?: Brand.noche800
    val frame = if (mirror) Modifier.drawBehind { dashedFrame(Ink.borderControl) }
    else Modifier.border(if (awake) 1.5.dp else 1.dp, borderColor, RowShape)
    Row(
        modifier
            .testTag("session-row")
            .fillMaxWidth()
            .heightIn(min = if (mirror) 72.dp else 80.dp)
            .awakeHalo(awake, 24.dp)
            .clip(RowShape)
            .background(if (awake) Brand.noche850 else Ink.surface)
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
                if (word != null) Text(word, style = Type.cota.copy(color = if (needs) Ink.accentText else if (awake) AwakeColor else Ink.textMuted))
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
        if (onClose != null) Box(
            Modifier.size(48.dp).clip(RowShape).clickable(role = Role.Button, onClick = onClose).semantics { contentDescription = "Cerrar $title" },
            contentAlignment = Alignment.Center,
        ) { LineIcon(Glyph.CLOSE, Ink.textMuted, 18.dp) }
    }
}

/** A border of something that is not quite there (the mirror row, a prompt that waits): a rounded rectangle of dashes, 1 dp wide. */
internal fun DrawScope.dashedFrame(color: Color, corner: androidx.compose.ui.unit.Dp = 24.dp) {
    drawRoundRect(color, cornerRadius = CornerRadius(corner.toPx()), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
}

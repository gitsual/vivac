package dev.vivac.launcher.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/**
 * A control for something that is not built yet: it says «Pendiente» in words, reads as disabled, ends its description
 * with ", pendiente" and does nothing. Never drawn as if it worked.
 */
@Composable
fun PendingButton(label: String, glyph: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Ink.borderControl, RoundedCornerShape(16.dp))
            .semantics(mergeDescendants = true) { disabled(); contentDescription = "$label, pendiente" }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(glyph, Ink.textMuted, 20.dp)
        Text(label, style = Type.body.copy(color = Ink.textMuted), modifier = Modifier.weight(1f))
        Text("Pendiente", style = Type.cota)
    }
}

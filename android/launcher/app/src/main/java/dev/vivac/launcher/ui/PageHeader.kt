package dev.vivac.launcher.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/** An icon-only button of a page header: [description] is what a screen reader says. */
data class HeaderAction(val glyph: String, val description: String, val enabled: Boolean = true, val onClick: () -> Unit)

/** The head of a page: the title in Unbounded 24/32, the cota under it in mono 12, and an optional 48 dp [action]. */
@Composable
fun PageHeader(title: String, cota: String, action: HeaderAction? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.figure.copy(fontWeight = FontWeight.ExtraBold))
            Text(cota, style = Type.cota)
        }
        if (action != null) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, Ink.borderControl, RoundedCornerShape(16.dp))
                    .clickable(enabled = action.enabled, role = Role.Button, onClick = action.onClick)
                    .semantics { contentDescription = action.description },
                contentAlignment = Alignment.Center,
            ) { LineIcon(action.glyph, Ink.text, 20.dp) }
        }
    }
}

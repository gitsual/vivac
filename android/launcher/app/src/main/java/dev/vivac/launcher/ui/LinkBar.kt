package dev.vivac.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/** One switch of a [LinkBar]: its visible [label], whether it is [on], and what to do with the new value. */
data class LinkSwitch(
    val glyph: String,
    val label: String,
    val on: Boolean,
    val enabled: Boolean = true,
    /** What a screen reader says instead of the label, when the label alone is not enough. */
    val description: String? = null,
    val onChange: (Boolean) -> Unit,
)

/** The thin bar of a page that reaches another device: the route it goes by (in the measure colour), then its switches. */
@Composable
fun LinkBar(routeGlyph: String, route: String, switches: List<LinkSwitch>) {
    Row(
        Modifier
            .testTag("link-bar")
            .fillMaxWidth()
            .height(48.dp)
            .border(1.dp, Brand.noche850, RoundedCornerShape(16.dp))
            .padding(start = 12.dp, end = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LineIcon(routeGlyph, Ink.measure, 16.dp)
            Text(route, style = Type.mono.copy(color = Ink.measure), maxLines = 1)
        }
        switches.forEach { s ->
            Row(
                Modifier
                    .testTag("link-switch-${s.label}")
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .toggleable(value = s.on, enabled = s.enabled, role = Role.Switch, onValueChange = s.onChange)
                    .semantics { s.description?.let { contentDescription = it } }
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(s.glyph, Ink.textMuted, 16.dp)
                Text(s.label, style = Type.label)
                Track(s.on)
            }
        }
    }
}

/** The switch's drawing: a 40 x 24 track and a knob; coral and right when on, so state is also position. */
@Composable
private fun Track(on: Boolean) {
    Box(Modifier.width(40.dp).height(24.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Brand.frontal400 else Brand.noche800)) {
        Box(
            Modifier
                .offset(if (on) 19.dp else 3.dp, 3.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(if (on) Brand.noche900 else Brand.papel300),
        )
    }
}

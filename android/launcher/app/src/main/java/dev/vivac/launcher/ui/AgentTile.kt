package dev.vivac.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon

/**
 * An agent's glyph on a 48 dp tile; its [state] hangs on the corner as a 24 dp block of its own shape, ringed in the
 * surface colour. A null [state] draws no block. A [muted] tile (offline) has neither block nor bright glyph.
 */
@Composable
fun AgentTile(agent: String, state: AgentState?, modifier: Modifier = Modifier, muted: Boolean = false) {
    val shown = state.takeIf { !muted }
    Box(
        modifier.size(48.dp).semantics { contentDescription = shown?.let { "$agent, ${it.word}" } ?: agent },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Brand.noche800), contentAlignment = Alignment.Center) {
            LineIcon(agentGlyph(agent), if (muted) Ink.borderControl else Brand.papel100)
        }
        if (shown != null) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(8.dp, 8.dp)
                    .size(28.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brand.noche900),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(24.dp).testTag("state-block").clip(RoundedCornerShape(8.dp)).background(shown.block), contentAlignment = Alignment.Center) {
                    LineIcon(shown.glyph, shown.glyphColor, 16.dp)
                }
            }
        }
    }
}

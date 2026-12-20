package dev.vivac.launcher.pc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/**
 * The screens pushed above the -3 page, full screen over the camp's pager. Its Back handler is composed after the
 * launcher's, so a press pops this layer first. Nothing is drawn at the list itself.
 */
@Composable
fun OrdenadorLayer(nav: OrdenadorNav, onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable (OrdenadorScreen) -> Unit) {
    if (nav.isHome) return
    BackHandler(onBack = onBack)
    Box(modifier.fillMaxSize().background(Ink.deep).testTag("pushed-screen")) { content(nav.top) }
}

/** A screen of this layer that is not built yet: a back control and an honest «Pendiente». */
@Composable
fun PendingScreen(title: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(48.dp).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
            contentAlignment = Alignment.Center,
        ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
        Text(title, style = Type.figure)
        Text("Pendiente", style = Type.cota)
    }
}

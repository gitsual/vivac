package dev.vivac.launcher.pc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.vivac.launcher.theme.Ink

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

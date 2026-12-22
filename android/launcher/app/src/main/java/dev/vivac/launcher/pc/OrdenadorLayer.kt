package dev.vivac.launcher.pc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.vivac.launcher.theme.Ink

/**
 * The screens pushed above the -3 page, full screen over the camp's pager. Its Back handler is composed after the
 * launcher's, so a press pops this layer first. Nothing is drawn at the list itself. [insets] are kept clear.
 */
@Composable
fun OrdenadorLayer(
    nav: OrdenadorNav,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    insets: WindowInsets = WindowInsets.safeDrawing,
    content: @Composable (OrdenadorScreen) -> Unit,
) {
    if (nav.isHome) return
    BackHandler(onBack = onBack)
    // The background goes edge to edge; the screen itself keeps clear of the camera cutout, the status and gesture
    // bars and the keyboard (safeDrawing), which it would otherwise draw under.
    Box(modifier.fillMaxSize().background(Ink.deep).testTag("pushed-screen")) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(insets)) { content(nav.top) }
    }
}

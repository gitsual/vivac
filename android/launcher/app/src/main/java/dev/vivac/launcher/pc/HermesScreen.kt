package dev.vivac.launcher.pc

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type
import dev.vivac.launcher.ui.PendingButton

/**
 * A Hermes session: the structure of the design with one terminal and the composer working, and everything Hermes-specific
 * (the qwen4 strip on the GPU, the answer actions, the handoff to Claude) marked «Pendiente». Nothing here can launch Hermes.
 */
@Composable
fun HermesScreen(model: Workspaces, w: String, session: NativeSession, online: Boolean, voice: VoicePort?, modifier: Modifier = Modifier, draft: Draft = remember(w) { Draft() }, onCopy: ((String) -> Unit)? = null, onBack: () -> Unit) {
    val current = model.sessions.firstOrNull { it.w == w }
    Column(modifier.fillMaxSize().imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(48.dp).clip(Round).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
            contentAlignment = Alignment.Center,
        ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
        Column {
            Text("Hermes", style = Type.section)
            Text(listOfNotNull(current?.title, current?.let { "Escritorio ${it.ws}" }).joinToString(" · ").ifEmpty { "sesión cerrada" }, style = Type.cota)
        }
        PendingButton("qwen4-35b-a3b en la GPU", Glyph.GPU)
        Terminal(model.term?.takeIf { it.w == w }?.lines, Modifier.weight(1f), {}, onCopy)
        PendingButton("Mejor otra cosa", Glyph.MORE)
        PendingButton("Pasar a Claude", Glyph.CLAUDE)
        Composer(online && model.caps?.send == true && current != null, w, session, voice, modifier = Modifier.leavingRoomForTerminal(12.dp), draft = draft)
    }
}

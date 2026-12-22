package dev.vivac.launcher.pc

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type
import java.net.URI

private const val MAX_LINK = 2048

/** Characters that can make an address read as another one. */
private val BIDI = setOf('\u061C', '\u200E', '\u200F') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069')

/**
 * [url] if it may be offered for opening, else null: http or https, with a host, without user info
 * (`https://bank.com@evil.net`), not too long and without control or bidirectional characters.
 */
fun safeLink(url: String): String? {
    if (url.length > MAX_LINK || url.any { it.isISOControl() || it.isWhitespace() || it in BIDI }) return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
    val authority = uri.rawAuthority ?: return null
    return url.takeIf { '@' !in authority && authority.substringBefore(':').isNotEmpty() }
}

/** The whole destination, before anything opens. */
@Composable
internal fun LinkPrompt(url: String, onCancel: () -> Unit, onOpen: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Ink.raised,
        title = { Text("Abrir enlace", style = Type.section) },
        text = { Text(url, Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()), style = Type.mono.copy(color = Ink.text)) },
        confirmButton = { TextButton(onOpen, Modifier.heightIn(min = 48.dp)) { Text("Abrir", style = Type.body.copy(color = Ink.accentText)) } },
        dismissButton = { TextButton(onCancel, Modifier.heightIn(min = 48.dp)) { Text("Cancelar", style = Type.body) } },
    )
}

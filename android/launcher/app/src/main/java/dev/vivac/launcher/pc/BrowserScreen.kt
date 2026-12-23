package dev.vivac.launcher.pc

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type
import dev.vivac.launcher.theme.LineIcon

/** Where the viewer of the computer's browser is, for this phone. */
object BrowserLink {
    private val TOKEN = Regex("""^[A-Za-z0-9_.~-]{1,128}$""")

    /** The page at [webat] ("ADDRESS:PORT", as the computer's caps say it) with the pairing [token] after the #, which is never sent. */
    fun url(webat: String?, token: String?): String? =
        if (webat == null || token == null || !TOKEN.matches(token)) null else "http://$webat/#$token"
}

private val Field = RoundedCornerShape(12.dp)

/**
 * A browser window of the computer: the computer's own viewer page ([url]) in a web view, which shows the page and
 * takes taps, the address, the tabs and the phone or computer view. «Abrir fuera» hands the same page to the phone's browser.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(title: String, url: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(Field).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
                contentAlignment = Alignment.Center,
            ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
            Text(title, Modifier.weight(1f), style = Type.section, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (url != null) Box(
                Modifier.heightIn(min = 48.dp).clip(Field).background(Brand.noche800).border(1.dp, Ink.borderControl, Field)
                    .clickable(role = Role.Button) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Abrir fuera", style = Type.label) }
        }
        if (url == null) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("El ordenador no ofrece su navegador a este móvil", style = Type.small)
        } else AndroidView(
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    setBackgroundColor(0xFF18131B.toInt())
                    loadUrl(url)
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.destroy() },
        )
    }
}

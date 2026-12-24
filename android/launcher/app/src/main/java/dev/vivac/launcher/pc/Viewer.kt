package dev.vivac.launcher.pc

import android.content.Context
import android.content.Intent
import android.view.ViewGroup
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.net.URL
import kotlin.concurrent.thread

/**
 * A file that a viewer on the computer shows (an image viewer, a player, a PDF reader started from the terminal this
 * phone has open): [id] is what the phone asks for it by, [kind] is image, video, audio or pdf, [w] is that terminal.
 */
data class PcView(val id: String, val kind: String, val name: String, val w: String)

/** What the computer says its viewers show (`n view`), and where this phone fetches one of those files. */
object ViewerLink {
    private val ID = Regex("""^[A-Za-z0-9_-]{16,64}$""")
    private val KINDS = setOf("image", "video", "audio", "pdf")

    /** The files of an `n view`; null for a message that makes no sense. An entry with an odd id or kind is left out. */
    fun parse(json: String): List<PcView>? = try {
        JSONObject(json).optJSONArray("v")?.let { all ->
            (0 until all.length()).mapNotNull { all.optJSONObject(it) }
                .filter { ID.matches(it.optString("id")) && it.optString("kind") in KINDS }
                .map { PcView(it.optString("id"), it.optString("kind"), it.optString("name").ifEmpty { it.optString("kind") }, it.optString("w")) }
        }
    } catch (_: JSONException) {
        null
    }

    /** Where file [id] is, at [webat] ("ADDRESS:PORT", as the computer's caps say it); null without either. */
    fun url(webat: String?, id: String): String? = if (webat == null || !ID.matches(id)) null else "http://$webat/m/$id"
}

/**
 * Opens by itself each file the computer's viewers show, once: the computer is told with [send] (it closes its own
 * window then), a PDF goes to [openPdf] and anything else to [onShow], both with the file's name and address. A file
 * already opened stays opened when the computer's list empties, and does not open again while this is on screen.
 */
@Composable
fun ViewOpener(model: Workspaces, send: (String) -> Unit, openPdf: (String, String) -> Unit, onShow: (String, String) -> Unit) {
    val opened = remember { mutableSetOf<String>() }
    val webat = model.caps?.takeIf { it.view }?.webat
    LaunchedEffect(model.views, webat) {
        for (file in model.views) {
            val url = ViewerLink.url(webat, file.id)?.takeIf { opened.add(file.id) } ?: continue
            send(Pad.viewTaken(file.id))
            if (file.kind == "pdf") openPdf(file.name, url) else onShow(file.name, url)
        }
    }
}

private val Field = RoundedCornerShape(12.dp)

/**
 * A file of the computer on the phone: the file itself ([url]) in a web view, which draws an image (pinch to zoom) and
 * plays a video or a sound with its own controls. No scripts run. The button of the top row lays the screen on its side.
 */
@Composable
fun ViewerScreen(title: String, url: String, onBack: () -> Unit) {
    var side by remember { mutableStateOf(false) }
    Sideways(side)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(Field).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
                contentAlignment = Alignment.Center,
            ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
            Text(title, Modifier.weight(1f), style = Type.section, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(
                Modifier.heightIn(min = 48.dp).clip(Field).background(Brand.noche800).border(1.dp, Ink.borderControl, Field)
                    .clickable(role = Role.Button) { side = !side }
                    .semantics { contentDescription = "Girar la pantalla" }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Girar", style = Type.label) }
        }
        AndroidView(
            factory = { c ->
                WebView(c).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    // a photo larger than the screen opens whole, and pinching takes it from there
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    setBackgroundColor(0xFF18131B.toInt())
                    setOnTouchListener(KeepTouch)
                    loadUrl(url)
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.destroy() },
        )
    }
}

/**
 * A PDF of the computer, for the phone's own reader: fetched whole into vivac's cache (off the main thread, on [run])
 * and lent to whichever app reads PDFs. Nothing opens when it can not be fetched or no app reads it.
 */
class ViewFiles(private val context: Context, private val run: (() -> Unit) -> Unit = { thread { it() } }) {
    fun open(name: String, url: String) = run {
        try {
            val file = File(context.cacheDir, "outgoing/" + safe(name))
            val from = URL(url).openConnection().apply { connectTimeout = TIMEOUT_MS; readTimeout = TIMEOUT_MS }
            from.getInputStream().use { input ->
                file.parentFile?.mkdirs()
                file.outputStream().use { input.copyTo(it) }
            }
            val lent = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(lent, "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // the computer went away, or no app here reads a PDF: the terminal still says what was asked
        }
    }

    companion object {
        private const val TIMEOUT_MS = 15_000
        private val UNSAFE = Regex("""[^A-Za-z0-9._-]""")

        /** [name] as a file name that can do no harm, ending in .pdf so the reader knows what it is. */
        fun safe(name: String): String = name.replace(UNSAFE, "_").let { if (it.endsWith(".pdf", ignoreCase = true)) it else "$it.pdf" }
    }
}

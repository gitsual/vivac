package dev.vivac.launcher.pc

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.MotionEvent
import android.view.View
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

    /**
     * The page at [webat] ("ADDRESS:PORT", as the computer's caps say it) with the pairing [token] after the #, which is
     * never sent, and how this screen wants it: already as a phone, and without the page's own switch of views.
     */
    fun url(webat: String?, token: String?): String? =
        if (webat == null || token == null || !TOKEN.matches(token)) null else "http://$webat/#$token&mob&bare"

    /** The view the page says it now shows, from what its script answered: "mob", "desk", or null for anything else. */
    fun shown(answer: String?): String? = answer?.removeSurrounding("\"")?.takeIf { answer.length == it.length + 2 && it in VIEWS }

    /** The views in the order the button goes through them: a phone, a tablet, the computer's own window. */
    private val VIEWS = listOf("mob", "tab", "desk")

    /** What the button says while [view] is shown: the view it would change to. */
    fun next(view: String): String = when (view) {
        "mob" -> "Vista tablet"
        "tab" -> "Vista ordenador"
        else -> "Vista móvil"
    }
}

private val Field = RoundedCornerShape(12.dp)

/**
 * A finger that lands on the page stays with the page: the launcher's pages and gestures around the web view would
 * take a drag after its first pixels, and the page would never scroll. It is not consumed, so the page still gets it.
 */
internal val KeepTouch = View.OnTouchListener { v, e ->
    if (e.actionMasked == MotionEvent.ACTION_DOWN) v.parent?.requestDisallowInterceptTouchEvent(true)
    false
}

/**
 * A browser window of the computer: the computer's own viewer page ([url]) in a web view, which shows the page and
 * takes taps, the address and the tabs. It opens as a phone; the button of the top row asks the page for the next view
 * (a tablet, then the computer's own window, for which the phone turns on its side) and is named after it.
 */
/** While [on], the screen lies on its side, as wide as the computer's window is; it goes back to how it was after. */
@Composable
internal fun Sideways(on: Boolean) {
    val activity = LocalContext.current.let { c -> generateSequence(c) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity } as? Activity }
    if (on && activity != null) DisposableEffect(activity) {
        val before = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { activity.requestedOrientation = before }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(title: String, url: String?, onBack: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var view by remember { mutableStateOf("mob") }
    Sideways(url != null && view == "desk")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(Field).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
                contentAlignment = Alignment.Center,
            ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
            Text(title, Modifier.weight(1f), style = Type.section, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (url != null) Box(
                Modifier.heightIn(min = 48.dp).clip(Field).background(Brand.noche800).border(1.dp, Ink.borderControl, Field)
                    .clickable(role = Role.Button) { web?.evaluateJavascript("window.vivacMode()") { view = BrowserLink.shown(it) ?: view } }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(BrowserLink.next(view), style = Type.label) }
        }
        if (url == null) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("El ordenador no ofrece su navegador a este móvil", style = Type.small)
        } else AndroidView(
            factory = { c ->
                WebView(c).apply {
                    // left to wrap its content, a web view lays the page out with no height and its "100%" is nothing
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    setBackgroundColor(0xFF18131B.toInt())
                    setOnTouchListener(KeepTouch)
                    loadUrl(url)
                    web = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            onRelease = { it.destroy() },
        )
    }
}

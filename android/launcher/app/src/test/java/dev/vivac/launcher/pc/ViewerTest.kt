package dev.vivac.launcher.pc

import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.io.File

@RunWith(AndroidJUnit4::class)
class ViewerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val id = "Zm9vYmFyYmF6cXV4MTIzNA"
    private val film = """{"v":[{"id":"$id","kind":"video","name":"one film.mkv","w":"0xa4:1"}]}"""
    private val caps = """{"v":1,"sess":1,"view":1,"webat":"100.64.0.7:8225"}"""

    @Test
    fun `the files a viewer shows are read, and anything odd in them is left out`() {
        assertEquals(listOf(PcView(id, "video", "one film.mkv", "0xa4:1")), ViewerLink.parse(film))
        assertEquals(emptyList<PcView>(), ViewerLink.parse("""{"v":[]}"""))
        val odd = """{"v":[{"id":"short","kind":"video","name":"a","w":"0xa4:1"},{"id":"$id","kind":"exe","name":"a","w":"0xa4:1"},{"id":"../$id","kind":"pdf","name":"a","w":"0xa4:1"},7,{"id":"$id","kind":"pdf","name":"","w":"0xa4:1"}]}"""
        assertEquals(listOf(PcView(id, "pdf", "pdf", "0xa4:1")), ViewerLink.parse(odd))
        for (bad in listOf("not json", "[]", """{"v":7}""")) assertNull(bad, ViewerLink.parse(bad))
    }

    @Test
    fun `the model keeps them, a caps says whether the computer hands files out, and the pad lets the notice through`() {
        val m = Workspaces().after("caps", caps).after("view", film)
        assertEquals(true, m.caps?.view)
        assertEquals(false, SessionModel.caps("""{"v":1}""")!!.view)
        assertEquals("one film.mkv", m.views.single().name)
        assertEquals(m, m.after("view", "not json"))
        assertEquals(emptyList<PcView>(), m.after("view", """{"v":[]}""").views)
        assertEquals(Inbound.Native("view", "{}"), Pad.inbound("n view {}"))
        assertEquals("n vt $id", Pad.viewTaken(id))
    }

    @Test
    fun `a file is asked for at the viewer's address by its id, and only by a real id`() {
        assertEquals("http://100.64.0.7:8225/m/$id", ViewerLink.url("100.64.0.7:8225", id))
        assertNull(ViewerLink.url(null, id))
        assertNull(ViewerLink.url("100.64.0.7:8225", "../etc"))
    }

    @Test
    fun `the viewer goes on top of the session it came from, one at a time, and Back returns to that session`() {
        val nav = OrdenadorNav().session("0xa4:1", "term").view("a.png", "http://x/m/1").view("b.png", "http://x/m/2")
        assertEquals(OrdenadorScreen.View("b.png", "http://x/m/2"), nav.top)
        assertEquals(3, nav.stack.size)
        assertEquals(OrdenadorScreen.Session("0xa4:1"), nav.back().top)
    }

    private var live by mutableStateOf(Workspaces())
    private val sent = mutableListOf<String>()
    private val shown = mutableListOf<String>()
    private val pdfs = mutableListOf<String>()

    private fun watch() = compose.setContent { ViewOpener(live, { sent += it }, { name, url -> pdfs += "$name $url" }) { name, url -> shown += "$name $url" } }

    @Test
    fun `a file that shows up opens once by itself, the computer is told, and the list emptying closes nothing`() {
        live = Workspaces().after("caps", caps)
        watch()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), sent)
        live = live.after("view", film)
        compose.waitForIdle()
        assertEquals(listOf("n vt $id"), sent)
        assertEquals(listOf("one film.mkv http://100.64.0.7:8225/m/$id"), shown)
        live = live.after("view", """{"v":[]}""")
        compose.waitForIdle()
        live = live.after("view", film)
        compose.waitForIdle()
        assertEquals("the same file does not open twice", 1, shown.size)
        assertEquals(1, sent.size)
    }

    @Test
    fun `a PDF goes to the phone's own reader instead of the viewer`() {
        live = Workspaces().after("caps", caps).after("view", film.replace("video", "pdf").replace("one film.mkv", "paper.pdf"))
        watch()
        compose.waitForIdle()
        assertEquals(listOf("paper.pdf http://100.64.0.7:8225/m/$id"), pdfs)
        assertEquals(emptyList<String>(), shown)
        assertEquals(listOf("n vt $id"), sent)
    }

    @Test
    fun `nothing opens for a computer that does not hand files out, or that gives no address`() {
        live = Workspaces().after("caps", """{"v":1,"sess":1}""").after("view", film)
        watch()
        compose.waitForIdle()
        live = Workspaces().after("caps", """{"v":1,"sess":1,"view":1}""").after("view", film)
        compose.waitForIdle()
        assertEquals(emptyList<String>(), sent + shown + pdfs)
    }

    private fun webView(v: View = compose.activity.window.decorView): WebView? =
        v as? WebView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { webView(g.getChildAt(it)) } }

    @Test
    fun `the viewer shows the file in a web view under its name, plays without a tap, turns on its side and goes back`() {
        var backs = 0
        compose.setContent { ViewerScreen("one film.mkv", "http://100.64.0.7:8225/m/$id", { null }) { backs++ } }
        compose.waitForIdle()
        compose.onNodeWithText("one film.mkv").assertIsDisplayed()
        val web = webView()!!
        assertEquals("http://100.64.0.7:8225/m/$id", shadowOf(web).lastLoadedUrl)
        assertFalse(web.settings.mediaPlaybackRequiresUserGesture)
        assertTrue(web.settings.builtInZoomControls && !web.settings.displayZoomControls)
        assertFalse("a file needs no scripts", web.settings.javaScriptEnabled)
        val before = compose.activity.requestedOrientation
        compose.onNodeWithContentDescription("Girar la pantalla").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, compose.activity.requestedOrientation)
        compose.onNodeWithContentDescription("Girar la pantalla").performClick()
        compose.waitForIdle()
        assertEquals(before, compose.activity.requestedOrientation)
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, backs)
        compose.onNodeWithContentDescription("Siguiente").assertDoesNotExist()
    }

    @Test
    fun `the list of a folder is read, and anything odd in it is left out`() {
        assertEquals(ViewFolder(1, listOf("a.png", "b c.mp4")), ViewerLink.folder("""{"i":1,"f":[{"n":"a.png","k":"image"},{"n":"b c.mp4","k":"video"}]}"""))
        assertEquals(ViewFolder(0, listOf("a.png")), ViewerLink.folder("""{"i":0,"f":[{"n":"a.png","k":"image"},{"n":"../x.png","k":"image"},{"n":"","k":"image"},{"n":"p.pdf","k":"pdf"},7]}"""))
        for (bad in listOf("not json", "[]", """{"i":0}""", """{"i":2,"f":[{"n":"a.png","k":"image"}]}""", """{"i":-1,"f":[{"n":"a.png","k":"image"}]}""", """{"f":[{"n":"a.png","k":"image"}]}"""))
            assertNull(bad, ViewerLink.folder(bad))
        assertEquals("http://100.64.0.7:8225/m/$id/f/b%20c%2B%C3%B1.mp4", ViewerLink.beside("http://100.64.0.7:8225/m/$id", "b c+ñ.mp4"))
    }

    @Test
    fun `the list is asked for beside the file, and a computer that gives none gives nothing`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = File(context.cacheDir, "shelf/$id").apply { mkdirs() }
        File(dir, "ls").writeText("""{"i":0,"f":[{"n":"a.png","k":"image"},{"n":"b.png","k":"image"}]}""")
        val at = dir.toURI().toString().trimEnd('/')
        assertEquals(ViewFolder(0, listOf("a.png", "b.png")), kotlinx.coroutines.runBlocking { ViewerLink.fetch(at) })
        assertNull(kotlinx.coroutines.runBlocking { ViewerLink.fetch("$at/nowhere") })
    }

    @Test
    fun `with other photos and films in the folder the viewer goes to the next and the previous one, round and round`() {
        val url = "http://100.64.0.7:8225/m/$id"
        compose.setContent { ViewerScreen("b.png", url, { ViewFolder(1, listOf("a.png", "b.png", "c d.mp4")) }) {} }
        compose.waitForIdle()
        val web = webView()!!
        assertEquals(url, shadowOf(web).lastLoadedUrl)
        compose.onNodeWithText("b.png").assertIsDisplayed()
        compose.onNodeWithContentDescription("Siguiente").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals("$url/f/c%20d.mp4", shadowOf(web).lastLoadedUrl)
        compose.onNodeWithText("c d.mp4").assertIsDisplayed()
        compose.onNodeWithContentDescription("Siguiente").performClick()
        compose.waitForIdle()
        assertEquals("$url/f/a.png", shadowOf(web).lastLoadedUrl)
        compose.onNodeWithContentDescription("Anterior").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals("$url/f/c%20d.mp4", shadowOf(web).lastLoadedUrl)
        compose.onNodeWithText("c d.mp4").assertIsDisplayed()
    }

    @Test
    fun `a folder with nothing else shows no way on, and another file handed over takes the place of the one shown`() {
        var url by mutableStateOf("http://100.64.0.7:8225/m/$id")
        compose.setContent { ViewerScreen("a.png", url, { ViewFolder(0, listOf("a.png")) }) {} }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Siguiente").assertDoesNotExist()
        compose.onNodeWithContentDescription("Anterior").assertDoesNotExist()
        url = "http://100.64.0.7:8225/m/${id.reversed()}"
        compose.waitForIdle()
        assertEquals(url, shadowOf(webView()!!).lastLoadedUrl)
    }

    @Test
    fun `a PDF is fetched whole and handed to another app to read, under a safe name`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // the provider remembers, for the whole run, the cache folder of the first test that used it; each test has its own
        org.robolectric.util.ReflectionHelpers.getStaticField<MutableMap<String, Any>>(androidx.core.content.FileProvider::class.java, "sCache").clear()
        val source = File(context.cacheDir, "source.bin").apply { writeBytes(byteArrayOf(37, 80, 68, 70)) }
        ViewFiles(context) { it() }.open("../my paper?.pdf", source.toURI().toString())
        val intent = shadowOf(context as android.app.Application).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/pdf", intent.type)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("content://${context.packageName}.files/outgoing/.._my_paper_.pdf", intent.data.toString())
        assertEquals(4L, File(context.cacheDir, "outgoing/.._my_paper_.pdf").length())
        ViewFiles(context) { it() }.open("gone.pdf", File(context.cacheDir, "nope.bin").toURI().toString())
        assertNull("a file that could not be fetched opens nothing", shadowOf(context).nextStartedActivity)
        assertEquals("x.pdf", ViewFiles.safe("x"))
    }
}

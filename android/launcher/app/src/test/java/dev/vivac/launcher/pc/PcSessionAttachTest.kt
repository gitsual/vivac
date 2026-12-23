package dev.vivac.launcher.pc

import android.graphics.RectF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.theme.Glyph
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The session screen's attach button, its attachments and their sending; and copying the session's text. */
@RunWith(AndroidJUnit4::class)
class PcSessionAttachTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val tmp = TemporaryFolder()

    private val w = "0xabc:7"
    private val a = "00000000000000a1"
    private val b = "00000000000000b2"
    private val sent = mutableListOf<String>()
    private val losses = mutableListOf<() -> Unit>()
    private val session = NativeSession(sure = { line, lost -> sent.add(line).also { losses += lost } }) { sent.add(it) }
    private var model by mutableStateOf(Workspaces())
    private val copied = mutableListOf<String>()

    private val asked = mutableListOf<MediaPick>()
    private var chosen = listOf("content://m/1", "content://m/2")
    private val uploads = HashMap<String, CompletableDeferred<Upload>>()
    private val port = AttachPort(
        { what, got -> asked += what; got(chosen) },
        prepare = { src, _ -> Prep.Ok(Prepared(tmp.newFile(), "mp4", src.substringAfterLast('/') + ".mp4")) },
        upload = { f, pct -> pct(40); uploads.getOrPut(f.name) { CompletableDeferred() }.await() },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    private fun hear(line: String) { session.hear(line); model = session.model.value; compose.waitForIdle() }

    private fun show(caps: String = """{"v":1,"sess":1,"send":1,"media":1}""", agent: String = "claude", state: String = "turn", attach: AttachPort? = port, term: Boolean = true) {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $caps")
        session.hear("""sess {"s":[{"w":"$w","a":"0xabc","ws":12,"agent":"$agent","state":"$state","title":"api","last":"","dir":"~/proj"}]}""")
        if (term) session.hear("""term {"w":"$w","l":["make","built"]}""")
        sent.clear()
        model = session.model.value
        compose.setContent { PcSessionScreen(model, w, session, true, onSelect = {}, onBack = {}, voice = null, attach = attach, onCopy = { copied += it }) }
    }

    private fun attach(what: String) {
        compose.onNodeWithContentDescription("Adjuntar").performClick()
        compose.onNodeWithText(what).performClick()
        compose.waitForIdle()
    }
    private fun stored(name: String, id: String) { uploads.getValue(name).complete(Upload.Ok(id)); compose.waitForIdle() }

    @Test
    fun `the attach button is there only for a computer that takes media, an agent that reads it and a phone that can pick`() {
        show()
        compose.onNodeWithContentDescription("Adjuntar").assertIsEnabled()
    }

    @Test
    fun `a computer that stores any file offers Archivos too`() {
        show(caps = """{"v":1,"sess":1,"send":1,"media":1,"files":1}""")
        compose.onNodeWithContentDescription("Adjuntar").performClick()
        listOf("Fotos", "Vídeos", "Audio", "Archivos", "Cámara").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Archivos").performClick()
        compose.waitForIdle()
        assertEquals(listOf(MediaPick.FILES), asked)
    }

    @Test
    fun `no attach button on an older computer`() {
        show(caps = """{"v":1,"sess":1,"send":1}""")
        compose.onNodeWithContentDescription("Adjuntar").assertDoesNotExist()
    }

    @Test
    fun `no attach button for hermes, nor without a way to pick`() {
        show(agent = "hermes")
        compose.onNodeWithContentDescription("Adjuntar").assertDoesNotExist()
    }

    @Test
    fun `no attach button without a chooser`() {
        show(attach = null)
        compose.onNodeWithContentDescription("Adjuntar").assertDoesNotExist()
    }

    @Test
    fun `the button opens the kinds of media, and a kind opens its chooser`() {
        show()
        compose.onNodeWithContentDescription("Adjuntar").performClick()
        listOf("Fotos", "Vídeos", "Audio", "Cámara").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("Archivos").assertDoesNotExist()
        compose.onNodeWithText("Vídeos").performClick()
        compose.waitForIdle()
        assertEquals(listOf(MediaPick.VIDEOS), asked)
        compose.onNodeWithText("Fotos").assertDoesNotExist()
        compose.onAllNodesWithTag("attach-chip").assertCountEquals(2)
        compose.onNodeWithContentDescription("1.mp4: 40 %").assertExists()
    }

    @Test
    fun `the message waits for its uploads, then goes as its text and its files, without a separate Enter`() {
        show()
        attach("Vídeos")
        compose.onNodeWithTag("composer").performTextInput("mira esto")
        compose.onNodeWithContentDescription("Enviar").assertIsNotEnabled()
        stored("1.mp4", a)
        compose.onNodeWithContentDescription("Enviar").assertIsNotEnabled()
        stored("2.mp4", b)
        compose.onNodeWithContentDescription("1.mp4: Listo").assertExists()
        compose.onNodeWithContentDescription("Enviar").assertIsEnabled().performClick()
        assertEquals(listOf("s t $w mira esto", "s a $w $a,$b"), sent)
        compose.onAllNodesWithTag("attach-chip").assertCountEquals(0)
        hear("""att {"w":"$w","ok":1}""")
        compose.onAllNodesWithTag("attach-chip").assertCountEquals(0)
    }

    @Test
    fun `files alone are a message, also while the agent works`() {
        show(state = "working")
        compose.onNodeWithContentDescription("Detener (Esc)").assertExists()
        chosen = listOf("content://m/1")
        attach("Audio")
        stored("1.mp4", a)
        compose.onNodeWithContentDescription("Detener (Esc)").assertDoesNotExist()
        compose.onNodeWithContentDescription("Enviar").performClick()
        assertEquals(listOf("s a $w $a"), sent)
    }

    @Test
    fun `with the field mirroring the prompt, the text is already there and only the files are sent`() {
        show(caps = """{"v":1,"sess":1,"send":1,"edit":1,"media":1}""")
        hear("""term {"w":"$w","l":["make"],"in":""}""")
        chosen = listOf("content://m/1")
        attach("Fotos")
        stored("1.mp4", a)
        compose.onNodeWithTag("composer").performTextInput("hola")
        compose.onNodeWithContentDescription("Enviar").performClick()
        assertEquals(listOf("s e $w 0 hola", "s a $w $a"), sent)
    }

    @Test
    fun `attachments the agent did not take come back with the reason, and the link dropping brings them back too`() {
        show()
        chosen = listOf("content://m/1")
        attach("Fotos")
        stored("1.mp4", a)
        compose.onNodeWithContentDescription("Enviar").performClick()
        hear("""att {"w":"$w","ok":0,"why":"paste"}""")
        compose.onAllNodesWithTag("attach-chip").assertCountEquals(1)
        compose.onNodeWithText("El agente no tomó los adjuntos").assertExists()
        compose.onNodeWithContentDescription("Enviar").performClick()
        losses.last()()
        compose.waitForIdle()
        compose.onAllNodesWithTag("attach-chip").assertCountEquals(1)
    }

    @Test
    fun `a chip is removed with its cross, and a failed one is sent again with a tap`() {
        show()
        attach("Vídeos")
        uploads.remove("1.mp4")!!.complete(Upload.Failed)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("1.mp4: Sin conexión con el ordenador · toca para reintentar").performClick()
        compose.onNodeWithContentDescription("1.mp4: 40 %").assertExists()
        compose.onNodeWithContentDescription("Quitar 2.mp4").performClick()
        compose.onAllNodesWithTag("attach-chip").assertCountEquals(1)
    }

    @Test
    fun `an attachment reads as its name and where it is`() {
        val f = Prepared(tmp.newFile(), "jpg", "playa.jpg")
        assertEquals("Preparando", attachLabel(Attachment(1, MediaKind.PHOTO, "Foto", AttachState.Preparing)))
        assertEquals("7 %", attachLabel(Attachment(1, MediaKind.PHOTO, "Foto", AttachState.Uploading(7))))
        assertEquals("Listo", attachLabel(Attachment(1, MediaKind.PHOTO, "Foto", AttachState.Ready(a))))
        assertEquals("Formato no admitido", attachLabel(Attachment(1, MediaKind.PHOTO, "Foto", AttachState.Failed("Formato no admitido"))))
        assertEquals("Sin red · toca para reintentar", attachLabel(Attachment(1, MediaKind.PHOTO, "Foto", AttachState.Failed("Sin red"), f)))
        assertEquals(listOf(Glyph.IMAGE, Glyph.VIDEO, Glyph.NOTE, Glyph.FOLDER), MediaKind.entries.map(::mediaGlyph))
        assertEquals(listOf(Glyph.IMAGE, Glyph.VIDEO, Glyph.NOTE, Glyph.FOLDER, Glyph.CAMERA), MediaPick.entries.map(::pickGlyph))
        for (d in listOf(Glyph.CLIP, Glyph.IMAGE, Glyph.VIDEO, Glyph.NOTE, Glyph.CAMERA)) {
            val box = RectF()
            PathParser().parsePathString(d).toPath().asAndroidPath().computeBounds(box, true)
            assertTrue(d, box.width() > 0f && box.left >= 0f && box.right <= 24f && box.top >= 0f && box.bottom <= 24f)
        }
    }

    private val talk = """hist {"w":"$w","all":[{"id":"1","r":"u","t":"arregla el test"},{"id":"2","r":"a","t":"Hecho: **dos** cambios."},{"id":"3","r":"t","t":"Bash · ls -la"}]}"""

    @Test
    fun `a long press on a message of the conversation copies its text, as it was written`() {
        show(caps = """{"v":1,"sess":1,"send":1,"hist":1}""")
        hear(talk)
        compose.onNodeWithTag("hist-u").performTouchInput { longClick() }
        compose.onNodeWithTag("hist-a").performTouchInput { longClick() }
        compose.onNodeWithTag("hist-t-cmd").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(listOf("arregla el test", "Hecho: **dos** cambios.", "Bash · ls -la"), copied)
    }

    @Test
    fun `a long press on the terminal copies what its screen shows`() {
        show()
        compose.onNodeWithTag("terminal").performTouchInput { longClick() }
        assertEquals(listOf("make\nbuilt"), copied)
        compose.onNodeWithTag("terminal").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals(2, copied.size)
    }

    @Test
    fun `nothing to copy from a terminal that has no text yet`() {
        show(term = false)
        compose.onNodeWithTag("terminal").performTouchInput { longClick() }
        assertTrue(copied.isEmpty())
    }
}

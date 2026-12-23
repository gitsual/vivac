package dev.vivac.launcher.pc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What is attached to a message: each file from picked to stored on the computer, and what happens when it is sent. */
class AttachmentsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val id = "0123456789abcdef"
    private val w = "0xabc:7"
    private val picker = MediaPicker { _, _ -> }

    /** What the fake phone prepares for each source, and what the fake computer answers to each upload. */
    private val prepared = HashMap<String, CompletableDeferred<Prep>>()
    private val uploads = HashMap<String, CompletableDeferred<Upload>>()
    private val progress = HashMap<String, (Int) -> Unit>()
    private fun port() = AttachPort(
        picker,
        prepare = { src, _ -> prepared.getOrPut(src) { CompletableDeferred() }.await() },
        upload = { p, pct -> progress[p.name] = pct; uploads.getOrPut(p.name) { CompletableDeferred() }.await() },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )
    private fun file(name: String): Prepared = Prepared(tmp.newFile(name).apply { writeBytes(ByteArray(10)) }, "jpg", name)
    private fun Attachments.states() = items.value.map { it.state }

    @Test
    fun `a picked file is prepared, then uploaded with its progress, then ready under the computer's id`() {
        val port = port(); val box = Attachments()
        port.add(box, MediaKind.PHOTO, listOf("content://a"))
        assertEquals(listOf(AttachState.Preparing), box.states())
        assertEquals("Foto", box.items.value.single().name)
        assertTrue(box.busy); assertTrue(box.readyIds().isEmpty())
        val f = file("playa.jpg")
        prepared.getValue("content://a").complete(Prep.Ok(f))
        assertEquals(listOf(AttachState.Uploading(0)), box.states())
        assertEquals("playa.jpg", box.items.value.single().name)
        progress.getValue("playa.jpg")(46)
        assertEquals(listOf(AttachState.Uploading(46)), box.states())
        uploads.getValue("playa.jpg").complete(Upload.Ok(id))
        assertEquals(listOf(AttachState.Ready(id)), box.states())
        assertFalse(box.busy)
        assertEquals(listOf(id), box.readyIds())
        assertTrue("the file stays until the message is known to be sent", f.file.exists())
    }

    @Test
    fun `each way an attachment can fail says why in the person's words`() {
        val port = port(); val box = Attachments()
        port.add(box, MediaKind.VIDEO, listOf("a", "b", "c", "d", "e", "f"))
        prepared.getValue("a").complete(Prep.No("Formato no admitido"))
        listOf("b", "c", "d", "e", "f").forEach { prepared.getValue(it).complete(Prep.Ok(file(it))) }
        uploads.getValue("b").complete(Upload.No("space"))
        uploads.getValue("c").complete(Upload.No("size"))
        uploads.getValue("d").complete(Upload.No("off"))
        uploads.getValue("e").complete(Upload.No("type"))
        uploads.getValue("f").complete(Upload.Failed)
        assertEquals(
            listOf("Formato no admitido", "El ordenador no tiene espacio", "Demasiado grande", "El enlace está apagado", "Formato no admitido", "Sin conexión con el ordenador"),
            box.states().map { (it as AttachState.Failed).why },
        )
        assertFalse(box.busy)
        assertTrue(box.readyIds().isEmpty())
    }

    @Test
    fun `a failed upload is sent again with a tap, a file that could not be read is not`() {
        val port = port(); val box = Attachments()
        port.add(box, MediaKind.AUDIO, listOf("a", "b"))
        prepared.getValue("a").complete(Prep.Ok(file("nota.ogg")))
        prepared.getValue("b").complete(Prep.No("No se pudo leer el archivo"))
        uploads.remove("nota.ogg")!!.complete(Upload.Failed)
        val (first, second) = box.items.value
        port.retry(box, second.key)
        assertTrue(box.states()[1] is AttachState.Failed)
        port.retry(box, first.key)
        assertEquals(AttachState.Uploading(0), box.states()[0])
        uploads.getValue("nota.ogg").complete(Upload.Ok(id))
        assertEquals(AttachState.Ready(id), box.states()[0])
        // A tap on one that is not failed does nothing.
        port.retry(box, first.key)
        assertEquals(AttachState.Ready(id), box.states()[0])
        port.retry(box, 9999)
    }

    @Test
    fun `removing an attachment drops it, its file and what was still on its way`() {
        val port = port(); val box = Attachments()
        port.add(box, MediaKind.PHOTO, listOf("a", "b"))
        val f = file("a.jpg")
        prepared.getValue("a").complete(Prep.Ok(f))
        val (first, second) = box.items.value
        port.remove(box, first.key)
        assertEquals(listOf(second.key), box.items.value.map { it.key })
        assertFalse(f.file.exists())
        // Its upload answering late changes nothing.
        uploads.getValue("a.jpg").complete(Upload.Ok(id))
        assertEquals(listOf(AttachState.Preparing), box.states())
        port.remove(box, second.key)
        prepared.getValue("b").complete(Prep.Ok(file("b.jpg")))
        assertTrue(box.items.value.isEmpty())
    }

    @Test
    fun `a message carries eight files at most, and says so`() {
        val port = port(); val box = Attachments()
        port.add(box, MediaKind.PHOTO, List(6) { "a$it" })
        assertNull(box.notice.value)
        port.add(box, MediaKind.PHOTO, List(5) { "b$it" })
        assertEquals(8, box.items.value.size)
        assertEquals("Como mucho 8 adjuntos por mensaje", box.notice.value)
        port.add(box, MediaKind.PHOTO, emptyList())
        assertEquals(8, box.items.value.size)
    }

    private fun ready(port: AttachPort, box: Attachments, name: String, mediaId: String): Prepared {
        val f = file(name)
        port.add(box, MediaKind.PHOTO, listOf(name))
        prepared.getValue(name).complete(Prep.Ok(f))
        uploads.getValue(name).complete(Upload.Ok(mediaId))
        return f
    }

    @Test
    fun `sent attachments leave the message, and their files go once the computer says they went`() {
        val port = port(); val box = Attachments()
        val f = ready(port, box, "a.jpg", id)
        port.add(box, MediaKind.PHOTO, listOf("slow"))
        assertEquals(listOf(id), box.sent())
        assertEquals("what is not ready stays for the next message", listOf(AttachState.Preparing), box.states())
        assertTrue(f.file.exists())
        box.landed(Att(w, true, "", 1))
        assertFalse(f.file.exists())
        assertNull(box.notice.value)
        assertTrue(box.sent().isEmpty())
    }

    @Test
    fun `attachments the agent did not take come back, with the reason`() {
        val port = port(); val box = Attachments()
        ready(port, box, "a.jpg", id)
        box.sent()
        box.landed(Att(w, false, "paste", 1))
        assertEquals(listOf(AttachState.Ready(id)), box.states())
        assertEquals("El agente no tomó los adjuntos", box.notice.value)
        // The same word heard again (the screen was drawn again) is not a new one.
        box.sent()
        box.landed(Att(w, false, "paste", 1))
        assertTrue(box.items.value.isEmpty())
        box.landed(Att(w, false, "gone", 2))
        assertEquals("La sesión ya no admite adjuntos", box.notice.value)
        assertEquals(listOf(AttachState.Ready(id)), box.states())
    }

    @Test
    fun `files the computer no longer holds come back to be uploaded again`() {
        val port = port(); val box = Attachments()
        ready(port, box, "a.jpg", id)
        box.sent()
        box.landed(Att(w, false, "missing", 1))
        assertEquals("El ordenador ya no tenía los archivos: toca para subirlos otra vez", box.notice.value)
        assertTrue(box.states().single() is AttachState.Failed)
        uploads.remove("a.jpg")
        port.retry(box, box.items.value.single().key)
        assertEquals(listOf(AttachState.Uploading(0)), box.states())
        // Adding or removing something clears the old notice.
        port.remove(box, box.items.value.single().key)
        assertNull(box.notice.value)
    }

    @Test
    fun `the link dropping with the message unread brings its attachments back`() {
        val port = port(); val box = Attachments()
        ready(port, box, "a.jpg", id)
        box.sent()
        box.unsent()
        assertEquals(listOf(AttachState.Ready(id)), box.states())
        box.unsent()
        assertEquals(1, box.items.value.size)
    }

    @Test
    fun `each kind of media has its name, its noun and what Android calls it`() {
        assertEquals(listOf("Fotos", "Vídeos", "Audio", "Archivos", "Cámara"), MediaPick.entries.map { it.label })
        assertEquals(listOf(MediaKind.PHOTO, MediaKind.VIDEO, MediaKind.AUDIO, MediaKind.FILE, MediaKind.PHOTO), MediaPick.entries.map { it.kind })
        assertEquals(listOf("Foto", "Vídeo", "Audio", "Archivo"), MediaKind.entries.map { it.noun })
    }
}

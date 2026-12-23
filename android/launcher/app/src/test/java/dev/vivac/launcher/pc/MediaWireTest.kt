package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The wire of media for an agent: the upload line and its answer, the attach order, the capability and `n att`. */
@RunWith(AndroidJUnit4::class)
class MediaWireTest {
    private val w = "0xabc:7"
    private val id = "0123456789abcdef"

    @Test
    fun `an upload announces its kind and its size, only for a kind on the list and a size that fits`() {
        assertEquals("s u jpg 1200", Pad.upload("jpg", 1200))
        assertEquals("s u mp4 ${Pad.MEDIA_CAP}", Pad.upload("mp4", Pad.MEDIA_CAP.toLong()))
        // Any other file goes by its plain extension; what is no plain extension does not go.
        assertEquals("s u xml 10", Pad.upload("xml", 10))
        listOf("XML", "tar.gz", "part", "abcdefghijk", "", "a_b").forEach { assertNull(it, Pad.upload(it, 10)) }
        assertNull(Pad.upload("jpg", 0))
        assertNull(Pad.upload("jpg", Pad.MEDIA_CAP + 1L))
    }

    @Test
    fun `the computer's answer to an upload is the file's id, or why it was refused`() {
        assertEquals(Upload.Ok(id), Pad.uploaded("up ok $id"))
        assertEquals(Upload.No("space"), Pad.uploaded("up no space"))
        assertEquals(Upload.No("type"), Pad.uploaded("up no type"))
        // Anything else is not an answer: a late pong, an id that is not one, a reason it does not know.
        assertNull(Pad.uploaded("pong"))
        assertNull(Pad.uploaded("up ok ../../etc"))
        assertNull(Pad.uploaded("up no because"))
        assertNull(Pad.uploaded(null))
    }

    @Test
    fun `a kind of file gives the extension it travels with, and none for what the computer would refuse`() {
        assertEquals("mp4", Pad.mediaExt("video/mp4"))
        assertEquals("mov", Pad.mediaExt("video/quicktime"))
        assertEquals("webm", Pad.mediaExt("video/webm"))
        assertEquals("mkv", Pad.mediaExt("video/x-matroska"))
        assertEquals("3gp", Pad.mediaExt("video/3gpp"))
        assertEquals("mp3", Pad.mediaExt("audio/mpeg"))
        assertEquals("m4a", Pad.mediaExt("audio/mp4"))
        assertEquals("ogg", Pad.mediaExt("AUDIO/OGG; codecs=opus"))
        assertEquals("wav", Pad.mediaExt("audio/x-wav"))
        assertEquals("flac", Pad.mediaExt("audio/flac"))
        assertEquals("amr", Pad.mediaExt("audio/amr"))
        assertEquals("aac", Pad.mediaExt("audio/aac"))
        assertEquals("opus", Pad.mediaExt("audio/opus"))
        assertNull(Pad.mediaExt("application/pdf"))
        assertNull(Pad.mediaExt(null))
        Pad.MEDIA_TYPES.values.forEach { assertTrue(it, it in Pad.MEDIA_EXT) }
    }

    @Test
    fun `attaching names the window and the stored files, eight at most`() {
        assertEquals("s a $w $id,${id.reversed()}", Pad.attach(w, listOf(id, id.reversed())))
        assertNull(Pad.attach("nope", listOf(id)))
        assertNull(Pad.attach(w, emptyList()))
        assertNull(Pad.attach(w, listOf("../x")))
        assertNull(Pad.attach(w, List(9) { id }))
    }

    @Test
    fun `the capability is off until the computer says it takes media`() {
        assertFalse(SessionModel.caps("""{"v":1,"send":1}""")!!.media)
        assertTrue(SessionModel.caps("""{"v":1,"send":1,"media":1}""")!!.media)
    }

    @Test
    fun `the computer's word on an attachment is kept with its window, each one told apart from the last`() {
        assertTrue(Pad.inbound("""n att {"w":"$w","ok":1}""") is Inbound.Native)
        val first = Workspaces().after("att", """{"w":"$w","ok":1}""")
        assertEquals(Att(w, true, "", 1), first.att)
        val second = first.after("att", """{"w":"$w","ok":0,"why":"paste"}""")
        assertEquals(Att(w, false, "paste", 2), second.att)
        // A line that makes no sense changes nothing.
        assertEquals(second, second.after("att", """{"w":"nope","ok":1}"""))
        assertEquals(second, second.after("att", "{"))
    }

    private val sent = mutableListOf<String>()
    private val losses = mutableListOf<() -> Unit>()
    private val session = NativeSession(sure = { line, lost -> sent.add(line).also { losses += lost } }) { sent.add(it) }

    @Test
    fun `the session attaches only on a computer that takes media, and is told when the line drops`() {
        session.setOnline(true); session.setVisible(true)
        session.hear("""caps {"v":1,"sess":1,"send":1}""")
        sent.clear()
        assertFalse(session.attach(w, listOf(id)) {})
        assertTrue(sent.isEmpty())
        session.hear("""caps {"v":1,"sess":1,"send":1,"media":1}""")
        var lost = 0
        assertTrue(session.attach(w, listOf(id)) { lost++ })
        assertEquals(listOf("s a $w $id"), sent)
        losses.single()()
        assertEquals(1, lost)
        assertFalse(session.attach(w, emptyList()) {})
    }

    @Test
    fun `a prompt just sent is the same as the computer's copy of it with its attachments`() {
        assertEquals("mira esto", SessionModel.bare(" mira esto [Image #1] /home/u/.local/share/vivac/media/m-$id.mp4 "))
        assertEquals("mira no", SessionModel.bare("mira [Image #2] no"))
        assertEquals("a b", SessionModel.bare("a [Image #12]  b"))
        var m = Workspaces().after("hist", """{"w":"$w","all":[{"id":"1","r":"a","t":"hola"}]}""").echoed(w, "mira esto")
        assertTrue(m.hist!!.entries.last().pending)
        m = m.after("hist", """{"w":"$w","add":[{"id":"2","r":"u","t":"mira esto [Image #1]"}]}""")
        assertEquals(listOf("hola", "mira esto [Image #1]"), m.hist!!.entries.map { it.t })
    }
}

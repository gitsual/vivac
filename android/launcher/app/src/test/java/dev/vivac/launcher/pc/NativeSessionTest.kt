package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeSessionTest {
    private val sent = mutableListOf<String>()
    private val session = NativeSession { sent.add(it) }

    @Test
    fun `it subscribes only while the page is visible and the computer is online, and says so once`() {
        session.setVisible(true)
        assertEquals(emptyList<String>(), sent)
        session.setOnline(true)
        session.setOnline(true)
        session.setVisible(true)
        assertEquals(listOf("n on"), sent)
        session.setVisible(false)
        session.setVisible(false)
        assertEquals(listOf("n on", "n off"), sent)
    }

    @Test
    fun `after a reconnect, still on the page, it subscribes again`() {
        session.setOnline(true)
        session.setVisible(true)
        session.setOnline(false)
        session.setOnline(true)
        assertEquals(listOf("n on", "n off", "n on"), sent)
    }

    @Test
    fun `a fast reconnect that the state never showed as offline still subscribes again`() {
        session.setVisible(true)
        session.setOnline(true, epoch = 1)
        session.setOnline(true, epoch = 1)
        session.setOnline(true, epoch = 2)
        assertEquals(listOf("n on", "n on"), sent)
    }

    @Test
    fun `asking for a swap sends the line, and the model only changes when the computer answers`() {
        session.hear("""snap {"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[]}]}""")
        session.swap()
        assertEquals(listOf("n swap"), sent)
        assertEquals(11, session.model.value.set)
        session.hear("""snap {"set":1,"shown":3,"focus":"","ws":[{"id":1,"windows":[]}]}""")
        assertEquals(1, session.model.value.set)
    }

    @Test
    fun `hidden or offline it never speaks`() {
        session.setOnline(true)
        session.setOnline(false)
        session.setVisible(false)
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `what the computer says is applied to the model, and nonsense is not`() {
        session.hear("""snap {"set":11,"shown":12,"focus":"0xa1","ws":[{"id":11,"windows":[{"a":"0xa1","c":"k","t":"t"}]}]}""")
        assertEquals(12, session.model.value.shown)
        session.hear("""meta {"shown":11,"focus":""}""")
        assertEquals(11, session.model.value.shown)
        val before = session.model.value
        session.hear("nonsense")
        session.hear("ws {")
        assertEquals(before, session.model.value)
    }

    @Test
    fun `it says which desktop the page looks at after subscribing, and again when it changes or reconnects`() {
        session.view(13)
        assertEquals(emptyList<String>(), sent)
        session.setOnline(true)
        session.setVisible(true)
        assertEquals(listOf("n on", "n ws 13"), sent)
        session.view(13)
        session.view(14)
        assertEquals(listOf("n on", "n ws 13", "n ws 14"), sent)
        session.setVisible(false)
        session.view(15)
        assertEquals("n off", sent.last())
        session.setVisible(true)
        assertEquals(listOf("n on", "n ws 13", "n ws 14", "n off", "n on", "n ws 15"), sent)
    }

    @Test
    fun `the terminal text the computer sends lands in the model`() {
        session.hear("""snap {"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[{"a":"0xa1","c":"kitty","t":"t"}]}]}""")
        session.hear("""text {"t":[{"a":"0xa1","l":["${'$'} ls"]}]}""")
        assertEquals(listOf("${'$'} ls"), session.model.value.text["0xa1"])
    }

    private val caps = """caps {"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude","codex"]}"""
    private val w = "0xabc:7"

    private fun live() { session.setOnline(true); session.setVisible(true); sent.clear() }

    @Test
    fun `the pin waits for caps, goes once, is re-sent per epoch and removed on unpin`() {
        session.setOnline(true, epoch = 1); session.setVisible(true)
        session.pin(w)
        assertEquals(listOf("n on"), sent)
        session.hear(caps)
        assertEquals(listOf("n on", "n pin $w"), sent)
        session.hear(caps)
        session.pin(w)
        assertEquals(listOf("n on", "n pin $w"), sent)
        session.setOnline(true, epoch = 2)
        assertEquals(null, session.model.value.caps)
        session.hear(caps)
        assertEquals(listOf("n on", "n pin $w", "n on", "n pin $w"), sent)
        session.pin(null)
        session.pin(null)
        assertEquals("n pin -", sent.last())
        assertEquals(5, sent.size)
    }

    @Test
    fun `an invalid window is never pinned and an old PC never sees a pin`() {
        live()
        session.hear("""caps {"v":1}""")
        session.pin(w)
        session.pin("bad")
        session.pin(null)
        assertEquals(emptyList<String>(), sent)
        session.hear(caps)
        session.pin("bad")
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `S8 the s verbs need the link on and the caps for them`() {
        live()
        session.key(w, "esc"); session.text(w, "ls"); session.launch("claude", 0); session.requestDirs()
        assertEquals(emptyList<String>(), sent)
        session.hear(caps)
        session.key(w, "3", "a1b2c3d4"); session.text(w, "ls"); session.launch("codex", 1); session.requestDirs()
        assertEquals(listOf("s k $w 3 a1b2c3d4", "s t $w ls", "s new codex 1", "n dirs"), sent)
        sent.clear()
        session.launch("hermes", 1); session.launch("bash", 1); session.key(w, "ctrl+q")
        assertEquals(emptyList<String>(), sent)
        session.setOnline(false)
        sent.clear()
        session.key(w, "esc"); session.requestDirs()
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `an edit goes only to a computer that says it takes them`() {
        live()
        session.hear(caps)
        session.edit(w, 1, "a")
        assertEquals(emptyList<String>(), sent)
        session.hear("""caps {"v":1,"sess":1,"send":1,"edit":1}""")
        session.edit(w, 1, "a")
        assertEquals(listOf("s e $w 1 a"), sent)
    }

    @Test
    fun `send off in caps, or no launch or dirs, refuses each verb`() {
        live()
        session.hear("""caps {"v":1,"sess":1,"launch":["claude"]}""")
        session.key(w, "esc"); session.text(w, "x"); session.requestDirs(); session.launch("codex", 0)
        assertEquals(emptyList<String>(), sent)
        session.launch("claude", 0)
        assertEquals(listOf("s new claude 0"), sent)
    }

    @Test
    fun `voice goes only with caps send, as its line and bytes`() {
        val voices = mutableListOf<Pair<String, Int>>()
        val s = NativeSession(sendVoice = { win, wav -> voices += win to wav.size }, send = { sent.add(it) })
        s.setOnline(true); s.setVisible(true)
        s.voice(w, ByteArray(5))
        s.hear("""caps {"sess":1}""")
        s.voice(w, ByteArray(5))
        assertEquals(emptyList<Pair<String, Int>>(), voices)
        s.hear(caps)
        s.voice(w, ByteArray(5))
        s.voice("bad", ByteArray(5))
        assertEquals(listOf(w to 5), voices)
    }

    @Test
    fun `the default voice sink does nothing`() {
        live()
        session.hear(caps)
        session.voice(w, ByteArray(5))
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `edit and text say whether the line was accepted`() {
        var taking = false
        val s = NativeSession { taking }
        s.setOnline(true)
        assertFalse("no capabilities yet", s.text("0xabc:7", "ls"))
        s.hear("""caps {"v":1,"sess":1,"send":1,"edit":1}""")
        assertFalse(s.text("0xabc:7", "ls"))
        assertFalse(s.edit("0xabc:7", 0, "ls"))
        taking = true
        assertTrue(s.text("0xabc:7", "ls"))
        assertTrue(s.edit("0xabc:7", 0, "ls"))
        assertTrue("nothing to write is nothing pending", s.edit("0xabc:7", 0, ""))
    }
}

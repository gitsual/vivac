package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeSessionTest {
    private val sent = mutableListOf<String>()
    private val session = NativeSession { sent += it }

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
}

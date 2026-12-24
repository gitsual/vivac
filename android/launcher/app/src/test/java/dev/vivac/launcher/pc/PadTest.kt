package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PadTest {
    @Test
    fun `every order is one line the computer's vivac-pc-pad reads`() {
        assertEquals("VIVAC-PAD 1 abc", Pad.hello("abc"))
        assertEquals("m 3 -4", Pad.move(3, -4))
        assertEquals("w -120 240", Pad.scroll(-120, 240))
        assertEquals("c left", Pad.click(Button.LEFT))
        assertEquals("c right", Pad.click(Button.RIGHT))
        assertEquals("c middle", Pad.click(Button.MIDDLE))
        assertEquals("b left 1", Pad.press(Button.LEFT, true))
        assertEquals("b left 0", Pad.press(Button.LEFT, false))
        assertEquals("k alt+tab", Pad.key("alt+tab"))
        assertEquals("p", Pad.PING)
    }

    @Test
    fun `text goes on one line, and nothing is sent for nothing`() {
        assertEquals("t hola ñandú", Pad.type("hola ñandú"))
        assertEquals("t dos líneas", Pad.type("dos\nlíneas"))
        assertNull(Pad.type(""))
    }

    @Test
    fun `the answer to hello names the computer, or refuses`() {
        assertEquals("arch", Pad.accepted("OK arch"))
        assertEquals("ordenador", Pad.accepted("OK "))
        assertNull(Pad.accepted("NO"))
        assertNull(Pad.accepted(null))
    }

    @Test
    fun `a route reads as the user calls it`() {
        assertEquals("USB", Route.USB.label)
        assertEquals("Wi‑Fi", Route.WIFI.label)
    }

    @Test
    fun `the link announces itself as on or off, one line each`() {
        assertEquals("L on", Pad.link(true))
        assertEquals("L off", Pad.link(false))
    }

    @Test
    fun `every line from the computer is told apart by its first word`() {
        assertEquals(Inbound.Pong, Pad.inbound("pong"))
        assertEquals(Inbound.Update(Offer.None), Pad.inbound("u none"))
        assertEquals(Inbound.Update(Offer.Apk(7, 3)), Pad.inbound("u 7 3"))
        assertEquals(Inbound.Update(Offer.Bad), Pad.inbound("u x"))
        assertEquals(Inbound.Version(Fetch.Version(9)), Pad.inbound("uv 9"))
        assertEquals(Inbound.Version(Fetch.None), Pad.inbound("uv none"))
        assertEquals(Inbound.Image("0xa1", 5), Pad.inbound("i 0xa1 5"))
        assertEquals(Inbound.Image("0xa1", null), Pad.inbound("i 0xa1 none"))
        assertEquals(Inbound.Native("snap", "{\"set\":11}"), Pad.inbound("n snap {\"set\":11}"))
        assertEquals(Inbound.Native("meta", "{}"), Pad.inbound("n meta {}"))
        assertEquals(Inbound.Native("ws", "{}"), Pad.inbound("n ws {}"))
        assertEquals(Inbound.Native("text", "{}"), Pad.inbound("n text {}"))
        // every kind the model takes gets through: a kind left out here is an answer the phone never hears
        for (kind in listOf("caps", "sess", "term", "dirs", "snaps", "hist", "models", "queue", "att", "new", "agx", "ags", "rest", "view"))
            assertEquals(Inbound.Native(kind, "{}"), Pad.inbound("n $kind {}"))
    }

    @Test
    fun `lines that make no sense are bad when they promise bytes, and unknown otherwise`() {
        for (bad in listOf("i", "i 0xa1", "i 0xa1 0", "i 0xa1 -1", "i 0xa1 x", "i 0xa1 ${Pad.MAX_IMAGE + 1}", "i NOPE 5", "i 0xa1 5 6", "i 0x 5", "i 0x${"a".repeat(17)} 5")) {
            assertEquals(bad, Inbound.Bad, Pad.inbound(bad))
        }
        for (other in listOf("", "zz 1 2", "n", "n bogus {}", "n snap", "pongo", "uvx 1", "ok")) {
            assertEquals(other, Inbound.Unknown, Pad.inbound(other))
        }
    }

    @Test
    fun `the picture of one window is asked for by its address`() {
        assertEquals("i? 0xa1", Pad.imageRequest("0xa1"))
    }

    @Test
    fun `the workspaces feed and the window actions are one line each`() {
        assertEquals("n on", Pad.native(true))
        assertEquals("n off", Pad.native(false))
        assertEquals("n ws 13", Pad.nativeView(13))
        assertEquals("n swap", Pad.swap())
        assertEquals("a f 0xa1", Pad.focus("0xa1"))
        assertEquals("a x 0xa1", Pad.close("0xa1"))
        assertEquals("a m 0xa1 15", Pad.move("0xa1", 15))
    }

    @Test
    fun `S7 the targeted encoders build one line each from a window key`() {
        val w = "0xabc:7"
        assertEquals("n pin 0xabc:7", Pad.pin(w))
        assertEquals("n pin -", Pad.pin(null))
        assertEquals("n dirs", Pad.dirsRequest())
        assertEquals("s k 0xabc:7 esc", Pad.key(w, "esc"))
        assertEquals("s k 0xabc:7 3 a1b2c3d4", Pad.key(w, "3", "a1b2c3d4"))
        assertEquals("s k 0xabc:7 shift+tab", Pad.key(w, "shift+tab"))
        assertEquals("s t 0xabc:7 ls -la", Pad.text(w, "ls -la"))
        assertEquals("s v 0xabc:7 1234", Pad.voiceTo(w, 1234))
        assertEquals("s new codex 1", Pad.launch("codex", 1))
        assertEquals("s new claude 0", Pad.launch("claude", 0))
    }

    @Test
    fun `the targeted encoders refuse what could do harm or make no sense`() {
        val w = "0xabc:7"
        listOf("bad", "0xABC:7", "0xabc:", "0xabc", "0xabc:7 x", "").forEach {
            assertNull(it, Pad.pin(it))
            assertNull(it, Pad.key(it, "esc"))
            assertNull(it, Pad.text(it, "x"))
            assertNull(it, Pad.voiceTo(it, 5))
        }
        listOf("ctrl+q", "ctrl+cc", "super+q", "alt+tab", "", "ESC", "10", "a b").forEach { assertNull(it, Pad.key(w, it)) }
        assertNull(Pad.key(w, "1", "not hex!"))
        assertNull(Pad.key(w, "1", ""))
        assertNull(Pad.voiceTo(w, 0))
        assertNull(Pad.voiceTo(w, Pad.VOICE_CAP + 1))
        assertNull(Pad.text(w, ""))
        assertNull(Pad.text(w, "\u0001\u0007"))
        assertNull(Pad.launch("bash", 0))
        assertNull(Pad.launch("hermes", 0))
        assertNull(Pad.launch("claude", -1))
        assertNull(Pad.launch("claude", 12))
    }

    @Test
    fun `an edit erases N then types the text, kept as typed, and nothing for nothing`() {
        assertEquals("s e 0xabc:7 3 ab", Pad.edit("0xabc:7", 3, "ab"))
        assertEquals("s e 0xabc:7 0  x ", Pad.edit("0xabc:7", 0, " x "))
        assertEquals("s e 0xabc:7 2 ", Pad.edit("0xabc:7", 2, ""))
        assertEquals("s e 0xabc:7 0 a b", Pad.edit("0xabc:7", 0, "a\nb"))
        assertNull(Pad.edit("0xabc:7", 0, ""))
        assertNull(Pad.edit("0xabc:7", -1, "a"))
        assertNull(Pad.edit("0xabc:7", 4001, ""))
        assertNull(Pad.edit("bad", 1, "a"))
    }

    @Test
    fun `text is one line of at most 4000 bytes with control characters gone`() {
        assertEquals("s t 0xabc:7 a b", Pad.text("0xabc:7", "a\nb"))
        assertEquals("s t 0xabc:7 ab", Pad.text("0xabc:7", "a\u0000\u001bb"))
        val long = Pad.text("0xabc:7", "ñ".repeat(3000))!!
        assertEquals(4000, long.removePrefix("s t 0xabc:7 ").toByteArray().size)
        assertEquals("s t 0xabc:7 ".length + 4000, long.toByteArray().size)
    }

    @Test
    fun `the new inbound kinds are native messages`() {
        assertEquals(Inbound.Native("caps", "{}"), Pad.inbound("n caps {}"))
        assertEquals(Inbound.Native("sess", "{}"), Pad.inbound("n sess {}"))
        assertEquals(Inbound.Native("term", "{}"), Pad.inbound("n term {}"))
        assertEquals(Inbound.Native("dirs", "{}"), Pad.inbound("n dirs {}"))
        assertEquals(Inbound.Unknown, Pad.inbound("n future {}"))
    }
}

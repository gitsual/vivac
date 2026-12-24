package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/** The coloured terminal and the completion on the wire: what the computer says, with its limits, and what the phone asks. */
@RunWith(AndroidJUnit4::class)
class TtyWireTest {
    private val w = "0xa4:1"
    private val colours = (0 until 16).joinToString(",") { "\"#0000%02x\"".format(it) }
    private val pal = """{"fg":"#c0caf5","bg":"#1A1B26","c":[$colours]}"""

    @Test
    fun `caps say whether the computer sends the coloured terminal`() {
        assertTrue(SessionModel.caps("""{"v":1,"tty":1}""")!!.tty)
        assertFalse(SessionModel.caps("""{"v":1}""")!!.tty)
    }

    @Test
    fun `a tty line gives the window, its lines with their escapes and the computer's colours`() {
        val tty = SessionModel.tty("""{"w":"$w","l":["\u001b[31mred\u001b[0m","⏵ ok"],"pal":$pal}""")!!
        assertEquals(w, tty.w)
        assertEquals(listOf("\u001b[31mred\u001b[0m", "▶ ok"), tty.lines)
        assertEquals(TtyPalette(0xFFC0CAF5.toInt(), 0xFF1A1B26.toInt(), List(16) { 0xFF000000.toInt() or it }), tty.pal)
    }

    @Test
    fun `colours that make no sense leave the phone's own`() {
        fun palOf(pal: String) = SessionModel.tty("""{"w":"$w","l":["x"]$pal}""")!!.pal
        assertNull(palOf(""))
        assertNull(palOf(""","pal":7"""))
        assertNull(palOf(""","pal":{"fg":"red","bg":"#1a1b26","c":[$colours]}"""))
        assertNull(palOf(""","pal":{"fg":"#c0caf5","bg":"#1a1b2","c":[$colours]}"""))
        assertNull(palOf(""","pal":{"fg":"#c0caf5","bg":"#1a1b26"}"""))
        assertNull(palOf(""","pal":{"fg":"#c0caf5","bg":"#1a1b26","c":["#000000"]}"""))
        assertNull(palOf(""","pal":{"fg":"#c0caf5","bg":"#1a1b26","c":[${colours.replace("#00000f", "#00000g")}]}"""))
    }

    @Test
    fun `a tty line is cut to its limits, the oldest lines first`() {
        val many = (0 until 320).joinToString(",") { "\"l$it\"" }
        val cut = SessionModel.tty("""{"w":"$w","l":[$many]}""")!!.lines
        assertEquals(300, cut.size)
        assertEquals("l20", cut.first())
        assertEquals(400, SessionModel.tty("""{"w":"$w","l":["${"x".repeat(500)}"]}""")!!.lines.single().length)
        val heavy = (0 until 200).joinToString(",") { "\"${"$it".padEnd(400, 'y')}\"" }
        val kept = SessionModel.tty("""{"w":"$w","l":[$heavy]}""")!!.lines
        assertEquals(48 * 1024 / 400, kept.size)
        assertTrue(kept.last().startsWith("199"))
    }

    @Test
    fun `a tty line that makes no sense gives nothing`() {
        assertNull(SessionModel.tty("""{"w":"nope","l":["x"]}"""))
        assertNull(SessionModel.tty("""{"w":"$w"}"""))
        assertNull(SessionModel.tty("""{"w":"$w","l":"""))
        assertNull(SessionModel.tty("""{"w":"$w","l":["${"x".repeat(200_000)}"]}"""))
    }

    @Test
    fun `a completion gives the window and the line the field must hold`() {
        assertEquals(Comp(w, "git status", 0), SessionModel.comp("""{"w":"$w","t":"git status"}"""))
        assertEquals(Comp(w, "", 0), SessionModel.comp("""{"w":"$w","t":""}"""))
        assertEquals(4000, SessionModel.comp("""{"w":"$w","t":"${"x".repeat(5000)}"}""")!!.t.length)
        assertEquals("a b", SessionModel.comp("""{"w":"$w","t":"a\nb\u0007"}""")!!.t)
    }

    @Test
    fun `a completion that makes no sense gives nothing`() {
        assertNull(SessionModel.comp("""{"w":"nope","t":"x"}"""))
        assertNull(SessionModel.comp("""{"w":"$w"}"""))
        assertNull(SessionModel.comp("""{"w":"$w","t":7}"""))
        assertNull(SessionModel.comp("""{"w":"""))
    }

    @Test
    fun `the model keeps the last terminal and counts the completions, and keeps what it had on nonsense`() {
        var m = Workspaces().after("tty", """{"w":"$w","l":["a"]}""")
        assertEquals(listOf("a"), m.tty!!.lines)
        m = m.after("tty", """{"w":"nope","l":["b"]}""")
        assertEquals(listOf("a"), m.tty!!.lines)
        m = m.after("comp", """{"w":"$w","t":"ls"}""")
        assertEquals(Comp(w, "ls", 1), m.comp)
        m = m.after("comp", """{"w":"$w","t":"ls"}""")
        assertEquals(Comp(w, "ls", 2), m.comp)
        assertEquals(Comp(w, "ls", 2), m.after("comp", """{"w":"nope","t":"x"}""").comp)
    }

    @Test
    fun `the tty and comp lines are let through`() {
        assertEquals(Inbound.Native("tty", """{"w":"$w","l":[]}"""), Pad.inbound("""n tty {"w":"$w","l":[]}"""))
        assertEquals(Inbound.Native("comp", """{"w":"$w","t":"x y"}"""), Pad.inbound("""n comp {"w":"$w","t":"x y"}"""))
    }

    @Test
    fun `asking for a completion names the window, the key and, for tab, the line as it is`() {
        assertEquals("s c $w tab git st", Pad.complete(w, "tab", "git st"))
        assertEquals("s c $w tab  cd  ñ ", Pad.complete(w, "tab", " cd  ñ "))
        assertEquals("s c $w up", Pad.complete(w, "up"))
        assertEquals("s c $w down", Pad.complete(w, "down", "ignored"))
    }

    @Test
    fun `a completion that can not be asked is not encoded`() {
        assertNull(Pad.complete("nope", "tab", "x"))
        assertNull(Pad.complete(w, "enter", "x"))
        assertNull(Pad.complete(w, "tab"))
        assertNull(Pad.complete(w, "tab", ""))
        assertNull(Pad.complete(w, "tab", "a\nb"))
        assertNull(Pad.complete(w, "tab", "a\tb"))
        assertNull(Pad.complete(w, "tab", "a\u007fb"))
        assertNull(Pad.complete(w, "tab", "ñ".repeat(2001)))
        assertEquals("s c $w tab ${"ñ".repeat(2000)}", Pad.complete(w, "tab", "ñ".repeat(2000)))
    }

    private val sent = mutableListOf<String>()
    private val session = NativeSession { sent.add(it) }

    private fun online(caps: String) {
        session.setOnline(true)
        session.hear("caps $caps")
        sent.clear()
    }

    @Test
    fun `a completion is asked only of a computer that says it completes`() {
        online("""{"v":1,"sess":1,"send":1,"tty":1}""")
        assertTrue(session.complete(w, "tab", "ls"))
        assertTrue(session.complete(w, "up"))
        assertFalse(session.complete(w, "tab", ""))
        assertEquals(listOf("s c $w tab ls", "s c $w up"), sent)
    }

    @Test
    fun `without the tty or the send capability no completion is asked`() {
        online("""{"v":1,"sess":1,"send":1}""")
        assertFalse(session.complete(w, "up"))
        online("""{"v":1,"sess":1,"tty":1}""")
        assertFalse(session.complete(w, "up"))
        assertEquals(emptyList<String>(), sent)
    }

    @Test
    fun `a line that drops takes the terminal and the completion with it`() {
        online("""{"v":1,"sess":1,"send":1,"tty":1}""")
        session.hear("""tty {"w":"$w","l":["a"]}""")
        session.hear("""comp {"w":"$w","t":"ls"}""")
        assertEquals(listOf("a"), session.model.value.tty!!.lines)
        session.setOnline(false)
        assertNull(session.model.value.tty)
        assertNull(session.model.value.comp)
    }
}

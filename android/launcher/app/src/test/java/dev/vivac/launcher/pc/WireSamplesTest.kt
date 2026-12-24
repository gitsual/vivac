package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Lines the PC bridge really emitted, captured from its own shell case (linux/tests/cases/test_pc_sessions.sh, run against
 * a fake kitty and hyprctl on feat/pc-sessions). Both lineages are tested against the same bytes: here the phone parses
 * them, and its encoders must produce what the PC parser (vivac-pc-pad, vivac-pc-agents) accepts.
 */
@RunWith(AndroidJUnit4::class)
class WireSamplesTest {
    private val caps = """n caps {"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude","codex"]}"""
    private val sess = """n sess {"s":[{"w":"0xa3:1","a":"0xa3","ws":3,"agent":"claude","state":"working","title":"t1","last":"⎿  Running…","dir":"~/other"},{"w":"0xa1:1","a":"0xa1","ws":11,"agent":"claude","state":"turn","title":"t1","last":"Next I can add the keyboard shortcuts when you are ready.","dir":"~/proj"},{"w":"0xa1:2","a":"0xa1","ws":11,"agent":"claude","state":"needs","title":"t2","last":"Do you want to proceed?","dir":"~/proj","ask":{"id":"9833346d","q":"Do you want to proceed?","cmd":"rm -rf build/ Remove the build directory","opts":[{"k":"1","label":"Yes"},{"k":"2","label":"Yes, and don't ask again for rm commands in /work/user/proj"},{"k":"3","label":"No, and tell Claude what to do differently (esc)"}]}}]}"""
    private val termShell = """n term {"w":"0xa4:1","l":["${'$'} ls","file","${'$'}"]}"""
    private val termPrompt = """n term {"w":"0xa1:2","l":["● Cleaning the build output first.","╭──────────────────────────────────────────────────────────╮","│ Bash command                                             │","│                                                          │","│   rm -rf build/                                          │","│   Remove the build directory                             │","│                                                          │","│ Do you want to proceed?                                  │","│ ❯ 1. Yes                                                 │","│   2. Yes, and don't ask again for rm commands in /work/user/proj │","│   3. No, and tell Claude what to do differently (esc)    │","╰──────────────────────────────────────────────────────────╯","  Esc to cancel"]}"""
    private val dirs = """n dirs {"d":[{"i":0,"label":"~/other"},{"i":1,"label":"~/proj"},{"i":2,"label":"~/extra"}]}"""

    private fun body(line: String, kind: String): String {
        assertTrue(line.startsWith("n $kind "))
        return line.removePrefix("n $kind ")
    }

    // The PC's own patterns: W_RE, ASKID_RE (exactly 8 hex digits) and COMBOS.
    private val pcWindow = Regex("^(0x[0-9a-f]{1,16}):([0-9]{1,9})$")
    private val pcAskId = Regex("^[0-9a-f]{8}$")
    private val pcCombos = setOf("esc", "enter", "tab", "shift+tab", "up", "down", "left", "right", "backspace") +
        "0123456789abcdefghijklmnopqrstuvwxyz".map { it.toString() }

    @Test
    fun `the PC caps line is understood`() {
        assertEquals(Caps(v = 1, sess = true, send = true, dirs = true, launch = listOf("claude", "codex")), SessionModel.caps(body(caps, "caps")))
    }

    @Test
    fun `the PC sessions line gives agents, states, the ask with its keys and id`() {
        val list = SessionModel.sessions(body(sess, "sess"))!!
        assertEquals(listOf("0xa3:1", "0xa1:1", "0xa1:2"), list.map { it.w })
        assertEquals(listOf("working", "turn", "needs"), list.map { it.state })
        assertEquals(listOf("claude", "claude", "claude"), list.map { it.agent })
        assertEquals(listOf(3, 11, 11), list.map { it.ws })
        assertEquals(listOf("~/other", "~/proj", "~/proj"), list.map { it.dir })
        assertEquals("0xa1", list[2].addr)
        assertEquals(2, list[2].kid)
        assertNull(list[0].ask)
        assertNull(list[1].ask)
        val ask = list[2].ask!!
        assertEquals("9833346d", ask.id)
        assertEquals("Do you want to proceed?", ask.q)
        assertEquals("rm -rf build/ Remove the build directory", ask.cmd)
        assertEquals(listOf("1", "2", "3"), ask.opts.map { it.k })
        assertEquals("Yes", ask.opts[0].label)
    }

    @Test
    fun `the PC term lines are understood`() {
        assertEquals(Term("0xa4:1", listOf("\$ ls", "file", "\$")), SessionModel.term(body(termShell, "term")))
        val prompt = SessionModel.term(body(termPrompt, "term"))!!
        assertEquals("0xa1:2", prompt.w)
        assertTrue(prompt.lines.any { "Do you want to proceed?" in it })
    }

    @Test
    fun `the PC dirs line is understood`() {
        assertEquals(listOf(Dir(0, "~/other"), Dir(1, "~/proj"), Dir(2, "~/extra")), SessionModel.dirs(body(dirs, "dirs")))
    }

    @Test
    fun `the answer built from the sample ask is a line the PC accepts`() {
        val ask = SessionModel.sessions(body(sess, "sess"))!![2].ask!!
        val line = Pad.key("0xa1:2", ask.opts[0].k, ask.id)!!
        assertEquals("s k 0xa1:2 1 9833346d", line)
        val f = line.split(" ")
        assertEquals(listOf("s", "k"), f.take(2))
        assertTrue(pcWindow.matches(f[2]))
        assertTrue(f[3] in pcCombos)
        assertTrue(pcAskId.matches(f[4]))
    }

    @Test
    fun `every key the phone sends is on the PC list and an id off its shape is refused here`() {
        listOf("esc", "enter", "tab", "shift+tab", "up", "down", "left", "right", "backspace", "0", "9", "a", "z").forEach {
            assertEquals(it, "s k 0xa1:1 $it", Pad.key("0xa1:1", it))
            assertTrue(it in pcCombos)
        }
        // what a terminal takes on top: stop a command, end its input, clear the screen; no other chord
        listOf("ctrl+c", "ctrl+d", "ctrl+l").forEach { assertEquals(it, "s k 0xa1:1 $it", Pad.key("0xa1:1", it)) }
        listOf("ctrl+q", "ctrl+", "super+q", "f5", "1+1", "A", "").forEach { assertNull(it, Pad.key("0xa1:1", it)) }
        // the PC takes exactly 8 hex digits for an ASKID and drops the line otherwise
        listOf("deadbeef0", "dead", "XYZ", "DEADBEEF").forEach { assertNull(it, Pad.key("0xa1:2", "1", it)) }
    }

    @Test
    fun `a sample ask whose id is not eight hex digits is dropped`() {
        assertNull(SessionModel.sessions(body(sess.replace("9833346d", "9833346d1"), "sess"))!![2].ask)
    }

    @Test
    fun `text voice launch and pin lines have the shape the PC parses`() {
        assertEquals("s t 0xa1:1 \$(touch x); rm -rf y `id`", Pad.text("0xa1:1", "\$(touch x); rm -rf y `id`"))
        assertEquals("s t 0xa1:1 abcd", Pad.text("0xa1:1", "a\u0001b\u001bc\u007fd"))
        assertEquals("s t 0xa1:1 ñ ok", Pad.text("0xa1:1", "ñ ok"))
        assertEquals("s t 0xa1:1 " + "y".repeat(4000), Pad.text("0xa1:1", "y".repeat(4000)))
        assertTrue(Pad.text("0xa1:1", "x".repeat(5000))!!.removePrefix("s t 0xa1:1 ").toByteArray().size <= 4000)
        assertNull(Pad.text("0xa1:1", "\u0001\u0002"))
        assertEquals("s v 0xa1:1 44", Pad.voiceTo("0xa1:1", 44))
        assertNull(Pad.voiceTo("0xa1:1", 0))
        assertNull(Pad.voiceTo("0xa1:1", Pad.VOICE_CAP + 1))
        assertEquals("s new codex 0", Pad.launch("codex", 0))
        assertEquals("s new claude 2", Pad.launch("claude", 2))
        assertNull(Pad.launch("bash", 0))
        assertEquals("s new term 1", Pad.launch("term", 1))
        assertEquals("s new term 0 7", Pad.launch("term", 0, 7))
        assertEquals("n pin 0xa4:1", Pad.pin("0xa4:1"))
        assertEquals("n pin -", Pad.pin(null))
        assertEquals("n dirs", Pad.dirsRequest())
    }
}

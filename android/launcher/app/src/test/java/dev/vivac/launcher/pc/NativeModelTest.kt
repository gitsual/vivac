package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeModelTest {
    private fun snap(set: Int = 11, shown: Int = 11, focus: String = "", vararg windows: Triple<Int, String, String>): String {
        val ws = (set until set + 10).joinToString(",") { id ->
            val inIt = windows.filter { it.first == id }.joinToString(",") { """{"a":"${it.second}","c":"kitty","t":"${it.third}"}""" }
            """{"id":$id,"windows":[$inIt]}"""
        }
        return """{"set":$set,"shown":$shown,"focus":"$focus","ws":[$ws]}"""
    }

    @Test
    fun `a snapshot gives ten workspaces, what is shown and what has focus`() {
        val m = Workspaces().after("snap", snap(11, 13, "0xa1", Triple(13, "0xa1", "claude"), Triple(13, "0xb2", "shell")))
        assertEquals(11, m.set)
        assertEquals(13, m.shown)
        assertEquals("0xa1", m.focus)
        assertEquals((11..20).toList(), m.ws.map { it.id })
        assertEquals(listOf(NativeWindow("0xa1", "kitty", "claude"), NativeWindow("0xb2", "kitty", "shell")), m.windows(13))
        assertEquals(emptyList<NativeWindow>(), m.windows(12))
        assertEquals("a workspace outside the set has nothing", emptyList<NativeWindow>(), m.windows(3))
        assertEquals(listOf(13), m.occupied())
    }

    @Test
    fun `a delta replaces one workspace and the meta line moves the shown one and the focus`() {
        val first = Workspaces().after("snap", snap(11, 11, "", Triple(11, "0xa1", "one")))
        val next = first.after("ws", """{"id":12,"windows":[{"a":"0xc3","c":"kitty","t":"three"}]}""").after("meta", """{"shown":12,"focus":"0xc3"}""")
        assertEquals(listOf(NativeWindow("0xc3", "kitty", "three")), next.windows(12))
        assertEquals(listOf(NativeWindow("0xa1", "kitty", "one")), next.windows(11))
        assertEquals(12, next.shown)
        assertEquals("0xc3", next.focus)
    }

    @Test
    fun `deltas applied to a snapshot give what a fresh snapshot would`() {
        val a = Workspaces().after("snap", snap(11, 11, "0xa1", Triple(11, "0xa1", "one")))
        val fresh = Workspaces().after("snap", snap(11, 14, "0xd4", Triple(11, "0xa1", "one"), Triple(14, "0xd4", "four")))
        val viaDeltas = a.after("ws", """{"id":14,"windows":[{"a":"0xd4","c":"kitty","t":"four"}]}""").after("meta", """{"shown":14,"focus":"0xd4"}""")
        assertEquals(fresh, viaDeltas)
    }

    @Test
    fun `a new set replaces the old one whole, and a swap of sets is just another snapshot`() {
        val low = Workspaces().after("snap", snap(11, 11, "", Triple(11, "0xa1", "one"))).after("snap", snap(1, 1, "", Triple(2, "0xb2", "two")))
        assertEquals(1, low.set)
        assertEquals((1..10).toList(), low.ws.map { it.id })
        assertEquals(emptyList<NativeWindow>(), low.windows(11))
        assertEquals(listOf(2), low.occupied())
    }

    @Test
    fun `bad json, odd shapes and unknown kinds change nothing`() {
        val m = Workspaces().after("snap", snap(11, 11, "0xa1", Triple(11, "0xa1", "one")))
        for ((kind, json) in listOf(
            "snap" to "not json", "snap" to "[]", "snap" to """{"set":"x"}""", "snap" to """{"set":11}""", "ws" to "{", "ws" to """{"id":"x"}""",
            "ws" to """{"id":99,"windows":[]}""", "ws" to """{"id":12,"windows":"no"}""", "meta" to "nope", "meta" to """{"shown":"x"}""", "other" to "{}",
        )) assertEquals("$kind $json", m, m.after(kind, json))
    }

    @Test
    fun `windows with a bad address or missing fields are skipped, and missing text reads empty`() {
        val m = Workspaces().after("snap", """{"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[{"a":"nope","c":"x","t":"y"},{"a":"0xa1"},"junk"]}]}""")
        assertEquals(listOf(NativeWindow("0xa1", "", "")), m.windows(11))
        assertTrue(m.ws.size == 1)
    }

    @Test
    fun `terminal text is kept per window, replaced, emptied, and dropped with its window`() {
        val first = Workspaces().after("snap", snap(11, 11, "", Triple(11, "0xa1", "one"), Triple(12, "0xb2", "two")))
        val a = first.after("text", """{"t":[{"a":"0xa1","l":["x","y"]},{"a":"0xb2","l":["z"]}]}""")
        assertEquals(mapOf("0xa1" to listOf("x", "y"), "0xb2" to listOf("z")), a.text)
        val b = a.after("text", """{"t":[{"a":"0xa1","l":["new"]}]}""")
        assertEquals(mapOf("0xa1" to listOf("new"), "0xb2" to listOf("z")), b.text)
        assertEquals("an empty list is no text", mapOf("0xb2" to listOf("z")), b.after("text", """{"t":[{"a":"0xa1","l":[]}]}""").text)
        assertEquals("a window the phone never heard of has no text", a, a.after("text", """{"t":[{"a":"0xee","l":["q"]}]}"""))
        assertEquals("a bad address is ignored", a, a.after("text", """{"t":[{"a":"nope","l":["q"]}]}"""))
        val closed = a.after("ws", """{"id":12,"windows":[]}""")
        assertEquals("a closed window's text goes with it", mapOf("0xa1" to listOf("x", "y")), closed.text)
        assertEquals("a new snapshot keeps the text of windows still there", a.text, a.after("snap", snap(11, 11, "", Triple(11, "0xa1", "one"), Triple(12, "0xb2", "two"))).text)
        assertEquals(a, a.after("text", "{"))
        assertEquals(a, a.after("text", """{"t":5}"""))
    }

    @Test
    fun `caps, sess, term and dirs are stored by after, the rest unchanged`() {
        var m = Workspaces()
        m = m.after("caps", """{"v":1,"sess":1,"send":1}""")
        assertEquals(true, m.caps?.send)
        m = m.after("sess", """{"s":[{"w":"0xabc:7","a":"0xabc","ws":12,"agent":"claude","state":"turn","title":"t","last":"","dir":""}]}""")
        assertEquals(1, m.sessions.size)
        m = m.after("term", """{"w":"0xabc:7","l":["a"]}""")
        assertEquals(listOf("a"), m.term?.lines)
        m = m.after("dirs", """{"d":[{"i":0,"label":"~/x"}]}""")
        assertEquals(listOf(Dir(0, "~/x")), m.dirs)
    }

    @Test
    fun `an unknown kind and bad json leave the model as it was`() {
        val m = Workspaces().after("caps", """{"sess":1}""")
        assertEquals(m, m.after("future", "{}"))
        assertEquals(m, m.after("sess", "not json"))
        assertEquals(m, m.after("caps", "not json"))
        assertEquals(m, m.after("term", "not json"))
        assertEquals(m, m.after("dirs", "not json"))
    }

    @Test
    fun `without caps a session is a kitty window with no agent and no state, whatever its title says`() {
        val m = Workspaces().after("snap", """{"set":11,"shown":11,"focus":"","ws":[{"id":12,"windows":[{"a":"0x1","c":"kitty","t":"✳ claude"},{"a":"0x2","c":"firefox","t":"Home"}]}]}""")
        assertTrue(m.fallback)
        val s = m.shownSessions().single()
        assertEquals("none", s.agent)
        assertEquals("", s.state)
        assertEquals("0x1", s.w)
        assertEquals("✳ claude", s.title)
        assertEquals(12, s.ws)
    }

    @Test
    fun `with caps sess the sessions from the computer are the ones shown`() {
        val m = Workspaces().after("caps", """{"sess":1}""").after("sess", """{"s":[{"w":"0xabc:7","a":"0xabc","ws":3,"agent":"codex","state":"","title":"t","last":"","dir":""}]}""")
        assertEquals(false, m.fallback)
        assertEquals("codex", m.shownSessions().single().agent)
    }

    @Test
    fun `caps without sess is still fallback`() {
        assertTrue(Workspaces().after("caps", """{"v":1}""").fallback)
    }

    private val twelve = """{"set":11,"shown":11,"focus":"","ws":[{"id":11,"windows":[]},{"id":12,"windows":[{"a":"0x1","c":"kitty","t":"x"}]}]}"""

    @Test
    fun `the other ten desktops come apart, and answer for their windows like the phone's own`() {
        val m = Workspaces().after("snap", twelve).after("rest", """{"ws":[{"id":3,"windows":[{"a":"0x9","c":"mpv","t":"film"},{"a":"nope"}]},{"id":4,"windows":[]}]}""")
        assertEquals(listOf("film"), m.windows(3).map { it.title })
        assertEquals(emptyList<NativeWindow>(), m.windows(4))
        assertEquals(listOf(3, 12), m.occupied().sorted())
        assertEquals(3, m.deskOf("0x9"))
        assertEquals(12, m.deskOf("0x1"))
        assertEquals(null, m.deskOf("0xff"))
        for (bad in listOf("not json", "[]", """{"ws":7}""", """{"ws":[{"id":"x","windows":[]}]}""", """{"ws":[{"id":3}]}""")) assertEquals(bad, m, m.after("rest", bad))
        assertEquals("a new snapshot keeps the other ten", m.rest, m.after("snap", twelve).rest)
    }

    @Test
    fun `a desktop the snapshot has is answered by the snapshot, whatever an older rest says of it`() {
        val m = Workspaces().after("snap", twelve).after("rest", """{"ws":[{"id":11,"windows":[{"a":"0x9","c":"mpv","t":"old"}]},{"id":12,"windows":[]}]}""")
        assertEquals(emptyList<NativeWindow>(), m.windows(11))
        assertEquals(listOf(12), m.occupied())
        assertEquals(null, m.deskOf("0x9"))
    }

    @Test
    fun `a desktop is busy with a window or with a session, on any of the twenty`() {
        val m = Workspaces().after("snap", twelve).after("rest", """{"ws":[{"id":3,"windows":[{"a":"0x9","c":"mpv","t":"film"}]}]}""")
            .after("caps", """{"sess":1}""").after("sess", """{"s":[{"w":"0xabc:7","a":"0xabc","ws":5,"agent":"codex","state":"","title":"t","last":"","dir":""}]}""")
        assertEquals(setOf(3, 5, 12), m.busy())
        assertEquals(emptySet<Int>(), Workspaces().busy())
    }

    @Test
    fun `other windows are the ones that are not kitty`() {
        val m = Workspaces().after("snap", """{"set":11,"shown":11,"focus":"","ws":[{"id":12,"windows":[{"a":"0x1","c":"kitty","t":"x"},{"a":"0x2","c":"firefox","t":"Home"}]}]}""")
        assertEquals(listOf("Home"), m.otherWindows().map { it.title })
    }
}

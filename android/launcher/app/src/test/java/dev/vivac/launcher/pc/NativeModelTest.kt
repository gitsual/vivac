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
}

package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConversationModelTest {
    private val w = "0xabc:7"
    private val all = """{"w":"$w","all":[{"id":"aaaa0001","r":"u","t":"hola"},{"id":"aaaa0002","r":"a","t":"buenas"},{"id":"aaaa0003","r":"t","t":"Bash · ls"}]}"""

    @Test
    fun `the conversation line gets through the parser`() {
        assertEquals(Inbound.Native("hist", all), Pad.inbound("n hist $all"))
    }

    @Test
    fun `all replaces the conversation and add appends only what is new`() {
        var m = Workspaces().after("hist", all)
        assertEquals(w, m.hist?.w)
        assertEquals(listOf("u" to "hola", "a" to "buenas", "t" to "Bash · ls"), m.hist?.entries?.map { it.r to it.t })
        m = m.after("hist", """{"w":"$w","add":[{"id":"aaaa0003","r":"t","t":"Bash · ls"},{"id":"aaaa0004","r":"u","t":"otra"}]}""")
        assertEquals(listOf("aaaa0001", "aaaa0002", "aaaa0003", "aaaa0004"), m.hist?.entries?.map { it.id })
        val other = m.after("hist", """{"w":"0xdef:1","add":[{"id":"bbbb0001","r":"u","t":"x"}]}""")
        assertEquals("an add for another window is not this conversation", m, other)
        val fresh = m.after("hist", """{"w":"0xdef:1","all":[{"id":"bbbb0001","r":"u","t":"x"}]}""")
        assertEquals(listOf("bbbb0001"), fresh.hist?.entries?.map { it.id })
    }

    @Test
    fun `entries that make no sense are dropped and the list is kept short`() {
        val m = Workspaces().after("hist", """{"w":"$w","all":[{"id":"a","r":"x","t":"bad role"},{"id":"b","r":"u","t":""},{"r":"u","t":"no id"},{"id":"c","r":"a","t":"ok"}]}""")
        assertEquals(listOf("c"), m.hist?.entries?.map { it.id })
        assertEquals(m, m.after("hist", """{"w":"bad","all":[]}"""))
        var big = Workspaces().after("hist", """{"w":"$w","all":[]}""")
        repeat(40) { n -> big = big.after("hist", """{"w":"$w","add":[${(0 until 10).joinToString(",") { """{"id":"i$n-$it","r":"a","t":"${"x".repeat(50)}"}""" }}]}""") }
        assertTrue((big.hist?.entries?.size ?: 0) <= Hist.MAX)
        assertEquals("i39-9", big.hist?.entries?.last()?.id)
    }

    @Test
    fun `caps and the pinned text say what the computer offers`() {
        val c = SessionModel.caps("""{"v":1,"sess":1,"send":1,"hist":1,"mode":1}""")!!
        assertTrue(c.hist && c.mode)
        assertEquals("plan", SessionModel.term("""{"w":"$w","l":[],"mode":"plan"}""")?.mode)
        assertNull(SessionModel.term("""{"w":"$w","l":[],"mode":"root"}""")?.mode)
    }

    @Test
    fun `a mode change is one targeted line, only for the modes Claude has`() {
        assertEquals("s m $w bypass", Pad.mode(w, "bypass"))
        assertNull(Pad.mode(w, "root"))
        assertNull(Pad.mode("bad", "plan"))
        val sent = mutableListOf<String>()
        val s = NativeSession(sendVoice = { _, _ -> }, send = { sent.add(it) })
        s.setOnline(true); s.setVisible(true)
        s.hear("caps {\"v\":1,\"sess\":1,\"send\":1}")
        sent.clear()
        s.mode(w, "plan")
        assertEquals("an old computer is not asked", emptyList<String>(), sent)
        s.hear("caps {\"v\":1,\"sess\":1,\"send\":1,\"mode\":1}")
        s.mode(w, "plan")
        assertEquals(listOf("s m $w plan"), sent)
    }

    @Test
    fun `a lost computer forgets the conversation`() {
        val s = NativeSession(sendVoice = { _, _ -> }, send = { true })
        s.setOnline(true); s.setVisible(true)
        s.hear("hist $all")
        assertEquals(3, s.model.value.hist?.entries?.size)
        s.setOnline(false)
        assertNull(s.model.value.hist)
    }

    @Test
    fun `the model, the context and the offered models come from the computer`() {
        val t = SessionModel.term("""{"w":"$w","l":[],"model":"Opus 5.5","ctx":29}""")!!
        assertEquals("Opus 5.5" to 29, t.model to t.ctx)
        assertNull(SessionModel.term("""{"w":"$w","l":[],"ctx":140}""")?.ctx)
        assertTrue(SessionModel.caps("""{"v":1,"model":1}""")!!.model)
        assertEquals(Inbound.Native("models", """{"w":"$w","m":["Opus 5.5"]}"""), Pad.inbound("""n models {"w":"$w","m":["Opus 5.5"]}"""))
        val m = Workspaces().after("models", """{"w":"$w","m":["Default","Opus 5.5","Sonnet 5.6","bad\nname"]}""")
        assertEquals(w to listOf("Default", "Opus 5.5", "Sonnet 5.6"), m.models)
    }

    @Test
    fun `asking for the models and picking one are targeted lines, only on a computer that offers it`() {
        assertEquals("s models $w", Pad.models(w))
        assertEquals("s model $w Sonnet 5.6", Pad.model(w, "Sonnet 5.6"))
        assertNull(Pad.model(w, "two\nlines"))
        assertNull(Pad.model("bad", "Opus 5.5"))
        val sent = mutableListOf<String>()
        val s = NativeSession(sendVoice = { _, _ -> }, send = { sent.add(it) })
        s.setOnline(true); s.setVisible(true)
        s.hear("caps {\"v\":1,\"sess\":1,\"send\":1}")
        sent.clear()
        s.requestModels(w); s.setModel(w, "Opus 5.5")
        assertEquals(emptyList<String>(), sent)
        s.hear("caps {\"v\":1,\"sess\":1,\"send\":1,\"model\":1}")
        s.requestModels(w); s.setModel(w, "Opus 5.5")
        assertEquals(listOf("s models $w", "s model $w Opus 5.5"), sent)
    }

    @Test
    fun `the queue line is taken, cut to its limits, and nonsense leaves the model as it was`() {
        assertEquals(Inbound.Native("queue", """{"w":"0xa:1","q":[]}"""), Pad.inbound("""n queue {"w":"0xa:1","q":[]}"""))
        assertEquals("0xa:1" to listOf("uno", "dos"), SessionModel.queue("""{"w":"0xa:1","q":["uno",7," ","dos"]}"""))
        assertEquals(Hist.MAX_QUEUE, SessionModel.queue("""{"w":"0xa:1","q":[${(1..20).joinToString(",") { "\"m$it\"" }}]}""")!!.second.size)
        assertEquals(null, SessionModel.queue("""{"w":"nope","q":[]}"""))
        assertEquals(null, SessionModel.queue("""{"w":"0xa:1"}"""))
        assertEquals(null, SessionModel.queue("{"))
        val before = Workspaces()
        assertEquals(before, before.after("queue", """{"w":"0xa:1","q":["uno"]}"""))
        assertEquals(true, SessionModel.caps("""{"v":1,"queue":1}""")!!.queue)
    }
}

package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionModelTest {
    private fun entry(w: String = "0xabc:7", ws: Int = 12, agent: String = "claude", state: String = "turn", title: String = "api", ask: String = "") =
        """{"w":"$w","a":"0xabc","ws":$ws,"agent":"$agent","state":"$state","title":"$title","last":"hi","dir":"~/x"$ask}"""

    private fun sess(vararg e: String) = """{"s":[${e.joinToString(",")}]}"""

    @Test
    fun `caps are read, unknown keys ignored, and missing ones are off`() {
        val c = SessionModel.caps("""{"v":1,"sess":1,"send":1,"dirs":1,"launch":["claude","codex"],"future":{"x":1}}""")!!
        assertEquals(Caps(v = 1, sess = true, send = true, dirs = true, launch = listOf("claude", "codex")), c)
        assertEquals(true, SessionModel.caps("""{"v":1,"send":1,"edit":1}""")!!.edit)
        assertEquals(false, c.edit)
        assertEquals(true, SessionModel.caps("""{"v":1,"rest":1}""")!!.rest)
        assertEquals(false, c.rest)
        assertEquals(Caps(v = 1), SessionModel.caps("""{"v":1}"""))
        assertEquals(Caps(), SessionModel.caps("{}"))
        assertNull(SessionModel.caps("not json"))
    }

    @Test
    fun `only launchable names survive in caps launch`() {
        val c = SessionModel.caps("""{"launch":["claude","bash","codex","../x",7]}""")!!
        assertEquals(listOf("claude", "codex"), c.launch)
    }

    @Test
    fun `symbols the phone has no glyph for become ones of the same width that it has`() {
        assertEquals("▶▶ bypass ▌ manual └ Running * Working * * * * ● medium □", termGlyphs("⏵⏵ bypass ⏸ manual ⎿ Running ✻ Working ✶ ✳ ✢ ✽ ◐ medium ⧉"))
        assertEquals("plain text, ※ and ○ stay", "plain ※ ○", termGlyphs("plain ※ ○"))
        val t = SessionModel.term("""{"w":"0xabc:7","l":["⏵⏵ bypass permissions on","⎿  Running…"]}""")!!
        assertEquals(listOf("▶▶ bypass permissions on", "└  Running…"), t.lines)
        val ask = ""","ask":{"id":"a1b2c3d4","q":"✻ Run it?","cmd":"⎿ ls","opts":[{"k":"1","label":"⏵ Yes"}]}"""
        val s = SessionModel.sessions(sess(entry(state = "needs", ask = ask).replace("\"last\":\"hi\"", "\"last\":\"✻ Worked\"")))!!.single()
        assertEquals("* Worked", s.last)
        assertEquals(Ask("a1b2c3d4", "* Run it?", "└ ls", listOf(AskOption("1", "▶ Yes"))), s.ask)
    }

    @Test
    fun `a session is read with every field and its ask`() {
        val ask = ""","ask":{"id":"a1b2c3d4","q":"Run it?","cmd":"ls -la","opts":[{"k":"1","label":"Sí"},{"k":"esc","label":"No"}]}"""
        val s = SessionModel.sessions(sess(entry(state = "needs", ask = ask)))!!.single()
        assertEquals("0xabc:7", s.w)
        assertEquals("0xabc", s.addr)
        assertEquals(7, s.kid)
        assertEquals(12, s.ws)
        assertEquals("claude", s.agent)
        assertEquals("needs", s.state)
        assertEquals("api", s.title)
        assertEquals("hi", s.last)
        assertEquals("~/x", s.dir)
        assertEquals(Ask("a1b2c3d4", "Run it?", "ls -la", listOf(AskOption("1", "Sí"), AskOption("esc", "No"))), s.ask)
    }

    @Test
    fun `unknown agent and state become none and unknown, a bad key drops the entry`() {
        // a terminal is a session of its own kind, and a computer that opens them is one more thing to launch
        assertEquals("term", SessionModel.sessions(sess(entry(agent = "term", state = "")))!!.single().agent)
        assertEquals(listOf("claude", "term"), SessionModel.caps("""{"v":1,"launch":["claude","bash"],"term":1}""")!!.launch)
        assertEquals(listOf("claude"), SessionModel.caps("""{"v":1,"launch":["claude","term"]}""")!!.launch)
        val got = SessionModel.sessions(sess(entry(agent = "emacs", state = "dancing"), entry(w = "nope"), entry(w = "0xABC:7"), entry(w = "0xabc:"), entry(w = "0xabc:1234567890")))!!
        assertEquals(1, got.size)
        assertEquals("none", got[0].agent)
        assertEquals("", got[0].state)
    }

    @Test
    fun `lengths and counts are capped`() {
        val long = "x".repeat(300)
        val e = """{"w":"0xabc:7","a":"0xabc","ws":1,"agent":"codex","state":"turn","title":"$long","last":"$long","dir":"$long"}"""
        val s = SessionModel.sessions(sess(e))!!.single()
        assertEquals(80, s.title.length)
        assertEquals(120, s.last.length)
        assertEquals(80, s.dir.length)
        val many = (1..40).map { entry(w = "0xabc:$it") }
        assertEquals(24, SessionModel.sessions(sess(*many.toTypedArray()))!!.size)
    }

    @Test
    fun `an ask is capped, its bad options dropped, and with none left there is no ask`() {
        val q = "q".repeat(200)
        val cmd = "c".repeat(900)
        val opts = (1..6).map { """{"k":"$it","label":"${"l".repeat(100)}"}""" }.plus("""{"k":"BAD","label":"x"}""").joinToString(",")
        val ask = ""","ask":{"id":"a1b2c3d4","q":"$q","cmd":"$cmd","opts":[$opts]}"""
        val a = SessionModel.sessions(sess(entry(ask = ask)))!!.single().ask!!
        assertEquals(120, a.q.length)
        assertEquals(400, a.cmd.length)
        assertEquals(4, a.opts.size)
        assertEquals(60, a.opts[0].label.length)
        val none = ""","ask":{"id":"a1b2c3d4","q":"q","cmd":"","opts":[{"k":"BAD","label":"x"}]}"""
        assertNull(SessionModel.sessions(sess(entry(ask = none)))!!.single().ask)
        assertNull(SessionModel.sessions(sess(entry(ask = ""","ask":{"q":"q","opts":[{"k":"1","label":"x"}]}""")))!!.single().ask)
        assertNull(SessionModel.sessions(sess(entry(ask = ",\"ask\":\"text\"")))!!.single().ask)
    }

    @Test
    fun `bad json, a missing list and an oversized line are ignored`() {
        assertNull(SessionModel.sessions("not json"))
        assertNull(SessionModel.sessions("{}"))
        assertNull(SessionModel.sessions(sess(entry(title = "x".repeat(70_000)))))
        assertEquals(emptyList<PcSession>(), SessionModel.sessions("""{"s":[]}"""))
    }

    @Test
    fun `term keeps the last 40 lines of 320 columns within 16 KiB, and needs a valid window`() {
        val lines = (1..60).joinToString(",") { "\"" + "y".repeat(400) + "\"" }
        val t = SessionModel.term("""{"w":"0xabc:7","l":[$lines]}""")!!
        assertEquals("0xabc:7", t.w)
        assertTrue(t.lines.size <= 40)
        assertTrue(t.lines.all { it.length <= 320 })
        assertTrue(t.lines.sumOf { it.length } <= 16384)
        val wide = "w".repeat(205) + " end"
        assertEquals(listOf(wide), SessionModel.term("""{"w":"0xabc:7","l":["$wide"]}""")!!.lines)
        assertEquals(listOf("a", "b"), SessionModel.term("""{"w":"0xabc:7","l":["a","b"]}""")!!.lines)
        assertNull(SessionModel.term("""{"w":"bad","l":[]}"""))
        assertNull(SessionModel.term("""{"w":"0xabc:7"}"""))
        assertNull(SessionModel.term("nope"))
    }

    @Test
    fun `term carries the typed prompt and the status rows when the computer splits them`() {
        val t = SessionModel.term("""{"w":"0xabc:7","l":["out"],"in":"hola ⏵ x","foot":["Opus 5.5","⏵⏵ bypass"]}""")!!
        assertEquals(listOf("out"), t.lines)
        assertEquals("the typed text is kept as typed", "hola ⏵ x", t.input)
        assertEquals(listOf("Opus 5.5", "▶▶ bypass"), t.foot)
        val plain = SessionModel.term("""{"w":"0xabc:7","l":["out"]}""")!!
        assertNull(plain.input)
        assertEquals(emptyList<String>(), plain.foot)
        assertEquals(4000, SessionModel.term("""{"w":"0xabc:7","l":[],"in":"${"y".repeat(5000)}"}""")!!.input!!.length)
        assertEquals(6, SessionModel.term("""{"w":"0xabc:7","l":[],"in":"","foot":[${(1..9).joinToString(",") { "\"f$it\"" }}]}""")!!.foot.size)
    }

    @Test
    fun `dirs keep at most 12 entries with an index and a short label`() {
        val d = (0..20).joinToString(",") { """{"i":$it,"label":"~/p$it"}""" }
        val got = SessionModel.dirs("""{"d":[$d,{"label":"no index"},7]}""")!!
        assertEquals(12, got.size)
        assertEquals(Dir(0, "~/p0"), got[0])
        assertEquals(Dir(11, "~/p11"), got[11])
        assertNull(SessionModel.dirs("""{"x":1}"""))
        assertNull(SessionModel.dirs("nope"))
    }

    private fun s(w: String, ws: Int, state: String, title: String = "t") =
        PcSession(w, w.substringBefore(':'), w.substringAfter(':').toInt(), ws, "claude", state, title, "", "", null)

    @Test
    fun `group lists the desktops by their number and orders the sessions inside each`() {
        val groups = SessionModel.group(
            listOf(
                s("0x1:1", 11, "working"), s("0x2:1", 12, "turn", "b"), s("0x3:1", 12, "needs", "z"), s("0x4:1", 12, "turn", "a"),
                s("0x5:1", 18, "listen"), s("0x6:1", 18, ""), s("0x7:1", 5, "needs"), s("0x8:1", 3, "needs"),
            ),
        )
        assertEquals(listOf(3, 5, 11, 12, 18), groups.map { it.first })
        assertEquals(listOf("needs", "turn", "turn"), groups.first { it.first == 12 }.second.map { it.state })
        assertEquals(listOf("a", "b"), groups.first { it.first == 12 }.second.filter { it.state == "turn" }.map { it.title })
        assertEquals(listOf("listen", ""), groups.first { it.first == 18 }.second.map { it.state })
    }

    @Test
    fun `spans lays the twenty desktops out in order, the empty ones gathered in runs between those that hold sessions`() {
        val groups = SessionModel.group(listOf(s("0x1:1", 3, "turn"), s("0x2:1", 4, "turn"), s("0x3:1", 12, "needs"), s("0x4:1", 20, "")))
        val spans = SessionModel.spans(groups)
        assertEquals(
            listOf("free 1,2", "held 3", "held 4", "free 5,6,7,8,9,10,11", "held 12", "free 13,14,15,16,17,18,19", "held 20"),
            spans.map { if (it is DeskSpan.Held) "held ${it.ws}" else "free " + (it as DeskSpan.Free).ids.joinToString(",") },
        )
        assertEquals(groups[2].second, (spans[4] as DeskSpan.Held).sessions)
        assertEquals(listOf(DeskSpan.Free((1..20).toList())), SessionModel.spans(emptyList()))
        // A desktop off the twenty is still listed, in its place.
        val odd = SessionModel.spans(SessionModel.group(listOf(s("0x1:1", 21, "turn"))))
        assertEquals(DeskSpan.Held(21, listOf(s("0x1:1", 21, "turn"))), odd.last())
        assertEquals(2, odd.size)
    }

    @Test
    fun `the computer's browser windows are sessions of their own kind, and caps say where their viewer is`() {
        val s = SessionModel.sessions("""{"s":[{"w":"0xb1:0","a":"0xb1","ws":5,"agent":"web","state":"","title":"Celebration - YouTube","last":"www.youtube.com","dir":""}]}""")!!.single()
        assertEquals(listOf("web", 5, "Celebration - YouTube", "www.youtube.com"), listOf(s.agent, s.ws, s.title, s.last))
        assertEquals("192.0.2.10:8225", SessionModel.caps("""{"v":1,"webat":"192.0.2.10:8225"}""")!!.webat)
        for (bad in listOf("", "evil.example:80", "1.2.3.4", "1.2.3.4:8225/x", "1.2.3.4:8225#a")) assertNull(SessionModel.caps("""{"v":1,"webat":"$bad"}""")!!.webat)
        assertEquals("http://192.0.2.10:8225/#k3y&mob&bare", BrowserLink.url("192.0.2.10:8225", "k3y"))
        assertEquals("desk", BrowserLink.shown("\"desk\"")); assertEquals("mob", BrowserLink.shown("\"mob\""))
        assertEquals("tab", BrowserLink.shown("\"tab\""))
        // the button is named after the view it would change to: phone, then tablet, then the computer's own
        assertEquals(listOf("Vista tablet", "Vista ordenador", "Vista móvil"), listOf("mob", "tab", "desk").map(BrowserLink::next))
        for (odd in listOf(null, "null", "\"x\"", "desk")) assertNull(BrowserLink.shown(odd))
        assertNull(BrowserLink.url(null, "k3y")); assertNull(BrowserLink.url("1.2.3.4:8225", null)); assertNull(BrowserLink.url("1.2.3.4:8225", "a b"))
    }

    @Test
    fun `stopping one agent is an order of its own, and its answer says whether it went`() {
        assertTrue(SessionModel.caps("""{"v":1,"webnew":1}""")!!.webnew)
        assertFalse(SessionModel.caps("""{"v":1,"webat":"192.0.2.10:8225"}""")!!.webnew)
        assertEquals("s new web", Pad.launchWeb())
        // where it opens (caps.newws) and whether it did (n new)
        assertTrue(SessionModel.caps("""{"v":1,"newws":1}""")!!.newws); assertFalse(SessionModel.caps("""{"v":1,"webnew":1}""")!!.newws)
        assertEquals("s new web 7", Pad.launchWeb(7)); assertEquals("s new codex 1 20", Pad.launch("codex", 1, 20))
        assertNull(Pad.launchWeb(0)); assertNull(Pad.launchWeb(21)); assertNull(Pad.launch("codex", 1, 21))
        assertEquals(Launched("web", true, 7, 0), SessionModel.launched("""{"agent":"web","ok":1,"ws":7}"""))
        assertEquals(Launched("claude", false, null, 0), SessionModel.launched("""{"agent":"claude","ok":0}"""))
        assertNull(SessionModel.launched("""{"agent":"bash","ok":1}""")); assertNull(SessionModel.launched("""{"agent":"web","ok":1,"ws":99}"""))
        val twice = Workspaces().after("new", """{"agent":"web","ok":0}""").after("new", """{"agent":"web","ok":1,"ws":3}""")
        assertEquals(Launched("web", true, 3, 2), twice.launched)
        assertTrue(SessionModel.caps("""{"v":1,"agstop":1}""")!!.agstop)
        assertFalse(SessionModel.caps("""{"v":1,"agents":1}""")!!.agstop)
        assertEquals("s ax 0xa1:1 apart-a-01", Pad.stopAgent("0xa1:1", "apart-a-01"))
        assertNull(Pad.stopAgent("nope", "apart-a-01")); assertNull(Pad.stopAgent("0xa1:1", "../x"))
        assertEquals(AgStop("0xa1:1", "apart-a-01", true, "", 0), SessionModel.agx("""{"w":"0xa1:1","i":"apart-a-01","ok":1}"""))
        assertEquals(AgStop("0xa1:1", "apart-a-01", false, "missing", 0), SessionModel.agx("""{"w":"0xa1:1","i":"apart-a-01","ok":0,"why":"missing"}"""))
        assertNull(SessionModel.agx("""{"w":"x","i":"apart-a-01","ok":1}""")); assertNull(SessionModel.agx("""{"w":"0xa1:1","i":"../x","ok":1}""")); assertNull(SessionModel.agx("nope"))
        val heard = Workspaces().after("agx", """{"w":"0xa1:1","i":"apart-a-01","ok":1}""").after("agx", """{"w":"0xa1:1","i":"apart-a-01","ok":0,"why":"busy"}""")
        assertEquals(AgStop("0xa1:1", "apart-a-01", false, "busy", 2), heard.agx)
    }

    @Test
    fun `the agents a session launched are read with their names, and an agent's conversation is told from the session's`() {
        assertTrue(SessionModel.caps("""{"v":1,"agents":1}""")!!.agents)
        assertFalse(SessionModel.caps("""{"v":1}""")!!.agents)
        val (w, list) = SessionModel.agents("""{"w":"0xa1:1","a":[{"i":"apart-a-01","name":"part-a","desc":"La parte A"},{"i":"../x","name":"bad"},{"i":"b2","name":""}]}""")!!
        assertEquals("0xa1:1", w)
        assertEquals(listOf(SubAgent("apart-a-01", "part-a", "La parte A"), SubAgent("b2", "b2", "")), list)
        assertNull(SessionModel.agents("""{"w":"nope","a":[]}"""))
        assertEquals("n ag apart-a-01", Pad.agent("apart-a-01")); assertEquals("n ag -", Pad.agent(null)); assertNull(Pad.agent("../x"))
        val main = Workspaces().after("hist", """{"w":"0xa1:1","all":[{"id":"a1","r":"u","t":"hola"}]}""")
        assertNull(main.hist!!.ag)
        // What an agent says is not added to the session's own conversation, nor the other way round.
        assertEquals(main, main.after("hist", """{"w":"0xa1:1","ag":"apart-a-01","add":[{"id":"b1","r":"a","t":"hecha"}]}"""))
        val sub = main.after("hist", """{"w":"0xa1:1","ag":"apart-a-01","all":[{"id":"b1","r":"u","t":"haz A"}]}""")
        assertEquals("apart-a-01", sub.hist!!.ag)
        assertEquals(sub, sub.after("hist", """{"w":"0xa1:1","add":[{"id":"a2","r":"a","t":"buenas"}]}"""))
        assertEquals(listOf("b1", "b2"), sub.after("hist", """{"w":"0xa1:1","ag":"apart-a-01","add":[{"id":"b2","r":"a","t":"hecha"}]}""").hist!!.entries.map { it.id })
        // A prompt sent while an agent is read goes to the session: it is not shown in the agent's conversation.
        assertEquals(sub, sub.echoed("0xa1:1", "sigue"))
        assertEquals(listOf("0xa1:1" to list), listOf(Workspaces().after("ags", """{"w":"0xa1:1","a":[{"i":"apart-a-01","name":"part-a","desc":"La parte A"},{"i":"b2","name":""}]}""").agents))
    }

    @Test
    fun `caps files tells a computer that stores any file`() {
        assertTrue(SessionModel.caps("""{"v":1,"media":1,"files":1}""")!!.files)
        assertFalse(SessionModel.caps("""{"v":1,"media":1}""")!!.files)
    }

    @Test
    fun `S1 codex needs comes before claude turn in 12 and ws 18 follows`() {
        val groups = SessionModel.group(listOf(s("0x1:1", 18, "listen"), s("0x2:1", 12, "turn"), s("0x3:1", 12, "needs")))
        assertEquals(listOf(12, 18), groups.map { it.first })
        assertEquals(listOf("needs", "turn"), groups[0].second.map { it.state })
    }

    @Test
    fun `S2 a needs on ws 15 does not move it before ws 11`() {
        val groups = SessionModel.group(listOf(s("0x1:1", 11, "working"), s("0x2:1", 15, "needs")))
        assertEquals(listOf(11, 15), groups.map { it.first })
    }

    private fun read(vararg e: String) = SessionModel.sessions(sess(*e))!!

    @Test
    fun `a session that needs you is ask, any other state has no signal`() {
        assertEquals(Attention.ASK, SessionModel.attention(read(entry(state = "needs")).single()))
        listOf("turn", "working", "listen", "").forEach {
            assertEquals("state '$it'", Attention.NONE, SessionModel.attention(read(entry(state = it)).single()))
        }
    }

    @Test
    fun `a desktop takes the highest signal of its sessions, and none when empty`() {
        val one = entry(w = "0xabc:1", state = "turn")
        val two = entry(w = "0xabc:2", state = "needs")
        assertEquals(Attention.ASK, SessionModel.attention(read(one, two)))
        assertEquals(Attention.ASK, SessionModel.attention(read(two, one)))
        assertEquals(Attention.NONE, SessionModel.attention(read(one)))
        assertEquals(Attention.NONE, SessionModel.attention(emptyList<PcSession>()))
    }

    @Test
    fun `the signal changes neither the order of the list nor the urgency of the states`() {
        val got = SessionModel.group(
            read(
                entry(w = "0xabc:1", state = "", title = "d"), entry(w = "0xabc:2", state = "working", title = "c"),
                entry(w = "0xabc:3", state = "turn", title = "b"), entry(w = "0xabc:4", state = "needs", title = "z"),
            ),
        ).single().second
        assertEquals(listOf("z", "b", "c", "d"), got.map { it.title })
        assertEquals(listOf(0, 1, 2, 2, 3), listOf("needs", "turn", "working", "listen", "").map(SessionModel::urgency))
    }

    private fun histText(t: String) = SessionModel.hist("""{"w":"0xabc:7","all":[{"id":"a1","r":"a","t":"$t"}]}""")!!.first.entries.single().t

    @Test
    fun `a long conversation entry arrives whole, up to its own cap`() {
        assertEquals(10_000, histText("x".repeat(10_000)).length)
        assertEquals(12_000, histText("x".repeat(13_000)).length)
        val capped = "x".repeat(11_997) + "\uD83D\uDE00…"
        assertEquals(capped, histText(capped))
    }

    @Test
    fun `the composer's text keeps its own smaller limit`() {
        val term = SessionModel.term("""{"w":"0xabc:7","l":["a"],"in":"${"x".repeat(5_000)}"}""")!!
        assertEquals(4_000, term.input!!.length)
    }
}

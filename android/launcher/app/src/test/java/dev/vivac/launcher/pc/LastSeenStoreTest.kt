package dev.vivac.launcher.pc

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneOffset

@RunWith(AndroidJUnit4::class)
class LastSeenStoreTest {
    private val prefs by lazy { ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("vivac.pc", Context.MODE_PRIVATE) }
    private var now = 1_000_000L
    private val store by lazy { LastSeenStore(prefs) { now } }

    private fun session(w: String, title: String, ws: Int, state: String = "needs") = PcSession(
        w, w.substringBefore(':'), 7, ws, "claude", state, title, "SECRET LAST LINE", "~/proj",
        Ask("a1b2c3d4", "SECRET QUESTION", "SECRET CMD", listOf(AskOption("1", "x"))),
    )

    @Before fun clean() { prefs.edit().clear().commit() }

    @Test
    fun `S11 only the agent, title, desktop and folder are stored, with the time, in one key of its own file`() {
        store.save(listOf(session("0xabc:7", "api", 12)), force = true)
        val raw = prefs.getString("lastSeen", null)!!
        assertEquals(setOf("lastSeen"), prefs.all.keys)
        assertEquals(setOf("at", "s"), JSONObject(raw).keys().asSequence().toSet())
        val e = JSONObject(raw).getJSONArray("s").getJSONObject(0)
        assertEquals(setOf("agent", "title", "ws", "dir"), e.keys().asSequence().toSet())
        listOf("SECRET", "0xabc", "needs", "a1b2c3d4", "last", "ask", "term").forEach { assertFalse(it, raw.contains(it)) }
    }

    @Test
    fun `what was stored reads back`() {
        store.save(listOf(session("0xabc:7", "api", 12), session("0xabc:8", "web", 3)), force = true)
        assertEquals(LastSeen(1_000_000L, listOf(SeenSession("claude", "api", 12, "~/proj"), SeenSession("claude", "web", 3, "~/proj"))), store.read())
    }

    @Test
    fun `it is written at most every 30 seconds, unless forced, and an empty list never replaces a good one`() {
        assertTrue(store.save(listOf(session("0xabc:7", "one", 1))))
        now += 29_999
        assertFalse(store.save(listOf(session("0xabc:7", "two", 1))))
        assertEquals("one", store.read()!!.sessions.single().title)
        now += 1
        assertTrue(store.save(listOf(session("0xabc:7", "three", 1))))
        assertEquals("three", store.read()!!.sessions.single().title)
        assertTrue(store.save(listOf(session("0xabc:7", "four", 1)), force = true))
        assertFalse(store.save(emptyList(), force = true))
        assertEquals("four", store.read()!!.sessions.single().title)
    }

    @Test
    fun `nothing stored, or garbage, reads as nothing`() {
        assertNull(store.read())
        prefs.edit().putString("lastSeen", "not json").commit()
        assertNull(store.read())
        prefs.edit().putString("lastSeen", """{"at":1}""").commit()
        assertNull(store.read())
        prefs.edit().putString("lastSeen", """{"at":5,"s":[{"agent":"claude"},7,{"agent":"x","title":"t","ws":2,"dir":""}]}""").commit()
        assertEquals(listOf(SeenSession("x", "t", 2, "")), store.read()!!.sessions)
    }

    @Test
    fun `the time reads as hours and minutes in the given zone`() {
        assertEquals("10:42", LastSeen(((10 * 60 + 42) * 60_000L), emptyList()).clock(ZoneOffset.UTC))
        assertEquals("12:42", LastSeen(((10 * 60 + 42) * 60_000L), emptyList()).clock(ZoneOffset.ofHours(2)))
    }
}

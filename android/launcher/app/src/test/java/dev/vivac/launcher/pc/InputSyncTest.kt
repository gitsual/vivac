package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class InputSyncTest {
    private var now = 0L
    private val sync = InputSync(clock = { now })

    @Test
    fun `typing sends only the difference from what the computer has`() {
        assertEquals(0 to "hola", sync.typed("hola"))
        assertEquals(0 to " mundo", sync.typed("hola mundo"))
        assertEquals("a deletion is backspaces", 3 to "", sync.typed("hola mu"))
        assertEquals("a change in the middle erases back to it", 4 to "XX mu", sync.typed("holXX mu"))
        assertNull("no change, nothing", sync.typed("holXX mu"))
    }

    @Test
    fun `the computer's prompt fills the field while the person is not typing`() {
        assertEquals("hecho en el PC", sync.heard("hecho en el PC"))
        assertEquals("then typing goes from there", 0 to "!", sync.typed("hecho en el PC!"))
    }

    @Test
    fun `while typing, the computer's older view does not undo it`() {
        sync.typed("abc")
        now = 500
        assertNull("lagging behind", sync.heard("ab"))
        now = 3_000
        assertEquals("after a pause the computer wins", "ab", sync.heard("ab"))
        assertEquals(0 to "z", sync.typed("abz"))
    }

    @Test
    fun `the same text, or the same but for trailing spaces the screen drops, changes nothing`() {
        sync.typed("hola ")
        now = 5_000
        assertNull(sync.heard("hola"))
        assertEquals(0 to "x", sync.typed("hola x"))
        assertNull(sync.heard("hola x"))
    }

    @Test
    fun `sending clears both, and an unknown prompt changes nothing`() {
        sync.typed("ls")
        sync.sent()
        assertEquals("", sync.text)
        assertEquals(0 to "a", sync.typed("a"))
        now = 9_000
        assertNull(sync.heard(null))
    }

    @Test
    fun `a refused edit stays pending, the computer's view ignored, until it goes through`() {
        assertEquals(0 to "hola", sync.typed("hola") { _, _ -> false })
        assertTrue(sync.pending)
        now += 10_000
        assertNull(sync.heard("otra cosa"))
        assertEquals("the whole difference again", 0 to "hola", sync.typed("hola") { _, _ -> true })
        assertFalse(sync.pending)
    }

    @Test
    fun `over 4000 bytes nothing is sent or taken from the computer, and shortening sends the whole difference`() {
        sync.typed("a".repeat(3990))
        var offered = 0
        assertNull(sync.typed("a".repeat(3990) + "b".repeat(100)) { _, _ -> offered++; true })
        assertEquals(0, offered)
        assertTrue(sync.pending)
        now += 10_000
        assertNull(sync.heard("lo del PC"))
        assertEquals("exactly the limit goes", 0 to "b".repeat(10), sync.typed("a".repeat(3990) + "b".repeat(10)))
    }

    @Test
    fun `the limit counts bytes, not characters`() {
        assertNull(sync.typed("ñ".repeat(2001)))
        assertEquals(0 to "ñ".repeat(2000), sync.typed("ñ".repeat(2000)))
    }

    @Test
    fun `the message just sent does not come back while the computer's screen catches up`() {
        sync.typed("ls")
        sync.sent()
        now = 1_000
        assertNull("typed there a moment late", sync.heard("ls"))
        assertEquals("the next message starts from an empty prompt", 0 to "x", sync.typed("x"))
        sync.sent()
        now = 7_000
        assertEquals("still there after a while: Enter did not take, so it shows", "x", sync.heard("x"))
    }

    @Test
    fun `after a lost edit the longest text the prompt may hold is erased and all of it typed again`() {
        sync.typed("a long text")
        sync.typed("a")
        sync.lost()
        assertTrue(sync.pending)
        assertNull("the prompt's old view does not win", sync.heard(""))
        assertEquals(11 to "a", sync.typed("a"))
        assertFalse(sync.pending)
        assertNull(sync.typed("a"))
    }
}

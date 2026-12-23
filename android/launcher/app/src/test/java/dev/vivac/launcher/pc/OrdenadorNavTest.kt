package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OrdenadorNavTest {
    private val w1 = "0xabc:7"
    private val w2 = "0xabc:8"

    @Test
    fun `it starts at home with nothing pinned`() {
        val nav = OrdenadorNav()
        assertEquals(OrdenadorScreen.Home, nav.top)
        assertNull(nav.pinned)
    }

    @Test
    fun `opening a session pins it and back returns home`() {
        val nav = OrdenadorNav().session(w1, "claude")
        assertEquals(OrdenadorScreen.Session(w1), nav.top)
        assertEquals(w1, nav.pinned)
        assertEquals(OrdenadorScreen.Home, nav.back().top)
        assertNull(nav.back().pinned)
    }

    @Test
    fun `a browser window opens the browser screen, and pins nothing`() {
        val nav = OrdenadorNav().session("0xb1:0", "web")
        assertEquals(OrdenadorScreen.Web("0xb1:0"), nav.top)
        assertEquals(null, nav.pinned)
        assertEquals(OrdenadorScreen.Home, nav.back().top)
    }

    @Test
    fun `a hermes session opens the Hermes screen, pinned too`() {
        val nav = OrdenadorNav().session(w1, "hermes")
        assertEquals(OrdenadorScreen.Hermes(w1), nav.top)
        assertEquals(w1, nav.pinned)
    }

    @Test
    fun `moving to another session from a session replaces it, one back still goes home`() {
        val nav = OrdenadorNav().session(w1, "claude").session(w2, "codex")
        assertEquals(OrdenadorScreen.Session(w2), nav.top)
        assertEquals(OrdenadorScreen.Home, nav.back().top)
        assertEquals(OrdenadorScreen.Session(w2), OrdenadorNav().session(w1, "hermes").session(w2, "codex").top)
    }

    @Test
    fun `a new session is opened from home, and back returns`() {
        val nav = OrdenadorNav().newSession()
        assertEquals(OrdenadorScreen.New, nav.top)
        assertNull(nav.pinned)
        assertEquals(OrdenadorScreen.Home, nav.back().top)
        assertEquals("not stacked twice", OrdenadorScreen.Home, nav.newSession().back().top)
    }

    @Test
    fun `back at home stays home, and leaving the page resets to home`() {
        assertEquals(OrdenadorNav(), OrdenadorNav().back())
        assertEquals(OrdenadorNav(), OrdenadorNav().session(w1, "claude").reset())
        assertEquals(true, OrdenadorNav().isHome)
        assertEquals(false, OrdenadorNav().session(w1, "claude").isHome)
    }

    @Test
    fun `other windows open from home, are not pinned, and back returns to the list`() {
        val nav = OrdenadorNav().others()
        assertEquals(OrdenadorScreen.Others, nav.top)
        assertNull(nav.pinned)
        assertEquals(OrdenadorScreen.Home, nav.back().top)
        assertEquals("not stacked twice", OrdenadorScreen.Home, nav.others().back().top)
        assertEquals("not opened over a session", OrdenadorScreen.Session(w1), OrdenadorNav().session(w1, "claude").others().top)
    }

    @Test
    fun `the touchpad opens from home, is not pinned, and back returns to the list`() {
        val nav = OrdenadorNav().touchpad()
        assertEquals(OrdenadorScreen.Touchpad, nav.top)
        assertNull(nav.pinned)
        assertEquals(OrdenadorScreen.Home, nav.back().top)
        assertEquals("not stacked twice", OrdenadorScreen.Home, nav.touchpad().back().top)
        assertEquals("not opened over a session", OrdenadorScreen.Session(w1), OrdenadorNav().session(w1, "claude").touchpad().top)
    }
}

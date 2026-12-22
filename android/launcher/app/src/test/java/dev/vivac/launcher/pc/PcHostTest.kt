package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PcHostTest {
    private val line = """snaps {"s":[{"i":0,"fecha":"2026-12-21T23:26:46","kind":"manual","windows":6,"default":true},""" +
        """{"i":1,"fecha":"2026-12-21T20:00:00","kind":"auto","windows":3,"default":false}],"power":["off","reboot","suspend","halt"]}"""

    @Test
    fun `the saved sessions and power words are read, unknown words dropped`() {
        val h = SessionModel.host(line.removePrefix("snaps "))!!
        assertEquals(listOf(Snap(0, "2026-12-21T23:26:46", auto = false, windows = 6, default = true), Snap(1, "2026-12-21T20:00:00", auto = true, windows = 3, default = false)), h.snaps)
        assertEquals(listOf("off", "reboot", "suspend"), h.power)
        assertNull(SessionModel.host("{}"))
        assertNull(SessionModel.host("nope"))
    }

    @Test
    fun `a photo is named for a person, never by its file`() {
        assertEquals("21 dic, 23:26 · 6 ventanas · la de siempre", Snap(0, "2026-12-21T23:26:46", false, 6, true).label())
        assertEquals("21 dic, 20:00 · 1 ventana · automática", Snap(1, "2026-12-21T20:00:00", true, 1, false).label())
    }

    @Test
    fun `the computer's answer gets through the line parser to the session`() {
        val parsed = Pad.inbound("n $line")
        assertEquals(Inbound.Native("snaps", line.removePrefix("snaps ")), parsed)
        val s = NativeSession { true }
        s.setOnline(true)
        (parsed as Inbound.Native).let { s.hear("${it.kind} ${it.json}") }
        assertEquals(listOf("off", "reboot", "suspend"), s.model.value.host?.power)
    }

    @Test
    fun `the lines vivac-pc-pad reads for sessions and power`() {
        assertEquals("h snaps", Pad.snapsRequest())
        assertEquals("h save", Pad.snapSave())
        assertEquals("h load 3", Pad.snapLoad(3))
        assertNull(Pad.snapLoad(-1)); assertNull(Pad.snapLoad(100))
        assertEquals("h power off", Pad.power("off"))
        assertNull(Pad.power("hibernate"))
    }

    @Test
    fun `the session asks while online, and acts only on what the computer offered`() {
        val sent = mutableListOf<String>()
        val s = NativeSession { sent.add(it) }
        s.requestHost(); s.saveSnap(); s.loadSnap(0); s.power("off")
        assertEquals(emptyList<String>(), sent)
        s.setOnline(true)
        s.requestHost()
        s.saveSnap(); s.loadSnap(0); s.power("off")
        assertEquals("nothing before the computer answered", listOf("h snaps"), sent)
        s.hear(line)
        assertEquals(2, s.model.value.host?.snaps?.size)
        s.saveSnap(); s.loadSnap(1); s.loadSnap(5); s.power("reboot"); s.power("hibernate")
        assertEquals(listOf("h snaps", "h save", "h load 1", "h power reboot"), sent)
        s.setOnline(false); s.setOnline(true)
        assertNull("a new connection forgets it", s.model.value.host)
    }
}

package dev.vivac.launcher.pc

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vivac.launcher.core.PageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Closing an agent session of the computer from the phone: asked twice, and only on a computer that closes them. */
@RunWith(AndroidJUnit4::class)
class SessionCloseTest {
    @get:Rule val compose = createComposeRule()
    private val w = "0xabc:7"
    private val sent = mutableListOf<String>()
    private val session = NativeSession { sent.add(it) }
    private val closed = mutableListOf<String>()

    private fun model(caps: String): Workspaces {
        session.setOnline(true); session.setVisible(true)
        session.hear("caps $caps")
        session.hear("""sess {"s":[{"w":"$w","a":"0xabc","ws":12,"agent":"claude","state":"turn","title":"api","last":"","dir":"~/proj"},{"w":"0xdef:1","a":"0xdef","ws":3,"agent":"codex","state":"working","title":"web","last":"","dir":"~/web"}]}""")
        sent.clear()
        return session.model.value
    }
    private fun show(caps: String = """{"v":1,"sess":1,"send":1,"close":1}""", online: Boolean = true) {
        val m = model(caps)
        compose.setContent { NativePage(m, listOf(PageView.Native, PageView.Camp), {}, {}, {}, {}, {}, {}, online = online, onClose = { closed += it.w }) }
    }

    @Test
    fun `the order names a window, and the capability is off until the computer says it`() {
        assertEquals("s x $w", Pad.closeSession(w))
        assertNull(Pad.closeSession("nope"))
        assertFalse(SessionModel.caps("""{"v":1,"send":1}""")!!.close)
        model("""{"v":1,"sess":1,"send":1}""")
        session.close(w)
        assertTrue(sent.isEmpty())
        model("""{"v":1,"sess":1,"send":1,"close":1}""")
        session.close(w)
        assertEquals(listOf("s x $w"), sent)
    }

    @Test
    fun `closing asks first, and cancelling closes nothing`() {
        show()
        compose.onNodeWithContentDescription("Cerrar api").performClick()
        compose.onNodeWithText("¿Cerrar esta sesión?").assertExists()
        compose.onNodeWithText("Cancelar").performClick()
        compose.onNodeWithText("¿Cerrar esta sesión?").assertDoesNotExist()
        assertTrue(closed.isEmpty())
    }

    @Test
    fun `confirming closes that very session`() {
        show()
        compose.onNodeWithContentDescription("Cerrar web").performClick()
        compose.onNodeWithText("Cerrar sesión").performClick()
        assertEquals(listOf("0xdef:1"), closed)
        compose.onNodeWithText("¿Cerrar esta sesión?").assertDoesNotExist()
    }

    @Test
    fun `no cross on a computer that does not close sessions`() {
        show(caps = """{"v":1,"sess":1,"send":1}""")
        compose.onAllNodesWithContentDescription("Cerrar api").assertCountEquals(0)
    }

    @Test
    fun `the page leaves the halo of a waiting session room at its sides`() {
        assertTrue(dev.vivac.launcher.ui.HALO_REACH >= 7.dp)
        show()
        compose.onNodeWithContentDescription("Cerrar api").assertExists()
    }
}

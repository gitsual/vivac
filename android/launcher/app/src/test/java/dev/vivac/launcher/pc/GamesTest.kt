package dev.vivac.launcher.pc

import android.content.ComponentName
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class GamesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val list = """{"host":"Arch","g":[{"t":"Pantalla TELE","id":"1863710297"},{"t":"NieR Replicant","id":"1141555438"}]}"""
    private val caps = """{"v":1,"sess":1,"games":1,"tele":1}"""

    @Test
    fun `the games the computer publishes are read, and anything odd in them is left out`() {
        assertEquals(PcGames("Arch", listOf(PcGame("1863710297", "Pantalla TELE"), PcGame("1141555438", "NieR Replicant"))), GamesLink.parse(list))
        val odd = """{"host":"","g":[{"t":"a","id":"x1"},{"t":"","id":"5"},{"t":"b","id":"12345678901"},7,{"t":"ok","id":"7"}]}"""
        assertEquals(PcGames(null, listOf(PcGame("7", "ok"))), GamesLink.parse(odd))
        for (bad in listOf("not json", "[]", """{"g":7}""")) assertNull(bad, GamesLink.parse(bad))
        assertEquals("7" to "QUJD", GamesLink.cover("""{"id":"7","d":"QUJD"}"""))
        for (bad in listOf("not json", """{"id":"7"}""", """{"id":"x","d":"QUJD"}""")) assertNull(bad, GamesLink.cover(bad))
        assertEquals(true, GamesLink.tele("""{"on":true}"""))
        assertEquals(false, GamesLink.tele("""{"on":false}"""))
        for (bad in listOf("not json", "{}")) assertNull(bad, GamesLink.tele(bad))
    }

    @Test
    fun `the model keeps the games, their covers and the TV mode, and the pad says the orders and lets the answers through`() {
        val m = Workspaces().after("caps", caps).after("games", list).after("cover", """{"id":"7","d":"QUJD"}""").after("tele", """{"on":true}""")
        assertTrue(m.caps!!.games && m.caps!!.tele)
        assertFalse(SessionModel.caps("""{"v":1}""")!!.let { it.games || it.tele })
        assertEquals(2, m.games!!.list.size)
        assertEquals(mapOf("7" to "QUJD"), m.covers)
        assertEquals(true, m.tele)
        assertEquals(1, m.teleN)
        assertEquals(2, m.after("tele", """{"on":false}""").teleN)
        for (kind in listOf("games", "cover", "tele")) {
            assertEquals(m, m.after(kind, "not json"))
            assertEquals(Inbound.Native(kind, "{}"), Pad.inbound("n $kind {}"))
        }
        assertEquals("h games", Pad.gamesRequest())
        assertEquals("h cover 1141555438", Pad.cover("1141555438"))
        assertNull(Pad.cover("../x"))
        assertEquals(listOf("h tele", "h tele on", "h tele off"), listOf(Pad.tele(null), Pad.tele(true), Pad.tele(false)))
    }

    @Test
    fun `the games are a screen above the list, opened from the list only`() {
        assertEquals(OrdenadorScreen.Games, OrdenadorNav().games().top)
        val inSession = OrdenadorNav().session("0xa4:1", "claude")
        assertEquals(inSession, inSession.games())
        assertEquals(OrdenadorScreen.Home, OrdenadorNav().games().back().top)
    }

    @Test
    fun `a game starts in Moonlight by the computer's name and the game's number, and says when Moonlight is not there`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = shadowOf(context as android.app.Application)
        assertTrue(GameStart(context).start("Arch", "1141555438"))
        val intent = app.nextStartedActivity
        assertEquals(ComponentName("com.limelight", "com.limelight.ShortcutTrampoline"), intent.component)
        assertEquals("Arch", intent.getStringExtra("Name"))
        assertEquals("1141555438", intent.getStringExtra("AppId"))
        app.checkActivities(true)
        assertFalse("no Moonlight on this phone", GameStart(context).start("Arch", "1141555438"))
    }

    private var live by mutableStateOf(Workspaces())
    private val sent = mutableListOf<String>()
    private val started = mutableListOf<String>()
    private var moonlight = true
    private var backs = 0

    private fun show(online: Boolean = true) = compose.setContent {
        GamesScreen(live, online, { sent += it }, { host, id -> started += "$host $id"; moonlight }) { backs++ }
    }

    @Test
    fun `the screen asks for the games, their covers and the TV mode, and a game waits for the TV mode before it starts`() {
        live = Workspaces().after("caps", caps)
        show()
        compose.waitForIdle()
        assertEquals(listOf("h games", "h tele"), sent)
        live = live.after("games", list).after("tele", """{"on":false}""")
        compose.waitForIdle()
        assertEquals(listOf("h games", "h tele", "h cover 1863710297", "h cover 1141555438"), sent)
        live = live.after("cover", """{"id":"1141555438","d":"QUJD"}""")
        compose.waitForIdle()
        assertEquals("a cover is asked for once", 4, sent.size)
        compose.onNodeWithText("Apagar el modo tele").assertDoesNotExist()
        compose.onNodeWithText("NieR Replicant").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals("h tele on", sent.last())
        assertEquals(emptyList<String>(), started)
        compose.onNodeWithText("Encendiendo el modo tele…").assertIsDisplayed()
        live = live.after("tele", """{"on":true}""")
        compose.waitForIdle()
        assertEquals(listOf("Arch 1141555438"), started)
        compose.onNodeWithText("Encendiendo el modo tele…").assertDoesNotExist()
        // with the TV mode on, the next game starts at once, and the mode can be turned off from here
        compose.onNodeWithText("Pantalla TELE").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Arch 1141555438", "Arch 1863710297"), started)
        compose.onNodeWithText("Apagar el modo tele").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("h tele off", sent.last())
        compose.onNodeWithContentDescription("Volver").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, backs)
    }

    @Test
    fun `a TV mode that does not come on, or a phone without Moonlight, is said instead of starting`() {
        live = Workspaces().after("caps", caps).after("games", list).after("tele", """{"on":false}""")
        show()
        compose.waitForIdle()
        compose.onNodeWithText("NieR Replicant").performClick()
        live = live.after("tele", """{"on":false}""")
        compose.waitForIdle()
        compose.onNodeWithText("El modo tele no se encendió en el ordenador").assertIsDisplayed()
        assertEquals(emptyList<String>(), started)
        moonlight = false
        live = live.after("tele", """{"on":true}""")
        compose.waitForIdle()
        assertEquals("the game that failed does not start later by itself", emptyList<String>(), started)
        compose.onNodeWithText("NieR Replicant").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Arch 1141555438"), started)
        compose.onNodeWithText("Falta Moonlight en el móvil, o no está emparejado con el ordenador").assertIsDisplayed()
    }

    @Test
    fun `a computer with no TV mode starts the game at once, one that names no host says so, and one with no games too`() {
        live = Workspaces().after("caps", """{"v":1,"sess":1,"games":1}""").after("games", list)
        show()
        compose.waitForIdle()
        assertEquals(listOf("h games", "h cover 1863710297", "h cover 1141555438"), sent)
        compose.onNodeWithText("NieR Replicant").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Arch 1141555438"), started)
        live = live.after("games", """{"g":[{"t":"NieR Replicant","id":"1141555438"}]}""")
        compose.waitForIdle()
        compose.onNodeWithText("NieR Replicant").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("El ordenador no dice con qué nombre lo conoce Moonlight").assertIsDisplayed()
        assertEquals(1, started.size)
        live = live.after("games", """{"g":[]}""")
        compose.waitForIdle()
        compose.onNodeWithText("El ordenador no publica ningún juego").assertIsDisplayed()
    }

    private val blocked = """{"host":"Arch","g":[{"t":"Pantalla TELE","id":"1863710297"},""" +
        """{"t":"NieR Replicant","id":"1141555438","b":"Falta aceptar la licencia","w":"Steam enseña el acuerdo al abrirlo."}]}"""

    @Test
    fun `a game that can not be played now is read with what blocks it and why`() {
        val nier = PcGame("1141555438", "NieR Replicant", "Falta aceptar la licencia", "Steam enseña el acuerdo al abrirlo.")
        assertEquals(PcGames("Arch", listOf(PcGame("1863710297", "Pantalla TELE"), nier)), GamesLink.parse(blocked))
        val odd = """{"g":[{"t":"a","id":"1","w":"a detail alone blocks nothing"},{"t":"b","id":"2","b":""},{"t":"c","id":"3","b":"El disco no está enchufado"}]}"""
        assertEquals(listOf(PcGame("1", "a"), PcGame("2", "b"), PcGame("3", "c", "El disco no está enchufado", null)), GamesLink.parse(odd)!!.list)
    }

    @Test
    fun `a blocked game says so, unfolds why instead of starting, and starts only when asked to anyway`() {
        live = Workspaces().after("caps", caps).after("games", blocked).after("tele", """{"on":false}""")
        show()
        compose.waitForIdle()
        sent.clear()
        compose.onNodeWithText("Bloqueado · Falta aceptar la licencia").assertIsDisplayed()
        compose.onNodeWithText("Steam enseña el acuerdo al abrirlo.").assertDoesNotExist()
        compose.onNodeWithContentDescription("NieR Replicant, bloqueado: ver por qué").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Steam enseña el acuerdo al abrirlo.").assertIsDisplayed()
        assertEquals("unfolding asks the computer for nothing", emptyList<String>(), sent + started)
        // folding it again
        compose.onNodeWithContentDescription("NieR Replicant, bloqueado: ocultar el motivo").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Steam enseña el acuerdo al abrirlo.").assertDoesNotExist()
        compose.onNodeWithText("Abrir igualmente").assertDoesNotExist()
        // with the reason read, the game can be tried anyway: that is how a licence agreement gets accepted
        compose.onNodeWithContentDescription("NieR Replicant, bloqueado: ver por qué").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Abrir igualmente").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        assertEquals(listOf("h tele on"), sent)
        live = live.after("tele", """{"on":true}""")
        compose.waitForIdle()
        assertEquals(listOf("Arch 1141555438"), started)
        // a free game next to it starts as ever
        compose.onNodeWithText("Pantalla TELE").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Arch 1141555438", "Arch 1863710297"), started)
    }

    @Test
    fun `offline nothing is asked and a game does nothing`() {
        live = Workspaces().after("caps", caps).after("games", list).after("tele", """{"on":true}""")
        show(online = false)
        compose.waitForIdle()
        compose.onNodeWithText("NieR Replicant").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), sent + started)
    }

    @Test
    fun `before the list comes the screen says it is asking, and the page's entry opens it`() {
        live = Workspaces().after("caps", caps)
        var opened = 0
        compose.setContent { androidx.compose.foundation.layout.Column { GamesButton { opened++ }; GamesScreen(live, true, { sent += it }, { _, _ -> true }) {} } }
        compose.waitForIdle()
        compose.onNodeWithText("Preguntando al ordenador…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Juegos del ordenador").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, opened)
    }
}

package dev.vivac.launcher.pc

import android.Manifest
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** A permission answer chosen by the test. */
class FakeMic(var grant: Boolean = true) : MicPermission {
    var asked = 0
    override fun ask(result: (Boolean) -> Unit) { asked++; result(grant) }
}

@RunWith(AndroidJUnit4::class)
class VoiceBarTest {
    @get:Rule val compose = createComposeRule()
    private var now = 0L
    private val rec = FakeRecorder()
    private val sent = mutableListOf<ByteArray>()
    private val said = mutableListOf<String>()
    private val note = VoiceNote(rec, clock = { now }, send = { sent += it })

    private fun show(mic: MicPermission = FakeMic()) {
        compose.setContent { VoiceBar(VoicePort(note, mic, { said += it })) }
    }

    @Test
    fun `labels follow the state`() {
        assertEquals(VoiceLook("Grabar", null, false), VoiceLook.of(VoiceState.Idle, 0))
        assertEquals(VoiceLook("Enviar", "Grabando 12 s", true), VoiceLook.of(VoiceState.Recording(0), 12))
    }

    @Test
    fun `record, see the seconds, then send the wav`() {
        show()
        compose.onNodeWithText("Descartar").assertIsNotEnabled().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Grabar").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Grabando 0 s").assertExists()
        compose.onNodeWithText("Descartar").assertIsEnabled()
        now = 12_000
        compose.mainClock.advanceTimeBy(1_100)
        compose.onNodeWithText("Grabando 12 s").assertExists()
        compose.onNodeWithText("Enviar").performClick()
        compose.waitForIdle()
        assertEquals(1, sent.size)
        assertArrayEquals(Voice.wav(rec.pcm), sent[0])
        compose.onNodeWithText("Grabar").assertExists()
    }

    @Test
    fun `the ticker sends by itself at the cap`() {
        show()
        compose.onNodeWithText("Grabar").performClick()
        now = VoiceState.CAP_SECONDS * 1000L
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        assertEquals(1, sent.size)
        compose.onNodeWithText("Grabar").assertExists()
    }

    @Test
    fun `going to the background drops a note being recorded, and leaves an idle bar alone`() {
        val owner = object : LifecycleOwner { val registry = LifecycleRegistry(this); override val lifecycle: Lifecycle get() = registry }
        compose.runOnUiThread { owner.registry.currentState = Lifecycle.State.RESUMED }
        compose.setContent { CompositionLocalProvider(LocalLifecycleOwner provides owner) { VoiceBar(VoicePort(note, FakeMic(), { said += it })) } }
        compose.onNodeWithText("Grabar").performClick()
        compose.runOnUiThread { owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP) }
        compose.waitForIdle()
        assertEquals(listOf("start", "cancel"), rec.calls)
        assertTrue(sent.isEmpty())
        assertEquals(VoiceState.Idle, note.state.value)
        compose.runOnUiThread { owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START); owner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP) }
        compose.waitForIdle()
        assertEquals("nothing more to drop", listOf("start", "cancel"), rec.calls)
    }

    @Test
    fun `discard keeps nothing`() {
        show()
        compose.onNodeWithText("Grabar").performClick()
        compose.onNodeWithText("Descartar").performClick()
        compose.waitForIdle()
        assertTrue(sent.isEmpty())
        assertEquals(listOf("start", "cancel"), rec.calls)
        compose.onNodeWithText("Descartar").assertIsNotEnabled()
    }

    @Test
    fun `without the microphone's permission nothing records and it says so`() {
        val mic = FakeMic(grant = false)
        show(mic)
        compose.onNodeWithText("Grabar").performClick()
        compose.waitForIdle()
        assertEquals(listOf("Sin permiso de micrófono"), said)
        assertTrue(rec.calls.isEmpty())
        compose.onNodeWithText("Grabar").assertExists()
        // Asked once per press, never while recording.
        assertEquals(1, mic.asked)
    }

    @Test
    fun `a microphone that will not start is said`() {
        rec.failStart = true
        show()
        compose.onNodeWithText("Grabar").performClick()
        compose.waitForIdle()
        assertEquals(listOf("No se pudo usar el micrófono"), said)
        compose.onNodeWithText("Grabar").assertExists()
    }

    @Test
    fun `the real permission answers at once when granted, and asks Android otherwise`() {
        var answer: Boolean? = null
        lateinit var mic: MicPermission
        compose.setContent { mic = rememberMicPermission() }
        compose.runOnIdle { mic.ask { answer = it } } // Robolectric: not granted, a request goes out
        assertEquals(null, answer)
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        compose.runOnIdle { mic.ask { answer = it } }
        assertEquals(true, answer)
    }
}

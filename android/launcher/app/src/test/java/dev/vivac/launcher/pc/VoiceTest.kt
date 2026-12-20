package dev.vivac.launcher.pc

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder

class FakeRecorder(var pcm: ByteArray = byteArrayOf(1, 0, 2, 0), var failStart: Boolean = false) : Recorder {
    val calls = mutableListOf<String>()
    override fun start() { calls += "start"; if (failStart) throw IllegalStateException("no mic") }
    override fun stop(): ByteArray { calls += "stop"; return pcm }
    override fun cancel() { calls += "cancel" }
}

@RunWith(AndroidJUnit4::class)
class VoiceTest {
    private var now = 1000L
    private val sent = mutableListOf<ByteArray>()
    private val rec = FakeRecorder()
    private val note = VoiceNote(rec, clock = { now }, send = { sent += it })

    @Test
    fun `a wav is a 44-byte RIFF header for 16 kHz mono 16-bit, then the samples`() {
        val w = Voice.wav(byteArrayOf(1, 2, 3, 4))
        val b = ByteBuffer.wrap(w).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(48, w.size)
        assertEquals("RIFF", String(w, 0, 4)); assertEquals(40, b.getInt(4)); assertEquals("WAVEfmt ", String(w, 8, 8))
        assertEquals(16, b.getInt(16)); assertEquals(1, b.getShort(20).toInt()); assertEquals(1, b.getShort(22).toInt())
        assertEquals(16000, b.getInt(24)); assertEquals(32000, b.getInt(28)); assertEquals(2, b.getShort(32).toInt())
        assertEquals(16, b.getShort(34).toInt()); assertEquals("data", String(w, 36, 4)); assertEquals(4, b.getInt(40))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), w.copyOfRange(44, 48))
        assertEquals(8000, ByteBuffer.wrap(Voice.wav(ByteArray(0), 8000)).order(ByteOrder.LITTLE_ENDIAN).getInt(24))
    }

    @Test
    fun `the state machine, record, elapsed seconds and the cap`() {
        val r = VoiceState.Idle.record(1000)
        assertEquals(VoiceState.Recording(1000), r)
        assertEquals(r, r.record(5000))
        assertEquals(2, r.seconds(3500))
        assertFalse(r.capReached(60_999))
        assertTrue(r.capReached(61_000))
        assertEquals(0, VoiceState.Idle.seconds(9999))
        assertFalse(VoiceState.Idle.capReached(Long.MAX_VALUE))
        assertEquals(60, VoiceState.CAP_SECONDS)
    }

    @Test
    fun `record then send ships one wav of what was heard`() {
        assertTrue(note.record())
        assertEquals(VoiceState.Recording(1000), note.state.value)
        assertTrue(note.record()) // already recording: nothing new
        now = 4000
        assertEquals(3, note.seconds())
        note.send()
        assertEquals(VoiceState.Idle, note.state.value)
        assertEquals(listOf("start", "stop"), rec.calls)
        assertArrayEquals(Voice.wav(byteArrayOf(1, 0, 2, 0)), sent.single())
        note.send(); note.discard() // idle: nothing
        assertEquals(1, sent.size)
        assertEquals(0, note.seconds())
    }

    @Test
    fun `discard drops it, silence is not sent, and a mic that fails stays idle`() {
        note.record(); note.discard()
        assertEquals(listOf("start", "cancel"), rec.calls)
        rec.pcm = ByteArray(0)
        note.record(); note.send()
        assertTrue(sent.isEmpty())
        rec.failStart = true
        assertFalse(note.record())
        assertEquals(VoiceState.Idle, note.state.value)
        assertEquals("cancel", rec.calls.last())
    }

    @Test
    fun `at the cap tick sends by itself, and not before`() {
        note.tick()
        note.record()
        now += 59_000; note.tick()
        assertTrue(sent.isEmpty())
        now += 1_000; note.tick()
        assertEquals(1, sent.size)
        assertEquals(VoiceState.Idle, note.state.value)
    }

    @Test
    fun `the Android recorder starts, keeps at most its cap, and stops or cancels cleanly`() {
        val r = AudioRecorder(capBytes = 1000)
        r.start()
        Thread.sleep(100)
        val pcm = r.stop()
        assertTrue(pcm.size <= 1000)
        r.start(); Thread.sleep(20); r.cancel()
        assertEquals(0, r.stop().size)
        AudioRecorder()
    }

    @Test
    fun `a note aimed at a window goes to that window and not the plain way, then the aim is gone`() {
        val aimed = mutableListOf<Pair<String, Int>>()
        note.sendTo = { w, wav -> aimed += w to wav.size }
        note.aim = "0xabc:7"
        note.record(); note.send()
        assertEquals(listOf("0xabc:7" to 48), aimed)
        assertEquals(emptyList<ByteArray>(), sent)
        note.record(); note.send()
        assertEquals("the next one is plain again", 1, sent.size)
    }

    @Test
    fun `discarding drops the aim, and silence is sent nowhere`() {
        note.aim = "0xabc:7"
        note.record(); note.discard()
        assertEquals(null, note.aim)
        rec.pcm = ByteArray(0)
        note.aim = "0xabc:7"
        note.record(); note.send()
        assertEquals(emptyList<ByteArray>(), sent)
    }
}

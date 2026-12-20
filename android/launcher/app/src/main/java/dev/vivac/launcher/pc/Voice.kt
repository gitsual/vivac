package dev.vivac.launcher.pc

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object Voice {
    const val SAMPLE_RATE = 16000

    /** A standard 44-byte RIFF/WAVE header (PCM, mono, 16-bit) followed by [pcm] (16-bit little-endian samples). */
    fun wav(pcm: ByteArray, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val b = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + pcm.size).put("WAVEfmt ".toByteArray())
        b.putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(pcm.size).put(pcm)
        return b.array()
    }
}

/** The microphone: [start] listening, then [stop] (what was heard, 16-bit PCM) or [cancel] (nothing kept). */
interface Recorder {
    fun start()
    fun stop(): ByteArray
    fun cancel()
}

/** Whether a voice note is being recorded. Pure: time comes in as milliseconds. */
sealed interface VoiceState {
    fun record(now: Long): VoiceState = Recording(now)
    fun seconds(now: Long): Int = 0
    fun capReached(now: Long): Boolean = false

    data object Idle : VoiceState

    data class Recording(val startedAt: Long) : VoiceState {
        override fun record(now: Long): VoiceState = this
        override fun seconds(now: Long): Int = ((now - startedAt) / 1000).toInt()
        override fun capReached(now: Long): Boolean = now - startedAt >= CAP_SECONDS * 1000L
    }

    companion object { const val CAP_SECONDS = 60 }
}

/**
 * A voice note for the computer: [record], then [send] (one WAV through [send]) or [discard]. At the 60 s cap the
 * note is sent by itself on the next [tick] (decision: a long dictation is not lost); the UI calls [tick] with its
 * once-a-second timer, which also shows [seconds]. Silence (no samples) is never sent. Call from one thread (the UI).
 */
class VoiceNote(
    private val recorder: Recorder,
    private val clock: () -> Long = System::currentTimeMillis,
    private val send: (ByteArray) -> Unit,
) {
    private val live = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = live.asStateFlow()

    /** Where a note aimed at one window goes (its key and the WAV); the plain [send] is for the focused window. */
    var sendTo: (String, ByteArray) -> Unit = { _, _ -> }

    /** The window the next note is for; null (the default) sends it as the plain voice note. Cleared once the note is sent or dropped. */
    var aim: String? = null

    /** Starts recording; false (and still idle) when the microphone would not start. */
    fun record(): Boolean {
        if (live.value is VoiceState.Recording) return true
        try { recorder.start() } catch (_: RuntimeException) { recorder.cancel(); return false }
        live.value = VoiceState.Idle.record(clock())
        return true
    }

    fun send() {
        if (live.value !is VoiceState.Recording) return
        live.value = VoiceState.Idle
        val pcm = recorder.stop()
        val window = aim
        aim = null
        if (pcm.isEmpty()) return
        if (window != null) sendTo(window, Voice.wav(pcm)) else send(Voice.wav(pcm))
    }

    fun discard() {
        if (live.value !is VoiceState.Recording) return
        live.value = VoiceState.Idle
        aim = null
        recorder.cancel()
    }

    fun seconds(): Int = live.value.seconds(clock())

    fun tick() { if (live.value.capReached(clock())) send() }
}

/**
 * The phone's microphone: 16 kHz mono PCM16 read on its own thread, keeping at most [capBytes] (60 s by default;
 * samples past it are dropped). Needs RECORD_AUDIO granted; [start] throws when the microphone cannot be opened.
 */
class AudioRecorder(private val capBytes: Int = Voice.SAMPLE_RATE * 2 * VoiceState.CAP_SECONDS) : Recorder {
    private val heard = ByteArrayOutputStream()
    @Volatile private var running = false
    private var record: AudioRecord? = null
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    override fun start() {
        halt()
        synchronized(heard) { heard.reset() }
        val size = maxOf(AudioRecord.getMinBufferSize(Voice.SAMPLE_RATE, MONO, PCM16), MIN_CHUNK)
        val r = AudioRecord(MediaRecorder.AudioSource.MIC, Voice.SAMPLE_RATE, MONO, PCM16, size * 2)
        r.startRecording()
        record = r
        running = true
        thread = Thread({
            val chunk = ByteArray(size)
            while (running) {
                val n = r.read(chunk, 0, chunk.size)
                if (n < 0) break
                synchronized(heard) { heard.write(chunk, 0, minOf(n, capBytes - heard.size())) }
            }
        }, "vivac-voice").apply { start() }
    }

    override fun stop(): ByteArray {
        halt()
        return synchronized(heard) { heard.toByteArray() }
    }

    override fun cancel() {
        halt()
        synchronized(heard) { heard.reset() }
    }

    private fun halt() {
        running = false
        thread?.join(JOIN_MS)
        thread = null
        record?.run { stop(); release() }
        record = null
    }

    private companion object {
        const val MONO = AudioFormat.CHANNEL_IN_MONO
        const val PCM16 = AudioFormat.ENCODING_PCM_16BIT
        const val MIN_CHUNK = 3200
        const val JOIN_MS = 1000L
    }
}

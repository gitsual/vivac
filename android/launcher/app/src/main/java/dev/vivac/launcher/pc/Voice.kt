package dev.vivac.launcher.pc

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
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

    /** The length of a note as minutes and seconds, "1:05". */
    fun clock(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

/**
 * The microphone: [start] listening, then [stop] (what was heard, 16-bit PCM) or [cancel] (nothing kept). In between,
 * [pause] closes the microphone and gives what was heard so far, and [resume] goes on after it.
 */
interface Recorder {
    fun start()
    fun pause(): ByteArray
    fun resume()
    fun stop(): ByteArray
    fun cancel()
}

/** Plays a note back before it is sent: [play] 16-bit PCM, calling [done] at its end; [stop] silences it. */
interface Player {
    fun play(pcm: ByteArray, done: () -> Unit)
    fun stop()

    object None : Player {
        override fun play(pcm: ByteArray, done: () -> Unit) = done()
        override fun stop() {}
    }
}

/** Where the finger went while holding the microphone: left drops the note, up leaves it recording hands-free. */
enum class HoldMove {
    Hold, Cancel, Lock;

    companion object {
        /** [dx], [dy] from where the finger came down; [reach] is how far counts. Past it both ways, the longer one wins. */
        fun of(dx: Float, dy: Float, reach: Float): HoldMove = when {
            -dx >= reach && -dx >= -dy -> Cancel
            -dy >= reach -> Lock
            else -> Hold
        }
    }
}

/** Whether a voice note is being recorded. Pure: time comes in as milliseconds. */
sealed interface VoiceState {
    fun record(now: Long): VoiceState = Recording(now)
    fun seconds(now: Long): Int = 0
    fun capReached(now: Long): Boolean = false

    data object Idle : VoiceState

    /** Listening since [startedAt], with [before] milliseconds kept from before a pause; [locked] once it no longer needs the finger. */
    data class Recording(val startedAt: Long, val before: Long = 0, val locked: Boolean = false) : VoiceState {
        fun elapsed(now: Long): Long = before + now - startedAt
        override fun record(now: Long): VoiceState = this
        override fun seconds(now: Long): Int = (elapsed(now) / 1000).toInt()
        override fun capReached(now: Long): Boolean = elapsed(now) >= CAP_SECONDS * 1000L
    }

    /** The microphone closed with [elapsed] milliseconds kept: it can be heard, gone on with, sent or deleted. */
    data class Paused(val elapsed: Long) : VoiceState {
        override fun record(now: Long): VoiceState = this
        override fun seconds(now: Long): Int = (elapsed / 1000).toInt()
    }

    companion object { const val CAP_SECONDS = 60 }
}

/**
 * A voice note for the computer: [record], then [send] (one WAV through [send]) or [discard]. Held, it is sent on
 * [release]; once [lock]ed it stays until sent. [pause] and [resume] stop and restart the microphone, and [listen]
 * plays a paused note back. At the 60 s cap the note is sent by itself on the next [tick] (decision: a long dictation
 * is not lost); the UI calls [tick] with its timer, which also shows [seconds]. Silence (no samples) is never sent.
 * Call from one thread (the UI).
 */
class VoiceNote(
    private val recorder: Recorder,
    private val clock: () -> Long = System::currentTimeMillis,
    private val player: Player = Player.None,
    private val send: (ByteArray) -> Unit,
) {
    private val live = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val state: StateFlow<VoiceState> = live.asStateFlow()
    private val sounding = MutableStateFlow(false)

    /** Whether the paused note is being played back. */
    val playing: StateFlow<Boolean> = sounding.asStateFlow()
    private var heard = ByteArray(0)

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

    /** The finger left the microphone: a held note is sent, a locked one goes on. */
    fun release() { (live.value as? VoiceState.Recording)?.takeIf { !it.locked }?.let { send() } }

    /** The note no longer needs the finger. */
    fun lock() { (live.value as? VoiceState.Recording)?.let { live.value = it.copy(locked = true) } }

    fun pause() {
        val r = live.value as? VoiceState.Recording ?: return
        heard = recorder.pause()
        live.value = VoiceState.Paused(r.elapsed(clock()))
    }

    /** Goes on recording after a pause; false (and still paused) when the microphone would not come back. */
    fun resume(): Boolean {
        val p = live.value as? VoiceState.Paused ?: return live.value is VoiceState.Recording
        hush()
        try { recorder.resume() } catch (_: RuntimeException) { return false }
        live.value = VoiceState.Recording(clock(), before = p.elapsed, locked = true)
        return true
    }

    /** Plays the note back, pausing it first; while it plays, stops it. */
    fun listen() {
        if (sounding.value) return hush()
        pause()
        if (live.value !is VoiceState.Paused || heard.isEmpty()) return
        sounding.value = true
        player.play(heard) { sounding.value = false }
    }

    private fun hush() {
        if (!sounding.value) return
        sounding.value = false
        player.stop()
    }

    fun send() {
        if (live.value == VoiceState.Idle) return
        hush()
        live.value = VoiceState.Idle
        val pcm = recorder.stop()
        val window = aim
        aim = null
        if (pcm.isEmpty()) return
        if (window != null) sendTo(window, Voice.wav(pcm)) else send(Voice.wav(pcm))
    }

    fun discard() {
        if (live.value == VoiceState.Idle) return
        hush()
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

    override fun start() {
        halt()
        synchronized(heard) { heard.reset() }
        open()
    }

    override fun pause(): ByteArray {
        halt()
        return synchronized(heard) { heard.toByteArray() }
    }

    override fun resume() {
        halt()
        open()
    }

    @SuppressLint("MissingPermission")
    private fun open() {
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

/** The phone's speaker for a note not yet sent: the whole PCM in one static track, [done] on the UI thread at its end. */
class AudioPlayer : Player {
    private var track: AudioTrack? = null

    override fun play(pcm: ByteArray, done: () -> Unit) {
        stop()
        val frames = pcm.size / 2
        if (frames == 0) return done()
        val t = AudioTrack(AudioManager.STREAM_MUSIC, Voice.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, frames * 2, AudioTrack.MODE_STATIC)
        t.write(pcm, 0, frames * 2)
        t.notificationMarkerPosition = frames
        t.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(track: AudioTrack) { if (this@AudioPlayer.track === track) { stop(); done() } }
            override fun onPeriodicNotification(track: AudioTrack) {}
        })
        track = t
        t.play()
    }

    override fun stop() {
        track?.run { runCatching { stop() }; release() }
        track = null
    }
}

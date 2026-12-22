package dev.vivac.launcher.pc

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * How one run decodes. No-timestamps stays off for every length: with it, whisper.cpp corrupts audio longer than
 * 30 s, and one path means no threshold to get wrong.
 */
data class WhisperParams(
    val language: String = "es",
    val translate: Boolean = false,
    val noTimestamps: Boolean = false,
    val threads: Int,
)

/** The engine's five calls. Everything worth deciding is decided above it, so a test can stand in for it. */
interface WhisperApi {
    fun supported(): Boolean

    /** A handle to the loaded model, or 0 when it would not load. */
    fun load(path: String): Long

    /** The transcript of [pcm] (16-bit little-endian) as UTF-8 bytes; throws when the run fails or is aborted. */
    fun run(handle: Long, pcm: ByteArray, language: String, translate: Boolean, noTimestamps: Boolean, threads: Int): ByteArray

    /** Asks the run on [handle] to stop; safe from any thread. */
    fun cancel(handle: Long)

    fun free(handle: Long)
}

/**
 * [Transcriber] over a [WhisperApi]: one worker thread, so runs queue instead of competing for the cores and every
 * load and free happens in order. The model is kept for the next dictation until [idleMs] pass or [release] is called.
 *
 * Cancelling the caller returns at once; the engine only looks at the request between steps, so the worker finishes
 * behind, and the next run waits for it.
 */
class WhisperTranscriber(
    private val api: WhisperApi,
    private val idleMs: Long = 30_000,
    cores: Int = Runtime.getRuntime().availableProcessors(),
    private val worker: ScheduledExecutorService = newWorker(),
) : Transcriber {
    private val params = WhisperParams(threads = (cores - SPARE_CORES).coerceIn(1, MAX_THREADS))

    /** Held to cancel and to free, so a cancel can never reach a freed handle. */
    private val lock = Any()
    private var active: Run? = null

    // Touched on the worker only; [handle] changes under [lock] because a cancel reads it.
    private var handle = 0L
    private var loaded = ""
    private var idle: ScheduledFuture<*>? = null

    private class Run {
        @Volatile var cancelled = false
    }

    override suspend fun transcribe(pcm: ByteArray, model: File): Transcript = suspendCancellableCoroutine { caller ->
        val run = Run()
        caller.invokeOnCancellation { cancel(run) }
        // Whatever happens on the worker reaches the caller; a swallowed error would leave it waiting for ever.
        worker.execute { caller.resumeWith(runCatching { work(run, pcm, model) }) }
    }

    override fun release() = worker.execute(::unload)

    private fun cancel(run: Run) = synchronized(lock) {
        run.cancelled = true
        if (active === run) api.cancel(handle)
    }

    private fun work(run: Run, pcm: ByteArray, model: File): Transcript {
        idle?.cancel(false)
        try {
            return decode(run, pcm, model)
        } finally {
            if (handle != 0L) idle = worker.schedule(::unload, idleMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun decode(run: Run, pcm: ByteArray, model: File): Transcript {
        // Nobody reads the answer of a cancelled run; this one only spares the work.
        if (run.cancelled) return Transcript.NoSpeech
        if (!api.supported()) return Transcript.Failed(UNSUPPORTED)
        if (!load(model.path)) return Transcript.Failed(LOAD_FAILED)
        synchronized(lock) {
            if (run.cancelled) return Transcript.NoSpeech
            active = run
        }
        return try {
            read(api.run(handle, pcm, params.language, params.translate, params.noTimestamps, params.threads))
        } catch (_: RuntimeException) {
            Transcript.Failed(RUN_FAILED)
        } finally {
            synchronized(lock) { active = null }
        }
    }

    private fun load(path: String): Boolean {
        if (handle != 0L && loaded == path) return true
        unload()
        val fresh = api.load(path)
        synchronized(lock) { handle = fresh }
        loaded = path
        return fresh != 0L
    }

    private fun unload() = synchronized(lock) {
        if (handle != 0L) api.free(handle)
        handle = 0
    }

    private fun read(bytes: ByteArray): Transcript {
        val text = bytes.toString(Charsets.UTF_8).trim()
        // Notes such as "[Música]" or "(risas)" alone are what the engine writes when nobody spoke.
        return if (NOTES.replace(text, "").isBlank()) Transcript.NoSpeech else Transcript.Text(text)
    }

    companion object {
        const val UNSUPPORTED = "Este móvil no puede transcribir"

        /** Set apart from a failed run: it is what asks for the model file to be checked again. */
        const val LOAD_FAILED = "No se pudo cargar el modelo"
        const val RUN_FAILED = "No se pudo transcribir"

        private val NOTES = Regex("""\[[^\]]*]|\([^)]*\)""")
        private const val MAX_THREADS = 6
        private const val SPARE_CORES = 2

        private fun newWorker(): ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "vivac-whisper").apply { isDaemon = true }
        }
    }
}

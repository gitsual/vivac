package dev.vivac.launcher.pc

import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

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

/** [Transcriber] over a [WhisperApi]: one worker thread, so runs queue instead of competing for the cores. */
class WhisperTranscriber(
    private val api: WhisperApi,
    cores: Int = Runtime.getRuntime().availableProcessors(),
    private val worker: ScheduledExecutorService = newWorker(),
) : Transcriber {
    private val params = WhisperParams(threads = (cores - SPARE_CORES).coerceIn(1, MAX_THREADS))

    override suspend fun transcribe(pcm: ByteArray, model: File): Transcript = suspendCoroutine { done ->
        worker.execute { done.resume(work(pcm, model)) }
    }

    override fun release() {}

    private fun work(pcm: ByteArray, model: File): Transcript {
        val handle = api.load(model.path)
        val bytes = api.run(handle, pcm, params.language, params.translate, params.noTimestamps, params.threads)
        api.free(handle)
        return Transcript.Text(bytes.toString(Charsets.UTF_8).trim())
    }

    private companion object {
        const val MAX_THREADS = 6
        const val SPARE_CORES = 2

        fun newWorker(): ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "vivac-whisper").apply { isDaemon = true }
        }
    }
}

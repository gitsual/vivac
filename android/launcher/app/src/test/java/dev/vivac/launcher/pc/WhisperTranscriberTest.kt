package dev.vivac.launcher.pc

import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

private data class Run(val handle: Long, val pcm: Int, val params: WhisperParams, val thread: String)

/** The engine as a script: what it was asked, in [events] and [runs]; what it answers, in [says]. */
private class FakeWhisper : WhisperApi {
    val events: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())
    val runs: MutableList<Run> = Collections.synchronizedList(mutableListOf<Run>())
    var says: () -> ByteArray = { "hola".toByteArray() }
    var cpu = true
    var loads = true
    private var next = 0L

    override fun supported(): Boolean = cpu

    override fun load(path: String): Long {
        events += "load $path"
        return if (loads) ++next else 0
    }

    override fun run(handle: Long, pcm: ByteArray, language: String, translate: Boolean, noTimestamps: Boolean, threads: Int): ByteArray {
        runs += Run(handle, pcm.size, WhisperParams(language, translate, noTimestamps, threads), Thread.currentThread().name)
        events += "run $handle"
        return says().also { events += "ran $handle" }
    }

    override fun cancel(handle: Long) { events += "cancel $handle" }

    override fun free(handle: Long) { events += "free $handle" }
}

private val MODEL = File("ggml-small-q5_1.bin")

private fun seconds(n: Int) = ByteArray(Voice.SAMPLE_RATE * 2 * n)

class WhisperTranscriberTest {
    private val api = FakeWhisper()

    private fun transcribe(t: Transcriber, pcm: ByteArray = seconds(1)) = runBlocking { t.transcribe(pcm, MODEL) }

    @Test
    fun `a long clip is Spanish, not translated, and keeps its timestamps`() {
        transcribe(WhisperTranscriber(api, cores = 8), seconds(45))

        val run = api.runs.single()
        assertEquals(seconds(45).size, run.pcm)
        assertEquals("es", run.params.language)
        assertEquals(false, run.params.translate)
        assertEquals(false, run.params.noTimestamps)
    }

    @Test
    fun `six threads at most, two cores left free, and never fewer than one`() {
        val asked = listOf(16, 9, 8, 4, 2, 1).map { cores ->
            val fake = FakeWhisper()
            transcribe(WhisperTranscriber(fake, cores = cores))
            fake.runs.single().params.threads
        }

        assertEquals(listOf(6, 6, 6, 2, 1, 1), asked)
    }

    @Test
    fun `runs never overlap and share one worker off the caller's thread`() {
        var running = 0
        var most = 0
        val lock = Any()
        api.says = {
            synchronized(lock) { most = maxOf(most, ++running) }
            CountDownLatch(1).await(30, TimeUnit.MILLISECONDS)
            synchronized(lock) { running-- }
            "uno".toByteArray()
        }
        val t = WhisperTranscriber(api)

        runBlocking { List(3) { async(Dispatchers.Default) { t.transcribe(seconds(1), MODEL) } }.awaitAll() }

        assertEquals(1, most)
        assertEquals(listOf("vivac-whisper"), api.runs.map { it.thread.substringBefore(" @") }.distinct())
    }

    @Test
    fun `the joined bytes are read as UTF-8`() {
        api.says = { " ¿Qué año, señor? 🎤".toByteArray(Charsets.UTF_8) }

        assertEquals(Transcript.Text("¿Qué año, señor? 🎤"), transcribe(WhisperTranscriber(api)))
    }

    @Test
    fun `the model file given is the one loaded and run`() {
        transcribe(WhisperTranscriber(api))

        assertEquals("load ${MODEL.path}", api.events.first())
        assertEquals(1L, api.runs.single().handle)
    }

    @Test
    fun `blank and bracket-only output is no speech`() {
        for (heard in listOf("", "  \n ", "[Música]", " [BLANK_AUDIO] ", "(risas) [Música]")) {
            api.says = { heard.toByteArray() }

            assertEquals(heard, Transcript.NoSpeech, transcribe(WhisperTranscriber(api)))
        }
    }

    @Test
    fun `speech beside a bracket note is kept whole`() {
        api.says = { " [Música] hola (risas) ".toByteArray() }

        assertEquals(Transcript.Text("[Música] hola (risas)"), transcribe(WhisperTranscriber(api)))
    }

    @Test
    fun `a model that will not load fails without a run`() {
        api.loads = false

        assertEquals(Transcript.Failed("No se pudo cargar el modelo"), transcribe(WhisperTranscriber(api)))
        assertEquals(listOf("load ${MODEL.path}"), api.events)
    }

    @Test
    fun `a run error fails and the next dictation still works`() {
        val t = WhisperTranscriber(api)
        api.says = { throw IllegalStateException("whisper_full -1") }

        assertEquals(Transcript.Failed("No se pudo transcribir"), transcribe(t))
        api.says = { "listo".toByteArray() }
        assertEquals(Transcript.Text("listo"), transcribe(t))
    }

    @Test
    fun `an unsupported CPU says so and loads nothing`() {
        api.cpu = false

        assertEquals(Transcript.Failed("Este móvil no puede transcribir"), transcribe(WhisperTranscriber(api)))
        assertEquals(emptyList<String>(), api.events)
    }
}

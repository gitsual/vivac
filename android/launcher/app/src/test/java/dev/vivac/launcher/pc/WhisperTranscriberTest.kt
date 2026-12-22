package dev.vivac.launcher.pc

import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    var whileCancelling: () -> Unit = {}

    override fun cancel(handle: Long) {
        events += "cancel $handle"
        whileCancelling()
        events += "cancelled $handle"
    }

    override fun free(handle: Long) {
        events += "free $handle"
        freed.countDown()
    }

    /** Opens when the first model is freed. */
    val freed = CountDownLatch(1)

    /** Makes the next run stop inside the engine until the returned latch opens; [Held.inside] tells it got there. */
    fun hold(): Held {
        val held = Held()
        val after = says
        says = {
            says = after
            held.inside.countDown()
            check(held.open.await(5, TimeUnit.SECONDS)) { "never let go" }
            after()
        }
        return held
    }

    class Held {
        val inside = CountDownLatch(1)
        val open = CountDownLatch(1)
        fun reached() = check(inside.await(5, TimeUnit.SECONDS)) { "no run reached the engine" }
    }
}

/** A worker that remembers how long it was asked to wait. */
private class Watched : ScheduledThreadPoolExecutor(1) {
    val waits: MutableList<Long> = Collections.synchronizedList(mutableListOf<Long>())

    override fun schedule(command: Runnable, delay: Long, unit: TimeUnit): ScheduledFuture<*> {
        // execute and submit come through here too, with no delay.
        if (delay > 0) waits += unit.toMillis(delay)
        return super.schedule(command, delay, unit)
    }

    /** Returns once everything queued before now has run. */
    fun drain() { submit {}.get(5, TimeUnit.SECONDS) }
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

    private val worker = Watched()

    private fun engine(idleMs: Long = 60_000) = WhisperTranscriber(api, worker = worker, idleMs = idleMs)

    private fun calls() = api.events.map { it.substringBefore(' ') }

    /** Starts a transcription that is already queued on the worker when this returns. */
    private fun CoroutineScope.dictate(t: Transcriber, model: File = MODEL): Job =
        launch(start = CoroutineStart.UNDISPATCHED) { t.transcribe(seconds(1), model) }

    @Test
    fun `the model stays loaded between dictations and is freed after 30 seconds idle`() {
        val t = WhisperTranscriber(api, worker = worker)

        transcribe(t)
        transcribe(t)
        worker.drain()

        assertEquals(listOf("load", "run", "ran", "run", "ran"), calls())
        assertEquals(listOf(30_000L, 30_000L), worker.waits)
    }

    @Test
    fun `an idle model is freed and the next dictation loads it again`() {
        val t = engine(idleMs = 20)

        transcribe(t)
        assertEquals(true, api.freed.await(5, TimeUnit.SECONDS))
        transcribe(t)

        assertEquals(listOf("load", "run", "ran", "free", "load", "run", "ran"), calls().take(7))
    }

    @Test
    fun `release frees an idle model once`() {
        val t = engine()
        transcribe(t)

        t.release()
        t.release()
        worker.drain()

        assertEquals(listOf("load", "run", "ran", "free"), calls())
    }

    @Test
    fun `release during a run waits for its result`() = runBlocking {
        val t = engine()
        val held = api.hold()
        val result = async(Dispatchers.Default) { t.transcribe(seconds(1), MODEL) }
        held.reached()

        t.release()
        assertEquals(listOf("load", "run"), calls())
        held.open.countDown()

        assertEquals(Transcript.Text("hola"), result.await())
        worker.drain()
        assertEquals(listOf("load", "run", "ran", "free"), calls())
    }

    @Test
    fun `another model frees the loaded one first`() = runBlocking {
        val t = engine()
        t.transcribe(seconds(1), MODEL)

        t.transcribe(seconds(1), File("ggml-base-q5_1.bin"))

        assertEquals(listOf("load ${MODEL.path}", "run 1", "ran 1", "free 1", "load ggml-base-q5_1.bin", "run 2", "ran 2"), api.events)
    }

    @Test
    fun `cancel returns at once and the retry waits for the cancelled run`() = runBlocking {
        val t = engine()
        val held = api.hold()
        val first = dictate(t)
        held.reached()

        withTimeout(5_000) { first.cancelAndJoin() }
        val retry = dictate(t)
        assertEquals(listOf("load", "run", "cancel", "cancelled"), calls())
        held.open.countDown()
        retry.join()

        assertEquals(listOf("load", "run", "cancel", "cancelled", "ran", "run", "ran"), calls())
    }

    @Test
    fun `cancelling a queued dictation does not abort the running one`() = runBlocking {
        val t = engine()
        val held = api.hold()
        val first = dictate(t)
        held.reached()
        val second = dictate(t)

        second.cancelAndJoin()
        held.open.countDown()
        first.join()
        worker.drain()

        assertEquals(listOf("load", "run", "ran"), calls())
    }

    @Test
    fun `a free waits until a cancel in progress is over`() = runBlocking {
        val t = engine()
        val held = api.hold()
        val cancelling = CountDownLatch(1)
        val finishCancel = CountDownLatch(1)
        api.whileCancelling = { cancelling.countDown(); finishCancel.await(5, TimeUnit.SECONDS) }
        val job = dictate(t)
        held.reached()

        val cancel = launch(Dispatchers.Default) { job.cancel() }
        assertEquals(true, cancelling.await(5, TimeUnit.SECONDS))
        t.release()
        held.open.countDown()
        // The run is over and the free is queued, but the handle is still being cancelled.
        assertEquals(false, api.freed.await(200, TimeUnit.MILLISECONDS))
        finishCancel.countDown()
        cancel.join()
        worker.drain()

        assertEquals(listOf("load", "run", "cancel", "ran", "cancelled", "free"), calls())
    }

    @Test
    fun `a late cancel never touches a freed model`() = runBlocking {
        val t = engine()
        val job = dictate(t)
        job.join()
        t.release()
        worker.drain()

        job.cancel()

        assertEquals(listOf("load", "run", "ran", "free"), calls())
    }
}

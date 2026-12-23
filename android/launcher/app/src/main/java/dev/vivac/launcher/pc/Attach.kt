package dev.vivac.launcher.pc

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** What a file attached to a message is. */
enum class MediaKind(val noun: String) { PHOTO("Foto"), VIDEO("Vídeo"), AUDIO("Audio"), FILE("Archivo") }

/** What the attach button offers: each opens Android's own chooser for that kind. [FILES] is any file at all, as it is. */
enum class MediaPick(val label: String, val kind: MediaKind) {
    PHOTOS("Fotos", MediaKind.PHOTO), VIDEOS("Vídeos", MediaKind.VIDEO), AUDIO("Audio", MediaKind.AUDIO), FILES("Archivos", MediaKind.FILE),
    CAMERA("Cámara", MediaKind.PHOTO),
}

/** Opens Android's chooser for one kind of media; [got] hears what was chosen (nothing, when the person backed out). */
fun interface MediaPicker {
    fun pick(what: MediaPick, got: (List<String>) -> Unit)
}

/** A file ready to travel: a copy in vivac's own cache, the extension it goes with and the name to show. */
data class Prepared(val file: File, val ext: String, val name: String)

/** What preparing a chosen file gave: the copy, or why there is none, in the person's words. */
sealed interface Prep {
    data class Ok(val file: Prepared) : Prep
    data class No(val why: String) : Prep
}

sealed interface AttachState {
    data object Preparing : AttachState
    data class Uploading(val pct: Int) : AttachState
    /** Stored on the computer under [id]. */
    data class Ready(val id: String) : AttachState
    data class Failed(val why: String) : AttachState
}

/** One file attached to a message; [key] names it on the phone, [file] is its copy once prepared. */
data class Attachment(val key: Int, val kind: MediaKind, val name: String, val state: AttachState, val file: Prepared? = null)

/**
 * The files attached to one window's unsent message. They are uploaded as soon as they are picked and wait on the
 * computer; only sending the message puts them in the agent's prompt. Changed from any thread.
 */
class Attachments {
    private val live = MutableStateFlow(emptyList<Attachment>())
    val items: StateFlow<List<Attachment>> = live.asStateFlow()

    private val said = MutableStateFlow<String?>(null)
    /** Something the person should know about the attachments (too many, not taken); null when there is nothing. */
    val notice: StateFlow<String?> = said.asStateFlow()

    /** What was sent and is not yet known to have reached the agent. */
    private var flying = emptyList<Attachment>()
    private var heard = 0

    /** Something is still being prepared or uploaded: the message waits for it. */
    val busy: Boolean get() = live.value.any { it.state is AttachState.Preparing || it.state is AttachState.Uploading }

    /** The ids of the files the computer holds, in the order they were attached. */
    fun readyIds(): List<String> = live.value.mapNotNull { (it.state as? AttachState.Ready)?.id }

    internal fun put(item: Attachment) { said.value = null; live.update { it + item } }

    internal fun say(text: String) { said.value = text }

    /** Changes the attachment [key], if it is still there. */
    internal fun change(key: Int, to: (Attachment) -> Attachment) { live.update { list -> list.map { if (it.key == key) to(it) else it } } }

    internal fun drop(key: Int): Attachment? {
        said.value = null
        val gone = live.value.firstOrNull { it.key == key }
        live.update { list -> list.filterNot { it.key == key } }
        return gone
    }

    /** The message was sent with what was ready: those leave it, and their ids are what went. */
    @Synchronized fun sent(): List<String> {
        val going = live.value.filter { it.state is AttachState.Ready }
        if (going.isEmpty()) return emptyList()
        flying = flying + going
        live.update { list -> list.filterNot { it in going } }
        return going.map { (it.state as AttachState.Ready).id }
    }

    /** The link dropped before the computer read the message: what went with it is attached again. */
    @Synchronized fun unsent() {
        live.update { flying + it }
        flying = emptyList()
    }

    /**
     * The computer's word on what was sent. Taken: the phone's copies go. Not taken: the attachments come back with
     * the reason; files it no longer holds come back as failed, to be uploaded again with a tap.
     */
    @Synchronized fun landed(att: Att) {
        if (att.n <= heard) return
        heard = att.n
        val back = flying
        flying = emptyList()
        if (att.ok) { back.forEach { it.file?.file?.delete() }; return }
        if (back.isEmpty()) return
        val missing = att.why == "missing"
        live.update { list -> (if (missing) back.map { it.copy(state = AttachState.Failed("Hay que subirlo otra vez")) } else back) + list }
        said.value = when {
            missing -> "El ordenador ya no tenía los archivos: toca para subirlos otra vez"
            att.why == "gone" -> "La sesión ya no admite adjuntos"
            else -> "El agente no tomó los adjuntos"
        }
    }
}

/**
 * What the composer needs to attach media: the chooser, the preparation of what was chosen ([prepare]: a copy in the
 * cache, photos made smaller) and its upload to the computer ([upload] hears the percentage). The work runs in
 * [scope], which outlives the screen: an upload goes on while the person looks at another session.
 */
class AttachPort(
    val picker: MediaPicker,
    private val prepare: suspend (String, MediaKind) -> Prep,
    private val upload: suspend (Prepared, (Int) -> Unit) -> Upload,
    private val scope: CoroutineScope,
) {
    private val keys = AtomicInteger()
    private val jobs = ConcurrentHashMap<Int, Job>()

    /** Attaches the chosen [sources] to [box], [Pad.MEDIA_MAX] in all at most, and starts on each at once. */
    fun add(box: Attachments, kind: MediaKind, sources: List<String>) {
        val room = Pad.MEDIA_MAX - box.items.value.size
        sources.take(room.coerceAtLeast(0)).forEach { src ->
            val key = keys.incrementAndGet()
            box.put(Attachment(key, kind, kind.noun, AttachState.Preparing))
            jobs[key] = scope.launch {
                when (val p = prepare(src, kind)) {
                    is Prep.No -> box.change(key) { it.copy(state = AttachState.Failed(p.why)) }
                    is Prep.Ok -> send(box, key, p.file)
                }
            }
        }
        if (sources.size > room) box.say("Como mucho ${Pad.MEDIA_MAX} adjuntos por mensaje")
    }

    private suspend fun send(box: Attachments, key: Int, file: Prepared) {
        box.change(key) { it.copy(name = file.name, file = file, state = AttachState.Uploading(0)) }
        val state = when (val got = upload(file) { pct -> box.change(key) { it.copy(state = AttachState.Uploading(pct)) } }) {
            is Upload.Ok -> AttachState.Ready(got.id)
            is Upload.No -> AttachState.Failed(REFUSALS[got.why] ?: "Formato no admitido")
            Upload.Failed -> AttachState.Failed("Sin conexión con el ordenador")
        }
        box.change(key) { it.copy(state = state) }
    }

    /** Uploads a failed attachment again; one that could not be prepared has nothing to send. */
    fun retry(box: Attachments, key: Int) {
        val item = box.items.value.firstOrNull { it.key == key } ?: return
        val file = item.file ?: return
        if (item.state !is AttachState.Failed) return
        jobs[key] = scope.launch { send(box, key, file) }
    }

    /** Takes an attachment off the message: its work stops and its copy goes. */
    fun remove(box: Attachments, key: Int) {
        jobs.remove(key)?.cancel()
        box.drop(key)?.file?.file?.delete()
    }

    private companion object {
        val REFUSALS = mapOf("space" to "El ordenador no tiene espacio", "size" to "Demasiado grande", "off" to "El enlace está apagado")
    }
}

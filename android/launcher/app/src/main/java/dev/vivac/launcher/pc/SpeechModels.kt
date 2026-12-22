package dev.vivac.launcher.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The speech models vivac can use, as published in ggerganov/whisper.cpp. None is bundled in the APK. */
enum class SpeechModel(val file: String, val bytes: Long, val sha256: String) {
    SMALL("ggml-small-q5_1.bin", 190_085_487L, "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"),
    BASE("ggml-base-q5_1.bin", 59_707_625L, "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"),
    ;

    companion object {
        /** The model stored as [name]; the default, small, when there is none or it is not one of ours. */
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: SMALL
    }
}

/** Where a model stands on this phone. */
sealed interface ModelState {
    /** Not usable yet; [partial] bytes are already here from an earlier try. */
    data class Missing(val partial: Long) : ModelState
    data class Downloading(val done: Long, val total: Long) : ModelState
    data object Verifying : ModelState
    data object Ready : ModelState
    data class Failed(val why: ModelFailure) : ModelState
}

enum class ModelFailure { Network, NoSpace, Corrupt }

/** The source has nothing from the asked offset: what is here does not belong to the file it serves. */
class RangeRejected : IOException("range rejected")

/** The model's bytes from [from] onwards; [from] is where the source really starts, which may not be what was asked. */
class Opened(val from: Long, val stream: InputStream)

fun interface ModelSource {
    fun open(model: SpeechModel, from: Long): Opened
}

/**
 * [ModelSource] over HTTP, from the model's repository at one pinned commit, so the bytes cannot change under us.
 * A range asked for travels with the redirect to the file's server.
 */
class HttpModelSource(private val base: String = PINNED) : ModelSource {
    override fun open(model: SpeechModel, from: Long): Opened {
        val connection = URL(base + model.file).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_MS
        connection.readTimeout = READ_MS
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        val start = when (val code = connection.responseCode) {
            HttpURLConnection.HTTP_PARTIAL -> from
            HttpURLConnection.HTTP_OK -> 0L
            HTTP_RANGE_REJECTED -> throw RangeRejected()
            else -> throw IOException("HTTP $code")
        }
        return Opened(start, Announced(connection.inputStream, connection.contentLengthLong))
    }

    /**
     * A connection that drops can look like the end of the file. Short of the announced [length] it is a failure, so
     * what arrived is kept for a resume instead of being judged as a complete file of the wrong size.
     */
    private class Announced(body: InputStream, private val length: Long) : FilterInputStream(body) {
        private var count = 0L

        override fun read(buffer: ByteArray, offset: Int, size: Int): Int {
            val n = super.read(buffer, offset, size)
            if (n >= 0) count += n else if (count < length) throw IOException("connection cut")
            return n
        }
    }

    companion object {
        const val PINNED = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/"

        private const val HTTP_RANGE_REJECTED = 416
        private const val CONNECT_MS = 15_000
        private const val READ_MS = 30_000
    }
}

/** What a model's file has to match. */
data class ModelCheck(val bytes: Long, val sha256: String)

/**
 * The model files in [dir]. A file under its final name has been verified, so it is not hashed again: a download is
 * written to `<file>.part` and renamed only after its size and SHA-256 match. A download that fails keeps the partial
 * file, and the next one resumes from it.
 *
 * [download] blocks, so it belongs off the main thread; [state] is observable from Compose.
 */
class ModelStore(
    private val dir: File,
    private val source: ModelSource,
    private val expect: (SpeechModel) -> ModelCheck = { ModelCheck(it.bytes, it.sha256) },
    private val freeSpace: (File) -> Long = File::getUsableSpace,
) {
    private val states = mutableStateMapOf<SpeechModel, ModelState>().apply {
        SpeechModel.entries.forEach { put(it, onDisk(it)) }
    }

    fun state(model: SpeechModel): ModelState = states.getValue(model)

    fun download(model: SpeechModel) {
        val check = expect(model)
        if (!claim(model, check)) return
        states[model] = try {
            dir.mkdirs()
            fetch(model, check)
        } catch (_: IOException) {
            ModelState.Failed(ModelFailure.Network)
        } catch (_: SecurityException) {
            // What Android throws when the Network permission has been taken away.
            ModelState.Failed(ModelFailure.Network)
        }
    }

    private fun fetch(model: SpeechModel, check: ModelCheck): ModelState {
        val part = part(model)
        val from = part.length()
        if (freeSpace(dir) < check.bytes - from + SPARE_SPACE) return ModelState.Failed(ModelFailure.NoSpace)
        val opened = try {
            source.open(model, from)
        } catch (rejected: RangeRejected) {
            if (from == 0L) throw rejected
            part.delete()
            return fetch(model, check)
        }
        write(model, check, opened, part)
        states[model] = ModelState.Verifying
        if (!matches(part, check)) {
            part.delete()
            return ModelState.Failed(ModelFailure.Corrupt)
        }
        Files.move(part.toPath(), path(model).toPath(), StandardCopyOption.ATOMIC_MOVE)
        return ModelState.Ready
    }

    /**
     * For a model the engine would not load: hashes it again and deletes it on a mismatch, so it can be downloaded
     * anew. True when it was damaged. Blocks, like [download].
     */
    fun recheck(model: SpeechModel): Boolean {
        if (state(model) != ModelState.Ready) return false
        states[model] = ModelState.Verifying
        val damaged = !matches(path(model), expect(model))
        if (damaged) path(model).delete()
        states[model] = onDisk(model)
        return damaged
    }

    /** Removes the model and what is left of its download; nothing happens while it is in use by one. */
    fun delete(model: SpeechModel): Unit = synchronized(this) {
        if (busy(model)) return
        path(model).delete()
        part(model).delete()
        states[model] = onDisk(model)
    }

    /** The model's file, only once it is verified. */
    fun file(model: SpeechModel): File? = path(model).takeIf { state(model) == ModelState.Ready }

    private fun busy(model: SpeechModel) = state(model).let { it is ModelState.Downloading || it == ModelState.Verifying }

    /** One download of a model at a time, and none of one that is already here. */
    private fun claim(model: SpeechModel, check: ModelCheck): Boolean = synchronized(this) {
        if (busy(model) || state(model) == ModelState.Ready) return false
        states[model] = ModelState.Downloading(0, check.bytes)
        true
    }

    private fun write(model: SpeechModel, check: ModelCheck, opened: Opened, part: File) {
        var done = opened.from
        opened.stream.use { from ->
            // A source that starts from zero replaces what was here.
            FileOutputStream(part, opened.from > 0).use { to ->
                val buffer = ByteArray(BLOCK)
                while (true) {
                    val n = from.read(buffer)
                    if (n < 0) break
                    to.write(buffer, 0, n)
                    done += n
                    states[model] = ModelState.Downloading(done, check.bytes)
                }
                to.fd.sync()
            }
        }
    }

    private fun matches(file: File, check: ModelCheck): Boolean {
        if (file.length() != check.bytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { from ->
            val buffer = ByteArray(BLOCK)
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == check.sha256
    }

    private fun onDisk(model: SpeechModel) = if (path(model).exists()) ModelState.Ready else ModelState.Missing(part(model).length())

    private fun path(model: SpeechModel) = File(dir, model.file)

    private fun part(model: SpeechModel) = File(dir, model.file + ".part")

    private companion object {
        const val BLOCK = 64 * 1024

        /** Room left to the rest of the phone after a download. */
        const val SPARE_SPACE = 50L * 1024 * 1024
    }
}

/**
 * What the screens use to get a model: the chosen one, and downloads that run in [scope] and, on mobile data or a
 * metered network, wait for the user to say yes. Nothing is requested until then.
 */
class ModelGate(
    private val store: ModelStore,
    private val metered: () -> Boolean,
    private val selected: () -> SpeechModel,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    /** The model whose download is waiting for an answer about mobile data. */
    var asking by mutableStateOf<SpeechModel?>(null)
        private set

    val chosen: SpeechModel get() = selected()

    fun state(model: SpeechModel) = store.state(model)

    /** The chosen model's file, or null while it cannot be used. */
    fun file() = store.file(chosen)

    fun request(model: SpeechModel) {
        if (metered()) asking = model else start(model)
    }

    fun confirm() {
        asking?.let(::start)
        asking = null
    }

    fun decline() {
        asking = null
    }

    fun delete(model: SpeechModel) = store.delete(model)

    private fun start(model: SpeechModel) {
        scope.launch(io) { store.download(model) }
    }
}

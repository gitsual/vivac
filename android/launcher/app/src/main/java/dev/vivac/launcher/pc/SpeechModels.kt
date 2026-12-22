package dev.vivac.launcher.pc

import androidx.compose.runtime.mutableStateMapOf
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** The speech models vivac can use, as published in ggerganov/whisper.cpp. None is bundled in the APK. */
enum class SpeechModel(val file: String, val bytes: Long, val sha256: String) {
    SMALL("ggml-small-q5_1.bin", 190_085_487L, "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"),
    BASE("ggml-base-q5_1.bin", 59_707_625L, "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"),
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

/** The model's bytes from [from] onwards; [from] is where the source really starts, which may not be what was asked. */
class Opened(val from: Long, val stream: InputStream)

fun interface ModelSource {
    fun open(model: SpeechModel, from: Long): Opened
}

/** What a model's file has to match. */
data class ModelCheck(val bytes: Long, val sha256: String)

/**
 * The model files in [dir]. A file under its final name has been verified, so it is not hashed again: a download is
 * written to `<file>.part` and renamed only after its size and SHA-256 match.
 *
 * [download] blocks, so it belongs off the main thread; [state] is observable from Compose.
 */
class ModelStore(
    private val dir: File,
    private val source: ModelSource,
    private val expect: (SpeechModel) -> ModelCheck = { ModelCheck(it.bytes, it.sha256) },
) {
    private val states = mutableStateMapOf<SpeechModel, ModelState>().apply {
        SpeechModel.entries.forEach { put(it, onDisk(it)) }
    }

    fun state(model: SpeechModel): ModelState = states.getValue(model)

    fun download(model: SpeechModel) {
        val check = expect(model)
        if (!claim(model, check)) return
        dir.mkdirs()
        val part = part(model)
        write(model, check, source.open(model, 0), part)
        states[model] = ModelState.Verifying
        states[model] = if (matches(part, check)) {
            Files.move(part.toPath(), file(model).toPath(), StandardCopyOption.ATOMIC_MOVE)
            ModelState.Ready
        } else {
            part.delete()
            ModelState.Failed(ModelFailure.Corrupt)
        }
    }

    /** One download of a model at a time, and none of one that is already here. */
    private fun claim(model: SpeechModel, check: ModelCheck): Boolean = synchronized(this) {
        when (state(model)) {
            is ModelState.Downloading, ModelState.Verifying, ModelState.Ready -> false
            else -> {
                states[model] = ModelState.Downloading(0, check.bytes)
                true
            }
        }
    }

    private fun write(model: SpeechModel, check: ModelCheck, opened: Opened, part: File) {
        var done = opened.from
        opened.stream.use { from ->
            FileOutputStream(part).use { to ->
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

    private fun onDisk(model: SpeechModel) = if (file(model).exists()) ModelState.Ready else ModelState.Missing(part(model).length())

    private fun file(model: SpeechModel) = File(dir, model.file)

    private fun part(model: SpeechModel) = File(dir, model.file + ".part")

    private companion object { const val BLOCK = 64 * 1024 }
}

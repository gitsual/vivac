package dev.vivac.launcher.pc

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Android's side of attaching media: what the person chose (a `content://` address) becomes a copy in vivac's own
 * cache, which outlives the chooser's permission to read it. A photo is redrawn as a JPEG no longer than
 * [PHOTO_SIDE] on its long side (smaller to send, its location data gone, its rotation in the pixels); a video, an
 * audio or any other file is copied as it is, [cap] bytes at most.
 */
class AndroidMedia(private val context: Context, private val io: CoroutineDispatcher = Dispatchers.IO, private val cap: Long = Pad.MEDIA_CAP.toLong()) {
    private val folder = File(context.cacheDir, "outgoing")
    private val count = AtomicInteger()

    /** Forgets what an earlier run left: nothing in the folder is of use after vivac stopped. */
    fun clear() { folder.deleteRecursively() }

    /** A place for the camera to write its shot to, as an address the camera app may use. */
    fun newShot(): String {
        folder.mkdirs()
        return FileProvider.getUriForFile(context, "${context.packageName}.files", File(folder, "shot-${count.incrementAndGet()}.jpg")).toString()
    }

    suspend fun prepare(source: String, kind: MediaKind): Prep = withContext(io) {
        val uri = Uri.parse(source)
        var copy: File? = null
        try {
            folder.mkdirs()
            val name = shownName(uri)
            val ext = when (kind) {
                MediaKind.PHOTO -> "jpg"
                MediaKind.FILE -> name?.substringAfterLast('.', "")?.lowercase()?.takeIf { name.indexOf('.') > 0 && Pad.plainExt(it) } ?: "bin"
                else -> ext(uri, name) ?: return@withContext Prep.No("Formato no admitido")
            }
            val to = File(folder, "m-${count.incrementAndGet()}.$ext").also { copy = it }
            val fits = context.contentResolver.openInputStream(uri)!!.use { input -> if (kind == MediaKind.PHOTO) redraw(input.readNBytes((cap + 1).toInt()), to) else copy(input, to) }
            if (!fits) { to.delete(); return@withContext Prep.No("Demasiado grande") }
            Prep.Ok(Prepared(to, ext, name ?: kind.noun))
        } catch (_: Exception) {
            // A chooser's address that no longer opens, a picture that is none: whatever it was, there is nothing to send.
            copy?.delete()
            Prep.No("No se pudo leer el archivo")
        }
    }

    /** The name the provider shows for the file, when it gives one. */
    private fun shownName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }?.takeIf { it.isNotBlank() }

    /** The extension a video or an audio travels with: by its type, or by its name when the provider does not say. */
    private fun ext(uri: Uri, name: String?): String? =
        Pad.mediaExt(context.contentResolver.getType(uri)) ?: name?.substringAfterLast('.', "")?.lowercase()?.takeIf { it in STREAMS }

    private fun redraw(bytes: ByteArray, to: File): Boolean {
        if (bytes.size > cap) return false
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = fit(info.size.width, info.size.height)
            decoder.setTargetSize(w, h)
        }
        to.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        bitmap.recycle()
        return true
    }

    private fun copy(input: java.io.InputStream, to: File): Boolean {
        to.outputStream().use { out ->
            val piece = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(piece)
                if (n < 0) return true
                total += n
                if (total > cap) return false
                out.write(piece, 0, n)
            }
        }
    }

    companion object {
        /** The long side of a photo as it is sent: enough for an agent to read text in it. */
        const val PHOTO_SIDE = 2048
        private const val JPEG_QUALITY = 85
        /** What a video or an audio may be called. */
        private val STREAMS = Pad.MEDIA_EXT - setOf("jpg", "png", "gif", "webp")

        /** [w]×[h] made to fit [PHOTO_SIDE] on its long side, keeping its shape; never made bigger. */
        fun fit(w: Int, h: Int): Pair<Int, Int> {
            val long = maxOf(w, h)
            if (long <= PHOTO_SIDE) return w to h
            return (w.toLong() * PHOTO_SIDE / long).toInt().coerceAtLeast(1) to (h.toLong() * PHOTO_SIDE / long).toInt().coerceAtLeast(1)
        }
    }
}

/**
 * The real [MediaPicker]: Android's photo picker for photos and for videos (no permission needed), its file chooser
 * for audio and for any file, and the camera app for a new photo, written to the place [newShot] gives. The camera asks for its
 * permission the first time; [say] tells the person when it is refused or the phone has no app for a chooser.
 */
@Composable
fun rememberMediaPicker(newShot: () -> String, say: (String) -> Unit): MediaPicker {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<((List<String>) -> Unit)?>(null) }
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    val place by rememberUpdatedState(newShot)
    val tell by rememberUpdatedState(say)
    fun done(found: List<String>) { val got = pending; pending = null; got?.invoke(found) }
    val visual = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Pad.MEDIA_MAX)) { uris -> done(uris.map(Uri::toString)) }
    val audio = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris -> done(uris.map(Uri::toString)) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> done(if (taken) listOfNotNull(shot) else emptyList()) }
    fun open(chooser: () -> Unit) = try { chooser() } catch (_: ActivityNotFoundException) { tell("No hay aplicación para elegir eso"); done(emptyList()) }
    fun shoot() = open { val to = place(); shot = to; camera.launch(Uri.parse(to)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) shoot() else { tell("Sin permiso de cámara"); done(emptyList()) }
    }
    return remember(context, visual, audio, camera, permission) {
        MediaPicker { what, got ->
            pending = got
            when (what) {
                MediaPick.PHOTOS -> open { visual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                MediaPick.VIDEOS -> open { visual.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                MediaPick.AUDIO -> open { audio.launch("audio/*") }
                MediaPick.FILES -> open { audio.launch("*/*") }
                MediaPick.CAMERA ->
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) shoot()
                    else open { permission.launch(Manifest.permission.CAMERA) }
            }
        }
    }
}

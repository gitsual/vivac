package dev.vivac.launcher.pc

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.File

/** A provider like the gallery's: files by name, each with the type and the display name it was given. */
class FakeGallery : ContentProvider() {
    companion object {
        val types = HashMap<String, String?>()
        val names = HashMap<String, String?>()
        lateinit var root: File
        fun uri(name: String): String = "content://fake.gallery/$name"
    }
    override fun onCreate() = true
    override fun getType(uri: Uri): String? = types[uri.lastPathSegment]
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor =
        MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME)).apply { names[uri.lastPathSegment]?.let { addRow(arrayOf(it)) } }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(File(root, uri.lastPathSegment!!), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

@RunWith(AndroidJUnit4::class)
class AndroidMediaTest {
    @get:Rule val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val media = AndroidMedia(app, Dispatchers.Unconfined)
    private val outgoing = File(app.cacheDir, "outgoing")

    @Before
    fun gallery() {
        FakeGallery.root = File(app.cacheDir, "gallery").apply { deleteRecursively(); mkdirs() }
        FakeGallery.types.clear(); FakeGallery.names.clear()
        Robolectric.buildContentProvider(FakeGallery::class.java).create("fake.gallery")
        media.clear()
    }

    private fun put(name: String, bytes: ByteArray, type: String?, shown: String? = name): String {
        File(FakeGallery.root, name).writeBytes(bytes)
        FakeGallery.types[name] = type; FakeGallery.names[name] = shown
        // Robolectric's resolver does not open a provider's files by itself: each address is given its stream.
        shadowOf(app.contentResolver).registerInputStreamSupplier(Uri.parse(FakeGallery.uri(name))) { File(FakeGallery.root, name).inputStream() }
        return FakeGallery.uri(name)
    }

    private fun picture(w: Int, h: Int, format: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG): ByteArray =
        java.io.ByteArrayOutputStream().also { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(0xff3366aa.toInt()) }.compress(format, 90, it) }.toByteArray()

    private fun prepare(src: String, kind: MediaKind) = runBlocking { media.prepare(src, kind) }

    @Test
    fun `a photo leaves as a JPEG no longer than 2048 on its long side, under its own name`() {
        val got = prepare(put("playa.png", picture(4096, 1024), "image/png"), MediaKind.PHOTO) as Prep.Ok
        assertEquals("jpg", got.file.ext)
        assertEquals("playa.png", got.file.name)
        assertEquals(outgoing, got.file.file.parentFile)
        val bytes = got.file.file.readBytes()
        assertEquals(listOf(0xff, 0xd8, 0xff), bytes.take(3).map { it.toInt() and 0xff })
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
        assertEquals(2048 to 512, size.outWidth to size.outHeight)
    }

    @Test
    fun `a small photo keeps its size, and one without a name is a photo`() {
        val got = prepare(put("s.jpg", picture(300, 200, Bitmap.CompressFormat.JPEG), "image/jpeg", shown = null), MediaKind.PHOTO) as Prep.Ok
        assertEquals("Foto", got.file.name)
        val bytes = got.file.file.readBytes()
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
        assertEquals(300 to 200, size.outWidth to size.outHeight)
    }

    @Test
    fun `the long side is what is fitted, whichever it is, and never below one pixel`() {
        assertEquals(2048 to 1024, AndroidMedia.fit(4096, 2048))
        assertEquals(1024 to 2048, AndroidMedia.fit(2048, 4096))
        assertEquals(800 to 600, AndroidMedia.fit(800, 600))
        assertEquals(2048 to 1, AndroidMedia.fit(100_000, 10))
    }

    @Test
    fun `a video or an audio leaves as it is, with the extension of its kind`() {
        val body = ByteArray(5000) { it.toByte() }
        val video = prepare(put("clip", body, "video/mp4", shown = "clip.mp4"), MediaKind.VIDEO) as Prep.Ok
        assertEquals("mp4", video.file.ext); assertEquals("clip.mp4", video.file.name)
        assertTrue(video.file.file.readBytes().contentEquals(body))
        assertTrue(video.file.file.name.endsWith(".mp4"))
        // A provider that does not say the type: the name's ending does.
        val audio = prepare(put("nota.OGG", body, "application/octet-stream"), MediaKind.AUDIO) as Prep.Ok
        assertEquals("ogg", audio.file.ext)
        assertEquals("Vídeo", (prepare(put("x", body, "video/webm", shown = null), MediaKind.VIDEO) as Prep.Ok).file.name)
        assertFalse("two files never share a copy", video.file.file == audio.file.file)
    }

    @Test
    fun `any other file leaves as it is, with the plain ending of its name, or bin when it has none`() {
        val body = "<?xml version='1.0'?><a/>".toByteArray()
        val xml = prepare(put("pom", body, "text/xml", shown = "Pom.XML"), MediaKind.FILE) as Prep.Ok
        assertEquals("xml", xml.file.ext); assertEquals("Pom.XML", xml.file.name)
        assertTrue(xml.file.file.readBytes().contentEquals(body))
        // A picture or a video chosen as a file is not redrawn: it goes whole, by its name.
        assertEquals("png", (prepare(put("a.png", picture(64, 64), "image/png"), MediaKind.FILE) as Prep.Ok).file.ext)
        // No ending, one that is no plain extension, a hidden file: bin.
        listOf("Makefile", "notas.d'été", ".bashrc", "x.part", "raro.abcdefghijk").forEach {
            assertEquals(it, "bin", (prepare(put(it, body, "application/octet-stream"), MediaKind.FILE) as Prep.Ok).file.ext)
        }
        assertEquals("Archivo", (prepare(put("sin", body, null, shown = null), MediaKind.FILE) as Prep.Ok).file.name)
    }

    @Test
    fun `what can not be sent says why, and leaves no copy behind`() {
        assertEquals(Prep.No("Formato no admitido"), prepare(put("doc.pdf", ByteArray(10), "application/pdf"), MediaKind.VIDEO))
        assertEquals(Prep.No("Formato no admitido"), prepare(put("foto.jpg", ByteArray(10), null), MediaKind.AUDIO))
        assertEquals(Prep.No("No se pudo leer el archivo"), prepare(FakeGallery.uri("missing"), MediaKind.PHOTO))
        assertEquals(Prep.No("No se pudo leer el archivo"), prepare(put("rota.jpg", ByteArray(40) { 7 }, "image/jpeg"), MediaKind.PHOTO))
        assertEquals(Prep.No("No se pudo leer el archivo"), prepare(FakeGallery.uri("gone.mp4").also { FakeGallery.types["gone.mp4"] = "video/mp4" }, MediaKind.VIDEO))
        val small = AndroidMedia(app, Dispatchers.Unconfined, cap = 100)
        assertEquals(Prep.No("Demasiado grande"), runBlocking { small.prepare(put("big.mp4", ByteArray(101), "video/mp4"), MediaKind.VIDEO) })
        assertEquals(Prep.No("Demasiado grande"), runBlocking { small.prepare(put("big.png", picture(64, 64) + ByteArray(200), "image/png"), MediaKind.PHOTO) })
        assertTrue(outgoing.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `starting clears what an earlier run left, and a camera shot gets a place vivac hands out`() {
        prepare(put("a.mp4", ByteArray(10), "video/mp4"), MediaKind.VIDEO)
        assertEquals(1, outgoing.listFiles()!!.size)
        media.clear()
        assertFalse(outgoing.exists())
        val shot = Uri.parse(media.newShot())
        assertEquals("content", shot.scheme)
        assertEquals("${app.packageName}.files", shot.authority)
        assertTrue(outgoing.isDirectory)
        assertTrue(media.newShot() != shot.toString())
    }

    /** Android's choosers, answered at once with [results] by contract. */
    private val launched = mutableListOf<Pair<ActivityResultContract<*, *>, Any?>>()
    private var results: (ActivityResultContract<*, *>) -> Any? = { null }
    private var noApp = false
    private val registry = object : ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
            if (noApp) throw android.content.ActivityNotFoundException("nobody")
            launched += contract to input
            @Suppress("UNCHECKED_CAST")
            dispatchResult(requestCode, results(contract) as O)
        }
    }

    private val said = mutableListOf<String>()
    private fun picker(): MediaPicker {
        lateinit var picker: MediaPicker
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }) {
                picker = rememberMediaPicker({ "content://shot/${launched.size}" }, said::add)
            }
        }
        return picker
    }
    private fun pick(picker: MediaPicker, what: MediaPick): List<String>? {
        var got: List<String>? = null
        compose.runOnIdle { picker.pick(what) { got = it } }
        compose.waitForIdle()
        return got
    }

    @Test
    fun `photos and videos open Android's photo picker for that kind, audio its file chooser`() {
        val p = picker()
        results = { listOf(Uri.parse("content://m/1"), Uri.parse("content://m/2")) }
        assertEquals(listOf("content://m/1", "content://m/2"), pick(p, MediaPick.PHOTOS))
        assertEquals(listOf("content://m/1", "content://m/2"), pick(p, MediaPick.VIDEOS))
        assertEquals(listOf("content://m/1", "content://m/2"), pick(p, MediaPick.AUDIO))
        assertTrue(launched[0].first is ActivityResultContracts.PickMultipleVisualMedia)
        assertEquals(ActivityResultContracts.PickVisualMedia.ImageOnly, (launched[0].second as PickVisualMediaRequest).mediaType)
        assertEquals(ActivityResultContracts.PickVisualMedia.VideoOnly, (launched[1].second as PickVisualMediaRequest).mediaType)
        assertTrue(launched[2].first is ActivityResultContracts.GetMultipleContents)
        assertEquals("audio/*", launched[2].second)
        // Any file at all: the file chooser with nothing greyed out.
        assertEquals(listOf("content://m/1", "content://m/2"), pick(p, MediaPick.FILES))
        assertTrue(launched[3].first is ActivityResultContracts.GetMultipleContents)
        assertEquals("*/*", launched[3].second)
        // Backing out of the chooser gives nothing.
        results = { emptyList<Uri>() }
        assertEquals(emptyList<String>(), pick(p, MediaPick.PHOTOS))
    }

    @Test
    fun `the camera asks for its permission first, and gives the shot only when one was taken`() {
        val p = picker()
        results = { c -> if (c is ActivityResultContracts.RequestPermission) false else true }
        assertEquals(emptyList<String>(), pick(p, MediaPick.CAMERA))
        assertEquals(listOf("Sin permiso de cámara"), said)
        assertTrue(launched.single().first is ActivityResultContracts.RequestPermission)
        assertEquals(Manifest.permission.CAMERA, launched.single().second)
        // Granted on the spot: the camera opens straight after, on the place vivac handed out.
        results = { true }
        assertEquals(listOf("content://shot/2"), pick(p, MediaPick.CAMERA))
        assertTrue(launched.last().first is ActivityResultContracts.TakePicture)
        assertEquals(Uri.parse("content://shot/2"), launched.last().second)
        // Already granted: no question. A shot not taken gives nothing.
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        launched.clear()
        results = { false }
        assertEquals(emptyList<String>(), pick(p, MediaPick.CAMERA))
        assertTrue(launched.single().first is ActivityResultContracts.TakePicture)
    }

    @Test
    fun `a phone with no app for a chooser says so and gives nothing`() {
        val p = picker()
        noApp = true
        assertEquals(emptyList<String>(), pick(p, MediaPick.AUDIO))
        assertEquals(listOf("No hay aplicación para elegir eso"), said)
    }
}

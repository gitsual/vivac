package dev.vivac.launcher.pc

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Synthetic bytes stand in for a model, with their own size and SHA-256. Nothing here touches the network. */
class SpeechModelsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val content = ByteArray(200_000) { (it % 251).toByte() }
    private val small = SpeechModel.SMALL

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Answers each request with the next of [answers]; the last one repeats. */
    private class FakeSource(vararg answers: (Long) -> Opened) : ModelSource {
        private val answers = answers.toMutableList()
        val asked = mutableListOf<Long>()

        override fun open(model: SpeechModel, from: Long): Opened {
            asked += from
            return (if (answers.size > 1) answers.removeAt(0) else answers.first())(from)
        }
    }

    private fun serves(bytes: ByteArray) = FakeSource({ Opened(0, bytes.inputStream()) })

    private val dir get() = File(tmp.root, "models")
    private val file get() = File(dir, small.file)
    private val part get() = File(dir, small.file + ".part")

    private fun store(source: ModelSource) = ModelStore(dir, source, expect = { ModelCheck(content.size.toLong(), sha(content)) })

    @Test fun `the two models are the published ones`() {
        assertEquals("ggml-small-q5_1.bin", SpeechModel.SMALL.file)
        assertEquals(190_085_487L, SpeechModel.SMALL.bytes)
        assertEquals("ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb", SpeechModel.SMALL.sha256)
        assertEquals("ggml-base-q5_1.bin", SpeechModel.BASE.file)
        assertEquals(59_707_625L, SpeechModel.BASE.bytes)
        assertEquals("422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898", SpeechModel.BASE.sha256)
    }

    @Test fun `valid bytes become the model and no partial file stays`() {
        val store = store(serves(content))
        assertEquals(ModelState.Missing(0), store.state(small))

        store.download(small)

        assertEquals(ModelState.Ready, store.state(small))
        assertArrayEquals(content, file.readBytes())
        assertFalse(part.exists())
    }

    @Test fun `halfway through, progress shows and there is no model yet`() {
        lateinit var store: ModelStore
        var seen: ModelState? = null
        var usable = true
        val half = content.size / 2
        val stream = object : InputStream() {
            var at = 0
            override fun read(): Int = error("read in blocks")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (at == half) {
                    seen = store.state(small)
                    usable = file.exists()
                }
                if (at == content.size) return -1
                val n = minOf(len, (if (at < half) half else content.size) - at)
                content.copyInto(b, off, at, at + n)
                at += n
                return n
            }
        }
        store = store(FakeSource({ Opened(0, stream) }))

        store.download(small)

        assertEquals(ModelState.Downloading(half.toLong(), content.size.toLong()), seen)
        assertFalse(usable)
        assertEquals(ModelState.Ready, store.state(small))
    }

    @Test fun `the wrong size leaves nothing behind`() {
        val store = store(serves(content.copyOf(content.size - 1)))

        store.download(small)

        assertEquals(ModelState.Failed(ModelFailure.Corrupt), store.state(small))
        assertFalse(file.exists())
        assertFalse(part.exists())
    }

    @Test fun `the wrong hash leaves nothing behind and can be downloaded again`() {
        val wrong = content.copyOf().also { it[0] = 99 }
        val source = FakeSource({ Opened(0, wrong.inputStream()) }, { Opened(0, content.inputStream()) })
        val store = store(source)

        store.download(small)

        assertEquals(ModelState.Failed(ModelFailure.Corrupt), store.state(small))
        assertFalse(file.exists())
        assertFalse(part.exists())

        store.download(small)

        assertEquals(ModelState.Ready, store.state(small))
    }

    @Test fun `a file with the final name is ready and is not asked for again`() {
        dir.mkdirs()
        file.writeBytes(content)
        val source = serves(content)
        val store = store(source)

        store.download(small)

        assertEquals(ModelState.Ready, store.state(small))
        assertEquals(emptyList<Long>(), source.asked)
    }

    @Test fun `a second download while one runs asks for nothing`() {
        lateinit var store: ModelStore
        val source = FakeSource({
            object : InputStream() {
                val inner = content.inputStream()
                override fun read(): Int = inner.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    store.download(small)
                    return inner.read(b, off, len)
                }
            }.let { Opened(0, it) }
        })
        store = store(source)

        store.download(small)

        assertEquals(listOf(0L), source.asked)
        assertEquals(ModelState.Ready, store.state(small))
    }
}

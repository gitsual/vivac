package dev.vivac.launcher.pc

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    private var free = Long.MAX_VALUE

    private fun store(source: ModelSource) =
        ModelStore(dir, source, expect = { ModelCheck(content.size.toLong(), sha(content)) }, freeSpace = { free })

    private val half = content.size / 2
    private val margin = 50L * 1024 * 1024

    /** Delivers the first [upTo] bytes, then the connection drops. */
    private fun drops(upTo: Int) = object : InputStream() {
        private val inner = content.copyOf(upTo).inputStream()
        override fun read(): Int = error("read in blocks")
        override fun read(b: ByteArray, off: Int, len: Int): Int = inner.read(b, off, len).also { if (it < 0) throw IOException("cut") }
    }

    private fun halfHere() {
        dir.mkdirs()
        part.writeBytes(content.copyOf(half))
    }

    private fun rest() = content.copyOfRange(half, content.size).inputStream()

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

    @Test fun `a network failure keeps what arrived, and a retry asks only for the rest`() {
        val source = FakeSource({ Opened(0, drops(half)) }, { Opened(it, rest()) })
        val store = store(source)

        store.download(small)

        assertEquals(ModelState.Failed(ModelFailure.Network), store.state(small))
        assertEquals(half.toLong(), part.length())
        assertFalse(file.exists())

        store.download(small)

        assertEquals(listOf(0L, half.toLong()), source.asked)
        assertEquals(ModelState.Ready, store.state(small))
        assertArrayEquals(content, file.readBytes())
    }

    @Test fun `a partial file from before shows as such`() {
        halfHere()

        assertEquals(ModelState.Missing(half.toLong()), store(serves(content)).state(small))
    }

    @Test fun `a source that sends the whole file replaces the partial one`() {
        halfHere()
        val source = serves(content)
        val store = store(source)

        store.download(small)

        assertEquals(listOf(half.toLong()), source.asked)
        assertEquals(ModelState.Ready, store.state(small))
        assertArrayEquals(content, file.readBytes())
    }

    @Test fun `a rejected range deletes the partial file and starts over`() {
        halfHere()
        var partAtRestart = true
        val source = FakeSource({ throw RangeRejected() }, { partAtRestart = part.exists(); Opened(0, content.inputStream()) })
        val store = store(source)

        store.download(small)

        assertEquals(listOf(half.toLong(), 0L), source.asked)
        assertFalse(partAtRestart)
        assertEquals(ModelState.Ready, store.state(small))
    }

    @Test fun `a range rejected from the start is a failure, not a loop`() {
        val source = FakeSource({ throw RangeRejected() })
        val store = store(source)

        store.download(small)

        assertEquals(listOf(0L), source.asked)
        assertEquals(ModelState.Failed(ModelFailure.Network), store.state(small))
    }

    @Test fun `an unreachable source and a refused network are network failures`() {
        listOf(IOException("no route"), SecurityException("no network permission")).forEach { cause ->
            val store = store(FakeSource({ throw cause }))

            store.download(small)

            assertEquals(ModelState.Failed(ModelFailure.Network), store.state(small))
        }
    }

    @Test fun `without room for the missing bytes and 50 MB more, nothing is asked for`() {
        val source = serves(content)
        val store = store(source)
        free = content.size + margin - 1

        store.download(small)

        assertEquals(ModelState.Failed(ModelFailure.NoSpace), store.state(small))
        assertEquals(emptyList<Long>(), source.asked)
    }

    @Test fun `only the missing bytes need room`() {
        halfHere()
        free = (content.size - half) + margin
        val store = store(FakeSource({ Opened(it, rest()) }))

        store.download(small)

        assertEquals(ModelState.Ready, store.state(small))
    }

    @Test fun `free space comes from the models folder unless told otherwise`() {
        val store = ModelStore(dir, serves(content), expect = { ModelCheck(content.size.toLong(), sha(content)) })

        store.download(small)

        assertEquals(ModelState.Ready, store.state(small))
    }

    private var metered = false
    private var choice = SpeechModel.SMALL

    private fun gate(store: ModelStore) =
        ModelGate(store, metered = { metered }, selected = { choice }, scope = CoroutineScope(Dispatchers.Unconfined), io = Dispatchers.Unconfined)

    @Test fun `on a free network a download starts at once`() {
        val source = serves(content)
        val gate = gate(store(source))

        gate.request(small)

        assertEquals(null, gate.asking)
        assertEquals(listOf(0L), source.asked)
        assertEquals(ModelState.Ready, gate.state(small))
    }

    @Test fun `on mobile data it asks, and declining requests nothing`() {
        metered = true
        val source = serves(content)
        val gate = gate(store(source))

        gate.request(small)
        assertEquals(small, gate.asking)

        gate.decline()

        assertEquals(null, gate.asking)
        assertEquals(emptyList<Long>(), source.asked)
        assertEquals(ModelState.Missing(0), gate.state(small))
    }

    @Test fun `on mobile data a confirmed download starts`() {
        metered = true
        val source = serves(content)
        val gate = gate(store(source))

        gate.confirm()
        assertEquals("nothing was asked", emptyList<Long>(), source.asked)

        gate.request(small)
        gate.confirm()

        assertEquals(null, gate.asking)
        assertEquals(listOf(0L), source.asked)
        assertEquals(ModelState.Ready, gate.state(small))
    }

    @Test fun `the chosen model gives its file only once it is ready`() {
        val gate = gate(store(serves(content)))
        assertEquals(small, gate.chosen)
        assertEquals(null, gate.file())

        gate.request(small)

        assertEquals(file, gate.file())
        choice = SpeechModel.BASE
        assertEquals(SpeechModel.BASE, gate.chosen)
        assertEquals(null, gate.file())
    }

    @Test fun `a model that would not load is hashed again, and goes if it is damaged`() {
        dir.mkdirs()
        file.writeBytes(content)
        val store = store(serves(content))

        assertFalse(store.recheck(small))
        assertEquals(ModelState.Ready, store.state(small))

        file.writeBytes(content.copyOf().also { it[0] = 99 })

        assertTrue(store.recheck(small))
        assertEquals(ModelState.Missing(0), store.state(small))
        assertFalse(file.exists())
        assertFalse("nothing left to check", store.recheck(small))
    }

    @Test fun `deleting removes that model and its partial file, and no other`() {
        dir.mkdirs()
        file.writeBytes(content)
        part.writeBytes(content)
        val other = File(dir, SpeechModel.BASE.file).apply { writeBytes(content) }
        val gate = gate(store(serves(content)))

        gate.delete(small)

        assertFalse(file.exists())
        assertFalse(part.exists())
        assertTrue(other.exists())
        assertEquals(ModelState.Missing(0), gate.state(small))
        assertEquals(ModelState.Ready, gate.state(SpeechModel.BASE))
    }

    @Test fun `a model being downloaded is not deleted`() {
        lateinit var store: ModelStore
        val source = FakeSource({
            object : InputStream() {
                val inner = content.inputStream()
                override fun read(): Int = error("read in blocks")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    store.delete(small)
                    return inner.read(b, off, len)
                }
            }.let { Opened(0, it) }
        })
        store = store(source)

        store.download(small)

        assertEquals(ModelState.Ready, store.state(small))
    }
}

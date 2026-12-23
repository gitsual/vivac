package dev.vivac.launcher.pc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

/** A file for an agent goes on a short line of its own: hello, its header, its bytes in pieces, one answer. */
class PcLinkUploadTest {
    private val id = "0123456789abcdef"
    private val pairing = Pairing("t0k", "arch", "100.64.0.9", Pairing.PORT, lan = "192.168.1.20")
    private val dials = mutableListOf<String>()

    /** A computer that answers [reply] once it has every byte the header announced. */
    private class UploadConn(private val reply: String?, private val breakAt: Int = Int.MAX_VALUE) : FakeConn("OK arch") {
        var want = -1
        var got = 0
        override fun writeLine(line: String) {
            super.writeLine(line)
            if (line.startsWith("s u ")) want = line.substringAfterLast(' ').toInt()
        }
        override fun writeBytes(bytes: ByteArray) {
            if (got + bytes.size > breakAt) throw IOException("cable out")
            super.writeBytes(bytes)
            got += bytes.size
            if (got == want) reply?.let(::push)
        }
    }

    private fun link(paired: Pairing? = pairing, net: NetworkWatch = FixedNetwork(NetSnapshot(usb = true, wifi = true)), updateMs: Long = 5000, answer: (String) -> Conn?) = PcLink(
        object : PairingStore {
            override fun load() = paired
            override fun save(p: Pairing) = Unit
        },
        { host, port, _ -> dials += "$host:$port"; answer(host) },
        io = Dispatchers.Default, backoff = Backoff(unitMs = 1), keepAliveMs = 20, updateMs = updateMs, net = net,
    )

    private val file = ByteArray(70_000) { (it % 251).toByte() }

    @Test
    fun `a file goes in pieces after its header, and the computer's id comes back`() {
        val conn = UploadConn("up ok $id")
        val progress = mutableListOf<Int>()
        val got = runBlocking { link { conn }.upload("jpg", file.size.toLong(), { ByteArrayInputStream(file) }) { progress += it } }
        assertEquals(Upload.Ok(id), got)
        assertEquals(listOf("VIVAC-PAD 1 t0k", "s u jpg 70000", "<32768 bytes>", "<32768 bytes>", "<4464 bytes>"), conn.written)
        assertTrue(conn.blobs.reduce { a, b -> a + b }.contentEquals(file))
        assertEquals(listOf(46, 93, 100), progress)
        assertTrue(conn.closed)
        assertFalse("an upload never announces the link", Pad.link(true) in conn.written)
    }

    @Test
    fun `a refusal is passed on as the computer gave it`() {
        val conn = UploadConn("up no space")
        assertEquals(Upload.No("space"), runBlocking { link { conn }.upload("mp4", 10, { ByteArrayInputStream(ByteArray(10)) }) })
        assertTrue(conn.closed)
    }

    @Test
    fun `lines that are no answer are skipped until the answer comes`() {
        val conn = UploadConn("up ok $id").apply { push("pong") }
        assertEquals(Upload.Ok(id), runBlocking { link { conn }.upload("ogg", 4, { ByteArrayInputStream(ByteArray(4)) }) })
    }

    @Test
    fun `a kind or a size the computer would refuse is never dialled`() {
        val l = link { error("no dial") }
        assertEquals(Upload.No("type"), runBlocking { l.upload("tar.gz", 10, { error("not opened") }) })
        assertEquals(Upload.No("size"), runBlocking { l.upload("mp4", Pad.MEDIA_CAP + 1L, { error("not opened") }) })
        assertEquals(Upload.No("size"), runBlocking { l.upload("mp4", 0, { error("not opened") }) })
        assertTrue(dials.isEmpty())
    }

    @Test
    fun `with nowhere to go, nobody there or no key, the upload fails and no line stays open`() {
        val bytes = { ByteArrayInputStream(ByteArray(8)) }
        assertEquals(Upload.Failed, runBlocking { link(paired = null) { error("no dial") }.upload("jpg", 8, bytes) })
        assertEquals(Upload.Failed, runBlocking { link(net = FixedNetwork(NetSnapshot())) { error("no dial") }.upload("jpg", 8, bytes) })
        assertEquals(Upload.Failed, runBlocking { link { null }.upload("jpg", 8, bytes) })
        val refused = FakeConn("NO")
        assertEquals(Upload.Failed, runBlocking { link { refused }.upload("jpg", 8, bytes) })
        assertTrue(refused.closed)
    }

    @Test
    fun `a line that breaks, a file cut short or a computer that never answers fails the upload`() {
        val broken = UploadConn("up ok $id", breakAt = 40_000)
        assertEquals(Upload.Failed, runBlocking { link { broken }.upload("jpg", file.size.toLong(), { ByteArrayInputStream(file) }) })
        assertTrue(broken.closed)
        val short = UploadConn("up ok $id")
        assertEquals(Upload.Failed, runBlocking { link { short }.upload("jpg", 9000, { ByteArrayInputStream(ByteArray(100)) }) })
        assertTrue(short.closed)
        val silent = UploadConn(null)
        assertEquals(Upload.Failed, runBlocking { link(updateMs = 150) { silent }.upload("jpg", 8, { ByteArrayInputStream(ByteArray(8)) }) })
        assertTrue(silent.closed)
    }
}

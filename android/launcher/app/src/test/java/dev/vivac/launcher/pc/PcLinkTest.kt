package dev.vivac.launcher.pc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A computer's end of one connection: what it was told, and what it answers. */
class FakeConn(vararg answers: String, private val failWrites: Boolean = false) : Conn {
    val written = CopyOnWriteArrayList<String>()
    private val replies = LinkedBlockingQueue(answers.toList())
    @Volatile var closed = false
    var pongs = true

    override fun writeLine(line: String) {
        if (failWrites && written.isNotEmpty()) throw IOException("cable out")
        written += line
        if (line == Pad.PING && pongs) replies += Pad.PONG
    }

    val blobs = CopyOnWriteArrayList<ByteArray>()

    override fun writeBytes(bytes: ByteArray) { written += "<${bytes.size} bytes>"; blobs += bytes }
    override fun readLine(): String? = replies.poll(50, TimeUnit.MILLISECONDS)
    override fun close() { closed = true }
}

class PcLinkTest {
    private val pairing = Pairing(token = "t0k", host = "arch", wifi = "100.1.2.3", port = 8223)
    private val dials = CopyOnWriteArrayList<String>()

    private fun link(paired: Pairing? = pairing, answer: (String) -> Conn?) = PcLink(
        object : PairingStore {
            override fun load() = paired
            override fun save(p: Pairing) = Unit
        },
        { host, port, _ -> dials += "$host:$port"; answer(host) },
        io = Dispatchers.Default, probeMs = 5, keepAliveMs = 20,
    )

    private fun <T> running(link: PcLink, body: suspend () -> T): T = runBlocking {
        val job = launch(Dispatchers.Default) { link.run() }
        try { withTimeout(5000) { body() } } finally { job.cancelAndJoin() }
    }

    @Test
    fun `not paired yet, it says so and dials nobody`() {
        val l = link(paired = null) { error("no dial") }
        running(l) { l.state.first { it == PcState.Unpaired } }
        assertTrue(dials.isEmpty())
    }

    @Test
    fun `the cable first, the computer answers over USB with its name`() {
        val usb = FakeConn("OK arch")
        val l = link { if (it == "127.0.0.1") usb else null }
        val online = running(l) { l.state.first { it is PcState.Online } }
        assertEquals(PcState.Online(Route.USB, "arch"), online)
        assertEquals("VIVAC-PAD 1 t0k", usb.written.first())
        assertEquals("127.0.0.1:8223", dials.first())
    }

    @Test
    fun `no cable, it goes over the network, and a refused key is no way in`() {
        val refused = FakeConn("NO")
        val wifi = FakeConn("OK arch")
        val l = link { if (it == "127.0.0.1") refused else wifi }
        assertEquals(PcState.Online(Route.WIFI, "arch"), running(l) { l.state.first { it is PcState.Online } })
        assertTrue(refused.closed)
        assertEquals("100.1.2.3:8223", dials[1])
    }

    @Test
    fun `nobody answers, offline, and it keeps trying`() {
        val l = link { null }
        running(l) {
            l.state.first { it == PcState.Offline }
            while (dials.size < 4) kotlinx.coroutines.delay(5)
        }
        l.send(Pad.click(Button.LEFT)) // dropped, not queued for later
    }

    @Test
    fun `orders reach the computer in order, and it stays alive with pings`() {
        val usb = FakeConn("OK arch")
        val l = link { usb }
        running(l) {
            l.state.first { it is PcState.Online }
            l.send(Pad.move(1, 2))
            l.send(Pad.click(Button.LEFT))
            while (usb.written.count { it == Pad.PING } < 2) kotlinx.coroutines.delay(5)
        }
        val orders = usb.written.filter { it != Pad.PING }
        assertEquals(listOf("VIVAC-PAD 1 t0k", "m 1 2", "c left"), orders)
    }

    @Test
    fun `a computer that stops answering is dropped, and found again`() {
        val first = FakeConn("OK arch").apply { pongs = false }
        val second = FakeConn("OK arch")
        var n = 0
        val l = link { if (n++ == 0) first else second }
        running(l) {
            l.state.first { it is PcState.Online }
            while (!first.closed) kotlinx.coroutines.delay(5)
            while (second.written.isEmpty() || l.state.value !is PcState.Online) kotlinx.coroutines.delay(5)
        }
        assertTrue(first.closed)
    }

    @Test
    fun `a broken cable mid-order drops the link`() {
        val usb = FakeConn("OK arch", failWrites = true)
        val l = link { if (it == "127.0.0.1" && !usb.closed) usb else null }
        running(l) {
            l.state.first { it is PcState.Online }
            l.send(Pad.click(Button.LEFT))
            l.state.first { it == PcState.Offline }
        }
        assertTrue(usb.closed)
    }

    @Test
    fun `without a network address only the cable is tried`() {
        val l = link(paired = pairing.copy(wifi = null)) { null }
        running(l) { while (dials.size < 3) kotlinx.coroutines.delay(5) }
        assertTrue(dials.all { it == "127.0.0.1:8223" })
    }

    @Test
    fun `the home network comes before Tailscale, and both count as Wi-Fi`() {
        val tailscale = FakeConn("OK arch")
        val l = link(paired = pairing.copy(lan = "192.168.1.5")) { if (it == "100.1.2.3") tailscale else null }
        assertEquals(PcState.Online(Route.WIFI, "arch"), running(l) { l.state.first { it is PcState.Online } })
        assertEquals(listOf("127.0.0.1:8223", "192.168.1.5:8223", "100.1.2.3:8223"), dials.take(3))
    }

    @Test
    fun `screen on and off, and a voice note goes as its line then exactly its bytes, in order with the rest`() {
        val usb = FakeConn("OK arch")
        val l = link { if (it == "127.0.0.1") usb else null }
        l.voice(byteArrayOf(9)) // offline: dropped
        running(l) {
            l.state.first { it is PcState.Online }
            l.screen(true); l.voice(byteArrayOf(1, 2, 3)); l.send("m 1 1"); l.screen(false)
            while (usb.written.none { it == "s off" }) kotlinx.coroutines.delay(5)
        }
        assertEquals(listOf("s on", "v 3", "<3 bytes>", "m 1 1", "s off"), usb.written.drop(1).filter { it != Pad.PING })
        assertArrayEquals(byteArrayOf(1, 2, 3), usb.blobs.single())
    }

    @Test
    fun `a real socket carries a line and then raw bytes`() {
        java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val got = java.util.concurrent.CompletableFuture<ByteArray>()
            val peer = Thread { server.accept().use { s -> got.complete(s.getInputStream().readNBytes(7)) } }.apply { start() }
            val c = SocketDialer().dial("127.0.0.1", server.localPort, 500)!!
            c.writeLine("v 3"); c.writeBytes(byteArrayOf(1, 2, 3))
            assertArrayEquals("v 3\n".toByteArray() + byteArrayOf(1, 2, 3), got.get(2, TimeUnit.SECONDS))
            c.close(); peer.join(2000)
        }
    }
}

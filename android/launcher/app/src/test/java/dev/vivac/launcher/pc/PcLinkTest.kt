package dev.vivac.launcher.pc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A computer's end of one connection: what it was told, and what it answers. */
open class FakeConn(vararg answers: String, private val failWrites: Boolean = false) : Conn {
    val written = CopyOnWriteArrayList<String>()
    private val replies = LinkedBlockingQueue(answers.toList())
    @Volatile var closed = false
    var pongs = true

    override fun writeLine(line: String) {
        if (failWrites && written.size >= 2) throw IOException("cable out")
        written += line
        if (line == Pad.PING && pongs) replies += Pad.PONG
        if (line == Pad.UPDATE) onUpdate?.let { replies.addAll(it) }
        if (line == Pad.VERSION) onVersion?.let { replies.add(it) }
        if (line == "n on") onNativeOn?.let { replies.addAll(it) }
        if (line.startsWith("i? ")) onImage?.invoke(line.removePrefix("i? "))?.let { replies.addAll(it) }
    }

    /** What it sends when told `n on`. */
    @Volatile var onNativeOn: List<String>? = null

    /** The computer speaking unasked: a line it was not asked for. */
    fun push(line: String) { replies += line }

    /** What it answers to a picture request for an address: these lines, then [apk]'s bytes for whoever reads them. */
    @Volatile var onImage: ((String) -> List<String>)? = null

    /** What it answers to [Pad.VERSION]. */
    @Volatile var onVersion: String? = null

    /** What it answers to [Pad.UPDATE]: these lines, then [apk]'s bytes for whoever reads them. */
    @Volatile var onUpdate: List<String>? = null
    @Volatile var apk = ByteArray(0)
    val rawReads = CopyOnWriteArrayList<Int>()

    override fun readBytes(n: Int): ByteArray {
        rawReads += n
        if (n > apk.size) throw IOException("hung up mid-file")
        return apk.copyOf(n)
    }

    val blobs = CopyOnWriteArrayList<ByteArray>()

    override fun writeBytes(bytes: ByteArray) { written += "<${bytes.size} bytes>"; blobs += bytes }
    override fun readLine(): String? = replies.poll(50, TimeUnit.MILLISECONDS)
    override fun close() { closed = true }
}

class PcLinkTest {
    private val pairing = Pairing(token = "t0k", host = "arch", wifi = "100.1.2.3", port = 8223)
    private val dials = CopyOnWriteArrayList<String>()
    /** The cable, the home network and Tailscale all allowed: how the older tests found the computer. */
    private val everywhere = FixedNetwork(NetSnapshot(usb = true, wifi = true))

    private fun link(
        paired: Pairing? = pairing, updateMs: Long = 5000, net: NetworkWatch = everywhere, tsOnCell: Boolean = false,
        backoff: Backoff = Backoff(unitMs = 1), versionMs: Long = 5000, answer: (String) -> Conn?,
    ) = PcLink(
        object : PairingStore {
            override fun load() = paired
            override fun save(p: Pairing) = Unit
        },
        { host, port, _ -> dials += "$host:$port"; answer(host) },
        io = Dispatchers.Default, backoff = backoff, keepAliveMs = 20, updateMs = updateMs, versionMs = versionMs, net = net, tsOnCell = { tsOnCell },
    )

    private fun <T> running(link: PcLink, body: suspend kotlinx.coroutines.CoroutineScope.() -> T): T = runBlocking {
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
        assertEquals(listOf("VIVAC-PAD 1 t0k", "L on", "m 1 2", "c left"), orders)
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
        assertEquals(listOf("s on", "v 3", "<3 bytes>", "m 1 1", "s off"), usb.written.drop(2).filter { it != Pad.PING })
        assertArrayEquals(byteArrayOf(1, 2, 3), usb.blobs.single())
    }

    @Test
    fun `send says whether the line was taken, never while the computer is not there`() {
        val usb = FakeConn("OK arch")
        val l = link { usb }
        assertFalse(l.send("m 1 1"))
        running(l) {
            l.state.first { it is PcState.Online }
            assertTrue(l.send("m 2 2"))
        }
        assertFalse(l.send("m 3 3"))
    }

    @Test
    fun `the first line after the key is that the link is on`() {
        val usb = FakeConn("OK arch")
        val l = link { usb }
        running(l) { l.state.first { it is PcState.Online } }
        assertEquals(listOf("VIVAC-PAD 1 t0k", "L on"), usb.written.take(2))
    }

    @Test
    fun `the switch going off says so as the line closes, a plain stop says nothing`() {
        val said = FakeConn("OK arch")
        val l = link { said }
        running(l) { l.state.first { it is PcState.Online }; l.farewell() }
        assertEquals("L off", said.written.last())
        assertTrue(said.closed)
        val quiet = FakeConn("OK arch")
        val q = link { quiet }
        running(q) { q.state.first { it is PcState.Online } }
        assertTrue(quiet.closed)
        assertTrue("L off" !in quiet.written)
    }

    @Test
    fun `a farewell does not outlive its line, the next one starts quiet`() {
        val first = FakeConn("OK arch")
        val l = link { first }
        running(l) { l.state.first { it is PcState.Online }; l.farewell() }
        val second = FakeConn("OK arch")
        val l2 = link { second }
        running(l2) { l2.state.first { it is PcState.Online } }
        assertTrue("L off" !in second.written)
    }

    @Test
    fun `a farewell that cannot be written does not stop the link going off`() {
        val usb = FakeConn("OK arch", failWrites = true)
        val l = link { usb }
        running(l) { l.state.first { it is PcState.Online }; l.farewell() }
        assertTrue(usb.closed)
    }

    /** A connection whose file download never moves: it stays blocked until the socket is closed, as a real one does. */
    private class StalledDownload : FakeConn("OK arch") {
        private val gate = java.util.concurrent.CountDownLatch(1)
        @Volatile var inRead = false
        override fun readBytes(n: Int): ByteArray {
            inRead = true
            gate.await()
            throw IOException("Socket closed")
        }
        override fun close() { super.close(); gate.countDown() }
        fun release() = gate.countDown()
    }

    @Test
    fun `switching the link off in the middle of a download cuts it at once and still says L off`() {
        val conn = StalledDownload()
        conn.onUpdate = listOf("u 99 1000")
        val l = link { conn }
        runBlocking {
            val job = launch(Dispatchers.Default) { l.run() }
            try {
                withTimeout(5000) { l.state.first { it is PcState.Online } }
                val update = launch(Dispatchers.Default) { l.fetchUpdate() }
                withTimeout(2000) { while (!conn.inRead) kotlinx.coroutines.delay(5) }
                l.farewell()
                withTimeout(1000) { job.cancelAndJoin() }
                update.cancel()
            } finally {
                conn.release()
            }
        }
        assertTrue(conn.closed)
        assertEquals("L off", conn.written.last())
    }

    @Test
    fun `every successful open is a new connection epoch, even when the state looks the same`() {
        val first = FakeConn("OK arch", failWrites = true)
        val second = FakeConn("OK arch")
        val conns = ArrayDeque(listOf(first, second))
        val l = link { conns.removeFirstOrNull() }
        runBlocking {
            val job = launch(Dispatchers.Default) { l.run() }
            try {
                withTimeout(5000) { l.epoch.first { it == 2 } }
                assertEquals(PcState.Online(Route.USB, "arch"), withTimeout(5000) { l.state.first { it is PcState.Online } })
            } finally { job.cancelAndJoin() }
        }
    }

    @Test
    fun `after a real reconnect the workspaces page asks for its feed again on the new line`() {
        val first = FakeConn("OK arch")
        val second = FakeConn("OK arch")
        val conns = ArrayDeque(listOf<FakeConn>(first, second))
        val l = link { conns.removeFirstOrNull() }
        val session = NativeSession { l.send(it) }
        session.setVisible(true)
        runBlocking {
            val job = launch(Dispatchers.Default) { l.run() }
            val follow = launch(Dispatchers.Default) { session.follow(l) }
            try {
                withTimeout(5000) { while ("n on" !in first.written) kotlinx.coroutines.delay(5) }
                first.push("i bad") // the first line breaks; the second opens straight away
                withTimeout(5000) { while ("n on" !in second.written) kotlinx.coroutines.delay(5) }
            } finally { follow.cancelAndJoin(); job.cancelAndJoin() }
        }
    }

    @Test
    fun `a build is bulk-downloadable on the cable, or on Wi-Fi, never on mobile data alone`() {
        val cell = FakeNetwork(NetSnapshot(cell = true))
        val ts = FakeConn("OK arch")
        val l = link(net = cell, tsOnCell = true) { ts }
        running(l) {
            l.state.first { it is PcState.Online }
            assertFalse(l.unmetered())
            cell.change(NetSnapshot(wifi = true))
            assertTrue(l.unmetered())
        }
        val usb = FakeConn("OK arch")
        val u = link(net = FixedNetwork(NetSnapshot(usb = true, cell = true))) { usb }
        running(u) { u.state.first { it is PcState.Online }; assertTrue(u.unmetered()) }
        assertFalse("not online, nothing to download from", link { null }.unmetered())
    }

    @Test
    fun `no allowed route, no dial at all, until the network changes`() {
        val net = FakeNetwork(NetSnapshot(cell = true))
        val usb = FakeConn("OK arch")
        val l = link(net = net) { usb }
        running(l) {
            l.state.first { it == PcState.Offline }
            assertTrue("nothing dialled while nothing is allowed", dials.isEmpty())
            net.change(NetSnapshot(usb = true, cell = true))
            l.state.first { it is PcState.Online }
        }
        assertEquals(listOf("127.0.0.1:8223"), dials.take(1))
    }

    @Test
    fun `on mobile data Tailscale is dialled only when the user opted in`() {
        val off = link(net = FixedNetwork(NetSnapshot(cell = true)), paired = pairing) { null }
        running(off) { off.state.first { it == PcState.Offline } }
        assertTrue(dials.isEmpty())
        val ts = FakeConn("OK arch")
        val on = link(net = FixedNetwork(NetSnapshot(cell = true)), tsOnCell = true) { ts }
        assertEquals(PcState.Online(Route.WIFI, "arch"), running(on) { on.state.first { it is PcState.Online } })
        assertEquals(listOf("100.1.2.3:8223"), dials.toList())
    }

    @Test
    fun `a network change ends the wait at once, however long it had grown`() {
        val net = FakeNetwork(NetSnapshot(usb = true))
        val usb = FakeConn("OK arch")
        var up = false
        val l = link(net = net, backoff = Backoff(unitMs = 600_000)) { if (up) usb else null }
        running(l) {
            while (dials.isEmpty()) kotlinx.coroutines.delay(2)
            up = true
            net.change(NetSnapshot(usb = true, wifi = true))
            l.state.first { it is PcState.Online }
        }
    }

    @Test
    fun `nudged, the wait ends at once too`() {
        val usb = FakeConn("OK arch")
        var up = false
        val l = link(backoff = Backoff(unitMs = 600_000)) { if (up) usb else null }
        running(l) {
            while (dials.isEmpty()) kotlinx.coroutines.delay(2)
            up = true
            l.nudge()
            l.state.first { it is PcState.Online }
        }
    }

    @Test
    fun `not paired yet, waiting is the same wait`() {
        val net = FakeNetwork(NetSnapshot(usb = true))
        var paired: Pairing? = null
        val l = PcLink(
            object : PairingStore { override fun load() = paired; override fun save(p: Pairing) = Unit },
            { _, _, _ -> FakeConn("OK arch") },
            io = Dispatchers.Default, backoff = Backoff(unitMs = 600_000), net = net,
        )
        running(l) {
            l.state.first { it == PcState.Unpaired }
            paired = pairing
            net.change(NetSnapshot(usb = true, wifi = true))
            l.state.first { it is PcState.Online }
        }
    }

    @Test
    fun `Android refusing the network is told apart from the computer being off`() {
        val l = PcLink(
            object : PairingStore { override fun load() = pairing; override fun save(p: Pairing) = Unit },
            { _, _, _ -> throw DialDeniedException("EACCES (Permission denied)") },
            io = Dispatchers.Default, backoff = Backoff(unitMs = 1), net = everywhere,
        )
        assertEquals(PcState.Denied, running(l) { l.state.first { it == PcState.Denied } })
    }

    @Test
    fun `a real socket reports a refused network as denied, and any other failure as nobody there`() {
        assertTrue(SocketDialer.denied(java.net.SocketException("socket failed: EACCES (Permission denied)")))
        assertTrue(SocketDialer.denied(SecurityException("no")))
        assertTrue(!SocketDialer.denied(java.net.ConnectException("Connection refused")))
        val closed = java.net.ServerSocket(0).use { it.localPort }
        assertEquals(null, SocketDialer().dial("127.0.0.1", closed, 200))
    }

    @Test
    fun `with the switch off, a one-off update fetch still reaches the computer, and does not announce the link`() {
        val usb = FakeConn("OK arch").apply { onUpdate = listOf("u 7 2"); apk = byteArrayOf(1, 2) }
        val l = link { usb }
        val got = runBlocking { l.fetchUpdateOnce() }
        assertEquals(7L, (got as Fetch.Apk).versionCode)
        assertEquals(listOf("VIVAC-PAD 1 t0k", Pad.UPDATE), usb.written)
        assertTrue(usb.closed)
    }

    @Test
    fun `a one-off update fetch with nowhere allowed, or nobody answering, fails and leaves no line open`() {
        assertEquals(Fetch.Failed, runBlocking { link(net = FixedNetwork(NetSnapshot())) { error("no dial") }.fetchUpdateOnce() })
        assertEquals(Fetch.Failed, runBlocking { link(paired = null) { error("no dial") }.fetchUpdateOnce() })
        assertEquals(Fetch.Failed, runBlocking { link { null }.fetchUpdateOnce() })
        val refused = FakeConn("NO")
        assertEquals(Fetch.Failed, runBlocking { link { refused }.fetchUpdateOnce() })
        assertTrue(refused.closed)
        val silent = FakeConn("OK arch")
        assertEquals(Fetch.Failed, runBlocking { link(updateMs = 200) { silent }.fetchUpdateOnce() })
        assertTrue(silent.closed)
    }

    @Test
    fun `a one-off fetch given a garbled header, or a file cut short, fails and closes the line`() {
        val garbled = FakeConn("OK arch").apply { onUpdate = listOf("u x 5") }
        assertEquals(Fetch.Failed, runBlocking { link { garbled }.fetchUpdateOnce() })
        assertTrue(garbled.closed)
        val cut = FakeConn("OK arch").apply { onUpdate = listOf("u 42 9"); apk = byteArrayOf(1, 2) }
        assertEquals(Fetch.Failed, runBlocking { link { cut }.fetchUpdateOnce() })
        assertTrue(cut.closed)
    }

    @Test
    fun `a one-off fetch while the link is up rides the live line`() {
        val usb = FakeConn("OK arch").apply { onUpdate = listOf("u none") }
        val l = link { usb }
        assertEquals(Fetch.None, running(l) { l.state.first { it is PcState.Online }; l.fetchUpdateOnce() })
        assertEquals(1, usb.written.count { it.startsWith("VIVAC-PAD") })
    }

    @Test
    fun `a computer that never answers the version question fails it and drops the line`() {
        val usb = FakeConn("OK arch")
        val l = link(versionMs = 100, updateMs = 100) { if (usb.closed) null else usb }
        assertEquals(Fetch.Failed, running(l) { l.state.first { it is PcState.Online }; l.fetchVersion() })
        assertTrue(usb.closed)
    }

    @Test
    fun `a one-off fetch on a line that breaks as it asks fails`() {
        val usb = FakeConn("OK arch", failWrites = true)
        assertEquals(Fetch.Failed, runBlocking { link { usb }.fetchUpdateOnce() })
        assertTrue(usb.closed)
    }

    @Test
    fun `lines the computer sends unasked between pongs keep the link, and reach whoever listens`() {
        val usb = FakeConn("OK arch")
        val l = link { usb }
        val heard = CopyOnWriteArrayList<String>()
        running(l) {
            val listener = launch(Dispatchers.Default) { l.nativeLines.collect { heard += it } }
            l.state.first { it is PcState.Online }
            kotlinx.coroutines.delay(30) // the listener is subscribed before the computer speaks
            usb.push("n snap {\"set\":11}")
            usb.push("zz unknown line")
            usb.push("n ws {\"id\":12}")
            while (usb.written.count { it == Pad.PING } < 3 || heard.size < 2) kotlinx.coroutines.delay(5)
            assertTrue("still online", l.state.value is PcState.Online)
            listener.cancel()
        }
        assertEquals(listOf("snap {\"set\":11}", "ws {\"id\":12}"), heard.toList())
    }

    @Test
    fun `any line from the computer counts as alive, even with no pong`() {
        val usb = FakeConn("OK arch").apply { pongs = false }
        val l = link { usb }
        running(l) {
            l.state.first { it is PcState.Online }
            repeat(60) { usb.push("n meta {}"); kotlinx.coroutines.delay(10) } // past three keep-alives, with no pong at all
            assertTrue("online still", l.state.value is PcState.Online)
            assertTrue(!usb.closed)
        }
    }

    @Test
    fun `an update comes back whole with news in between, and the link goes on`() {
        val usb = FakeConn("OK arch").apply { onUpdate = listOf("n meta {}", "u 42 5", "n ws {}"); apk = byteArrayOf(1, 2, 3, 4, 5, 6) }
        val l = link { usb }
        val got = running(l) { l.state.first { it is PcState.Online }; l.fetchUpdate() }
        got as Fetch.Apk
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), got.apk)
    }

    @Test
    fun `a picture is asked for by address and comes framed, or says there is none`() {
        val usb = FakeConn("OK arch").apply {
            apk = byteArrayOf(9, 8, 7)
            onImage = { addr -> if (addr == "0xa1") listOf("i 0xa1 3") else listOf("i $addr none") }
        }
        val l = link { usb }
        running(l) {
            l.state.first { it is PcState.Online }
            assertArrayEquals(byteArrayOf(9, 8, 7), l.fetchImage("0xa1"))
            assertEquals(null, l.fetchImage("0xb2"))
        }
        assertTrue("i? 0xa1" in usb.written)
    }

    @Test
    fun `a picture nobody waits for any more is read and dropped, and the line stays in step`() {
        val usb = FakeConn("OK arch").apply { apk = byteArrayOf(1, 2) }
        val l = link { usb }
        running(l) {
            l.state.first { it is PcState.Online }
            usb.push("i 0xdead 2")
            usb.push("n meta {}")
            while (usb.rawReads.isEmpty()) kotlinx.coroutines.delay(5)
            assertEquals(listOf(2), usb.rawReads.toList())
            assertTrue(l.state.value is PcState.Online)
        }
    }

    @Test
    fun `no picture while offline, none when asked twice for the same window, and a hung-up line fails the wait`() {
        assertEquals(null, runBlocking { link { null }.fetchImage("0xa1") })
        val usb = FakeConn("OK arch", failWrites = true)
        val l = link { if (usb.closed) null else usb }
        assertEquals(null, running(l) { l.state.first { it is PcState.Online }; l.fetchImage("0xa1") })
        val quiet = FakeConn("OK arch")
        val q = link(updateMs = 100) { quiet }
        running(q) {
            q.state.first { it is PcState.Online }
            val first = launch(Dispatchers.Default) { q.fetchImage("0xa1") }
            kotlinx.coroutines.delay(20)
            assertEquals(null, q.fetchImage("0xa1"))
            first.cancel()
        }
    }

    @Test
    fun `a picture frame promising too much, or a nonsense one, breaks the line`() {
        for (frame in listOf("i 0xa1 ${Pad.MAX_IMAGE + 1}", "i nonsense 3")) {
            val usb = FakeConn("OK arch")
            val l = link { if (usb.closed) null else usb }
            running(l) {
                l.state.first { it is PcState.Online }
                usb.push(frame)
                while (!usb.closed) kotlinx.coroutines.delay(5)
            }
        }
    }

    @Test
    fun `an update nobody asked for breaks the line rather than leave raw bytes to be read as lines`() {
        val usb = FakeConn("OK arch")
        val l = link { if (usb.closed) null else usb }
        running(l) {
            l.state.first { it is PcState.Online }
            usb.push("u 7 3")
            while (!usb.closed) kotlinx.coroutines.delay(5)
        }
    }

    @Test
    fun `an answer that comes with nobody asking is ignored, and a second ask while one waits fails`() {
        val usb = FakeConn("OK arch").apply { onVersion = null }
        val l = link(updateMs = 200, versionMs = 200) { if (usb.closed) null else usb }
        running(l) {
            l.state.first { it is PcState.Online }
            usb.push("uv 5")
            usb.push("u none")
            kotlinx.coroutines.delay(30)
            assertTrue(l.state.value is PcState.Online)
            val waiting = launch(Dispatchers.Default) { l.fetchVersion() }
            kotlinx.coroutines.delay(30)
            assertEquals(Fetch.Failed, l.fetchVersion())
            waiting.cancel()
        }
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

    @Test
    fun `asked for an update, the header then exactly its bytes come back, and the link goes on in step`() {
        val usb = FakeConn("OK arch").apply { onUpdate = listOf(Pad.PONG, "u 42 5"); apk = byteArrayOf(1, 2, 3, 4, 5, 6) }
        val l = link { usb }
        val got = running(l) {
            l.state.first { it is PcState.Online }
            val f = l.fetchUpdate()
            l.send("c left")
            while (usb.written.indexOf("c left") < 0 || usb.written.lastIndexOf(Pad.PING) < usb.written.indexOf("c left")) kotlinx.coroutines.delay(5)
            assertTrue("still online after the file", l.state.value is PcState.Online)
            f
        }
        assertTrue(got is Fetch.Apk); got as Fetch.Apk
        assertEquals(42L, got.versionCode)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5), got.apk)
        assertEquals(listOf(5), usb.rawReads)
        assertEquals(listOf(Pad.UPDATE, "c left"), usb.written.drop(2).filter { it != Pad.PING })
    }

    @Test
    fun `asked only for the version, one line comes back and no file`() {
        val usb = FakeConn("OK arch").apply { onVersion = "uv 42"; onUpdate = listOf("u 42 1"); apk = byteArrayOf(1) }
        val l = link { usb }
        assertEquals(Fetch.Version(42), running(l) { l.state.first { it is PcState.Online }; l.fetchVersion() })
        assertTrue(usb.rawReads.isEmpty())
        assertEquals(listOf(Pad.VERSION), usb.written.drop(2).filter { it != Pad.PING })
    }

    @Test
    fun `the version answer reads none, a number, or nonsense`() {
        assertEquals(Fetch.None, Pad.version("uv none"))
        assertEquals(Fetch.Version(7), Pad.version("uv 7"))
        assertEquals(null, Pad.version(Pad.PONG))
        assertEquals(null, Pad.version(null))
        assertEquals(Fetch.Failed, Pad.version("uv x"))
        assertEquals(Fetch.Failed, Pad.version("uv -1"))
    }

    @Test
    fun `a computer without a version says so`() {
        val usb = FakeConn("OK arch").apply { onUpdate = listOf("u none") }
        val l = link { usb }
        assertEquals(Fetch.None, running(l) { l.state.first { it is PcState.Online }; l.fetchUpdate() })
        assertTrue(usb.rawReads.isEmpty())
    }

    @Test
    fun `offline, there is nobody to ask`() = runBlocking {
        assertEquals(Fetch.Failed, link { null }.fetchUpdate())
    }

    @Test
    fun `silence, a garbled header or a file cut short fail, and drop the line`() {
        for (answer in listOf(emptyList(), listOf("u x 5"), listOf("u 42 0"), listOf("u 42 9"))) {
            val usb = FakeConn("OK arch").apply { onUpdate = answer; apk = byteArrayOf(1, 2) }
            val l = link(updateMs = 300) { if (usb.closed) null else usb }
            assertEquals("$answer", Fetch.Failed, running(l) { l.state.first { it is PcState.Online }; l.fetchUpdate() })
            assertTrue("$answer drops the line", usb.closed)
        }
    }

    @Test
    fun `an update asked for as the line drops fails at once`() {
        val usb = FakeConn("OK arch", failWrites = true)
        val l = link(updateMs = 60_000) { if (usb.closed) null else usb }
        val started = System.nanoTime()
        assertEquals(Fetch.Failed, running(l) { l.state.first { it is PcState.Online }; l.fetchUpdate() })
        assertTrue("not left waiting for the timeout", System.nanoTime() - started < 4_000_000_000)
    }

    @Test
    fun `the update header parses only its two forms`() {
        assertEquals(Offer.None, Pad.offer("u none"))
        assertEquals(Offer.Apk(7, 3), Pad.offer("u 7 3"))
        assertEquals(null, Pad.offer(Pad.PONG))
        assertEquals(null, Pad.offer(null))
        for (bad in listOf("u", "u 7", "u x 3", "u 7 x", "u -1 3", "u 7 -3", "u 7 0", "u 7 ${Pad.MAX_APK + 1}", "u 7 3 4")) {
            assertEquals(bad, Offer.Bad, Pad.offer(bad))
        }
    }

    @Test
    fun `a real socket keeps lines and raw bytes in step, and a line split by a pause is not lost`() {
        java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val peer = Thread {
                server.accept().use { s ->
                    val o = s.getOutputStream()
                    o.write("u 7 3\n".toByteArray() + byteArrayOf(10, 0, -1) + "pong\npo".toByteArray()); o.flush()
                    Thread.sleep(400)
                    o.write("ng\n".toByteArray() + byteArrayOf(9)); o.flush()
                    Thread.sleep(400)
                    o.write(byteArrayOf(8)); o.flush()
                    s.getInputStream().read() // until the phone hangs up
                }
            }.apply { start() }
            val c = SocketDialer(readMs = 150).dial("127.0.0.1", server.localPort, 500)!!
            assertEquals("u 7 3", c.readLine())
            assertArrayEquals(byteArrayOf(10, 0, -1), c.readBytes(3))
            assertEquals(Pad.PONG, c.readLine())
            assertEquals("a pause mid-line reads as nothing yet", null, c.readLine())
            var rest: String? = null
            while (rest == null) rest = c.readLine()
            assertEquals(Pad.PONG, rest)
            assertArrayEquals("a pause mid-file is waited out", byteArrayOf(9, 8), c.readBytes(2))
            c.close(); peer.join(2000)
        }
    }

    @Test
    fun `a real socket that hangs up or stalls mid-file is a broken line`() {
        java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val peer = Thread {
                server.accept().use { s -> s.getOutputStream().apply { write(byteArrayOf(1)); flush() }; Thread.sleep(600) }
                server.accept().use { s -> s.getOutputStream().apply { write("x".toByteArray()); flush() } }
            }.apply { start() }
            val stalls = SocketDialer(readMs = 100, fileMs = 300).dial("127.0.0.1", server.localPort, 500)!!
            assertTrue(runCatching { stalls.readBytes(2) }.exceptionOrNull() is IOException)
            stalls.close()
            val cut = SocketDialer(readMs = 300).dial("127.0.0.1", server.localPort, 500)!!
            assertTrue(runCatching { cut.readBytes(2) }.exceptionOrNull() is IOException)
            assertTrue("hung up: no more lines", runCatching { cut.readLine() }.exceptionOrNull() is IOException)
            cut.close(); peer.join(2000)
        }
    }

    @Test
    fun `voiceTo is one line for one window then exactly its bytes, and nothing when the line or the size is bad`() {
        val usb = FakeConn("OK arch")
        val l = link { if (it == "127.0.0.1") usb else null }
        l.voiceTo("0xabc:7", byteArrayOf(9)) // offline: dropped
        running(l) {
            l.state.first { it is PcState.Online }
            l.voiceTo("bad", byteArrayOf(1))
            l.voiceTo("0xabc:7", ByteArray(0))
            l.voiceTo("0xabc:7", byteArrayOf(1, 2, 3))
            l.send("m 1 1")
            while (usb.written.none { it == "m 1 1" }) kotlinx.coroutines.delay(5)
        }
        assertEquals(listOf("s v 0xabc:7 3", "<3 bytes>", "m 1 1"), usb.written.drop(2).filter { it != Pad.PING })
        assertArrayEquals(byteArrayOf(1, 2, 3), usb.blobs.single())
    }

    @Test
    fun `a line the computer never confirmed is reported lost when the link drops`() {
        val dead = FakeConn("OK arch").apply { pongs = false }
        val next = FakeConn("OK arch")
        var n = 0
        val l = link { if (n++ == 0) dead else next }
        val lost = CopyOnWriteArrayList<String>()
        running(l) {
            l.state.first { it is PcState.Online }
            assertTrue(l.send("s k 0xabc:7 enter") { lost += "first" })
            while (lost.isEmpty() || l.state.value !is PcState.Online) kotlinx.coroutines.delay(5)
            assertTrue(l.send("s k 0xabc:8 enter") { lost += "second" })
            while (next.written.takeLast(3).count { it == Pad.PING } < 3) kotlinx.coroutines.delay(5)
            kotlinx.coroutines.delay(200)
        }
        assertEquals("a pong after the line says the computer read it", listOf("first"), lost)
        assertFalse(l.send("s k 0xabc:7 enter") { lost += "refused" })
        assertEquals("a refused line is told by the false", listOf("first"), lost)
    }

    @Test
    fun `a line that breaks as it is written is lost too`() {
        val usb = FakeConn("OK arch", failWrites = true)
        val l = link { if (it == "127.0.0.1" && !usb.closed) usb else null }
        val lost = CopyOnWriteArrayList<String>()
        running(l) {
            l.state.first { it is PcState.Online }
            if (l.send("s k 0xabc:7 enter") { lost += "x" }) while (lost.isEmpty()) kotlinx.coroutines.delay(5)
            else lost += "x"
        }
        assertEquals(listOf("x"), lost)
    }
}

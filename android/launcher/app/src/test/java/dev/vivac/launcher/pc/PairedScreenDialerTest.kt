package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket

class PairedScreenDialerTest {
    private val pairing = Pairing("t0k", "arch", "100.1.2.3", 8223, lan = "192.168.1.5")
    private val tried = mutableListOf<String>()

    private fun store(p: Pairing?) = object : PairingStore {
        override fun load() = p
        override fun save(p: Pairing) = Unit
    }

    private val noCable = ScreenDialer { throw IOException("no cable") }

    private fun FakeRfbConn.answers(text: String) = apply { server.feed(text.toByteArray()) }

    private fun assertNobody(d: PairedScreenDialer) {
        try { d.dial(); fail("should not connect") } catch (_: IOException) { }
    }

    @Test
    fun `the cable is tried only with USB data connected, the network only where the policy allows`() {
        val dialed = mutableListOf<String>()
        val cable = ScreenDialer { dialed += "usb"; throw IOException("no cable") }
        fun tried(net: NetSnapshot, optIn: Boolean = false): List<String> {
            dialed.clear()
            assertNobody(PairedScreenDialer(store(pairing), usb = cable, net = { h, _ -> dialed += h; throw IOException("no") }, watch = FixedNetwork(net), tsOnCell = { optIn }))
            return dialed.toList()
        }
        assertEquals(emptyList<String>(), tried(NetSnapshot()))
        assertEquals(listOf("usb"), tried(NetSnapshot(usb = true)))
        assertEquals(listOf("192.168.1.5", "100.1.2.3"), tried(NetSnapshot(wifi = true)))
        assertEquals(emptyList<String>(), tried(NetSnapshot(cell = true)))
        assertEquals(listOf("100.1.2.3"), tried(NetSnapshot(cell = true), optIn = true))
    }

    @Test
    fun `the cable wins when it answers`() {
        val usb = FakeRfbConn()
        assertSame(usb, PairedScreenDialer(store(pairing), usb = { usb }, net = { _, _ -> error("no network dial") }).dial())
    }

    @Test
    fun `no cable, the home network, then Tailscale, each asked in with the key, and nothing past OK is eaten`() {
        val lan = FakeRfbConn().answers("NOSCREEN\n")
        val ts = FakeRfbConn().answers("OK\nR")
        val d = PairedScreenDialer(store(pairing), usb = noCable, net = { h, p -> tried += "$h:$p"; if (h == "192.168.1.5") lan else ts })
        val c = d.dial()
        assertEquals(Route.WIFI, c.route)
        assertEquals(listOf("192.168.1.5:8224", "100.1.2.3:8224"), tried)
        assertEquals("VIVAC-SCREEN 1 t0k\n", String(ts.said()))
        assertTrue(lan.closed)
        assertEquals('R'.code, c.input.read())
        c.output.write(1)
        c.close()
        assertTrue(ts.closed)
    }

    @Test
    fun `unpaired, refused, hung up, garbled or unreachable is nobody`() {
        assertNobody(PairedScreenDialer(store(null), usb = noCable, net = { _, _ -> error("no dial") }))
        val refused = FakeRfbConn().answers("NO\n")
        val silent = FakeRfbConn().also { it.server.hangUp() }
        assertNobody(PairedScreenDialer(store(pairing), usb = noCable, net = { h, _ -> if (h == "192.168.1.5") refused else silent }))
        assertTrue(refused.closed && silent.closed)
        val garbled = FakeRfbConn().answers("x".repeat(200))
        assertNobody(PairedScreenDialer(store(pairing.copy(wifi = null)), usb = noCable, net = { _, _ -> garbled }))
        assertNobody(PairedScreenDialer(store(pairing), usb = noCable, net = { _, _ -> throw IOException("unreachable") }))
    }

    /** A network line that breaks while the pairing key is being exchanged. */
    private class BreakingConn(private val failWrite: Boolean, answer: String = "") : RfbConn {
        @Volatile var closed = false
        override val input = object : InputStream() {
            private val bytes = answer.toByteArray()
            private var at = 0
            override fun read(): Int = if (at < bytes.size) bytes[at++].toInt() else throw IOException("reset by peer")
        }
        override val output = object : OutputStream() {
            override fun write(b: Int) { if (failWrite) throw IOException("broken pipe") }
        }
        override val route = Route.WIFI
        override fun close() { closed = true }
    }

    @Test
    fun `a line that breaks mid-handshake is closed and the next address is tried`() {
        val writeFails = BreakingConn(failWrite = true)
        val readFails = BreakingConn(failWrite = false, answer = "O")
        assertNobody(PairedScreenDialer(store(pairing), usb = noCable, net = { h, _ -> if (h == "192.168.1.5") writeFails else readFails }))
        assertTrue("a write that throws closes the line", writeFails.closed)
        assertTrue("a read that throws halfway through the answer closes the line", readFails.closed)

        val ts = FakeRfbConn().answers("OK\n")
        val c = PairedScreenDialer(store(pairing), usb = noCable, net = { h, _ -> if (h == "192.168.1.5") BreakingConn(failWrite = true) else ts }).dial()
        assertEquals("after a broken line, Tailscale still gets its turn", Route.WIFI, c.route)
        assertEquals("VIVAC-SCREEN 1 t0k\n", String(ts.said()))
    }

    @Test
    fun `the default network dial is a plain socket`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val peer = Thread {
                server.accept().use { s ->
                    val line = s.getInputStream().bufferedReader().readLine()
                    s.getOutputStream().write(if (line == "VIVAC-SCREEN 1 t0k") "OK\n".toByteArray() else "NO\n".toByteArray())
                    s.getOutputStream().flush()
                    s.getInputStream().read()
                }
            }.apply { start() }
            val c = PairedScreenDialer(store(pairing.copy(lan = "127.0.0.1", wifi = null)), usb = noCable, port = server.localPort).dial()
            assertEquals(Route.WIFI, c.route)
            c.close()
            peer.join(2000)
        }
        PairedScreenDialer(store(null)) // defaults build
    }

    @Test
    fun `a server that accepts and never answers the key is given up on quickly`() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val done = java.util.concurrent.CountDownLatch(1)
            // Takes the key and keeps the line open without a word, until the test ends.
            val peer = Thread { server.accept().use { it.getInputStream().bufferedReader().readLine(); done.await(5, java.util.concurrent.TimeUnit.SECONDS) } }.apply { start() }
            val d = PairedScreenDialer(store(pairing.copy(lan = "127.0.0.1", wifi = null)), usb = noCable, port = server.localPort, handshakeMs = 200)
            val t0 = System.nanoTime()
            assertNobody(d)
            assertTrue("gave up in time", (System.nanoTime() - t0) / 1_000_000 < 2000)
            done.countDown()
            peer.join(2000)
        }
    }

    @Test
    fun `the read timeout only bounds the handshake and is lifted after OK`() {
        val timeouts = mutableListOf<Int>()
        val ok = FakeRfbConn().answers("OK\n")
        val watched = object : RfbConn by ok { override fun readTimeout(ms: Int) { timeouts += ms } }
        PairedScreenDialer(store(pairing), usb = noCable, net = { _, _ -> watched }).dial().close()
        assertEquals(listOf(PairedScreenDialer.HANDSHAKE_MS, 0), timeouts)
        FakeRfbConn().readTimeout(5) // the default does nothing
    }
}

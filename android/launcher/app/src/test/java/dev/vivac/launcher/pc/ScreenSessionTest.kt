package dev.vivac.launcher.pc

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** The computer's end of one connection. */
class FakeRfbConn(private val failWritesAfter: Int = Int.MAX_VALUE, override val route: Route = Route.USB) : RfbConn {
    val server = ServerEnd()
    private val said = ByteArrayOutputStream()
    @Volatile var closed = false

    fun said(): ByteArray = synchronized(said) { said.toByteArray() }

    /** What the client said after its handshake. */
    fun afterHandshake(): ByteArray = said().let { if (it.size <= CLIENT_HANDSHAKE_LEN) ByteArray(0) else it.copyOfRange(CLIENT_HANDSHAKE_LEN, it.size) }

    fun awaitSaid(n: Int) {
        val end = System.currentTimeMillis() + 3000
        while (afterHandshake().size < n) {
            check(System.currentTimeMillis() < end) { "client said ${afterHandshake().size} bytes, wanted $n" }
            Thread.sleep(5)
        }
    }

    override val input = server
    override val output = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (said().size.toLong() >= CLIENT_HANDSHAKE_LEN.toLong() + failWritesAfter) throw IOException("cable out")
            synchronized(said) { said.write(b, off, len) }
        }
    }

    override fun close() { closed = true; server.hangUp() }
}

class ScreenSessionTest {
    private val conns = CopyOnWriteArrayList<FakeRfbConn>()
    private val dials = AtomicInteger()

    // Each test gets its own threads (the reader blocks one), so nothing a test leaves behind can starve the next.
    private val pools = CopyOnWriteArrayList<ExecutorCoroutineDispatcher>()
    private fun pool(threads: Int) = Executors.newFixedThreadPool(threads) { r -> Thread(r, "screen-io").apply { isDaemon = true } }
        .asCoroutineDispatcher().also { pools += it }
    private val io = pool(4)

    @After fun stop() {
        conns.forEach { it.close() } // a reader still blocked in a fake line gives its thread back
        pools.forEach { it.close() }
    }

    private fun session(vararg lines: FakeRfbConn, on: CoroutineDispatcher = io) = ScreenSession(
        { dials.incrementAndGet(); lines.getOrNull(conns.size)?.also { conns += it } ?: throw IOException("nobody") },
        io = on, backoff = Backoff(unitMs = 2),
    )

    private fun hello(c: FakeRfbConn, w: Int = 4, h: Int = 2) = c.server.feed(Wire.hello38(w, h, "pc"))

    private fun <T> running(s: ScreenSession, body: suspend () -> T): T = runBlocking {
        val job = launch(io) { s.run() }
        try { withTimeout(5000) { body() } } finally { job.cancelAndJoin() }
    }

    private suspend fun ScreenSession.online() = state.first { it is ScreenState.Online } as ScreenState.Online
    private suspend fun ScreenSession.offline() = state.first { it == ScreenState.Offline }

    private fun request(incremental: Boolean, w: Int = 4, h: Int = 2) =
        Wire().u8(3).u8(if (incremental) 1 else 0).u16(0).u16(0).u16(w).u16(h).bytes()

    private fun pixelsUpdate() = Wire.update(Wire.rawRect(0, 0, 1, 1, 0x112233))

    @Test(timeout = 10000)
    fun `it goes online with the screen's size and name, and holds a blank frame`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        assertNull(s.frame)
        running(s) {
            assertEquals(ScreenState.Online(4, 2, "pc"), s.online())
            assertNotNull(s.frame)
            assertEquals(8, s.frame!!.pixels.size)
            assertTrue(s.frames.value > 0)
        }
        assertEquals(ScreenState.Offline, s.state.value)
        assertNull(s.frame)
        assertTrue("cancelling closes the line", c.closed)
    }

    @Test(timeout = 10000)
    fun `pixels that arrive bump the frames counter and show in the frame`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        running(s) {
            s.online()
            val before = s.frames.value
            c.server.feed(pixelsUpdate())
            s.frames.first { it > before }
            val out = IntArray(8)
            assertTrue(s.frame!!.copyInto(out))
            assertEquals(0xFF112233.toInt(), out[0])
        }
    }

    @Test(timeout = 10000)
    fun `a size change on the line shows in the state`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        running(s) {
            s.online()
            c.server.feed(Wire.update(Wire.sizeRect(10, 5)))
            assertEquals(ScreenState.Online(10, 5, "pc"), s.state.first { it == ScreenState.Online(10, 5, "pc") })
        }
    }

    @Test(timeout = 10000)
    fun `a dropped line goes offline and is redialed`() {
        val a = FakeRfbConn(); val b = FakeRfbConn(); hello(a); hello(b, 8, 8)
        val s = session(a, b)
        running(s) {
            s.online()
            a.server.hangUp()
            assertEquals(ScreenState.Online(8, 8, "pc"), s.state.first { it == ScreenState.Online(8, 8, "pc") })
        }
        assertTrue(a.closed)
        assertEquals(2, conns.size)
    }

    @Test(timeout = 10000)
    fun `nobody there means offline and trying again`() {
        val s = session()
        running(s) {
            s.offline()
            while (dials.get() < 3) kotlinx.coroutines.delay(5)
            assertEquals(ScreenState.Offline, s.state.value)
        }
    }

    @Test(timeout = 10000)
    fun `a server that is not VNC is dropped and retried`() {
        val a = FakeRfbConn(); a.server.feed("SSH-2.0-openssh\n".toByteArray()); val b = FakeRfbConn(); hello(b)
        val s = session(a, b)
        running(s) { s.online() }
        assertTrue(a.closed)
    }

    @Test(timeout = 10000)
    fun `while visible, one request goes out and the next only after each update`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        running(s) {
            s.visible = true
            s.online()
            c.awaitSaid(10)
            assertArrayEquals(request(false), c.afterHandshake())
            kotlinx.coroutines.delay(60)
            assertEquals("exactly one request outstanding", 10, c.afterHandshake().size)
            c.server.feed(Wire.update())
            c.awaitSaid(20)
            assertArrayEquals(request(false) + request(true), c.afterHandshake())
        }
    }

    @Test(timeout = 10000)
    fun `hidden means no requests while the line stays up, and showing again resumes with a full one`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        running(s) {
            s.online()
            kotlinx.coroutines.delay(60)
            assertEquals("nothing asked while hidden", 0, c.afterHandshake().size)
            s.visible = true
            c.awaitSaid(10)
            s.visible = false
            c.server.feed(pixelsUpdate())
            s.frames.first { it > 1 }
            kotlinx.coroutines.delay(60)
            assertEquals("the update that was owed is not followed by another", 10, c.afterHandshake().size)
            assertTrue(s.state.value is ScreenState.Online)
            s.visible = true
            c.awaitSaid(20)
            assertArrayEquals(request(false) + request(false), c.afterHandshake())
        }
    }

    @Test(timeout = 10000)
    fun `showing twice is one request, and a visible flag set before the line is up is honoured`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        s.visible = true
        s.visible = true
        running(s) {
            s.online()
            c.awaitSaid(10)
            kotlinx.coroutines.delay(60)
            assertEquals(10, c.afterHandshake().size)
        }
    }

    @Test(timeout = 10000)
    fun `input goes out exactly, in order`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        running(s) {
            s.online()
            s.pointer(1, 3, 4)
            s.key(0x61, true)
            s.press(Keysyms.RETURN)
            s.type("a€")
            val w = Wire().u8(5).u8(1).u16(3).u16(4)
                .u8(4).u8(1).pad(2).u32(0x61)
                .u8(4).u8(1).pad(2).u32(0xff0d).u8(4).u8(0).pad(2).u32(0xff0d)
                .u8(4).u8(1).pad(2).u32(0x61).u8(4).u8(0).pad(2).u32(0x61)
                .u8(4).u8(1).pad(2).u32(0x010020AC).u8(4).u8(0).pad(2).u32(0x010020AC).bytes()
            c.awaitSaid(w.size)
            assertArrayEquals(w, c.afterHandshake())
        }
    }

    @Test(timeout = 10000)
    fun `input while offline is dropped, never thrown, and never kept for later`() {
        val c = FakeRfbConn(); hello(c)
        val s = session(c)
        s.pointer(1, 1, 1); s.key(1, true); s.press(1); s.type("x")
        running(s) {
            s.online()
            kotlinx.coroutines.delay(60)
            assertEquals(0, c.afterHandshake().size)
        }
    }

    @Test(timeout = 10000)
    fun `a write that fails drops the line and it comes back`() {
        val a = FakeRfbConn(failWritesAfter = 0); val b = FakeRfbConn(); hello(a); hello(b, 2, 2)
        val s = session(a, b)
        running(s) {
            s.online()
            s.pointer(1, 1, 1)
            assertEquals(ScreenState.Online(2, 2, "pc"), s.state.first { it == ScreenState.Online(2, 2, "pc") })
        }
        assertTrue(a.closed)
    }

    @Test
    fun `the default session dials the real port and the dialer is a plain socket`() {
        ScreenSession() // defaults build
        val free = ServerSocket(0).use { it.localPort }
        try { SocketScreenDialer(port = free, timeoutMs = 300).dial(); throw AssertionError("should refuse") } catch (_: IOException) { }
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val peer = Thread { server.accept().use { s -> s.getOutputStream().write(7); s.getOutputStream().flush(); s.getInputStream().read() } }
            peer.start()
            val conn = SocketScreenDialer(port = server.localPort).dial()
            assertEquals(7, conn.input.read())
            conn.output.write(1); conn.output.flush()
            conn.close()
            peer.join(2000)
        }
    }

    @Test(timeout = 10000)
    fun `a session over a real socket reaches Online`() {
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val peer = Thread {
                server.accept().use { s ->
                    s.getOutputStream().write(Wire.hello38(3, 3, "real")); s.getOutputStream().flush()
                    while (s.getInputStream().read() >= 0) Unit
                }
            }
            peer.start()
            val s = ScreenSession(SocketScreenDialer(port = server.localPort), io, Backoff(unitMs = 2))
            running(s) { assertEquals(ScreenState.Online(3, 3, "real"), s.online()) }
            peer.join(3000)
        }
    }

    @Test(timeout = 10000)
    fun `over the network it asks for ZRLE first and for at most ten pictures a second`() {
        val c = FakeRfbConn(route = Route.WIFI)
        val s = session(c)
        s.visible = true
        running(s) {
            hello(c)
            assertEquals(ScreenState.Online(4, 2, "pc", Route.WIFI), s.online())
            c.awaitSaid(4 + 10)
            val t0 = System.nanoTime()
            c.server.feed(pixelsUpdate())
            c.awaitSaid(4 + 20)
            assertTrue((System.nanoTime() - t0) / 1_000_000 >= 90)
        }
        assertEquals(4, java.nio.ByteBuffer.wrap(c.said(), 36, 2).short.toInt())
        assertEquals(16, java.nio.ByteBuffer.wrap(c.said(), 38, 4).int)
    }

    @Test(timeout = 10000)
    fun `the cable over the default port stays USB`() {
        val c = FakeRfbConn()
        val s = session(c)
        running(s) { hello(c); assertEquals(Route.USB, s.online().route) }
        assertEquals(3, java.nio.ByteBuffer.wrap(c.said(), 36, 2).short.toInt())
    }

    @Test(timeout = 10000)
    fun `cancelling frees the reader even when the writer never got a thread`() {
        // One thread: the reader takes it and blocks, so the writer and the pacer are never run. Cancelling must still
        // close the line from the cancelling side, or the session never ends (the hang this guards against).
        val c = FakeRfbConn(); hello(c)
        val s = session(c, on = pool(1))
        running(s) { s.online() }
        assertTrue("cancelling closes the line", c.closed)
        assertEquals(ScreenState.Offline, s.state.value)
    }

    @Test(timeout = 10000)
    fun `a long wait between tries ends at once when the network changes`() {
        val net = FakeNetwork(NetSnapshot(cell = true))
        val c = FakeRfbConn(); hello(c)
        var up = false
        val s = ScreenSession({ dials.incrementAndGet(); if (up) c else throw IOException("nobody") }, io = io, backoff = Backoff(unitMs = 600_000), net = net)
        running(s) {
            while (dials.get() == 0) kotlinx.coroutines.delay(2)
            up = true
            net.change(NetSnapshot(wifi = true))
            s.online()
        }
    }
}

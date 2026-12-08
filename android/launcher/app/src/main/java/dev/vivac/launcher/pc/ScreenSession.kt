package dev.vivac.launcher.pc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

sealed interface ScreenState {
    /** No screen: nobody is serving it, or the line dropped. */
    object Offline : ScreenState

    /** [route] says how the picture comes: the cable (full rate, raw pixels) or the network (ZRLE, at most 10/s). */
    data class Online(val width: Int, val height: Int, val name: String, val route: Route = Route.USB) : ScreenState
}

/** One open line to the screen server. Closing it unblocks a read in progress. */
interface RfbConn : Closeable {
    val input: InputStream
    val output: OutputStream
    /** How this line reaches the computer. */
    val route: Route get() = Route.USB
    /** Bounds each read to [ms] (0: forever); lines that cannot time out ignore it. */
    fun readTimeout(ms: Int) {}
}

fun interface ScreenDialer {
    /** A line to the screen server; throws [IOException] when nobody answers. */
    fun dial(): RfbConn
}

/** Plain TCP to the screen server (wayvnc listens on the computer's 127.0.0.1:5900, which adb reverse brings here). */
class SocketScreenDialer(
    private val host: String = "127.0.0.1",
    private val port: Int = 5900,
    private val timeoutMs: Int = 1500,
) : ScreenDialer {
    override fun dial(): RfbConn {
        val s = Socket()
        try {
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.tcpNoDelay = true
        } catch (e: IOException) {
            s.close()
            throw e
        }
        return object : RfbConn {
            override val input: InputStream = s.getInputStream()
            override val output: OutputStream = s.getOutputStream()
            override fun close() = s.close()
            override fun readTimeout(ms: Int) { s.soTimeout = ms }
        }
    }
}

/**
 * Finds the screen the way [PcLink] finds the computer: the cable first ([usb], wayvnc straight through adb reverse),
 * then the paired computer's home address and its Tailscale one on [port], where vivac-pc-pad asks for the pairing key
 * (`VIVAC-SCREEN 1 <token>`) and, on `OK`, relays the line to wayvnc. Anything else (`NOSCREEN`, `NO`, silence) is
 * a failed route; with none left [dial] throws.
 */
class PairedScreenDialer(
    private val store: PairingStore,
    private val usb: ScreenDialer = SocketScreenDialer(),
    private val port: Int = PORT,
    private val net: (host: String, port: Int) -> RfbConn = { h, p -> SocketScreenDialer(h, p).dial() },
    /** How long the server may take to answer the key; a peer that accepts and stays silent must not hang the dial. */
    private val handshakeMs: Int = HANDSHAKE_MS,
    /** Where the phone is: the cable is tried only with USB data connected, the network only where [LinkPolicy] allows. */
    private val watch: NetworkWatch = FixedNetwork(NetSnapshot(usb = true, wifi = true)),
    /** Whether the user allows Tailscale over mobile data. */
    private val tsOnCell: () -> Boolean = { false },
) : ScreenDialer {
    override fun dial(): RfbConn {
        val where = watch.current()
        if (where.usb) try { return usb.dial() } catch (_: IOException) { }
        val p = store.load() ?: throw IOException("not paired")
        for (host in LinkPolicy.targets(where.copy(usb = false), p, tsOnCell()).map { it.host }) {
            val conn = try { net(host, port) } catch (_: IOException) { continue }
            val answer = try {
                conn.readTimeout(handshakeMs)
                conn.output.write("VIVAC-SCREEN 1 ${p.token}\n".toByteArray(Charsets.UTF_8))
                conn.output.flush()
                line(conn.input)
            } catch (_: IOException) { null }
            if (answer == "OK") {
                // From here on the line is a VNC stream that may rightly stay quiet for long.
                conn.readTimeout(0)
                return object : RfbConn by conn { override val route = Route.WIFI }
            }
            conn.close()
        }
        throw IOException("no screen on the network")
    }

    /** One short line, read byte by byte so the RFB bytes after it stay in the stream; null on hang-up or garbage. */
    private fun line(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < MAX_LINE) {
            val b = input.read()
            if (b < 0) return null
            if (b == '\n'.code) return sb.toString()
            sb.append(b.toChar())
        }
        return null
    }

    companion object {
        const val PORT = 8224
        const val HANDSHAKE_MS = 3000
        private const val MAX_LINE = 64
    }
}

/**
 * The phone's view of the computer's screen: keeps a line to the VNC server, redials when it drops, and holds the
 * current [frame]. Updates are only asked for while [visible]; input is sent from one writer so the UI thread never
 * blocks on the network. [io] needs at least two threads (one blocks reading, one writes).
 */
class ScreenSession(
    private val dialer: ScreenDialer = SocketScreenDialer(),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    /** How long to wait between tries at the line: 1 s at first, up to 60 s, and a network change ends the wait. */
    private val backoff: Backoff = Backoff(),
    /** Where the phone is, to end a wait when it changes; none, and the wait runs its course. */
    private val net: NetworkWatch? = null,
    /** Least time between two update requests over the network (≤ 10 a second); the cable asks at full rate. */
    private val netGapMs: Long = 100,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val live = MutableStateFlow<ScreenState>(ScreenState.Offline)
    val state: StateFlow<ScreenState> = live.asStateFlow()

    private val ticks = MutableStateFlow(0L)

    /** Ends the wait between tries: the network changed. */
    private val netWake = Channel<Unit>(Channel.CONFLATED)

    /** Goes up every time the picture changes or a new line opens; collect it to know when to redraw. */
    val frames: StateFlow<Long> = ticks.asStateFlow()

    @Volatile private var client: RfbClient? = null

    /**
     * The current line's framebuffer, or null while offline. Read it under `synchronized(frame)` or with
     * [RfbFrame.copyInto]; a new line brings a new object, so fetch it again on each redraw.
     */
    val frame: RfbFrame? get() = client?.frame

    private val outbox = Channel<(RfbClient) -> Unit>(Channel.UNLIMITED)
    private val outstanding = AtomicBoolean(false)
    /** A wish to ask for the next update; the pacer of the current line turns it into a request when allowed. */
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var lastRequest = 0L
    @Volatile private var wantFull = true

    /** Whether the picture is on screen. Updates are requested only while it is; the line stays up either way. */
    @Volatile var visible: Boolean = false
        set(value) {
            val was = field
            field = value
            if (value == was) return
            if (value) wake.trySend(Unit) else wantFull = true
        }

    fun pointer(mask: Int, x: Int, y: Int) = send { it.pointer(mask, x, y) }

    fun key(keysym: Int, down: Boolean) = send { it.key(keysym, down) }

    fun press(keysym: Int) = send { it.key(keysym, true); it.key(keysym, false) }

    fun type(text: String) = send { c ->
        text.codePoints().forEach { cp -> Keysyms.of(cp).let { c.key(it, true); c.key(it, false) } }
    }

    /** Dropped while offline, never kept for later. */
    private fun send(job: (RfbClient) -> Unit) {
        if (live.value is ScreenState.Online) outbox.trySend(job)
    }

    private fun requestIfWanted(c: RfbClient) {
        if (visible && outstanding.compareAndSet(false, true)) {
            val full = wantFull
            wantFull = false
            lastRequest = clock()
            c.requestUpdate(incremental = !full)
        }
    }

    /** Keeps the line up until cancelled; cancelling closes it and leaves the state Offline. */
    suspend fun run() = withContext(io) {
        backoff.reset()
        try {
            coroutineScope {
                net?.let { w ->
                    launch {
                        var seen = w.current()
                        w.changes.collect { now -> if (now != seen) { seen = now; backoff.reset(); netWake.trySend(Unit) } }
                    }
                }
                while (isActive) {
                    val conn = try { dialer.dial() } catch (_: IOException) { null }
                    if (conn != null) { serve(conn); backoff.reset() }
                    live.value = ScreenState.Offline
                    client = null
                    withTimeoutOrNull(backoff.next()) { netWake.receive() }
                }
            }
        } finally {
            live.value = ScreenState.Offline
            client = null
        }
    }

    private suspend fun serve(conn: RfbConn) = coroutineScope {
        val route = conn.route
        val gap = if (route == Route.WIFI) netGapMs else 0L
        val c = RfbClient(conn.input, conn.output, zrle = route == Route.WIFI)
        // The reader below blocks in the line and never sees cancellation; closing the line is what frees it. Do it
        // from the cancelling thread itself: relying on another coroutine's `finally` hangs forever when that
        // coroutine was cancelled before it ever got a thread (its body, finally included, then never runs).
        val closer = launch(start = CoroutineStart.UNDISPATCHED) {
            suspendCancellableCoroutine<Unit> { it.invokeOnCancellation { conn.close() } }
        }
        val ready = CompletableDeferred<Unit>()
        val pacer = launch {
            ready.await()
            for (u in wake) {
                val wait = lastRequest + gap - clock()
                if (wait > 0) delay(wait)
                outbox.trySend(::requestIfWanted)
            }
        }
        val writer = launch {
            try {
                ready.await() // nothing is written before the handshake is done
                for (job in outbox) {
                    try { job(c) } catch (_: IOException) { conn.close() }
                }
            } finally {
                conn.close() // also what unblocks the reader when we are cancelled
            }
        }
        try {
            val server = c.handshake()
            while (outbox.tryReceive().isSuccess) Unit // nothing from an earlier line
            outstanding.set(false)
            wantFull = true
            client = c
            lastRequest = 0L
            ticks.value++ // before Online, so whoever sees Online also sees the new line counted
            live.value = ScreenState.Online(server.width, server.height, server.name, route)
            wake.trySend(Unit)
            ready.complete(Unit)
            while (true) {
                val changed = c.readMessage()
                if (c.lastType == UPDATE) { outstanding.set(false); wake.trySend(Unit) }
                if (changed) follow(c, server, route)
            }
        } catch (_: IOException) {
        } finally {
            writer.cancel()
            pacer.cancel()
            closer.cancel()
            conn.close()
        }
    }

    private fun follow(c: RfbClient, server: RfbServer, route: Route) {
        val now = ScreenState.Online(c.frame.width, c.frame.height, server.name, route)
        if (live.value != now) live.value = now
        ticks.value++
    }

    private companion object { const val UPDATE = 0 }
}

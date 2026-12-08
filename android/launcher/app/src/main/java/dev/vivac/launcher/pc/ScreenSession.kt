package dev.vivac.launcher.pc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    data class Online(val width: Int, val height: Int, val name: String) : ScreenState
}

/** One open line to the screen server. Closing it unblocks a read in progress. */
interface RfbConn : Closeable {
    val input: InputStream
    val output: OutputStream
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
        }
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
    private val retryMs: Long = 3000,
) {
    private val live = MutableStateFlow<ScreenState>(ScreenState.Offline)
    val state: StateFlow<ScreenState> = live.asStateFlow()

    private val ticks = MutableStateFlow(0L)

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
    @Volatile private var wantFull = true

    /** Whether the picture is on screen. Updates are requested only while it is; the line stays up either way. */
    @Volatile var visible: Boolean = false
        set(value) {
            val was = field
            field = value
            if (value == was) return
            if (value) outbox.trySend(::requestIfWanted) else wantFull = true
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
            c.requestUpdate(incremental = !full)
        }
    }

    /** Keeps the line up until cancelled; cancelling closes it and leaves the state Offline. */
    suspend fun run() = withContext(io) {
        try {
            while (isActive) {
                val conn = try { dialer.dial() } catch (_: IOException) { null }
                if (conn != null) serve(conn)
                live.value = ScreenState.Offline
                client = null
                delay(retryMs)
            }
        } finally {
            live.value = ScreenState.Offline
            client = null
        }
    }

    private suspend fun serve(conn: RfbConn) = coroutineScope {
        val c = RfbClient(conn.input, conn.output)
        val ready = CompletableDeferred<Unit>()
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
            live.value = ScreenState.Online(server.width, server.height, server.name)
            ticks.value++
            outbox.trySend(::requestIfWanted)
            ready.complete(Unit)
            while (true) {
                val changed = c.readMessage()
                if (c.lastType == UPDATE) { outstanding.set(false); outbox.trySend(::requestIfWanted) }
                if (changed) follow(c, server)
            }
        } catch (_: IOException) {
        } finally {
            writer.cancel()
            conn.close()
        }
    }

    private fun follow(c: RfbClient, server: RfbServer) {
        val now = ScreenState.Online(c.frame.width, c.frame.height, server.name)
        if (live.value != now) live.value = now
        ticks.value++
    }

    private companion object { const val UPDATE = 0 }
}

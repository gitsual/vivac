package dev.vivac.launcher.pc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** One open line to the computer. Blocking; a broken line throws [IOException]. */
interface Conn {
    fun writeLine(line: String)
    /** Raw bytes, straight after whatever was written before. */
    fun writeBytes(bytes: ByteArray)
    /** The next line, or null when none came in time; throws [IOException] once the computer hung up. */
    fun readLine(): String?
    /** Exactly [n] raw bytes, straight after the last line read; throws [IOException] if the line breaks or stalls first. */
    fun readBytes(n: Int): ByteArray
    fun close()
}

fun interface Dialer {
    /** A line to [host]:[port], or null when nobody answers within [timeoutMs]. */
    fun dial(host: String, port: Int, timeoutMs: Int): Conn?
}

/**
 * The phone's link to the computer: it finds it over the cable first (adb reverse brings the computer's port to the
 * phone's own 127.0.0.1), then over the network, keeps the line alive with pings, and carries the pad's orders.
 * [state] says whether, and how, the computer is there.
 */
class PcLink(
    private val store: PairingStore,
    private val dialer: Dialer,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val probeMs: Long = 3000,
    private val keepAliveMs: Long = 2000,
    private val dialMs: Int = 800,
    /** How long an update may take, from asking to the last byte. */
    private val updateMs: Long = 60_000,
    /** How long the one-line answer to [Pad.VERSION] may take: short, so a computer that never answers it frees the line soon. */
    private val versionMs: Long = 5_000,
) {
    private val live = MutableStateFlow<PcState>(PcState.Offline)
    val state: StateFlow<PcState> = live.asStateFlow()
    /** Everything written to the computer goes through here and is written by [serve] alone, so nothing interleaves. */
    private val outbox = Channel<Out>(Channel.UNLIMITED)

    /** One order; with a [reply], [read] takes the computer's answer to it off the line (null: out of step). */
    private class Out(
        val line: String,
        val bytes: ByteArray? = null,
        val reply: CompletableDeferred<Fetch>? = null,
        val read: (suspend (Conn) -> Fetch?)? = null,
    )

    /** The update request [serve] is answering now, failed if the line drops under it. */
    @Volatile private var answering: CompletableDeferred<Fetch>? = null

    /** Sends [line] to the computer; dropped while it is not there, never kept for later. */
    fun send(line: String) = post(Out(line))

    /** Turns the computer's screen sharing on or off. */
    fun screen(on: Boolean) = send(Pad.screen(on))

    /** Sends a voice note (a whole WAV file): its line, then exactly its bytes. The computer does not answer. */
    fun voice(wav: ByteArray) = post(Out(Pad.voice(wav.size), wav))

    private fun post(out: Out) {
        if (live.value is PcState.Online) outbox.trySend(out)
    }

    /**
     * Asks the computer for the launcher build it holds ([Pad.UPDATE]), in order with every other order. The APK comes
     * whole in memory (a few MB; simpler than a temp file and nothing else needs it on disk). [Fetch.Failed] when the
     * computer is not there, the line drops, or the answer takes longer than [updateMs].
     */
    suspend fun fetchUpdate(): Fetch {
        if (live.value !is PcState.Online) return Fetch.Failed
        val reply = CompletableDeferred<Fetch>()
        post(Out(Pad.UPDATE, reply = reply, read = ::receiveUpdate))
        return withTimeoutOrNull(updateMs) { reply.await() } ?: Fetch.Failed
    }

    /** Asks only which build the computer holds ([Pad.VERSION]): [Fetch.Version], [Fetch.None] or [Fetch.Failed]. */
    suspend fun fetchVersion(): Fetch {
        if (live.value !is PcState.Online) return Fetch.Failed
        val reply = CompletableDeferred<Fetch>()
        post(Out(Pad.VERSION, reply = reply, read = ::receiveVersion))
        return withTimeoutOrNull(versionMs + updateMs) { reply.await() } ?: Fetch.Failed
    }

    /** Looks for the computer and talks to it until cancelled (while vivac is on screen). */
    suspend fun run() = withContext(io) {
        try {
            while (isActive) {
                val pairing = store.load()
                if (pairing == null) { live.value = PcState.Unpaired; delay(probeMs); continue }
                val found = open(pairing)
                if (found == null) { live.value = PcState.Offline; delay(probeMs); continue }
                val (conn, online) = found
                while (outbox.tryReceive().isSuccess) Unit // nothing from an earlier visit
                live.value = online
                try { serve(conn) } catch (_: IOException) { } finally { conn.close(); live.value = PcState.Offline; failWaiting() }
            }
        } finally {
            live.value = PcState.Offline
            failWaiting()
        }
    }

    /** No answer is coming on a dropped line: whoever waits for an update hears so now, not at the timeout. */
    private fun failWaiting() {
        answering?.complete(Fetch.Failed)
        answering = null
        while (true) (outbox.tryReceive().getOrNull() ?: break).reply?.complete(Fetch.Failed)
    }

    private fun open(p: Pairing): Pair<Conn, PcState.Online>? {
        val routes = listOfNotNull(Route.USB to LOOPBACK, p.lan?.let { Route.WIFI to it }, p.wifi?.let { Route.WIFI to it })
        for ((route, host) in routes) {
            val conn = dialer.dial(host, p.port, dialMs) ?: continue
            val name = try { conn.writeLine(Pad.hello(p.token)); Pad.accepted(conn.readLine()) } catch (_: IOException) { null }
            if (name != null) return conn to PcState.Online(route, name)
            conn.close()
        }
        return null
    }

    private suspend fun serve(conn: Conn) {
        while (true) {
            val out = withTimeoutOrNull(keepAliveMs) { outbox.receive() }
            if (out == null) {
                conn.writeLine(Pad.PING)
                if (conn.readLine() != Pad.PONG) return
                continue
            }
            answering = out.reply
            conn.writeLine(out.line)
            out.bytes?.let(conn::writeBytes)
            val reply = out.reply ?: continue
            reply.complete(out.read?.invoke(conn) ?: return) // no sense or no answer: out of step, so the line goes
            answering = null
        }
    }

    /** Reads the answer to [Pad.UPDATE]: its header line, then exactly the bytes it announces. Null when out of step. */
    private suspend fun receiveUpdate(conn: Conn): Fetch? {
        val deadline = System.nanoTime() + updateMs * 1_000_000
        while (System.nanoTime() < deadline) {
            currentCoroutineContext().ensureActive()
            return when (val offer = Pad.offer(conn.readLine())) {
                null -> continue
                Offer.None -> Fetch.None
                is Offer.Apk -> Fetch.Apk(offer.versionCode, conn.readBytes(offer.size))
                Offer.Bad -> null
            }
        }
        return null
    }

    /** Reads the answer to [Pad.VERSION]: one line. Null when none comes in time; a nonsense answer is [Fetch.Failed]. */
    private suspend fun receiveVersion(conn: Conn): Fetch? {
        val deadline = System.nanoTime() + versionMs * 1_000_000
        while (System.nanoTime() < deadline) {
            currentCoroutineContext().ensureActive()
            return Pad.version(conn.readLine()) ?: continue
        }
        return null
    }

    private companion object { const val LOOPBACK = "127.0.0.1" }
}

/**
 * Plain TCP, UTF-8 lines and raw bytes from one buffered stream, so a line read never swallows the bytes after it.
 * [fileMs]: how long raw bytes may stall before the line counts as broken.
 */
class SocketDialer(private val readMs: Int = 2000, private val fileMs: Long = 60_000) : Dialer {
    override fun dial(host: String, port: Int, timeoutMs: Int): Conn? = try {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), timeoutMs)
        s.soTimeout = readMs
        s.tcpNoDelay = true
        SocketConn(s, fileMs)
    } catch (_: IOException) {
        null
    }

    private class SocketConn(private val s: Socket, private val fileMs: Long) : Conn {
        private val input = s.getInputStream().buffered()
        private val out = s.getOutputStream()
        /** A line begun before a read timed out; it goes on at the next read. */
        private val partial = ByteArrayOutputStream()

        override fun writeLine(line: String) { out.write("$line\n".toByteArray(Charsets.UTF_8)); out.flush() }
        override fun writeBytes(bytes: ByteArray) { out.write(bytes); out.flush() }

        override fun readLine(): String? {
            while (true) {
                val b = try { input.read() } catch (_: SocketTimeoutException) { return null }
                when (b) {
                    -1 -> throw EOFException("hung up")
                    '\n'.code -> return partial.toString("UTF-8").removeSuffix("\r").also { partial.reset() }
                    else -> partial.write(b)
                }
            }
        }

        override fun readBytes(n: Int): ByteArray {
            val bytes = ByteArray(n)
            var got = 0
            var moved = System.nanoTime()
            while (got < n) {
                val r = try {
                    input.read(bytes, got, n - got)
                } catch (e: SocketTimeoutException) {
                    if (System.nanoTime() - moved > fileMs * 1_000_000) throw e
                    continue
                }
                if (r < 0) throw EOFException("hung up mid-file")
                got += r
                moved = System.nanoTime()
            }
            return bytes
        }

        override fun close() = s.close()
    }
}

package dev.vivac.launcher.pc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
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

/** The phone may not use the network at all: Android refused the socket (the Network permission is revoked). */
class DialDeniedException(message: String) : IOException(message)

/**
 * The phone's link to the computer: it finds it over the cable first (adb reverse brings the computer's port to the
 * phone's own 127.0.0.1), then over the network, keeps the line alive with pings, and carries the pad's orders.
 * [state] says whether, and how, the computer is there. Where it looks is [LinkPolicy]'s call from the [net] it is on,
 * and with nowhere allowed it does nothing at all until the network changes; between tries it waits as [backoff] says.
 */
class PcLink(
    private val store: PairingStore,
    private val dialer: Dialer,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val backoff: Backoff = Backoff(),
    private val keepAliveMs: Long = 2000,
    private val dialMs: Int = 800,
    /** How long an update may take, from asking to the last byte. */
    private val updateMs: Long = 60_000,
    /** How long the one-line answer to [Pad.VERSION] may take: short, so a computer that never answers it frees the line soon. */
    private val versionMs: Long = 5_000,
    private val net: NetworkWatch = FixedNetwork(NetSnapshot(usb = true, wifi = true)),
    /** Whether the user allows Tailscale over mobile data. */
    private val tsOnCell: () -> Boolean = { false },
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

    /** Ends whatever wait the loop is in: the network changed, or the policy did. */
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var seen = NetSnapshot()
    @Volatile private var denied = false
    /** The switch was turned off, so the line says goodbye as it closes; a stop for any other reason stays silent. */
    @Volatile private var goodbye = false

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

    /** The user switched the link off: the line, if there is one, says `L off` as it closes. Call before cancelling [run]. */
    fun farewell() { goodbye = true }

    /** The policy changed (the Tailscale-over-mobile-data opt-in): look again now rather than at the end of the wait. */
    fun nudge() { backoff.reset(); wake.trySend(Unit) }

    /**
     * [fetchUpdate] for when the switch is off: with no line up, dials once, where [LinkPolicy] allows, asks for the build
     * and closes. It never says `L on`, so the computer keeps believing the link is off.
     */
    suspend fun fetchUpdateOnce(): Fetch {
        if (live.value is PcState.Online) return fetchUpdate()
        val pairing = store.load() ?: return Fetch.Failed
        return withContext(io) {
            for (target in LinkPolicy.targets(net.current(), pairing, tsOnCell())) {
                val conn = dial(target, pairing) ?: continue
                try {
                    if (handshake(conn, pairing.token) == null) continue
                    conn.writeLine(Pad.UPDATE)
                    return@withContext receiveUpdate(conn) ?: Fetch.Failed
                } catch (_: IOException) {
                    return@withContext Fetch.Failed
                } finally {
                    conn.close()
                }
            }
            Fetch.Failed
        }
    }

    /** Looks for the computer and talks to it until cancelled (while vivac is on screen). */
    suspend fun run() = withContext(io) {
        goodbye = false
        backoff.reset()
        seen = net.current()
        try {
            coroutineScope {
                val watcher = launch {
                    net.changes.collect { now -> if (now != seen) { seen = now; backoff.reset(); wake.trySend(Unit) } }
                }
                while (isActive) {
                    val pairing = store.load()
                    if (pairing == null) { live.value = PcState.Unpaired; pause(); continue }
                    val targets = LinkPolicy.targets(seen, pairing, tsOnCell())
                    // Nowhere allowed: no socket and no timer; only a new network, or a new policy, is worth waking for.
                    if (targets.isEmpty()) { live.value = PcState.Offline; wake.receive(); continue }
                    val found = open(pairing, targets)
                    if (found == null) { live.value = if (denied) PcState.Denied else PcState.Offline; pause(); continue }
                    val (conn, online) = found
                    while (outbox.tryReceive().isSuccess) Unit // nothing from an earlier visit
                    backoff.reset()
                    live.value = online
                    try {
                        serve(conn)
                    } catch (_: IOException) {
                    } finally {
                        if (goodbye) say(conn, Pad.link(false))
                        conn.close(); live.value = PcState.Offline; failWaiting()
                    }
                }
                watcher.cancel()
            }
        } finally {
            live.value = PcState.Offline
            failWaiting()
        }
    }

    /** Waits as long as [backoff] says, or less if something changes. */
    private suspend fun pause() { withTimeoutOrNull(backoff.next()) { wake.receive() } }

    /** Best effort, and not for long: the line is going down either way. */
    private suspend fun say(conn: Conn, line: String) = withContext(NonCancellable) {
        withTimeoutOrNull(BYE_MS) { try { conn.writeLine(line) } catch (_: IOException) { } }
        goodbye = false
    }

    /** No answer is coming on a dropped line: whoever waits for an update hears so now, not at the timeout. */
    private fun failWaiting() {
        answering?.complete(Fetch.Failed)
        answering = null
        while (true) (outbox.tryReceive().getOrNull() ?: break).reply?.complete(Fetch.Failed)
    }

    /** A line to [target], or null when nobody is there; a refusal by Android itself is remembered in [denied]. */
    private fun dial(target: Target, p: Pairing): Conn? = try {
        dialer.dial(target.host, p.port, dialMs)
    } catch (_: DialDeniedException) {
        denied = true
        null
    }

    private fun handshake(conn: Conn, token: String): String? =
        try { conn.writeLine(Pad.hello(token)); Pad.accepted(conn.readLine()) } catch (_: IOException) { null }

    private fun open(p: Pairing, targets: List<Target>): Pair<Conn, PcState.Online>? {
        denied = false
        for (target in targets) {
            val conn = dial(target, p) ?: continue
            val name = handshake(conn, p.token)
            // The computer hears it is on before anything else; a line that breaks here is no way in either.
            val told = name != null && try { conn.writeLine(Pad.link(true)); true } catch (_: IOException) { false }
            if (told) return conn to PcState.Online(target.route, name!!)
            conn.close()
        }
        return null
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun serve(conn: Conn) {
        while (true) {
            // select, not a timeout around receive: that can lose an order that arrives just as the timeout fires.
            val out = select<Out?> { outbox.onReceive { it }; onTimeout(keepAliveMs) { null } }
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

    private companion object { const val BYE_MS = 500L }
}

/**
 * Plain TCP, UTF-8 lines and raw bytes from one buffered stream, so a line read never swallows the bytes after it.
 * [fileMs]: how long raw bytes may stall before the line counts as broken.
 */
class SocketDialer(private val readMs: Int = 2000, private val fileMs: Long = 60_000) : Dialer {
    override fun dial(host: String, port: Int, timeoutMs: Int): Conn? {
        val s = Socket()
        return try {
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = readMs
            s.tcpNoDelay = true
            SocketConn(s, fileMs)
        } catch (e: Exception) {
            s.close()
            if (denied(e)) throw DialDeniedException(e.message ?: "denied")
            if (e is IOException) null else throw e
        }
    }

    companion object {
        /** Android's answer to a socket the app may not open: EACCES (GrapheneOS with the Network permission revoked) or a security error. */
        fun denied(e: Exception) = e is SecurityException || (e is IOException && e.message.orEmpty().let { "EACCES" in it || "Permission denied" in it })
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

package dev.vivac.launcher.pc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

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
    /** How often the cable's line is pinged when nothing else is sent; any line coming in counts as a sign of life. */
    private val keepAliveMs: Long = 2000,
    /** The same over the network, where every ping costs data. */
    private val netKeepAliveMs: Long = 15_000,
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

    /** What the phone is connected to, now and each time it changes (the puesto shows it). */
    val network: kotlinx.coroutines.flow.Flow<NetSnapshot> get() = net.changes

    /** What the computer gave the phone when it was paired; null, never paired. */
    fun pairing(): Pairing? = store.load()
    private val connections = MutableStateFlow(0)
    /**
     * Counts every successful open. [state] is conflated: a quick reconnect can look like "online the whole time", yet
     * the computer forgot everything told on the old line, so whoever subscribes keys on this too.
     */
    val epoch: StateFlow<Int> = connections.asStateFlow()

    /** Whether a whole APK may be downloaded now: the line is on the cable, or the phone is on Wi-Fi/Ethernet. */
    fun unmetered(): Boolean = (live.value as? PcState.Online)?.let { it.route == Route.USB || net.current().wifi } ?: false
    /** Everything written to the computer goes through here and is written by the writer alone, so nothing interleaves. */
    private val outbox = Channel<Out>(Channel.UNLIMITED)

    private class Out(val line: String, val bytes: ByteArray? = null, val lost: (() -> Unit)? = null)

    /**
     * What each pong still to come says: the computer answers a ping only after reading everything before it, so a line
     * followed by a ping is known to be read when that pong arrives. Pings that vouch for nothing hold null.
     */
    private val vouched = java.util.concurrent.ConcurrentLinkedQueue<Vouch>()

    private class Vouch(val lost: (() -> Unit)?)

    /** Ends whatever wait the loop is in: the network changed, or the policy did. */
    private val wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var seen = NetSnapshot()
    @Volatile private var denied = false
    /** The switch was turned off, so the line says goodbye as it closes; a stop for any other reason stays silent. */
    @Volatile private var goodbye = false
    /** Set when an answer was given up on: a late one would arrive out of step, so the line goes. */
    @Volatile private var dropLine = false

    /** The requests waiting for their answer; the reader completes them, a dropped line fails them. */
    private val pendingUpdate = AtomicReference<CompletableDeferred<Fetch>?>(null)
    private val pendingVersion = AtomicReference<CompletableDeferred<Fetch>?>(null)
    private val pendingImages = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()

    private val news = MutableSharedFlow<String>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** What the computer sends about its workspaces, unasked: `snap {json}`, `ws {json}` or `meta {json}`. */
    val nativeLines: SharedFlow<String> = news.asSharedFlow()

    /** Sends [line] to the computer; dropped while it is not there, never kept for later. False when dropped. */
    fun send(line: String): Boolean = post(Out(line))

    /**
     * [send] for a line that must not vanish: [lost] runs, on any thread, if the link drops before the computer is
     * known to have read it. Not run when this returns false.
     */
    fun send(line: String, lost: () -> Unit): Boolean = post(Out(line, lost = lost))

    /** Turns the computer's screen sharing on or off. */
    fun screen(on: Boolean) { send(Pad.screen(on)) }

    /** Sends a voice note (a whole WAV file): its line, then exactly its bytes. The computer does not answer. */
    fun voice(wav: ByteArray) { post(Out(Pad.voice(wav.size), wav)) }

    /** Sends a voice note to one window (`s v W N` then the bytes); nothing for a bad key or size. Only for a computer that sent `caps.send`. */
    fun voiceTo(w: String, wav: ByteArray) {
        val line = Pad.voiceTo(w, wav.size) ?: return
        post(Out(line, wav))
    }

    private fun post(out: Out): Boolean = live.value is PcState.Online && outbox.trySend(out).isSuccess

    /**
     * Asks the computer for the launcher build it holds ([Pad.UPDATE]). The APK comes whole in memory (a few MB;
     * simpler than a temp file and nothing else needs it on disk). [Fetch.Failed] when the computer is not there, the
     * line drops, or the answer takes longer than [updateMs]; a late answer would be out of step, so the line goes.
     */
    suspend fun fetchUpdate(): Fetch = ask(pendingUpdate, Pad.UPDATE, updateMs, Fetch.Failed) ?: Fetch.Failed

    /** Asks only which build the computer holds ([Pad.VERSION]): [Fetch.Version], [Fetch.None] or [Fetch.Failed]. */
    suspend fun fetchVersion(): Fetch = ask(pendingVersion, Pad.VERSION, versionMs, Fetch.Failed) ?: Fetch.Failed

    /** A JPEG of one window ([Pad.imageRequest]), or null when the computer has none, is not there, or does not answer. */
    suspend fun fetchImage(addr: String): ByteArray? {
        if (live.value !is PcState.Online) return null
        val reply = CompletableDeferred<ByteArray?>()
        if (pendingImages.putIfAbsent(addr, reply) != null) return null
        try {
            post(Out(Pad.imageRequest(addr)))
            if (live.value !is PcState.Online) return null
            return withTimeoutOrNull(updateMs) { reply.await() } ?: run { dropLine = !reply.isCompleted; null }
        } finally {
            pendingImages.remove(addr, reply)
        }
    }

    private suspend fun ask(slot: AtomicReference<CompletableDeferred<Fetch>?>, line: String, ms: Long, none: Fetch): Fetch? {
        if (live.value !is PcState.Online) return none
        val reply = CompletableDeferred<Fetch>()
        if (!slot.compareAndSet(null, reply)) return none
        try {
            post(Out(line))
            if (live.value !is PcState.Online) return none
            return withTimeoutOrNull(ms) { reply.await() } ?: run { dropLine = true; none }
        } finally {
            slot.compareAndSet(reply, null)
        }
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
                    // Cancelled mid-download, the socket is closed at once: a blocked read would not notice otherwise.
                    return@withContext coroutineScope {
                        val guard = launch { try { awaitCancellation() } finally { conn.close() } }
                        try {
                            if (handshake(conn, pairing.token) == null) return@coroutineScope null
                            conn.writeLine(Pad.UPDATE)
                            receiveUpdate(conn) ?: Fetch.Failed
                        } finally {
                            guard.cancel()
                        }
                    } ?: continue
                } catch (_: IOException) {
                    return@withContext Fetch.Failed
                } finally {
                    conn.close()
                }
            }
            Fetch.Failed
        }
    }

    /**
     * Sends one file for an agent ([Pad.upload]) on a short line of its own, so the main one keeps its pings and a
     * big file never holds an order back. [size] bytes are read from [open] and written in pieces, [progress] hearing
     * the percentage after each. It never says `L on`. [Upload.Failed] when the computer is not there, the line or the
     * file breaks, or no answer comes within [updateMs]; a kind or size the computer would refuse is not sent at all.
     */
    suspend fun upload(ext: String, size: Long, open: () -> java.io.InputStream, progress: (Int) -> Unit = {}): Upload {
        if (ext !in Pad.MEDIA_EXT) return Upload.No("type")
        val header = Pad.upload(ext, size) ?: return Upload.No("size")
        val pairing = store.load() ?: return Upload.Failed
        return withContext(io) {
            for (target in LinkPolicy.targets(net.current(), pairing, tsOnCell())) {
                val conn = dial(target, pairing) ?: continue
                try {
                    // Cancelled mid-file, the socket is closed at once: a blocked write would not notice otherwise.
                    return@withContext coroutineScope {
                        val guard = launch { try { awaitCancellation() } finally { conn.close() } }
                        try {
                            if (handshake(conn, pairing.token) == null) return@coroutineScope null
                            conn.writeLine(header)
                            open().use { input ->
                                val piece = ByteArray(UPLOAD_PIECE)
                                var sent = 0L
                                while (sent < size) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(piece, 0, minOf(piece.size.toLong(), size - sent).toInt())
                                    if (n <= 0) throw IOException("the file ended before its size")
                                    conn.writeBytes(piece.copyOf(n))
                                    sent += n
                                    progress((sent * 100 / size).toInt())
                                }
                            }
                            uploadAnswer(conn)
                        } finally {
                            guard.cancel()
                        }
                    } ?: continue
                } catch (_: IOException) {
                    return@withContext Upload.Failed
                } finally {
                    conn.close()
                }
            }
            Upload.Failed
        }
    }

    /** The computer's one answer to an upload; lines that are not it are skipped. */
    private suspend fun uploadAnswer(conn: Conn): Upload {
        val deadline = System.nanoTime() + updateMs * 1_000_000
        while (System.nanoTime() < deadline) {
            currentCoroutineContext().ensureActive()
            Pad.uploaded(conn.readLine())?.let { return it }
        }
        return Upload.Failed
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
                    loseUnread() // nothing from an earlier visit
                    backoff.reset()
                    connections.value += 1
                    live.value = online
                    try {
                        serve(conn, if (online.route == Route.USB) keepAliveMs else netKeepAliveMs)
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

    /** No answer is coming on a dropped line: whoever waits for one hears so now, not at the timeout. */
    private fun failWaiting() {
        pendingUpdate.getAndSet(null)?.complete(Fetch.Failed)
        pendingVersion.getAndSet(null)?.complete(Fetch.Failed)
        for (addr in pendingImages.keys.toList()) pendingImages.remove(addr)?.complete(null)
        loseUnread()
    }

    /** Empties what was not written, or not known to be read, telling whoever asked to know, oldest first. */
    private fun loseUnread() {
        while (true) (vouched.poll() ?: break).lost?.invoke()
        while (true) (outbox.tryReceive().getOrNull() ?: break).lost?.invoke()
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

    /**
     * One line, two halves: the reader takes in every line the computer sends, whenever it sends it, and the writer
     * puts out the orders and a ping after [keepAliveMs] of its own silence. Anything coming in is a sign of life; a
     * line silent for three keep-alives is dead. Any failure on either half ends the line.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun serve(conn: Conn, keepAliveMs: Long) {
        dropLine = false
        coroutineScope {
            // However the line ends (cancelled, broken, given up on), this cuts it at once: a read blocked in the middle of
            // a file would otherwise run on, deaf to cancellation. The switch's goodbye goes out first.
            launch {
                try { awaitCancellation() } finally {
                    withContext(NonCancellable) { if (goodbye) say(conn, Pad.link(false)); conn.close() }
                }
            }
            launch { read(conn, maxOf(3 * keepAliveMs, MIN_SILENCE_MS)) }
            launch {
                while (true) {
                    // select, not a timeout around receive: that can lose an order that arrives just as the timeout fires.
                    val out = select<Out?> { outbox.onReceive { it }; onTimeout(keepAliveMs) { null } }
                    if (dropLine) throw IOException("an answer was given up on")
                    // Noted before writing: a line that breaks halfway is lost too.
                    if (out == null || out.lost != null) vouched += Vouch(out?.lost)
                    if (out == null) { conn.writeLine(Pad.PING); continue }
                    conn.writeLine(out.line)
                    out.bytes?.let(conn::writeBytes)
                    if (out.lost != null) conn.writeLine(Pad.PING)
                }
            }
        }
    }

    private suspend fun read(conn: Conn, silenceMs: Long) {
        var lastIn = System.nanoTime()
        while (true) {
            currentCoroutineContext().ensureActive()
            if (dropLine) throw IOException("an answer was given up on")
            val line = conn.readLine()
            val now = System.nanoTime()
            if (line == null) {
                if ((now - lastIn) / 1_000_000 > silenceMs) throw IOException("the computer went quiet")
                continue
            }
            lastIn = now
            when (val m = Pad.inbound(line)) {
                Inbound.Pong -> vouched.poll()
                Inbound.Unknown -> Unit
                Inbound.Bad -> throw IOException("a line that makes no sense: $line")
                is Inbound.Version -> pendingVersion.getAndSet(null)?.complete(m.fetch)
                is Inbound.Update -> when (val offer = m.offer) {
                    Offer.None -> pendingUpdate.getAndSet(null)?.complete(Fetch.None)
                    Offer.Bad -> throw IOException("a garbled update header")
                    // Nobody asked: its bytes would be read as lines, so the line goes.
                    is Offer.Apk -> (pendingUpdate.getAndSet(null) ?: throw IOException("an update nobody asked for"))
                        .complete(Fetch.Apk(offer.versionCode, conn.readBytes(offer.size)))
                }
                is Inbound.Image -> {
                    val bytes = m.size?.let { conn.readBytes(it) } // read in any case: the line must stay in step
                    pendingImages.remove(m.addr)?.complete(bytes)
                }
                is Inbound.Native -> news.tryEmit("${m.kind} ${m.json}")
            }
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

    private companion object { const val BYE_MS = 500L
        /** How much of a file goes in one write: small enough to report progress, big enough not to crawl. */
        const val UPLOAD_PIECE = 32 * 1024
        /** The least a line may be silent before it counts as dead: shorter keep-alives (tests) would flap on a busy machine. */
        const val MIN_SILENCE_MS = 300L }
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

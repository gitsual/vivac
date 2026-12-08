package dev.vivac.launcher.pc

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** One open line to the computer. Blocking; a broken line throws [IOException]. */
interface Conn {
    fun writeLine(line: String)
    /** The next line, or null when none came in time or the computer hung up. */
    fun readLine(): String?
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
) {
    private val live = MutableStateFlow<PcState>(PcState.Offline)
    val state: StateFlow<PcState> = live.asStateFlow()
    private val outbox = Channel<String>(Channel.UNLIMITED)

    /** Sends [line] to the computer; dropped while it is not there, never kept for later. */
    fun send(line: String) {
        if (live.value is PcState.Online) outbox.trySend(line)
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
                try { serve(conn) } catch (_: IOException) { } finally { conn.close(); live.value = PcState.Offline }
            }
        } finally {
            live.value = PcState.Offline
        }
    }

    private fun open(p: Pairing): Pair<Conn, PcState.Online>? {
        val routes = listOfNotNull(Route.USB to LOOPBACK, p.wifi?.let { Route.WIFI to it })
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
            val line = withTimeoutOrNull(keepAliveMs) { outbox.receive() }
            if (line != null) { conn.writeLine(line); continue }
            conn.writeLine(Pad.PING)
            if (conn.readLine() != Pad.PONG) return
        }
    }

    private companion object { const val LOOPBACK = "127.0.0.1" }
}

/** Plain TCP, UTF-8 lines. */
class SocketDialer(private val readMs: Int = 2000) : Dialer {
    override fun dial(host: String, port: Int, timeoutMs: Int): Conn? = try {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), timeoutMs)
        s.soTimeout = readMs
        s.tcpNoDelay = true
        SocketConn(s)
    } catch (_: IOException) {
        null
    }

    private class SocketConn(private val s: Socket) : Conn {
        private val reader = s.getInputStream().bufferedReader(Charsets.UTF_8)
        private val writer = s.getOutputStream().bufferedWriter(Charsets.UTF_8)
        override fun writeLine(line: String) { writer.write(line); writer.write("\n"); writer.flush() }
        override fun readLine(): String? = try { reader.readLine() } catch (_: SocketTimeoutException) { null }
        override fun close() = s.close()
    }
}

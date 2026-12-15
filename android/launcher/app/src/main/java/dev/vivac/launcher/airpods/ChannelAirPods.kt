package dev.vivac.launcher.airpods

import java.io.InputStream
import java.io.OutputStream
import kotlin.concurrent.thread

/** The AirPods' channel, open: bytes in, bytes out, and a way to close it. */
interface AirPodsChannel {
    val input: InputStream
    val output: OutputStream
    fun close()
}

/** The channel cannot be opened, for a reason worth saying on screen as it is. */
class AirPodsRefused(val why: String) : Exception(why)

/**
 * The line to the AirPods over a channel that [open] opens (and may take its time, or throw). Reading and writing
 * happen off the main thread, through [spawn]; what happens is handed back through [post]. Nothing is opened
 * until [reach], and after [leave] nothing more arrives.
 */
class ChannelAirPods(
    private val open: () -> AirPodsChannel,
    private val post: (() -> Unit) -> Unit,
    private val spawn: (() -> Unit) -> Unit = { thread(isDaemon = true, name = "vivac-airpods", block = it) },
) : AirPodsLink {
    private val lock = Any()
    // Each reach and each leave starts a new turn; work from an older turn is dropped.
    private var turn = 0
    private var channel: AirPodsChannel? = null

    override fun reach(on: (AirPodsEvent) -> Unit) {
        val mine = synchronized(lock) { ++turn }
        fun tell(event: AirPodsEvent) = post { if (synchronized(lock) { turn == mine }) on(event) }
        spawn {
            var opened: AirPodsChannel? = null
            try {
                opened = open()
                val kept = synchronized(lock) { (turn == mine).also { if (it) channel = opened } }
                if (kept) {
                    opened.output.write(Aacp.hello())
                    opened.output.write(Aacp.tellMe())
                    opened.output.flush()
                    tell(AirPodsEvent.Linked)
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        val read = opened.input.read(buffer)
                        if (read < 0) break
                        Aacp.read(buffer.copyOf(read))?.let { tell(AirPodsEvent.Heard(it)) }
                    }
                    tell(AirPodsEvent.Lost(CUT))
                }
            } catch (refused: AirPodsRefused) {
                tell(AirPodsEvent.Lost(refused.why))
            } catch (failed: Exception) {
                tell(AirPodsEvent.Lost(if (opened == null) NO_ANSWER else CUT))
            } finally {
                runCatching { opened?.close() }
                synchronized(lock) { if (channel === opened) channel = null }
            }
        }
    }

    override fun setMode(mode: ListeningMode) = spawn {
        val open = synchronized(lock) { channel }
        // A write that fails means the channel is going; the reader reports that.
        runCatching {
            open?.output?.write(Aacp.setMode(mode))
            open?.output?.flush()
        }
    }

    override fun leave() {
        val open = synchronized(lock) {
            turn += 1
            channel.also { channel = null }
        }
        runCatching { open?.close() }
    }

    private companion object {
        // Larger than anything the AirPods send at once (their name-and-model packet is about 250 bytes).
        const val BUFFER = 2048
        const val NO_ANSWER = "Los AirPods no contestan. Comprueba que están puestos y conectados a este teléfono."
        const val CUT = "Se cortó la conexión con los AirPods."
    }
}

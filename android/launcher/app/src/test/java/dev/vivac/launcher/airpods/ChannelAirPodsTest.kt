package dev.vivac.launcher.airpods

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

class ChannelAirPodsTest {
    private fun bytes(hex: String): ByteArray = hex.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    /** A channel that hands over [packets] one read at a time, then does [after] (by default, ends). */
    private class FakeChannel(packets: List<ByteArray>, private val after: () -> Int = { -1 }) : AirPodsChannel {
        private val left = ArrayDeque(packets)
        val sent = ByteArrayOutputStream()
        var closed = 0
        override val input = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(buffer: ByteArray): Int {
                val next = left.removeFirstOrNull() ?: return after()
                next.copyInto(buffer)
                return next.size
            }
        }
        override val output = sent
        override fun close() { closed += 1 }
    }

    private val events = mutableListOf<AirPodsEvent>()

    /** Everything runs at once, in order: the test is the only thread. */
    private fun link(open: () -> AirPodsChannel) = ChannelAirPods(open, post = { it() }, spawn = { it() })

    @Test
    fun `reaching greets the AirPods, asks to be told, and passes on what vivac shows`() {
        val channel = FakeChannel(listOf(
            bytes("01 00 04 00 00 00 01 00 03 00 00 00 00 00 00 00 00 00"),
            bytes("04 00 04 00 09 00 0D 03 00 00 00"),
            bytes("04 00 04 00 04 00 01 04 01 52 02 01"),
        ))
        link { channel }.reach { events += it }
        assertArrayEquals(Aacp.hello() + Aacp.tellMe(), channel.sent.toByteArray())
        assertEquals(
            listOf(
                AirPodsEvent.Linked,
                AirPodsEvent.Heard(Said.Mode(ListeningMode.TRANSPARENCY)),
                AirPodsEvent.Heard(Said.Battery(mapOf(Part.LEFT to Charge(82, charging = false)))),
                AirPodsEvent.Lost("Se cortó la conexión con los AirPods."),
            ),
            events,
        )
        assertTrue(channel.closed >= 1)
    }

    @Test
    fun `a channel that will not open says the AirPods do not answer`() {
        link { throw IOException("read failed, socket might closed or timeout") }.reach { events += it }
        assertEquals(listOf<AirPodsEvent>(AirPodsEvent.Lost("Los AirPods no contestan. Comprueba que están puestos y conectados a este teléfono.")), events)
    }

    @Test
    fun `a refusal with its own reason says that reason`() {
        link { throw AirPodsRefused("No hay AirPods emparejados con este teléfono.") }.reach { events += it }
        assertEquals(listOf<AirPodsEvent>(AirPodsEvent.Lost("No hay AirPods emparejados con este teléfono.")), events)
    }

    @Test
    fun `asking for a mode writes its packet on the open channel, and nothing when there is none`() {
        lateinit var l: ChannelAirPods
        val channel = FakeChannel(emptyList()) { l.send(Aacp.setMode(ListeningMode.NOISE)); -1 }
        l = link { channel }
        l.send(Aacp.setMode(ListeningMode.NOISE))
        assertEquals(0, channel.sent.size())
        l.reach { events += it }
        assertArrayEquals(Aacp.hello() + Aacp.tellMe() + Aacp.setMode(ListeningMode.NOISE), channel.sent.toByteArray())
        // The channel ended: asking again writes nothing more.
        l.send(Aacp.setMode(ListeningMode.OFF))
        assertEquals(Aacp.hello().size + Aacp.tellMe().size + Aacp.setMode(ListeningMode.NOISE).size, channel.sent.size())
    }

    @Test
    fun `a mode that cannot be written is the reading side's to report, not a crash`() {
        lateinit var l: ChannelAirPods
        val channel = object : AirPodsChannel {
            var asked = false
            override val input = object : InputStream() {
                override fun read(): Int = throw UnsupportedOperationException()
                override fun read(buffer: ByteArray): Int { asked = true; l.send(Aacp.setMode(ListeningMode.OFF)); return -1 }
            }
            override val output = object : java.io.OutputStream() {
                override fun write(b: Int) = throw UnsupportedOperationException()
                override fun write(b: ByteArray) { if (asked) throw IOException("broken") }
            }
            override fun close() = Unit
        }
        l = link { channel }
        l.reach { events += it }
        assertEquals(listOf(AirPodsEvent.Linked, AirPodsEvent.Lost("Se cortó la conexión con los AirPods.")), events)
    }

    @Test
    fun `a channel that breaks while being read says the connection was cut`() {
        val channel = FakeChannel(emptyList()) { throw IOException("bt socket closed, read return: -1") }
        link { channel }.reach { events += it }
        assertEquals(listOf(AirPodsEvent.Linked, AirPodsEvent.Lost("Se cortó la conexión con los AirPods.")), events)
    }

    @Test
    fun `after leaving, the channel is closed and nothing more arrives`() {
        lateinit var l: ChannelAirPods
        // The AirPods are let go of while the reader waits: the read then fails, as a closed socket's does.
        val channel = FakeChannel(listOf(bytes("04 00 04 00 09 00 0D 01 00 00 00"))) { l.leave(); throw IOException("socket closed") }
        l = link { channel }
        l.reach { events += it }
        assertEquals(listOf(AirPodsEvent.Linked, AirPodsEvent.Heard(Said.Mode(ListeningMode.OFF))), events)
        assertTrue(channel.closed >= 1)
        // Leaving again, with nothing open, is harmless.
        l.leave()
    }

    @Test
    fun `a channel that opens after vivac already left is closed at once, unused`() {
        lateinit var l: ChannelAirPods
        val channel = FakeChannel(listOf(bytes("04 00 04 00 09 00 0D 01 00 00 00")))
        l = link { l.leave(); channel }
        l.reach { events += it }
        assertEquals(emptyList<AirPodsEvent>(), events)
        assertEquals(0, channel.sent.size())
        assertTrue(channel.closed >= 1)
    }

    @Test
    fun `by default the work goes to a thread of its own`() {
        val done = java.util.concurrent.CountDownLatch(1)
        ChannelAirPods({ throw IOException("no") }, post = { it() }).reach { done.countDown() }
        assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS))
    }
}

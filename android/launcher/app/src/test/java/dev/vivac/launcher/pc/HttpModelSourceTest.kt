package dev.vivac.launcher.pc

import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** A server on this computer stands in for Hugging Face; nothing here leaves it. */
class HttpModelSourceTest {
    private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
    private val base = "http://${server.inetAddress.hostAddress}:${server.localPort}/"

    /** The request lines and headers of each connection, in order. */
    private val requests = CopyOnWriteArrayList<List<String>>()
    private val content = "0123456789".toByteArray()

    @After fun close() = server.close()

    /** Answers one connection per element of [answers]: a status line with headers, then the body, then closes. */
    private fun answers(vararg answers: Pair<String, ByteArray>) {
        thread(isDaemon = true) {
            answers.forEach { (head, body) ->
                server.accept().use { socket ->
                    val lines = socket.getInputStream().bufferedReader()
                    requests += generateSequence { lines.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 $head\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                        flush()
                    }
                }
            }
        }
    }

    private fun open(from: Long) = HttpModelSource(base).open(SpeechModel.BASE, from)

    private fun range(request: List<String>) = request.firstOrNull { it.startsWith("Range:", ignoreCase = true) }

    @Test fun `the whole file is asked for by name and without a range`() {
        answers("200 OK\r\nContent-Length: 10" to content)

        val opened = open(0)

        assertEquals(0L, opened.from)
        assertArrayEquals(content, opened.stream.use { it.readBytes() })
        assertEquals("GET /ggml-base-q5_1.bin HTTP/1.1", requests.single().first())
        assertEquals(null, range(requests.single()))
    }

    @Test fun `a partial answer starts at the offset asked for`() {
        answers("206 Partial Content\r\nContent-Length: 6\r\nContent-Range: bytes 4-9/10" to content.copyOfRange(4, 10))

        val opened = open(4)

        assertEquals(4L, opened.from)
        assertEquals("456789", opened.stream.use { it.readBytes() }.decodeToString())
        assertEquals("Range: bytes=4-", range(requests.single()))
    }

    @Test fun `a server that ignores the range starts from zero`() {
        answers("200 OK\r\nContent-Length: 10" to content)

        val opened = open(4)

        assertEquals(0L, opened.from)
        assertArrayEquals(content, opened.stream.use { it.readBytes() })
    }

    @Test fun `a redirect keeps the range`() {
        answers(
            "302 Found\r\nLocation: ${base}elsewhere\r\nContent-Length: 0" to ByteArray(0),
            "206 Partial Content\r\nContent-Length: 6\r\nContent-Range: bytes 4-9/10" to content.copyOfRange(4, 10),
        )

        val opened = open(4)

        assertEquals(4L, opened.from)
        assertEquals("456789", opened.stream.use { it.readBytes() }.decodeToString())
        assertEquals("GET /elsewhere HTTP/1.1", requests[1].first())
        assertEquals("Range: bytes=4-", range(requests[1]))
    }

    @Test fun `a range outside the file is rejected as such`() {
        answers("416 Range Not Satisfiable\r\nContent-Length: 0" to ByteArray(0))

        assertThrows(RangeRejected::class.java) { open(99) }
    }

    @Test fun `any other answer is a failure that names it`() {
        answers("404 Not Found\r\nContent-Length: 0" to ByteArray(0))

        val failure = assertThrows(IOException::class.java) { open(0) }

        assertEquals("HTTP 404", failure.message)
    }

    @Test fun `a connection cut before the announced length fails instead of ending`() {
        answers("200 OK\r\nContent-Length: 10" to content.copyOf(4))

        val stream = open(0).stream

        assertThrows(IOException::class.java) { stream.use { it.readBytes() } }
    }

    @Test fun `an answer with no announced length ends when the server closes`() {
        answers("200 OK" to content)

        assertArrayEquals(content, open(0).stream.use { it.readBytes() })
    }

    @Test fun `models come from the pinned revision`() {
        assertEquals(
            "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/",
            HttpModelSource.PINNED,
        )
    }
}

package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

class SocketDialerTest {
    @Test
    fun `it talks lines to a real socket, and a closed port is no connection`() {
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            val peer = thread {
                server.accept().use { s ->
                    val r = s.getInputStream().bufferedReader()
                    val w = s.getOutputStream().bufferedWriter()
                    w.write("echo ${r.readLine()}\n"); w.flush()
                    r.readLine() // wait for the client to go
                }
            }
            val conn = SocketDialer(readMs = 300).dial("127.0.0.1", server.localPort, 500)
            assertNotNull(conn); conn!!
            conn.writeLine("hola ñ")
            assertEquals("echo hola ñ", conn.readLine())
            assertNull("silence until the timeout reads as nothing", conn.readLine())
            conn.close()
            peer.join(2000)
        }
        val free = ServerSocket(0).use { it.localPort }
        assertNull(SocketDialer().dial("127.0.0.1", free, 300))
    }
}

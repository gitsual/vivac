package dev.vivac.launcher.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

class ZrleTest {
    private val deflater = Deflater()
    private val out = ByteArrayOutputStream()

    /** One zlib stream for the whole test, flushed (not finished) per rect, as a VNC server does. */
    private fun z(data: ByteArray): ByteArray {
        deflater.setInput(data)
        val o = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        do { val n = deflater.deflate(buf, 0, buf.size, Deflater.SYNC_FLUSH); o.write(buf, 0, n) } while (n == buf.size)
        return o.toByteArray()
    }

    private fun rect(x: Int, y: Int, w: Int, h: Int, vararg data: Int, extra: ByteArray = ByteArray(0)) =
        Wire().u16(x).u16(y).u16(w).u16(h).u32(16).also { val c = z(ByteArray(data.size) { data[it].toByte() } + extra); it.u32(c.size).add(c) }

    private fun cp(rgb: Int) = intArrayOf(rgb and 0xFF, (rgb shr 8) and 0xFF, (rgb shr 16) and 0xFF)

    private fun client(w: Int, h: Int, vararg rects: Wire) =
        RfbClient(ByteArrayInputStream(Wire.hello38(w, h) + Wire.update(*rects)), out, zrle = true).also { it.handshake() }

    private fun px(c: RfbClient, x: Int, y: Int) = c.frame.pixels[y * c.frame.width + x] and 0xFFFFFF

    private fun fails(w: Int, h: Int, r: () -> Wire) {
        deflater.reset()
        try { client(w, h, r()).readMessage(); fail("should be refused") } catch (_: RfbException) { }
    }

    @Test
    fun `it advertises ZRLE first, and only when asked to`() {
        client(1, 1, rect(0, 0, 1, 1, 1, *cp(0)))
        val said = out.toByteArray()
        assertEquals(4, said[37].toInt())
        assertEquals(16, said[41].toInt())
        val plain = ByteArrayOutputStream()
        RfbClient(ByteArrayInputStream(Wire.hello38(1, 1)), plain).handshake()
        assertEquals(3, plain.toByteArray()[37].toInt())
        assertEquals(0, plain.toByteArray()[41].toInt())
    }

    @Test
    fun `solid and raw tiles across a tile edge, then a packed palette, on one continuing stream`() {
        val raw = (1..6).flatMap { cp(it).toList() }.toIntArray()
        val c = client(
            70, 2,
            rect(0, 0, 70, 1, 1, *cp(0x110000), 0, *raw),
            rect(0, 1, 4, 1, 2, *cp(0xAA), *cp(0xBB), 0x60),
        )
        assertEquals(true, c.readMessage())
        assertEquals(0x110000, px(c, 0, 0)); assertEquals(0x110000, px(c, 63, 0))
        assertEquals(1, px(c, 64, 0)); assertEquals(6, px(c, 69, 0))
        assertEquals(listOf(0xAA, 0xBB, 0xBB, 0xAA), (0..3).map { px(c, it, 1) })
        assertEquals(0xFF000000.toInt(), c.frame.pixels[0] and 0xFF000000.toInt())
    }

    private fun argbAt(c: RfbClient, x: Int, y: Int) = c.frame.pixels[y * c.frame.width + x]

    @Test
    fun `the key colour 010203 turns transparent in solid, raw and palette tiles, near misses stay opaque`() {
        val c = client(
            4, 4,
            rect(0, 0, 2, 1, 1, *cp(0x010203)),
            rect(2, 0, 2, 1, 1, *cp(0x010204)),
            rect(0, 1, 2, 1, 0, *cp(0x010203), *cp(0x010204)),
            rect(0, 2, 2, 1, 2, *cp(0x010203), *cp(0x030201), 0x40),
            rect(0, 3, 2, 1, 128, *cp(0x010203), 0, *cp(0x010204), 0),
            rect(2, 3, 2, 1, 130, *cp(0x010203), *cp(0x000203), 0x00, 0x01),
        )
        assertEquals(true, c.readMessage())
        assertEquals(0, argbAt(c, 0, 0)); assertEquals(0, argbAt(c, 1, 0))
        assertEquals(0xFF010204.toInt(), argbAt(c, 2, 0))
        assertEquals(0, argbAt(c, 0, 1)); assertEquals(0xFF010204.toInt(), argbAt(c, 1, 1))
        assertEquals(0, argbAt(c, 0, 2)); assertEquals(0xFF030201.toInt(), argbAt(c, 1, 2))
        assertEquals(0, argbAt(c, 0, 3)); assertEquals(0xFF010204.toInt(), argbAt(c, 1, 3))
        assertEquals(0, argbAt(c, 2, 3)); assertEquals(0xFF000203.toInt(), argbAt(c, 3, 3))
    }

    @Test
    fun `two- and four-bit palettes pad each row to a byte`() {
        val c = client(
            3, 3,
            rect(0, 0, 3, 2, 3, *cp(10), *cp(11), *cp(12), 0x18, 0xA4),
            rect(0, 2, 3, 1, 5, *cp(20), *cp(21), *cp(22), *cp(23), *cp(24), 0x40, 0x30),
        )
        c.readMessage()
        assertEquals(listOf(10, 11, 12, 12, 12, 11, 24, 20, 23), (0..8).map { px(c, it % 3, it / 3) })
    }

    @Test
    fun `plain RLE with short and long runs, and palette RLE`() {
        val long = IntArray(16) { 255 } + 15
        val c = client(
            64, 66,
            rect(0, 0, 64, 64, 128, *cp(7), *long),
            rect(0, 64, 4, 1, 128, *cp(1), 2, *cp(2), 0),
            rect(0, 65, 3, 1, 130, *cp(30), *cp(31), 0x80, 1, 1),
        )
        c.readMessage()
        assertEquals(7, px(c, 0, 0)); assertEquals(7, px(c, 63, 63))
        assertEquals(listOf(1, 1, 1, 2), (0..3).map { px(c, it, 64) })
        assertEquals(listOf(30, 30, 31), (0..2).map { px(c, it, 65) })
    }

    @Test
    fun `a rect partly off the frame is clipped`() {
        val c = client(2, 1, rect(1, 0, 2, 1, 1, *cp(5)))
        c.readMessage()
        assertEquals(listOf(0, 5), (0..1).map { px(c, it, 0) })
    }

    @Test
    fun `bad subencodings, overlong runs, short or long data and bad lengths are refused`() {
        fails(1, 1) { rect(0, 0, 1, 1, 17) }
        fails(1, 1) { rect(0, 0, 1, 1, 129) }
        fails(2, 1) { rect(0, 0, 2, 1, 128, *cp(1), 2) }
        fails(2, 1) { rect(0, 0, 2, 1, 130, *cp(1), *cp(2), 0x81, 2) }
        fails(2, 1) { rect(0, 0, 2, 1, 0, *cp(1)) }
        fails(1, 1) { rect(0, 0, 1, 1, 1, *cp(1), extra = byteArrayOf(9)) }
        fails(1, 1) { Wire().u16(0).u16(0).u16(1).u16(1).u32(16).u32(-1) }
        fails(1, 1) { Wire().u16(0).u16(0).u16(1).u16(1).u32(16).u32(2).raw(0xFF, 0xFF) }
    }
}

package dev.vivac.launcher.pc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class RfbTest {
    private val sent = ByteArrayOutputStream()

    private fun client(vararg server: ByteArray): RfbClient {
        val all = ByteArrayOutputStream()
        server.forEach { all.write(it) }
        return RfbClient(ByteArrayInputStream(all.toByteArray()), sent)
    }

    private fun up(vararg more: ByteArray): RfbClient = client(Wire.hello38(), *more).also { it.handshake(); sent.reset() }

    private fun failure(c: RfbClient): RfbException = try { c.handshake(); throw AssertionError("expected RfbException") } catch (e: RfbException) { e }

    private val setPixelFormat = Wire().u8(0).pad(3).u8(32).u8(24).u8(0).u8(1).u16(255).u16(255).u16(255).u8(16).u8(8).u8(0).pad(3).bytes()
    private val setEncodings = Wire().u8(2).pad(1).u16(3).u32(0).u32(1).u32(-223).bytes()

    // ---- handshake ----

    @Test
    fun `3_8 with None answers 3_8, picks None, shares, and sets format and encodings`() {
        val c = client(Wire.hello38(w = 640, h = 480, name = "wayvnc"))
        assertEquals(RfbServer(640, 480, "wayvnc"), c.handshake())
        val expected = Wire().ascii("RFB 003.008\n").u8(1).u8(1).add(setPixelFormat).add(setEncodings).bytes()
        assertArrayEquals(expected, sent.toByteArray())
        assertEquals(CLIENT_HANDSHAKE_LEN, expected.size)
        assertEquals(640, c.frame.width)
        assertEquals(480, c.frame.height)
        assertEquals(640 * 480, c.frame.pixels.size)
        assertEquals(0, c.frame.pixels[0]) // nothing drawn yet: transparent
    }

    @Test
    fun `3_7 has a security list but no security result`() {
        val c = client(Wire().ascii("RFB 003.007\n").u8(2).u8(2).u8(1).add(Wire.serverInit(8, 6, "x").bytes()).bytes())
        assertEquals(RfbServer(8, 6, "x"), c.handshake())
        assertArrayEquals(Wire().ascii("RFB 003.007\n").u8(1).u8(1).add(setPixelFormat).add(setEncodings).bytes(), sent.toByteArray())
    }

    @Test
    fun `3_3 gets the security type as a number, and we answer 3_3 without choosing`() {
        val c = client(Wire().ascii("RFB 003.003\n").u32(1).add(Wire.serverInit(2, 2, "old").bytes()).bytes())
        assertEquals(RfbServer(2, 2, "old"), c.handshake())
        assertArrayEquals(Wire().ascii("RFB 003.003\n").u8(1).add(setPixelFormat).add(setEncodings).bytes(), sent.toByteArray())
    }

    @Test
    fun `a version in between is spoken as 3_3, a newer one as 3_8`() {
        val old = client(Wire().ascii("RFB 003.005\n").u32(1).add(Wire.serverInit(1, 1, "").bytes()).bytes())
        old.handshake()
        assertEquals("RFB 003.003\n", sent.toByteArray().decodeToString(0, 12))
        sent.reset()
        val newer = client(Wire().ascii("RFB 004.001\n").u8(1).u8(1).u32(0).add(Wire.serverInit(1, 1, "").bytes()).bytes())
        newer.handshake()
        assertEquals("RFB 003.008\n", sent.toByteArray().decodeToString(0, 12))
    }

    @Test
    fun `3_3 refusal carries the reason, and any other type is not supported`() {
        val refused = failure(client(Wire().ascii("RFB 003.003\n").u32(0).string("go away").bytes()))
        assertTrue(refused.message!!.contains("go away"))
        val vnc = failure(client(Wire().ascii("RFB 003.003\n").u32(2).bytes()))
        assertTrue(vnc.message!!.contains("2"))
    }

    @Test
    fun `no security types means the reason follows`() {
        val e = failure(client(Wire().ascii("RFB 003.008\n").u8(0).string("too many").bytes()))
        assertTrue(e.message!!.contains("too many"))
    }

    @Test
    fun `a server that wants a password and offers no None is refused`() {
        val e = failure(client(Wire().ascii("RFB 003.008\n").u8(1).u8(2).bytes()))
        assertTrue(e.message!!.contains("security"))
        assertEquals(12, sent.size()) // it told its version and nothing more
    }

    @Test
    fun `a failed security result is an error with its reason`() {
        val e = failure(client(Wire().ascii("RFB 003.008\n").u8(1).u8(1).u32(1).string("nope").bytes()))
        assertTrue(e.message!!.contains("nope"))
    }

    @Test
    fun `a banner that is not RFB is refused`() {
        failure(client(Wire().ascii("SSH-2.0-OpenSSH\n").bytes()))
        failure(client(Wire().ascii("RFB 003.0x8\n").bytes()))
    }

    @Test
    fun `a desktop with no pixels or too many is refused`() {
        failure(client(Wire().ascii("RFB 003.008\n").u8(1).u8(1).u32(0).add(Wire.serverInit(0, 5, "").bytes()).bytes()))
        failure(client(Wire().ascii("RFB 003.008\n").u8(1).u8(1).u32(0).add(Wire.serverInit(65535, 65535, "").bytes()).bytes()))
    }

    @Test
    fun `a huge reason is not read whole`() {
        val e = failure(client(Wire().ascii("RFB 003.003\n").u32(0).u32(Int.MAX_VALUE).ascii("x").bytes()))
        assertTrue(e is RfbException)
    }

    @Test
    fun `a cut stream is an IOException`() {
        try { client(Wire().ascii("RFB 003.0").bytes()).handshake(); fail() } catch (_: IOException) { }
    }

    @Test
    fun `the exception is an IOException`() {
        assertTrue(RfbException("x") is IOException)
    }

    // ---- messages ----

    @Test
    fun `raw rects land as opaque ARGB, clipped when they overhang`() {
        val c = up(
            Wire.update(Wire.rawRect(1, 0, 2, 1, 0x112233, 0xFFFFFF)),
            Wire.update(Wire.rawRect(3, 1, 3, 2, 0x010203, 0, 0, 0, 0, 0)),
            Wire.update(Wire.rawRect(9, 9, 1, 1, 0x7)), // wholly outside: read and dropped
        )
        val v0 = c.frame.version
        assertTrue(c.readMessage())
        val p = c.frame.pixels
        assertEquals(0, p[0]) // never drawn: transparent
        assertEquals(0xFF112233.toInt(), p[1])
        assertEquals(0xFFFFFFFF.toInt(), p[2])
        assertTrue(c.frame.version > v0)
        assertEquals(0, c.lastType)
        assertTrue(c.readMessage())
        assertEquals(0, c.frame.pixels[1 * 4 + 3]) // the key colour turns transparent
        c.readMessage() // still in step: next message parses
        assertEquals(0, c.frame.pixels[7])
    }

    @Test
    fun `the key colour 010203 turns transparent in raw rects, its neighbours stay opaque`() {
        val c = up(Wire.update(Wire.rawRect(0, 0, 4, 1, 0x010203, 0x010204, 0x000203, 0x000000)))
        assertTrue(c.readMessage())
        val p = c.frame.pixels
        assertEquals(0, p[0])
        assertEquals(0xFF010204.toInt(), p[1])
        assertEquals(0xFF000203.toInt(), p[2])
        assertEquals(0xFF000000.toInt(), p[3])
    }

    @Test
    fun `an update with no rects changes nothing but is still an update`() {
        val c = up(Wire.update())
        val v = c.frame.version
        assertFalse(c.readMessage())
        assertEquals(0, c.lastType)
        assertEquals(v, c.frame.version)
    }

    private fun filled(w: Int, h: Int, vararg more: Wire): RfbClient {
        val values = IntArray(w * h) { it + 1 }
        return client(
            Wire.hello38(w, h),
            Wire.update(Wire.rawRect(0, 0, w, h, *values)),
            *more.map { Wire.update(it) }.toTypedArray(),
        ).also { it.handshake(); sent.reset(); it.readMessage() }
    }

    private fun IntArray.rgb() = map { it and 0xFFFFFF }

    @Test
    fun `copy rect moves pixels, overlapping to the right`() {
        val c = filled(4, 1, Wire.copyRect(1, 0, 3, 1, 0, 0))
        assertTrue(c.readMessage())
        assertEquals(listOf(1, 1, 2, 3), c.frame.pixels.rgb())
    }

    @Test
    fun `copy rect moves pixels, overlapping to the left`() {
        val c = filled(4, 1, Wire.copyRect(0, 0, 3, 1, 1, 0))
        c.readMessage()
        assertEquals(listOf(2, 3, 4, 4), c.frame.pixels.rgb())
    }

    @Test
    fun `copy rect moves rows down and up without smearing`() {
        val down = filled(2, 3, Wire.copyRect(0, 1, 2, 2, 0, 0))
        down.readMessage()
        assertEquals(listOf(1, 2, 1, 2, 3, 4), down.frame.pixels.rgb())
        val up = filled(2, 3, Wire.copyRect(0, 0, 2, 2, 0, 1))
        up.readMessage()
        assertEquals(listOf(3, 4, 5, 6, 5, 6), up.frame.pixels.rgb())
    }

    @Test
    fun `copy rect is clipped to both ends`() {
        val c = filled(4, 1, Wire.copyRect(2, 0, 9, 9, 0, 0))
        c.readMessage()
        assertEquals(listOf(1, 2, 1, 2), c.frame.pixels.rgb())
    }

    @Test
    fun `desktop size resizes and clears, later rects use the new size`() {
        val c = up(Wire.update(Wire.sizeRect(3, 2), Wire.rawRect(2, 1, 1, 1, 0xABCDEF)))
        val v = c.frame.version
        assertTrue(c.readMessage())
        assertEquals(3, c.frame.width)
        assertEquals(2, c.frame.height)
        assertEquals(6, c.frame.pixels.size)
        assertEquals(0xFFABCDEF.toInt(), c.frame.pixels[5])
        assertEquals(0, c.frame.pixels[0]) // cleared to transparent
        assertTrue(c.frame.version > v)
    }

    @Test
    fun `an absurd desktop size is an error`() {
        try { up(Wire.update(Wire.sizeRect(0, 0))).readMessage(); fail() } catch (_: RfbException) { }
    }

    @Test
    fun `bell, cut text and colour map entries are skipped and the stream stays in step`() {
        val bell = Wire().u8(2).bytes()
        val cut = Wire().u8(3).pad(3).string("clip").bytes()
        val colours = Wire().u8(1).pad(1).u16(0).u16(2).pad(12).bytes()
        val c = up(bell, cut, colours, Wire.update(Wire.rawRect(0, 0, 1, 1, 0x00FF00)))
        assertFalse(c.readMessage()); assertEquals(2, c.lastType)
        assertFalse(c.readMessage()); assertEquals(3, c.lastType)
        assertFalse(c.readMessage()); assertEquals(1, c.lastType)
        assertTrue(c.readMessage())
        assertEquals(0xFF00FF00.toInt(), c.frame.pixels[0])
    }

    @Test
    fun `a long cut text is skipped without being kept`() {
        val big = Wire().u8(3).pad(3).u32(20000).also { w -> repeat(20000) { w.u8(7) } }.bytes()
        val c = up(big, Wire().u8(2).bytes())
        assertFalse(c.readMessage())
        assertFalse(c.readMessage())
        assertEquals(2, c.lastType)
    }

    @Test
    fun `a negative cut text length is an error, not a hang`() {
        try { up(Wire().u8(3).pad(3).u32(-1).bytes()).readMessage(); fail() } catch (_: RfbException) { }
    }

    @Test
    fun `unknown messages and encodings are errors`() {
        try { up(Wire().u8(99).bytes()).readMessage(); fail() } catch (e: RfbException) { assertTrue(e.message!!.contains("99")) }
        try { up(Wire.update(Wire().u16(0).u16(0).u16(1).u16(1).u32(7))).readMessage(); fail() } catch (e: RfbException) { assertTrue(e.message!!.contains("7")) }
    }

    @Test
    fun `end of stream while reading is an IOException`() {
        try { up().readMessage(); fail() } catch (_: IOException) { }
    }

    // ---- what we send ----

    @Test
    fun `update requests cover the whole frame`() {
        val c = client(Wire.hello38(640, 480)).also { it.handshake(); sent.reset() }
        c.requestUpdate(incremental = true)
        c.requestUpdate(incremental = false)
        assertArrayEquals(
            Wire().u8(3).u8(1).u16(0).u16(0).u16(640).u16(480).u8(3).u8(0).u16(0).u16(0).u16(640).u16(480).bytes(),
            sent.toByteArray(),
        )
    }

    @Test
    fun `an update request follows the new size after a resize`() {
        val c = up(Wire.update(Wire.sizeRect(10, 7)))
        c.readMessage()
        c.requestUpdate(false)
        assertArrayEquals(Wire().u8(3).u8(0).u16(0).u16(0).u16(10).u16(7).bytes(), sent.toByteArray())
    }

    @Test
    fun `pointer and key events are exact`() {
        val c = up()
        c.pointer(mask = 1, x = 300, y = 20)
        c.key(0xff0d, down = true)
        c.key(0x61, down = false)
        assertArrayEquals(
            Wire().u8(5).u8(1).u16(300).u16(20).u8(4).u8(1).pad(2).u32(0xff0d).u8(4).u8(0).pad(2).u32(0x61).bytes(),
            sent.toByteArray(),
        )
    }

    @Test
    fun `copyInto gives the pixels only when they fit`() {
        val c = up(Wire.update(Wire.rawRect(0, 0, 1, 1, 0x123456)))
        c.readMessage()
        val big = IntArray(10)
        assertTrue(c.frame.copyInto(big))
        assertEquals(0xFF123456.toInt(), big[0])
        assertFalse(c.frame.copyInto(IntArray(7)))
    }
}

package dev.vivac.launcher.pc

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Builds the bytes a VNC server would send. */
class Wire {
    private val bytes = ByteArrayOutputStream()
    private val out = DataOutputStream(bytes)
    fun u8(v: Int) = apply { out.writeByte(v) }
    fun u16(v: Int) = apply { out.writeShort(v) }
    fun u32(v: Int) = apply { out.writeInt(v) }
    fun ascii(s: String) = apply { out.write(s.toByteArray(Charsets.ISO_8859_1)) }
    fun raw(vararg b: Int) = apply { b.forEach { out.writeByte(it) } }
    fun pad(n: Int) = apply { repeat(n) { out.writeByte(0) } }
    fun string(s: String) = apply { u32(s.length); ascii(s) }
    /** A pixel as the client asked for: little-endian 0x00RRGGBB. */
    fun pixel(rgb: Int) = apply { raw(rgb and 0xFF, (rgb shr 8) and 0xFF, (rgb shr 16) and 0xFF, 0) }
    fun add(b: ByteArray) = apply { out.write(b) }
    fun bytes(): ByteArray = bytes.toByteArray()

    companion object {
        fun serverInit(w: Int, h: Int, name: String) = Wire().u16(w).u16(h).pad(16).string(name)
        fun hello38(w: Int = 4, h: Int = 2, name: String = "vnc") =
            Wire().ascii("RFB 003.008\n").u8(1).u8(1).u32(0).add(serverInit(w, h, name).bytes()).bytes()
        fun update(vararg rects: Wire) = Wire().u8(0).pad(1).u16(rects.size).also { w -> rects.forEach { w.add(it.bytes()) } }.bytes()
        fun rawRect(x: Int, y: Int, w: Int, h: Int, vararg rgb: Int) =
            Wire().u16(x).u16(y).u16(w).u16(h).u32(0).also { r -> rgb.forEach { r.pixel(it) } }
        fun copyRect(x: Int, y: Int, w: Int, h: Int, sx: Int, sy: Int) =
            Wire().u16(x).u16(y).u16(w).u16(h).u32(1).u16(sx).u16(sy)
        fun sizeRect(w: Int, h: Int) = Wire().u16(0).u16(0).u16(w).u16(h).u32(-223)
    }
}

/** What the client says after a 3.8 / None handshake: version, security choice, shared flag, pixel format, encodings. */
val CLIENT_HANDSHAKE_LEN = 12 + 1 + 1 + 20 + 16

/** A blocking in-memory socket end: the test feeds it, the client reads it; hangUp reads as end of stream. */
class ServerEnd : InputStream() {
    private val chunks = LinkedBlockingQueue<ByteArray>()
    private var current = ByteArray(0)
    private var at = 0
    @Volatile private var ended = false

    fun feed(bytes: ByteArray) { chunks.put(bytes) }
    fun hangUp() { ended = true; chunks.put(ByteArray(0)) }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        while (at >= current.size) {
            if (ended && chunks.isEmpty()) return -1
            current = chunks.poll(50, TimeUnit.MILLISECONDS) ?: continue
            at = 0
            if (current.isEmpty() && ended) return -1
        }
        val n = minOf(len, current.size - at)
        System.arraycopy(current, at, b, off, n)
        at += n
        return n
    }
}

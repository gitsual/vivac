package dev.vivac.launcher.pc

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The computer said something this client cannot (or will not) follow. */
class RfbException(message: String) : IOException(message)

/** What the server told us about itself at the start. */
data class RfbServer(val width: Int, val height: Int, val name: String)

/**
 * The remote screen as ARGB_8888 pixels, row-major.
 *
 * The reader thread writes into it while the UI reads: do both inside `synchronized(frame)`, or use [copyInto].
 * [width], [height], [pixels] and [version] only change under that lock; [version] goes up on every change.
 */
class RfbFrame {
    @Volatile var width: Int = 0; internal set
    @Volatile var height: Int = 0; internal set
    @Volatile var pixels: IntArray = IntArray(0); internal set
    @Volatile var version: Long = 0; internal set

    internal fun reset(w: Int, h: Int) = synchronized(this) {
        width = w; height = h
        pixels = IntArray(w * h)
        version++
    }

    /** Copies the current pixels into [target] (taken under the lock); false, and nothing copied, when it is too small. */
    fun copyInto(target: IntArray): Boolean = synchronized(this) {
        if (target.size < pixels.size) return false
        System.arraycopy(pixels, 0, target, 0, pixels.size)
        true
    }

}

/** X11 keysyms for the keys the phone can type. */
object Keysyms {
    const val RETURN = 0xff0d
    const val BACKSPACE = 0xff08
    const val ESCAPE = 0xff1b
    const val TAB = 0xff09

    fun of(c: Char): Int = of(c.code)

    fun of(codepoint: Int): Int = when {
        codepoint == '\n'.code -> RETURN
        codepoint == '\t'.code -> TAB
        codepoint in 0x20..0xFF -> codepoint
        else -> 0x01000000 + codepoint
    }
}

/**
 * A minimal RFB (VNC) 3.3/3.7/3.8 client with security None, 32-bit true colour, and the Raw, CopyRect and DesktopSize
 * encodings, plus ZRLE (preferred) when [zrle] is set, for the network where bytes are dear. Blocking: [handshake] and [readMessage] belong to one reader thread; [requestUpdate], [pointer] and [key]
 * may be called from any thread.
 */
class RfbClient(input: InputStream, output: OutputStream, private val zrle: Boolean = false) {
    private val zrleDecoder by lazy { Zrle() }
    private val din = DataInputStream(BufferedInputStream(input, 64 * 1024))
    private val dout = DataOutputStream(BufferedOutputStream(output, 4 * 1024))
    private val writeLock = Any()
    private var rowBytes = ByteArray(0)

    val frame = RfbFrame()

    /** The type of the message [readMessage] read last (0 = framebuffer update). */
    @Volatile var lastType: Int = -1; private set

    fun handshake(): RfbServer {
        val banner = ByteArray(12).also { din.readFully(it) }.toString(Charsets.ISO_8859_1)
        val major = banner.takeIf { it.startsWith("RFB ") && it[7] == '.' && it[11] == '\n' }?.substring(4, 7)?.toIntOrNull()
        val minor = banner.takeIf { major != null }?.substring(8, 11)?.toIntOrNull()
        if (major == null || minor == null) throw RfbException("not a VNC server: ${banner.trim()}")
        val ours = if (major > 3 || minor >= 8) 8 else if (minor == 7) 7 else 3
        synchronized(writeLock) { dout.write("RFB 003.00$ours\n".toByteArray(Charsets.ISO_8859_1)); dout.flush() }

        if (ours == 3) {
            when (val type = din.readInt()) {
                0 -> throw RfbException("server refused: ${reason()}")
                1 -> Unit
                else -> throw RfbException("unsupported security type $type")
            }
        } else {
            val count = din.readUnsignedByte()
            if (count == 0) throw RfbException("server refused: ${reason()}")
            val offered = ByteArray(count).also { din.readFully(it) }
            if (offered.none { it.toInt() == 1 }) throw RfbException("no usable security type (needs None)")
            synchronized(writeLock) { dout.writeByte(1); dout.flush() }
            if (ours == 8 && din.readInt() != 0) throw RfbException("security failed: ${reason()}")
        }

        synchronized(writeLock) { dout.writeByte(1); dout.flush() } // ClientInit: shared
        val w = din.readUnsignedShort()
        val h = din.readUnsignedShort()
        din.skipFully(16)
        val nameLen = din.readInt()
        if (nameLen !in 0..MAX_TEXT) throw RfbException("server name too long")
        val name = ByteArray(nameLen).also { din.readFully(it) }.toString(Charsets.UTF_8)
        checkSize(w, h)
        frame.reset(w, h)
        sendFormatAndEncodings()
        return RfbServer(w, h, name)
    }

    private fun sendFormatAndEncodings() = synchronized(writeLock) {
        dout.writeByte(0); dout.write(ByteArray(3))
        dout.writeByte(32); dout.writeByte(24); dout.writeByte(0); dout.writeByte(1)
        dout.writeShort(255); dout.writeShort(255); dout.writeShort(255)
        dout.writeByte(16); dout.writeByte(8); dout.writeByte(0)
        dout.write(ByteArray(3))
        dout.writeByte(2); dout.writeByte(0); dout.writeShort(if (zrle) 4 else 3)
        if (zrle) dout.writeInt(Zrle.ENCODING)
        dout.writeInt(ENC_RAW); dout.writeInt(ENC_COPY_RECT); dout.writeInt(ENC_DESKTOP_SIZE)
        dout.flush()
    }

    fun requestUpdate(incremental: Boolean) {
        val w: Int; val h: Int
        synchronized(frame) { w = frame.width; h = frame.height }
        synchronized(writeLock) {
            dout.writeByte(3); dout.writeByte(if (incremental) 1 else 0)
            dout.writeShort(0); dout.writeShort(0); dout.writeShort(w); dout.writeShort(h)
            dout.flush()
        }
    }

    fun pointer(mask: Int, x: Int, y: Int) = synchronized(writeLock) {
        dout.writeByte(5); dout.writeByte(mask); dout.writeShort(x); dout.writeShort(y)
        dout.flush()
    }

    fun key(keysym: Int, down: Boolean) = synchronized(writeLock) {
        dout.writeByte(4); dout.writeByte(if (down) 1 else 0); dout.write(ByteArray(2)); dout.writeInt(keysym)
        dout.flush()
    }

    /** Reads one server message; true when it changed the framebuffer. See [lastType] for what it was. */
    fun readMessage(): Boolean {
        val type = din.readUnsignedByte()
        lastType = type
        return when (type) {
            0 -> readUpdate()
            1 -> { din.skipFully(1); din.readUnsignedShort(); din.skipFully(din.readUnsignedShort() * 6L); false }
            2 -> false
            3 -> {
                din.skipFully(3)
                val len = din.readInt()
                if (len < 0) throw RfbException("cut text length out of range")
                din.skipFully(len.toLong())
                false
            }
            else -> throw RfbException("unknown server message $type")
        }
    }

    private fun readUpdate(): Boolean {
        din.skipFully(1)
        var changed = false
        repeat(din.readUnsignedShort()) {
            val x = din.readUnsignedShort(); val y = din.readUnsignedShort()
            val w = din.readUnsignedShort(); val h = din.readUnsignedShort()
            when (val enc = din.readInt()) {
                ENC_RAW -> changed = readRaw(x, y, w, h) || changed
                ENC_COPY_RECT -> { copyRect(x, y, w, h, din.readUnsignedShort(), din.readUnsignedShort()); changed = true }
                Zrle.ENCODING -> { if (zrleDecoder.read(din, frame, x, y, w, h)) changed = true }
                ENC_DESKTOP_SIZE -> { checkSize(w, h); frame.reset(w, h); changed = true }
                else -> throw RfbException("unknown encoding $enc")
            }
        }
        return changed
    }

    private fun readRaw(x: Int, y: Int, w: Int, h: Int): Boolean {
        if (rowBytes.size < w * 4) rowBytes = ByteArray(w * 4)
        val buf = rowBytes
        var touched = false
        for (row in 0 until h) {
            din.readFully(buf, 0, w * 4)
            synchronized(frame) {
                val fw = frame.width; val fh = frame.height
                val py = y + row
                val n = minOf(w, fw - x)
                if (py >= fh || n <= 0) return@synchronized
                val out = frame.pixels
                var o = py * fw + x
                var i = 0
                repeat(n) {
                    out[o++] = argb((buf[i].toInt() and 0xFF) or ((buf[i + 1].toInt() and 0xFF) shl 8) or
                        ((buf[i + 2].toInt() and 0xFF) shl 16))
                    i += 4
                }
                touched = true
            }
        }
        if (touched) synchronized(frame) { frame.version++ }
        return touched
    }

    private fun copyRect(x: Int, y: Int, w: Int, h: Int, sx: Int, sy: Int) = synchronized(frame) {
        val fw = frame.width; val fh = frame.height
        val cw = minOf(w, fw - x, fw - sx)
        val ch = minOf(h, fh - y, fh - sy)
        if (cw > 0 && ch > 0) {
            val p = frame.pixels
            val rows = if (sy < y) (ch - 1 downTo 0) else (0 until ch)
            for (r in rows) System.arraycopy(p, (sy + r) * fw + sx, p, (y + r) * fw + x, cw)
            frame.version++
        }
    }

    private fun reason(): String {
        val len = din.readInt()
        if (len !in 0..MAX_TEXT) throw RfbException("reason unreadable")
        return ByteArray(len).also { din.readFully(it) }.toString(Charsets.UTF_8)
    }

    private fun checkSize(w: Int, h: Int) {
        if (w < 1 || h < 1 || w.toLong() * h > MAX_PIXELS) throw RfbException("unusable desktop size ${w}x$h")
    }

    private fun DataInputStream.skipFully(n: Long) {
        var left = n
        val sink = ByteArray(8192)
        while (left > 0) { val k = minOf(left, sink.size.toLong()).toInt(); readFully(sink, 0, k); left -= k }
    }

    private fun DataInputStream.skipFully(n: Int) = skipFully(n.toLong())

    private companion object {
        const val ENC_RAW = 0
        const val ENC_COPY_RECT = 1
        const val ENC_DESKTOP_SIZE = -223
        const val MAX_TEXT = 4096
        const val MAX_PIXELS = 64 * 1024 * 1024 / 4
    }
}

/** The RGB the PC paints the phone monitor's background with; it shows as see-through so the camp shows behind. */
internal const val KEY_RGB = 0x010203

/** Opaque ARGB for a 0xRRGGBB pixel, except the key colour, which becomes fully transparent. */
@Suppress("NOTHING_TO_INLINE")
internal inline fun argb(rgb: Int): Int = if (rgb == KEY_RGB) 0 else rgb or 0xFF000000.toInt()

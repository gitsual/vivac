package dev.vivac.launcher.pc

import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * ZRLE (RFC 6143 §7.7.6) for our pixel format (32 bpp, depth 24, little-endian true colour), where a CPIXEL is the
 * pixel's three low bytes on the wire: blue, green, red. One zlib stream runs for the whole connection, so one
 * decoder (one [Inflater]) belongs to one [RfbClient]. Called only from the reader thread.
 */
internal class Zrle {
    private val inflater = Inflater()
    private var packed = ByteArray(0)
    private val tile = IntArray(TILE * TILE)
    private val palette = IntArray(MAX_PALETTE)
    private val scratch = ByteArray(1)

    /** Unpacks what the current rect's zlib bytes give, and fails when they run short. */
    private val zin = DataInputStream(object : InputStream() {
        override fun read(): Int = if (read(scratch, 0, 1) < 0) -1 else scratch[0].toInt() and 0xFF

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = inflate(b, off, len)
            if (n == 0) throw RfbException("ZRLE data ran short")
            return n
        }
    })

    private fun inflate(b: ByteArray, off: Int, len: Int): Int =
        try { inflater.inflate(b, off, len) } catch (e: DataFormatException) { throw RfbException("bad ZRLE data: ${e.message}") }

    /** Reads one ZRLE rect from [din] into [frame]; true when it drew anything. */
    fun read(din: DataInputStream, frame: RfbFrame, x: Int, y: Int, w: Int, h: Int): Boolean {
        val len = din.readInt()
        if (len !in 0..MAX_DATA) throw RfbException("ZRLE length out of range")
        if (packed.size < len) packed = ByteArray(len)
        din.readFully(packed, 0, len)
        inflater.setInput(packed, 0, len)
        var touched = false
        for (ty in y until y + h step TILE) {
            for (tx in x until x + w step TILE) {
                val tw = minOf(TILE, x + w - tx)
                val th = minOf(TILE, y + h - ty)
                readTile(tw * th, tw)
                touched = draw(frame, tx, ty, tw, th) || touched
            }
        }
        // The server flushes per rect: what is left must unpack to nothing (an empty flush block at most).
        if (!inflater.needsInput() && inflate(scratch, 0, 1) > 0) throw RfbException("ZRLE rect longer than its tiles")
        if (touched) synchronized(frame) { frame.version++ }
        return touched
    }

    private fun readTile(n: Int, tw: Int) {
        when (val sub = zin.readUnsignedByte()) {
            0 -> for (i in 0 until n) tile[i] = cpixel()
            1 -> tile.fill(cpixel(), 0, n)
            in 2..16 -> {
                readPalette(sub)
                val bits = if (sub == 2) 1 else if (sub <= 4) 2 else 4
                val mask = (1 shl bits) - 1
                var i = 0
                while (i < n) {
                    var byte = 0; var left = 0
                    repeat(tw) {
                        if (left == 0) { byte = zin.readUnsignedByte(); left = 8 }
                        left -= bits
                        tile[i++] = palette[(byte shr left) and mask]
                    }
                }
            }
            128 -> { var i = 0; while (i < n) { val px = cpixel(); i = fill(i, run(), px, n) } }
            in 130..255 -> {
                readPalette(sub - 128)
                var i = 0
                while (i < n) {
                    val index = zin.readUnsignedByte()
                    i = if (index and 0x80 == 0) fill(i, 1, palette[index], n) else fill(i, run(), palette[index and 0x7F], n)
                }
            }
            else -> throw RfbException("bad ZRLE subencoding $sub")
        }
    }

    private fun readPalette(size: Int) { for (k in 0 until size) palette[k] = cpixel() }

    private fun fill(from: Int, count: Int, px: Int, n: Int): Int {
        if (from + count > n) throw RfbException("ZRLE run past the tile")
        tile.fill(px, from, from + count)
        return from + count
    }

    /** A run length: bytes of 255 add up, the last one ends it, plus one. */
    private fun run(): Int {
        var total = 1
        while (true) {
            val b = zin.readUnsignedByte()
            total += b
            if (b != 255) return total
        }
    }

    private fun cpixel(): Int {
        val b = zin.readUnsignedByte(); val g = zin.readUnsignedByte(); val r = zin.readUnsignedByte()
        return argb(b or (g shl 8) or (r shl 16))
    }

    private fun draw(frame: RfbFrame, tx: Int, ty: Int, tw: Int, th: Int): Boolean = synchronized(frame) {
        val fw = frame.width
        val n = minOf(tw, fw - tx)
        val rows = minOf(th, frame.height - ty)
        if (n <= 0 || rows <= 0) return@synchronized false
        for (r in 0 until rows) System.arraycopy(tile, r * tw, frame.pixels, (ty + r) * fw + tx, n)
        true
    }

    companion object {
        const val ENCODING = 16
        private const val TILE = 64
        private const val MAX_PALETTE = 127
        private const val MAX_DATA = 64 * 1024 * 1024
    }
}

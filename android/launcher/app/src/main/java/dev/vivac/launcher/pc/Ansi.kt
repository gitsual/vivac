package dev.vivac.launcher.pc

/** A terminal's own colours on the computer, as ARGB: its text, its ground and the sixteen ANSI colours. */
data class TtyPalette(val fg: Int, val bg: Int, val c: List<Int>)

/** A stretch of a line drawn alike: [fg] and [bg] are ARGB, null for the terminal's own. */
data class AnsiRun(val start: Int, val end: Int, val fg: Int?, val bg: Int?, val bold: Boolean, val dim: Boolean, val italic: Boolean, val underline: Boolean)

/** One terminal line without its escapes, and the stretches of it that are not drawn plain. */
data class AnsiLine(val text: String, val runs: List<AnsiRun>)

/**
 * Reads the colour escapes (`ESC [ … m`) of one terminal line. Each line stands alone: it starts plain. Whatever is
 * not understood is left out, and nothing here throws: the text comes from the computer's screen, where anything shows.
 */
object Ansi {
    private const val ESC = '\u001b'
    private val CUBE = intArrayOf(0, 95, 135, 175, 215, 255)

    /** The sixteen colours for a computer that does not say its own: readable on the launcher's dark ground. */
    val FALLBACK: List<Int> = listOf(
        0xFF3B3340, 0xFFE06C75, 0xFF98C379, 0xFFE5C07B, 0xFF61AFEF, 0xFFC678DD, 0xFF56B6C2, 0xFFCFC6BC,
        0xFF6B6270, 0xFFFF7B86, 0xFFB5E890, 0xFFFFD68A, 0xFF7CC4FF, 0xFFE29BF5, 0xFF7BD8E3, 0xFFFFFFFF,
    ).map { it.toInt() }

    private class Style(var fg: Int? = null, var bg: Int? = null, var bold: Boolean = false, var dim: Boolean = false, var italic: Boolean = false, var underline: Boolean = false, var reverse: Boolean = false) {
        val plain: Boolean get() = fg == null && bg == null && !bold && !dim && !italic && !underline && !reverse

        fun reset() { fg = null; bg = null; bold = false; dim = false; italic = false; underline = false; reverse = false }

        /** The stretch from [start] to [end] as it is drawn: reversed, the text takes the ground's colour and the ground the text's. */
        fun run(start: Int, end: Int, pal: TtyPalette) =
            if (reverse) AnsiRun(start, end, bg ?: pal.bg, fg ?: pal.fg, bold, dim, italic, underline) else AnsiRun(start, end, fg, bg, bold, dim, italic, underline)
    }

    /** [line] without its escapes and control characters. */
    fun plain(line: String): String = parse(line, TtyPalette(0, 0, FALLBACK)).text

    fun parse(line: String, pal: TtyPalette): AnsiLine {
        val text = StringBuilder()
        val runs = mutableListOf<AnsiRun>()
        val style = Style()
        var from = 0
        fun close() {
            if (text.length > from && !style.plain) {
                val run = style.run(from, text.length, pal)
                val last = runs.lastOrNull()
                // two escapes that leave the text drawn alike are one stretch
                if (last != null && last.end == from && last.copy(start = 0, end = 0) == run.copy(start = 0, end = 0)) runs[runs.lastIndex] = last.copy(end = run.end) else runs += run
            }
            from = text.length
        }
        var i = 0
        while (i < line.length) {
            val ch = line[i++]
            if (ch != ESC) { if (ch >= ' ' && ch != '\u007f') text.append(ch); continue }
            if (i >= line.length || line[i] != '[') continue
            // a control sequence runs to its final byte; one cut short takes the rest of the line with it
            var end = i + 1
            while (end < line.length && line[end] !in '@'..'~') end++
            if (end < line.length && line[end] == 'm') { close(); sgr(line.substring(i + 1, end), style, pal) }
            i = end + 1
        }
        close()
        return AnsiLine(text.toString(), runs)
    }

    /** Applies the parameters of one `ESC [ … m` to [style]. */
    private fun sgr(params: String, style: Style, pal: TtyPalette) {
        val tokens = params.split(';')
        var at = 0
        while (at < tokens.size) {
            val sub = tokens[at++].split(':')
            val code = if (sub[0].isEmpty()) 0 else sub[0].toIntOrNull() ?: continue
            when (code) {
                0 -> style.reset()
                1 -> style.bold = true
                2 -> style.dim = true
                3 -> style.italic = true
                4 -> style.underline = sub.getOrNull(1) != "0"
                7 -> style.reverse = true
                22 -> { style.bold = false; style.dim = false }
                23 -> style.italic = false
                24 -> style.underline = false
                27 -> style.reverse = false
                in 30..37 -> style.fg = pal.c[code - 30]
                39 -> style.fg = null
                in 40..47 -> style.bg = pal.c[code - 40]
                49 -> style.bg = null
                in 90..97 -> style.fg = pal.c[code - 90 + 8]
                in 100..107 -> style.bg = pal.c[code - 100 + 8]
                38, 48 -> {
                    // `38:5:n` holds its numbers itself; `38;5;n` takes them from the parameters that follow
                    val args = if (sub.size > 1) sub.drop(1) else tokens.drop(at)
                    val colour = extended(args, colons = sub.size > 1, pal)
                    if (sub.size == 1) at += if (args.firstOrNull() == "5") 2 else if (args.firstOrNull() == "2") 4 else tokens.size
                    if (colour != null) { if (code == 38) style.fg = colour else style.bg = colour }
                }
            }
        }
    }

    /** The colour `5 n` (one of 256) or `2 r g b` names; null when it names none. With [colons] the last three are r, g and b. */
    private fun extended(args: List<String>, colons: Boolean, pal: TtyPalette): Int? {
        fun byte(s: String?): Int? = s?.toIntOrNull()?.takeIf { it in 0..255 }
        return when (args.firstOrNull()) {
            "5" -> byte(args.getOrNull(1))?.let { n ->
                when {
                    n < 16 -> pal.c[n]
                    n < 232 -> (n - 16).let { rgb(CUBE[it / 36], CUBE[it / 6 % 6], CUBE[it % 6]) }
                    else -> (8 + 10 * (n - 232)).let { rgb(it, it, it) }
                }
            }
            "2" -> {
                val (r, g, b) = (if (colons) args.takeLast(3).takeIf { args.size >= 4 } else args.drop(1).take(3).takeIf { it.size == 3 })?.map(::byte) ?: return null
                if (r == null || g == null || b == null) null else rgb(r, g, b)
            }
            else -> null
        }
    }

    private fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Where the row a scrolled-up terminal was showing is now. Rows are counted from the newest (0): [at] is the row in
 * [old], and the answer its place in [new], found by its text and that of the row before it; not found (the screen was
 * redrawn), the place stays.
 */
fun ttyShift(old: List<String>, new: List<String>, at: Int): Int {
    val was = old.size - 1 - at
    if (was !in old.indices) return at
    for (j in at until new.size) {
        val now = new.size - 1 - j
        if (new[now] == old[was] && (was == 0 || now == 0 || new[now - 1] == old[was - 1])) return j
    }
    return at
}

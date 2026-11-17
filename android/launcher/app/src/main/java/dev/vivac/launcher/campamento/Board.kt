package dev.vivac.launcher.campamento

import kotlin.math.roundToInt

/** A widget on a home screen: Android's app-widget id and the cells it spans on the [Grid]. */
data class Placed(val id: Int, val cols: Int, val rows: Int) {
    companion object {
        /** A placement with its size clamped to the grid. */
        fun of(id: Int, cols: Int, rows: Int) = Placed(id, Grid.cols(cols), Grid.rows(rows))
    }
}

/** One home screen: its widgets in reading order. */
data class Page(val widgets: List<Placed> = emptyList()) {
    val ids: List<Int> get() = widgets.map { it.id }
}

/**
 * Every home screen, left to right. Page 0 is the Campamento itself and is never removed;
 * the ones after it hold widgets only. A widget id is on one page at most.
 */
data class Board(val pages: List<Page> = listOf(Page())) {
    init {
        require(pages.isNotEmpty()) { "The Campamento page is always there" }
    }

    val ids: List<Int> get() = pages.flatMap { it.ids }

    /** The page holding [id], or -1. */
    fun pageOf(id: Int): Int = pages.indexOfFirst { page -> page.widgets.any { it.id == id } }

    fun addPage() = Board(pages + Page())

    /** Takes a page away (never the Campamento), with the widget ids it held so the host can free them. */
    fun removePage(index: Int): Pair<Board, List<Int>> =
        if (index <= 0 || index >= pages.size) this to emptyList()
        else Board(pages.filterIndexed { i, _ -> i != index }) to pages[index].ids

    fun add(page: Int, id: Int, cols: Int, rows: Int): Board =
        if (id in ids || page !in pages.indices) this else append(page, Placed.of(id, cols, rows))

    fun remove(id: Int) = Board(pages.map { page -> Page(page.widgets.filter { it.id != id }) })

    fun resize(id: Int, cols: Int, rows: Int) =
        Board(pages.map { page -> Page(page.widgets.map { if (it.id == id) Placed.of(id, cols, rows) else it }) })

    /** Moves a widget to the end of another existing page, keeping its size. */
    fun moveTo(id: Int, page: Int): Board {
        val from = pageOf(id)
        if (from == -1 || page == from || page !in pages.indices) return this
        return remove(id).append(page, pages[from].widgets.first { it.id == id })
    }

    /** One page back ([by] = -1) or forth (+1); nothing happens past either end. */
    fun shift(id: Int, by: Int): Board {
        val from = pageOf(id)
        return if (from == -1) this else moveTo(id, from + by)
    }

    /** Only the widgets [exists] still knows; pages stay even if they empty. */
    fun keep(exists: (Int) -> Boolean) = Board(pages.map { page -> Page(page.widgets.filter { exists(it.id) }) })

    /** Pages split by `|`, widgets by `,`, each as `id:cols:rows`. Empty pages stay as empty slots. */
    fun encode(): String = pages.joinToString("|") { page -> page.widgets.joinToString(",") { "${it.id}:${it.cols}:${it.rows}" } }

    private fun append(page: Int, widget: Placed) =
        Board(pages.mapIndexed { i, p -> if (i == page) Page(p.widgets + widget) else p })

    companion object {
        fun decode(raw: String): Board {
            val seen = mutableSetOf<Int>()
            return Board(raw.split("|").map { page -> Page(page.split(",").mapNotNull(::parse).filter { seen.add(it.id) }) })
        }

        /** The flat "1,2,3" list from before pages: all on the Campamento, full width, each at its own height. */
        fun legacy(raw: String?, rows: (Int) -> Int): Board {
            val ids = raw.orEmpty().split(",").mapNotNull { it.trim().toIntOrNull() }.distinct()
            return Board(listOf(Page(ids.map { Placed.of(it, Grid.COLUMNS, rows(it)) })))
        }

        private fun parse(raw: String): Placed? {
            val parts = raw.trim().split(":").map { it.toIntOrNull() }
            if (parts.size != 3 || null in parts) return null
            return Placed.of(parts[0]!!, parts[1]!!, parts[2]!!)
        }
    }
}

/** The home-screen grid: four columns, rows of [WidgetSize.ROW_DP]. */
object Grid {
    const val COLUMNS = 4
    const val MAX_ROWS = 6

    fun cols(n: Int) = n.coerceIn(1, COLUMNS)
    fun rows(n: Int) = n.coerceIn(1, MAX_ROWS)

    /** A new widget's size: what its provider asks for, else full width and enough rows for its minimum height. */
    fun defaultCells(targetCols: Int, targetRows: Int, minHeightDp: Int): Pair<Int, Int> =
        if (targetCols > 0 && targetRows > 0) cols(targetCols) to rows(targetRows)
        else COLUMNS to rows((minHeightDp + WidgetSize.ROW_DP - 1) / WidgetSize.ROW_DP)

    /** Widgets in rows, in order: one wider than what is left of a row starts the next. */
    fun lines(widgets: List<Placed>): List<List<Placed>> {
        val lines = mutableListOf<MutableList<Placed>>()
        var used = COLUMNS
        widgets.forEach { w ->
            if (used + w.cols > COLUMNS) {
                lines += mutableListOf<Placed>()
                used = 0
            }
            lines.last() += w
            used += w.cols
        }
        return lines
    }

    /** How many cells a dragged length is closest to (not clamped). */
    fun snap(lengthDp: Float, cellDp: Float, gapDp: Float): Int = ((lengthDp + gapDp) / (cellDp + gapDp)).roundToInt()

    /** The length of [n] cells with the gaps between them. */
    fun span(n: Int, cellDp: Float, gapDp: Float): Float = n * cellDp + (n - 1) * gapDp
}

/** How tall a widget is drawn, and how its size reads in the picker. */
object WidgetSize {
    const val MIN_DP = 72
    const val MAX_DP = 420

    /** Roughly the row height of a stock launcher grid on a Pixel. */
    const val ROW_DP = 90

    fun heightDp(minHeightDp: Int, targetRows: Int): Int {
        val wanted = if (targetRows > 0) targetRows * ROW_DP else minHeightDp
        return wanted.coerceIn(MIN_DP, MAX_DP)
    }

    fun cells(targetColumns: Int, targetRows: Int): String =
        if (targetColumns > 0 && targetRows > 0) "$targetColumns × $targetRows" else ""
}

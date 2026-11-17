package dev.vivac.launcher.campamento

import kotlin.math.roundToInt

/** Something on a home page, taking whole cells of the [Grid]. */
sealed interface Item {
    val cols: Int
    val rows: Int
}

/** A widget on a home page: Android's app-widget id and the cells it spans on the [Grid]. */
data class Placed(val id: Int, override val cols: Int, override val rows: Int) : Item {
    companion object {
        /** A placement with its size clamped to the grid. */
        fun of(id: Int, cols: Int, rows: Int) = Placed(id, Grid.cols(cols), Grid.rows(rows))
    }
}

/** An app put on a ladera, one cell. The Campamento keeps its apps on its own route (see [Home.pinned]). */
data class Shelved(val packageName: String) : Item {
    override val cols: Int get() = 1
    override val rows: Int get() = 1
}

/** One home page: what is on it, in reading order. */
data class Page(val items: List<Item> = emptyList()) {
    val widgets: List<Placed> get() = items.filterIsInstance<Placed>()
    val ids: List<Int> get() = widgets.map { it.id }
    val apps: List<String> get() = items.filterIsInstance<Shelved>().map { it.packageName }
}

/**
 * Every home page, left to right. Page 0 is the Campamento itself and is never removed; the ones after it
 * are the laderas, which hold widgets and apps. A widget id, or an app, is on one page at most.
 */
data class Board(val pages: List<Page> = listOf(Page())) {
    init {
        require(pages.isNotEmpty()) { "The Campamento page is always there" }
    }

    val ids: List<Int> get() = pages.flatMap { it.ids }
    val apps: List<String> get() = pages.flatMap { it.apps }

    /** The page holding [id], or -1. */
    fun pageOf(id: Int): Int = pages.indexOfFirst { id in it.ids }

    fun placed(id: Int): Placed? = pages.firstNotNullOfOrNull { page -> page.widgets.firstOrNull { it.id == id } }

    fun addPage() = Board(pages + Page())

    /** Takes a page away (never the Campamento), with the widget ids it held so the host can free them. Its apps just leave. */
    fun removePage(index: Int): Pair<Board, List<Int>> =
        if (index <= 0 || index >= pages.size) this to emptyList()
        else Board(pages.filterIndexed { i, _ -> i != index }) to pages[index].ids

    fun add(page: Int, id: Int, cols: Int, rows: Int): Board =
        if (id in ids || page !in pages.indices) this else append(page, Placed.of(id, cols, rows))

    fun remove(id: Int) = without { it is Placed && it.id == id }

    fun resize(id: Int, cols: Int, rows: Int) =
        Board(pages.map { page -> Page(page.items.map { if (it is Placed && it.id == id) Placed.of(id, cols, rows) else it }) })

    /** Moves a widget to the end of another page, keeping its size; one past the last opens a new ladera for it. */
    fun moveTo(id: Int, page: Int): Board {
        val from = pageOf(id)
        if (from == -1 || page == from || page !in 0..pages.size) return this
        val widget = placed(id)!!
        val base = if (page == pages.size) addPage() else this
        return base.remove(id).append(page, widget)
    }

    /** One page back ([by] = -1) or forth (+1), only to pages that exist; nothing happens past either end. */
    fun shift(id: Int, by: Int): Board {
        val from = pageOf(id)
        return if (from == -1 || from + by !in pages.indices) this else moveTo(id, from + by)
    }

    /** Moves a widget earlier (-1) or later (+1) among everything on its page, stopping at the ends. */
    fun reorder(id: Int, delta: Int): Board {
        val from = pageOf(id)
        if (from == -1) return this
        val items = pages[from].items
        val at = items.indexOfFirst { it is Placed && it.id == id }
        val to = (at + delta).coerceIn(0, items.lastIndex)
        if (to == at) return this
        val reordered = items.toMutableList().apply { add(to, removeAt(at)) }
        return Board(pages.mapIndexed { i, p -> if (i == from) Page(reordered) else p })
    }

    /** Puts an app at the end of a ladera (never the Campamento), moving it there if it was on another; one past the last opens a new ladera. */
    fun addApp(packageName: String, page: Int): Board {
        val to = page.coerceIn(1, pages.size)
        val app = Shelved(packageName)
        if (to < pages.size && app in pages[to].items) return this
        val base = if (to == pages.size) addPage() else this
        return base.removeApp(packageName).append(to, app)
    }

    /** Puts an app at [index] among the things on a ladera (moving it if it was elsewhere); past the end appends, one page past the last opens a new ladera. */
    fun insertApp(packageName: String, page: Int, index: Int): Board {
        val to = page.coerceIn(1, pages.size)
        val base = (if (to == pages.size) addPage() else this).removeApp(packageName)
        val items = base.pages[to].items.toMutableList().apply { add(index.coerceIn(0, size), Shelved(packageName)) }
        return Board(base.pages.mapIndexed { i, p -> if (i == to) Page(items) else p })
    }

    fun removeApp(packageName: String) = without { it is Shelved && it.packageName == packageName }

    /** Only the widgets [exists] still knows; apps and pages stay, even if they empty. */
    fun keep(exists: (Int) -> Boolean) = without { it is Placed && !exists(it.id) }

    /** Forget apps that are no longer installed; pages stay. */
    fun keepApps(installed: Set<String>) = without { it is Shelved && it.packageName !in installed }

    /** Pages split by `|`, items by `,`: widgets as `id:cols:rows`, apps as `@package`. Empty pages stay as empty slots. */
    fun encode(): String = pages.joinToString("|") { page ->
        page.items.joinToString(",") {
            when (it) {
                is Placed -> "${it.id}:${it.cols}:${it.rows}"
                is Shelved -> "@${it.packageName}"
            }
        }
    }

    private fun append(page: Int, item: Item) =
        Board(pages.mapIndexed { i, p -> if (i == page) Page(p.items + item) else p })

    private fun without(drop: (Item) -> Boolean) = Board(pages.map { page -> Page(page.items.filterNot(drop)) })

    companion object {
        /** Reads what [encode] wrote. Apps are never on the Campamento, and a repeat anywhere is dropped. */
        fun decode(raw: String): Board {
            val seen = Seen()
            return Board(
                raw.split("|").mapIndexed { index, page ->
                    Page(page.split(",").mapNotNull(::parse).filter { (index > 0 || it !is Shelved) && seen.first(it) })
                },
            )
        }

        /**
         * The lists from before pages, under the `widgets` key: the flat "1,2,3" of the Campamento, and the laderas'
         * `id:page:rows` with apps as `@package:page`. Widgets go full width, at the rows chosen there or else
         * [rows] (their own height); laderas keep their order with any gaps closed.
         */
        fun legacy(raw: String?, rows: (Int) -> Int): Board {
            val seen = Seen()
            val placed = raw.orEmpty().split(",").mapNotNull { part ->
                val fields = part.trim().split(":")
                val item: Item
                val page: Int
                if (fields[0].startsWith("@")) {
                    item = Shelved(fields[0].drop(1).takeIf { it.isNotBlank() } ?: return@mapNotNull null)
                    page = fields.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(1) ?: 1
                } else {
                    val id = fields[0].toIntOrNull() ?: return@mapNotNull null
                    val chosen = fields.getOrNull(2)?.toIntOrNull() ?: 0
                    item = Placed.of(id, Grid.COLUMNS, if (chosen > 0) chosen else rows(id))
                    page = fields.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
                }
                (page to item).takeIf { seen.first(item) }
            }
            val laderas = placed.map { it.first }.filter { it > 0 }.distinct().sorted()
            val number = laderas.withIndex().associate { (i, p) -> p to i + 1 }
            return Board(List(laderas.size + 1) { n -> Page(placed.filter { (number[it.first] ?: 0) == n }.map { it.second }) })
        }

        private fun parse(raw: String): Item? {
            val part = raw.trim()
            if (part.startsWith("@")) return part.drop(1).takeIf { it.isNotBlank() && ':' !in it }?.let(::Shelved)
            val parts = part.split(":").map { it.toIntOrNull() }
            if (parts.size != 3 || null in parts) return null
            return Placed.of(parts[0]!!, parts[1]!!, parts[2]!!)
        }
    }

    /** Remembers the widget ids and apps already read, so a repeat anywhere is dropped. */
    private class Seen {
        private val ids = mutableSetOf<Int>()
        private val apps = mutableSetOf<String>()

        fun first(item: Item) = when (item) {
            is Placed -> ids.add(item.id)
            is Shelved -> apps.add(item.packageName)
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

    /** Items in rows, in order: one wider than what is left of a row starts the next. */
    fun <T : Item> lines(items: List<T>): List<List<T>> {
        val lines = mutableListOf<MutableList<T>>()
        var used = COLUMNS
        items.forEach { item ->
            if (used + item.cols > COLUMNS) {
                lines += mutableListOf<T>()
                used = 0
            }
            lines.last() += item
            used += item.cols
        }
        return lines
    }

    /** How many cells a dragged length is closest to (not clamped). */
    fun snap(lengthDp: Float, cellDp: Float, gapDp: Float): Int = ((lengthDp + gapDp) / (cellDp + gapDp)).roundToInt()

    /** The length of [n] cells with the gaps between them. */
    fun span(n: Int, cellDp: Float, gapDp: Float): Float = n * cellDp + (n - 1) * gapDp
}

/** The grid's row height, and how a widget's size reads in the picker. */
object WidgetSize {
    /** Roughly the row height of a stock launcher grid on a Pixel. */
    const val ROW_DP = 90

    fun cells(targetColumns: Int, targetRows: Int): String =
        if (targetColumns > 0 && targetRows > 0) "$targetColumns × $targetRows" else ""
}

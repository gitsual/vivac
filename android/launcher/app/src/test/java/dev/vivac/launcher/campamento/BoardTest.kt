package dev.vivac.launcher.campamento

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class BoardTest {
    private fun board(vararg pages: List<Item>) = Board(pages.map { Page(it) })

    @Test
    fun `a new board is the Campamento alone, empty`() {
        assertEquals(listOf(Page()), Board().pages)
        assertEquals(emptyList<Int>(), Board().ids)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `a board never has no pages`() {
        Board(emptyList())
    }

    @Test
    fun `widgets are added to a page in order, sized within the grid`() {
        val b = Board().add(0, 7, 4, 2).add(0, 12, 9, 0).add(0, 3, 0, 9)
        assertEquals(listOf(Placed(7, 4, 2), Placed(12, 4, 1), Placed(3, 1, 6)), b.pages[0].widgets)
        assertEquals(listOf(7, 12, 3), b.ids)
    }

    @Test
    fun `adding an id already placed anywhere, or to a page that does not exist, changes nothing`() {
        val b = Board().addPage().add(1, 5, 2, 2)
        assertSame(b, b.add(0, 5, 4, 1))
        assertSame(b, b.add(2, 6, 4, 1))
        assertSame(b, b.add(-1, 6, 4, 1))
    }

    @Test
    fun `pages are added at the end and removed with the widget ids they held, never the first`() {
        val b = Board().add(0, 1, 4, 1).addPage().add(1, 2, 2, 2).add(1, 3, 2, 2).addPage()
        assertEquals(3, b.pages.size)
        val (after, freed) = b.removePage(1)
        assertEquals(listOf(Page(listOf(Placed(1, 4, 1))), Page()), after.pages)
        assertEquals(listOf(2, 3), freed)
        assertEquals(b to emptyList<Int>(), b.removePage(0))
        assertEquals(b to emptyList<Int>(), b.removePage(3))
    }

    @Test
    fun `a widget is removed by id from whatever page holds it`() {
        val b = board(listOf(Placed(1, 4, 1)), listOf(Placed(2, 2, 2), Placed(3, 1, 1)))
        assertEquals(board(listOf(Placed(1, 4, 1)), listOf(Placed(3, 1, 1))), b.remove(2))
        assertEquals(b, b.remove(99))
    }

    @Test
    fun `resizing keeps the widget in place and clamps to the grid`() {
        val b = board(listOf(Placed(1, 4, 1), Placed(2, 2, 2)))
        assertEquals(listOf(Placed(1, 4, 1), Placed(2, 3, 4)), b.resize(2, 3, 4).pages[0].widgets)
        assertEquals(listOf(Placed(1, 1, 6), Placed(2, 2, 2)), b.resize(1, 0, 40).pages[0].widgets)
        assertEquals(b, b.resize(99, 2, 2))
    }

    @Test
    fun `a widget moves to the end of another page, keeping its size`() {
        val b = board(listOf(Placed(1, 4, 1), Placed(2, 2, 3)), listOf(Placed(3, 1, 1)))
        assertEquals(board(listOf(Placed(1, 4, 1)), listOf(Placed(3, 1, 1), Placed(2, 2, 3))), b.moveTo(2, 1))
        assertSame(b, b.moveTo(2, 0))
        assertSame(b, b.moveTo(2, 3))
        assertSame(b, b.moveTo(2, -1))
        assertSame(b, b.moveTo(99, 1))
    }

    @Test
    fun `moving a widget one past the last page opens a new ladera for it`() {
        val b = board(listOf(Placed(1, 4, 1), Placed(2, 2, 3)))
        assertEquals(board(listOf(Placed(1, 4, 1)), listOf(Placed(2, 2, 3))), b.moveTo(2, 1))
    }

    @Test
    fun `a widget moves earlier or later among everything on its page, stopping at the ends`() {
        val b = board(listOf(Placed(1, 4, 1), Placed(2, 4, 1), Placed(3, 4, 1)), listOf(Placed(9, 4, 1), Shelved("a")))
        assertEquals(listOf(1, 3, 2), b.reorder(3, -1).pages[0].ids)
        assertEquals(listOf(2, 1, 3), b.reorder(1, +1).pages[0].ids)
        assertEquals(listOf(Shelved("a"), Placed(9, 4, 1)), b.reorder(9, +1).pages[1].items)
        assertSame(b, b.reorder(1, -1))
        assertSame(b, b.reorder(3, +1))
        assertSame(b, b.reorder(99, +1))
    }

    @Test
    fun `apps go on a ladera, once each, after what is already there`() {
        val b = board(emptyList(), listOf(Placed(1, 4, 1))).addApp("com.whatsapp", 1).addApp("org.telegram", 1)
        assertSame(b, b.addApp("com.whatsapp", 1))
        assertEquals(listOf(Placed(1, 4, 1), Shelved("com.whatsapp"), Shelved("org.telegram")), b.pages[1].items)
        assertEquals(listOf("com.whatsapp", "org.telegram"), b.apps)
        assertEquals(listOf("com.whatsapp", "org.telegram"), b.pages[1].apps)
        assertEquals(listOf(1), b.pages[1].ids)
    }

    @Test
    fun `an app is on one ladera at a time, never the Campamento, and one past the last opens a new one`() {
        val b = Board().addApp("com.whatsapp", 0)
        assertEquals(listOf(Page(), Page(listOf(Shelved("com.whatsapp")))), b.pages)
        val moved = b.addApp("com.whatsapp", 2)
        assertEquals(listOf(Page(), Page(), Page(listOf(Shelved("com.whatsapp")))), moved.pages)
        assertEquals(3, b.addApp("org.telegram", 9).pages.size)
    }

    @Test
    fun `apps are taken off their ladera, and uninstalled ones leave it, the page stays`() {
        val b = Board().addApp("a", 1).addApp("b", 1)
        assertEquals(board(emptyList(), listOf(Shelved("b"))), b.removeApp("a"))
        assertEquals(board(emptyList(), listOf(Shelved("a"))), b.keepApps(setOf("a", "z")))
        assertEquals(b, b.removeApp("zz"))
    }

    @Test
    fun `an app can be put at a given place among the things on a ladera`() {
        val b = board(emptyList(), listOf(Placed(1, 4, 1))).addApp("a", 1).addApp("b", 1)
        assertEquals(listOf(Shelved("b"), Placed(1, 4, 1), Shelved("a")), b.insertApp("b", page = 1, index = 0).pages[1].items)
        assertEquals(listOf(Placed(1, 4, 1), Shelved("b"), Shelved("a")), b.insertApp("b", page = 1, index = 1).pages[1].items)
        assertEquals(listOf(Placed(1, 4, 1), Shelved("a"), Shelved("b"), Shelved("c")), b.insertApp("c", page = 1, index = 99).pages[1].items)
    }

    @Test
    fun `an app put at a place moves from another ladera, never onto the Campamento, and one past the last opens one`() {
        val b = Board().addApp("a", 1)
        assertEquals(listOf(Page(), Page(), Page(listOf(Shelved("a")))), b.insertApp("a", page = 2, index = 0).pages)
        assertEquals(listOf(Page(), Page(listOf(Shelved("b"), Shelved("a")))), b.insertApp("b", page = 0, index = -3).pages)
        assertEquals(3, b.insertApp("b", page = 7, index = 0).pages.size)
    }

    @Test
    fun `an app takes one cell of the grid`() {
        assertEquals(1, Shelved("a").cols)
        assertEquals(1, Shelved("a").rows)
    }

    @Test
    fun `placed finds a widget on any page, or null`() {
        val b = board(emptyList(), listOf(Placed(2, 2, 2)))
        assertEquals(Placed(2, 2, 2), b.placed(2))
        assertNull(b.placed(3))
    }

    @Test
    fun `shifting moves one page back or forth, and stops at the ends`() {
        val b = board(listOf(Placed(1, 4, 1)), listOf(Placed(2, 2, 2)))
        assertEquals(board(listOf(Placed(1, 4, 1), Placed(2, 2, 2)), emptyList()), b.shift(2, -1))
        assertEquals(board(emptyList(), listOf(Placed(2, 2, 2), Placed(1, 4, 1))), b.shift(1, +1))
        assertSame(b, b.shift(1, -1))
        assertSame(b, b.shift(2, +1))
        assertSame(b, b.shift(99, +1))
    }

    @Test
    fun `pageOf finds the page holding a widget, or -1`() {
        val b = board(listOf(Placed(1, 4, 1)), emptyList(), listOf(Placed(2, 2, 2)))
        assertEquals(0, b.pageOf(1))
        assertEquals(2, b.pageOf(2))
        assertEquals(-1, b.pageOf(3))
    }

    @Test
    fun `keep drops the widgets Android no longer knows, apps and pages stay`() {
        val b = board(listOf(Placed(1, 4, 1), Placed(2, 4, 1)), listOf(Placed(3, 2, 2), Shelved("a")))
        assertEquals(board(listOf(Placed(2, 4, 1)), listOf(Shelved("a"))), b.keep { it == 2 })
    }

    @Test
    fun `removing a ladera frees only its widgets, its apps just leave`() {
        val b = board(emptyList(), listOf(Placed(3, 2, 2), Shelved("a")))
        assertEquals(Board() to listOf(3), b.removePage(1))
    }

    @Test
    fun `it survives a round trip through storage, empty pages and apps included`() {
        val b = board(listOf(Placed(4, 4, 2), Placed(9, 2, 1)), emptyList(), listOf(Placed(5, 1, 1), Shelved("com.whatsapp")), emptyList())
        assertEquals("4:4:2,9:2:1||5:1:1,@com.whatsapp|", b.encode())
        assertEquals(b, Board.decode(b.encode()))
        assertEquals(Board(), Board.decode(Board().encode()))
    }

    @Test
    fun `garbage and repeats in storage are ignored, sizes clamped`() {
        assertEquals(
            board(listOf(Placed(4, 4, 2)), listOf(Placed(6, 4, 6))),
            Board.decode("4:4:2,x:1:1,7,8:a:1,,4:1:1| 6:9:9 "),
        )
        assertEquals(
            board(emptyList(), listOf(Shelved("a"))),
            Board.decode("@a,@,@a:1|@a"),
        )
    }

    @Test
    fun `the old flat list becomes the Campamento, each widget full width at its own height`() {
        val rows = mapOf(1 to 2, 2 to 1, 3 to 3)
        assertEquals(
            board(listOf(Placed(1, 4, 2), Placed(2, 4, 1), Placed(3, 4, 3))),
            Board.legacy("1,2,x,1,3") { rows.getValue(it) },
        )
        assertEquals(Board(), Board.legacy(null) { 1 })
    }

    @Test
    fun `the laderas list (id-page-rows, apps as @package-page) keeps every page, order and chosen height`() {
        val rows = mapOf(4 to 2, 7 to 3)
        assertEquals(
            board(
                listOf(Placed(4, 4, 2)),
                listOf(Placed(9, 4, 3), Shelved("com.whatsapp"), Placed(8, 4, 5)),
                listOf(Shelved("org.telegram"), Placed(7, 4, 3)),
            ),
            Board.legacy("4:0:0,9:1:3,@com.whatsapp:1,@org.telegram:2,8:1:5,7:2:0") { rows.getValue(it) },
        )
    }

    @Test
    fun `both old lists may mix, and odd entries are read the way the laderas build read them`() {
        assertEquals(
            board(
                listOf(Placed(1, 4, 1), Placed(3, 4, 1)),
                listOf(Placed(2, 4, 6), Shelved("a"), Shelved("b")),
            ),
            // A bare id is the Campamento; a bad page is the Campamento; an app with no page, or page 0, goes to
            // the first ladera; rows are clamped; repeats and blanks are ignored.
            Board.legacy("1,2:1:9,3:x:0,@a,@b:0,@,1:1:1,@a:1,,x") { 1 },
        )
    }

    @Test
    fun `gaps between laderas in the old list close up, nothing is lost`() {
        assertEquals(
            board(emptyList(), listOf(Placed(5, 4, 2)), listOf(Shelved("a"))),
            Board.legacy("5:3:2,@a:7") { 1 },
        )
    }
}

class GridTest {
    @Test
    fun `cols and rows are clamped to the grid`() {
        assertEquals(1, Grid.cols(0))
        assertEquals(4, Grid.cols(7))
        assertEquals(1, Grid.rows(-2))
        assertEquals(6, Grid.rows(8))
    }

    @Test
    fun `default cells come from the provider's target cells, else full width and enough rows for its height`() {
        assertEquals(2 to 2, Grid.defaultCells(targetCols = 2, targetRows = 2, minHeightDp = 40))
        assertEquals(4 to 6, Grid.defaultCells(targetCols = 5, targetRows = 9, minHeightDp = 40))
        assertEquals(4 to 2, Grid.defaultCells(targetCols = 0, targetRows = 0, minHeightDp = 110))
        assertEquals(4 to 1, Grid.defaultCells(targetCols = 0, targetRows = 0, minHeightDp = 90))
        assertEquals(4 to 1, Grid.defaultCells(targetCols = 0, targetRows = 0, minHeightDp = 0))
        assertEquals(4 to 6, Grid.defaultCells(targetCols = 0, targetRows = 0, minHeightDp = 2000))
    }

    @Test
    fun `widgets pack row by row, and one that does not fit what is left starts the next row`() {
        val a = Placed(1, 2, 1)
        val b = Placed(2, 1, 2)
        val c = Placed(3, 2, 1)
        val d = Placed(4, 4, 3)
        val e = Placed(5, 1, 1)
        assertEquals(listOf(listOf(a, b), listOf(c), listOf(d), listOf(e)), Grid.lines(listOf(a, b, c, d, e)))
        assertEquals(emptyList<List<Placed>>(), Grid.lines(emptyList<Placed>()))
    }

    @Test
    fun `apps fill single cells, four to a row, next to widgets that leave room`() {
        val w = Placed(1, 2, 2)
        val apps = (1..5).map { Shelved("p$it") }
        assertEquals(
            listOf(listOf(w, apps[0], apps[1]), listOf(apps[2], apps[3], apps[4])),
            Grid.lines(listOf<Item>(w) + apps),
        )
    }

    @Test
    fun `a dragged length snaps to the nearest whole number of cells`() {
        // Cells of 80 with gaps of 10: 1 cell = 80, 2 = 170, 3 = 260.
        assertEquals(1, Grid.snap(lengthDp = 80f, cellDp = 80f, gapDp = 10f))
        assertEquals(2, Grid.snap(lengthDp = 170f, cellDp = 80f, gapDp = 10f))
        assertEquals(2, Grid.snap(lengthDp = 200f, cellDp = 80f, gapDp = 10f))
        assertEquals(3, Grid.snap(lengthDp = 230f, cellDp = 80f, gapDp = 10f))
        assertEquals(0, Grid.snap(lengthDp = -50f, cellDp = 80f, gapDp = 10f))
    }

    @Test
    fun `the span of n cells includes the gaps between them`() {
        assertEquals(80f, Grid.span(1, cellDp = 80f, gapDp = 10f))
        assertEquals(260f, Grid.span(3, cellDp = 80f, gapDp = 10f))
    }

    @Test
    fun `cells read like the system picker`() {
        assertEquals("4 × 2", WidgetSize.cells(targetColumns = 4, targetRows = 2))
        assertEquals("", WidgetSize.cells(targetColumns = 0, targetRows = 0))
    }
}

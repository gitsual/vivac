package dev.vivac.launcher.campamento

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/** The space between widgets on the grid, across and down. */
private val GAP = 12.dp

/** What the widget grid needs from outside: live views from the host, and what edit mode does. */
class WidgetDeck(
    /** The widget's live view (Android's AppWidgetHostView), or null when its app is gone. */
    val view: (Context, Int) -> View?,
    /** Tells a widget's view the size it is drawn at, in dp. */
    val resizeView: (View, Float, Float) -> Unit,
    val label: (Int) -> String,
    val editing: Boolean,
    val pageCount: Int,
    val onResize: (id: Int, cols: Int, rows: Int) -> Unit,
    /** Moves a widget one screen back (-1) or forth (+1). */
    val onShift: (id: Int, by: Int) -> Unit,
    val onRemove: (Int) -> Unit,
)

/**
 * Every home screen side by side: the Campamento first ([campamento] draws it around the grid it is
 * handed), then screens that only hold widgets. Follows [currentPage] and reports where you settle.
 */
@Composable
fun HomePager(
    board: Board,
    currentPage: Int,
    deck: WidgetDeck,
    onPageShown: (Int) -> Unit,
    onPageMenu: (Int) -> Unit,
    onShowNotifications: () -> Unit,
    onOpenPetate: (search: Boolean) -> Unit,
    onDoneEditing: () -> Unit,
    campamento: @Composable (widgets: @Composable () -> Unit) -> Unit,
) {
    val pages by rememberUpdatedState(board.pages)
    val pager = rememberPagerState(initialPage = currentPage) { pages.size }
    val shown by rememberUpdatedState(onPageShown)
    LaunchedEffect(currentPage) {
        if (pager.currentPage != currentPage) pager.animateScrollToPage(currentPage)
    }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { shown(it) } }
    Box(Modifier.fillMaxSize().background(Ink.deep)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { it }) { index ->
            val grid: @Composable () -> Unit = { WidgetGrid(pages[index], index, deck) }
            if (index == 0) campamento(grid)
            else WidgetPage(index, pages[index].widgets.isEmpty(), onPageMenu, onShowNotifications, onOpenPetate, grid)
        }
        if (pages.size > 1) PageDots(pager.currentPage, pages.size, Modifier.align(Alignment.BottomCenter))
        if (deck.editing) EditBar(onDoneEditing, Modifier.align(Alignment.TopCenter))
    }
}

/** A screen after the Campamento: its widgets on the night ground, or a hint while it is empty. */
@Composable
private fun WidgetPage(
    index: Int,
    empty: Boolean,
    onPageMenu: (Int) -> Unit,
    onShowNotifications: () -> Unit,
    onOpenPetate: (search: Boolean) -> Unit,
    grid: @Composable () -> Unit,
) {
    val onSwipe = campSwipes(onShowNotifications, onOpenPetate)
    val leftovers = rememberSwipeLeftovers(onSwipe)
    CampGround(onSwipe, { onPageMenu(index) }) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "PANTALLA ${index + 1}",
                style = Type.cota,
                modifier = Modifier.padding(top = 8.dp).heightIn(min = 44.dp).semantics { heading() },
            )
            if (empty) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        "Pantalla vacía · mantén pulsado para añadir un widget",
                        style = Type.small,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                }
            } else {
                Column(
                    Modifier
                        .weight(1f)
                        .nestedScroll(leftovers)
                        .verticalScroll(rememberScrollState()),
                ) {
                    grid()
                    // Room above the page dots.
                    Spacer(Modifier.height(32.dp))
                }
            }
        }
    }
}

/**
 * A page's widgets on the four-column grid, row by row (see [Grid.lines]). One Layout for the
 * whole page, so a widget keeps its live view when it changes row.
 */
@Composable
private fun WidgetGrid(page: Page, pageIndex: Int, deck: WidgetDeck) {
    if (page.widgets.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cell = (maxWidth.value - GAP.value * (Grid.COLUMNS - 1)) / Grid.COLUMNS
        val lines = Grid.lines(page.widgets)
        Layout(
            content = { page.widgets.forEach { w -> key(w.id) { WidgetCard(w, cell, pageIndex, deck) } } },
        ) { measurables, constraints ->
            val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
            val gap = GAP.roundToPx()
            val spots = mutableListOf<Pair<Int, Int>>()
            var y = 0
            var i = 0
            lines.forEach { line ->
                var x = 0
                var tallest = 0
                line.forEach { _ ->
                    spots += x to y
                    x += placeables[i].width + gap
                    tallest = maxOf(tallest, placeables[i].height)
                    i++
                }
                y += tallest + gap
            }
            layout(constraints.maxWidth, (y - gap).coerceAtLeast(0)) {
                placeables.forEachIndexed { n, p -> p.place(spots[n].first, spots[n].second) }
            }
        }
    }
}

/** A placed widget, drawn by its app inside a vivac card; in edit mode, covered by its handles. */
@Composable
private fun WidgetCard(w: Placed, cellDp: Float, pageIndex: Int, deck: WidgetDeck) {
    // The size the handle is being dragged to; saved only when the finger lifts.
    var preview by remember(w.cols, w.rows) { mutableStateOf<Pair<Int, Int>?>(null) }
    val (cols, rows) = preview ?: (w.cols to w.rows)
    val widthDp = Grid.span(cols, cellDp, GAP.value)
    val heightDp = Grid.span(rows, WidgetSize.ROW_DP.toFloat(), GAP.value)
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.size(widthDp.dp, heightDp.dp)) {
        Box(Modifier.fillMaxSize().clip(shape).background(Ink.surface).border(1.dp, Ink.field, shape)) {
            AndroidView(
                factory = { ctx -> deck.view(ctx, w.id) ?: android.widget.Space(ctx) },
                update = { v -> deck.resizeView(v, widthDp, heightDp) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (deck.editing) {
            EditOverlay(w, cols, rows, cellDp, deck.label(w.id), pageIndex, deck, shape) { size ->
                preview = size
            }
        }
    }
}

/**
 * Edit mode over one widget. It takes every touch, so the widget underneath gets none:
 * move it a screen back or forth, remove it, or drag the corner to resize it in whole cells.
 */
@Composable
private fun BoxScope.EditOverlay(
    w: Placed,
    cols: Int,
    rows: Int,
    cellDp: Float,
    label: String,
    pageIndex: Int,
    deck: WidgetDeck,
    shape: RoundedCornerShape,
    onPreview: (Pair<Int, Int>?) -> Unit,
) {
    val sizes = listOfNotNull(
        if (cols < Grid.COLUMNS) CustomAccessibilityAction("Más ancho") { deck.onResize(w.id, cols + 1, rows); true } else null,
        if (cols > 1) CustomAccessibilityAction("Más estrecho") { deck.onResize(w.id, cols - 1, rows); true } else null,
        if (rows < Grid.MAX_ROWS) CustomAccessibilityAction("Más alto") { deck.onResize(w.id, cols, rows + 1); true } else null,
        if (rows > 1) CustomAccessibilityAction("Más bajo") { deck.onResize(w.id, cols, rows - 1); true } else null,
    )
    Box(
        Modifier
            .matchParentSize()
            .clip(shape)
            .background(Ink.deep.copy(alpha = 0.88f))
            .border(1.5.dp, Ink.accentText, shape)
            .pointerInput(Unit) { swallowTouches() }
            .semantics {
                contentDescription = "Widget «$label», $cols × $rows"
                customActions = sizes
            },
    ) {
        Text(
            "$cols × $rows",
            style = Type.mono.copy(color = Ink.text, fontSize = 13.sp),
            modifier = Modifier
                .align(Alignment.Center)
                .clip(RoundedCornerShape(999.dp))
                .background(Ink.surface)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
        EditButton(CHEVRON_LEFT, "Mover a la pantalla anterior", pageIndex > 0, Ink.text, Modifier.align(Alignment.TopStart)) {
            deck.onShift(w.id, -1)
        }
        EditButton(CHEVRON_RIGHT, "Mover a la pantalla siguiente", pageIndex < deck.pageCount - 1, Ink.text, Modifier.align(Alignment.TopEnd)) {
            deck.onShift(w.id, +1)
        }
        EditButton(CROSS, "Quitar «$label»", true, REMOVE, Modifier.align(Alignment.BottomStart)) { deck.onRemove(w.id) }
        ResizeHandle(w, cellDp, label, Modifier.align(Alignment.BottomEnd), onPreview) { c, r -> deck.onResize(w.id, c, r) }
    }
}

/** Takes every pointer event so none reaches the widget below. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.swallowTouches() = awaitEachGesture {
    awaitFirstDown(requireUnconsumed = false).consume()
    do {
        val event = awaitPointerEvent()
        event.changes.forEach { it.consume() }
    } while (event.changes.any { it.pressed })
}

/**
 * The corner you drag to resize. The card follows the finger in whole cells; the size is saved
 * when the finger lifts. Positions are read in root coordinates, since the handle itself moves
 * as the card grows or shrinks under it.
 */
@Composable
private fun ResizeHandle(w: Placed, cellDp: Float, label: String, modifier: Modifier, onPreview: (Pair<Int, Int>?) -> Unit, onCommit: (Int, Int) -> Unit) {
    val density = LocalDensity.current.density
    val holder = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val preview by rememberUpdatedState(onPreview)
    val commit by rememberUpdatedState(onCommit)
        Box(
            modifier
                .size(48.dp)
                .semantics { contentDescription = "Cambiar tamaño de «$label»" }
                .onGloballyPositioned { holder[0] = it }
                .pointerInput(w, cellDp) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val root = { p: Offset -> holder[0]!!.localToRoot(p) }
                        val origin = root(down.position)
                        val startW = Grid.span(w.cols, cellDp, GAP.value)
                        val startH = Grid.span(w.rows, WidgetSize.ROW_DP.toFloat(), GAP.value)
                        var size: Pair<Int, Int>? = null
                        drag(down.id) { change ->
                            change.consume()
                            val moved = root(change.position) - origin
                            size = Grid.cols(Grid.snap(startW + moved.x / density, cellDp, GAP.value)) to
                                Grid.rows(Grid.snap(startH + moved.y / density, WidgetSize.ROW_DP.toFloat(), GAP.value))
                            preview(size)
                        }
                        size?.let { (c, r) -> if (c != w.cols || r != w.rows) commit(c, r) }
                        preview(null)
                    }
                },
            contentAlignment = Alignment.BottomEnd,
        ) {
            LineIcon(CORNER, Ink.accentText, 22.dp, Modifier.padding(8.dp))
        }
}

/** A round edit button with a 44 dp touch target; dimmed and inert when it cannot act. */
@Composable
private fun EditButton(glyph: String, description: String, enabled: Boolean, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(44.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Ink.surface)
                .border(1.dp, if (enabled) Ink.borderControl else Ink.field, CircleShape),
            contentAlignment = Alignment.Center,
        ) { LineIcon(glyph, if (enabled) tint else Ink.field, 18.dp) }
    }
}

/** Which screen you are on, as small marks above the gesture bar. */
@Composable
private fun PageDots(current: Int, count: Int, modifier: Modifier) {
    Row(
        modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 3.dp)
            .clearAndSetSemantics { contentDescription = "Pantalla ${current + 1} de $count" },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(count) { i ->
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (i == current) Ink.accentText else Ink.borderControl))
        }
    }
}

/** Shown while widgets are being arranged: what is going on, and the way out. */
@Composable
private fun EditBar(onDone: () -> Unit, modifier: Modifier) {
    Row(
        modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Ink.raised)
            .border(1.dp, Ink.borderControl, RoundedCornerShape(999.dp))
            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("ORDENAR WIDGETS", style = Type.cota.copy(fontSize = 10.sp))
        Box(
            Modifier
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Ink.primary)
                .clickable(role = Role.Button, onClick = onDone)
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Listo", style = Type.body.copy(color = Ink.onPrimary)) }
    }
}

private val REMOVE = Color(0xFFBD6161)
private const val CHEVRON_LEFT = "M15 5l-7 7 7 7"
private const val CHEVRON_RIGHT = "M9 5l7 7-7 7"
private const val CROSS = "M6 6l12 12M18 6L6 18"
/** The bottom-right corner of a frame, with the pull towards it. */
private const val CORNER = "M20 11v9h-9 M20 20l-8-8"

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vivac.launcher.apps.AppFace
import dev.vivac.launcher.apps.InstalledApp
import dev.vivac.launcher.apps.LocalDots
import dev.vivac.launcher.petate.Pack
import dev.vivac.launcher.theme.AppTile
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/** The space between widgets on the grid, across and down. */
private val GAP = 12.dp

/** What the widget grid needs from outside: live views from the host, and what edit mode does. */
class WidgetDeck(
    /** The widget's live view (Android's AppWidgetHostView), or null when its app is gone; a held finger calls the last argument. */
    val view: (Context, Int, () -> Unit) -> View?,
    /** Tells a widget's view the size it is drawn at, in dp. */
    val resizeView: (View, Float, Float) -> Unit,
    val label: (Int) -> String,
    val editing: Boolean,
    val pageCount: Int,
    val onResize: (id: Int, cols: Int, rows: Int) -> Unit,
    /** Moves a widget one page back (-1) or forth (+1). */
    val onShift: (id: Int, by: Int) -> Unit,
    val onRemove: (Int) -> Unit,
    /** Holding a widget outside edit mode: its card. */
    val onMenu: (Int) -> Unit,
)

/** The apps a ladera can show, and what tapping or holding one does. */
class AppShelf(
    val apps: List<InstalledApp>,
    val onOpen: (String) -> Unit,
    val onMenu: (String) -> Unit,
)

/**
 * A page on the four-column grid, row by row (see [Grid.lines]): widgets in the cells they span, apps one cell
 * each. One Layout for the whole page, so a widget keeps its live view when it changes row.
 */
@Composable
internal fun PageGrid(page: Page, pageIndex: Int, deck: WidgetDeck, shelf: AppShelf) {
    val byPackage = shelf.apps.associateBy { it.packageName }
    // An app hidden or gone since it was shelved takes no cell.
    val items = page.items.filter { it !is Shelved || it.packageName in byPackage }
    if (items.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cell = (maxWidth.value - GAP.value * (Grid.COLUMNS - 1)) / Grid.COLUMNS
        val lines = Grid.lines(items)
        Layout(
            content = {
                items.forEach { item ->
                    when (item) {
                        is Placed -> key("w${item.id}") { WidgetCard(item, cell, pageIndex, deck) }
                        is Shelved -> key("a${item.packageName}") { AppCell(byPackage.getValue(item.packageName), cell, shelf) }
                    }
                }
            },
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

/** An app on a ladera: its tile, one cell wide. */
@Composable
private fun AppCell(app: InstalledApp, cellDp: Float, shelf: AppShelf) {
    AppTile(
        label = app.label,
        background = Ink.surface,
        border = Ink.field,
        onClick = { shelf.onOpen(app.packageName) },
        onLongClick = { shelf.onMenu(app.packageName) },
        dot = app.packageName in LocalDots.current,
        modifier = Modifier.width(cellDp.dp),
    ) { AppFace(app, Ink.tileTones[Pack.toneIndex(app, Ink.tileTones.size)]) }
}

/** A placed widget, drawn by its app inside a vivac card; holding it opens its card, and in edit mode its handles cover it. */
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
                factory = { ctx -> deck.view(ctx, w.id) { deck.onMenu(w.id) } ?: android.widget.Space(ctx) },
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
 * move it a page back or forth, remove it, or drag the corner to resize it in whole cells.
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
        EditButton(CHEVRON_LEFT, "Mover a la página anterior", pageIndex > 0, Ink.text, Modifier.align(Alignment.TopStart)) {
            deck.onShift(w.id, -1)
        }
        EditButton(CHEVRON_RIGHT, "Mover a la página siguiente", pageIndex < deck.pageCount - 1, Ink.text, Modifier.align(Alignment.TopEnd)) {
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

/** Shown while widgets are being arranged: what is going on, and the way out. */
@Composable
internal fun EditBar(onDone: () -> Unit, modifier: Modifier) {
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

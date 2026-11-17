package dev.vivac.launcher.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import dev.vivac.launcher.campamento.Grid
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.apps.AppFace
import dev.vivac.launcher.apps.InstalledApp
import dev.vivac.launcher.petate.Pack
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type

/** A placed widget as the Campamento menu lists it. */
data class PlacedWidget(val id: Int, val label: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VivacSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Ink.surface,
        contentColor = Ink.text,
        scrimColor = Ink.deep.copy(alpha = 0.6f),
        dragHandle = { Box(Modifier.padding(top = 10.dp).size(width = 36.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(Ink.borderControl)) },
    ) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) { content() }
    }
}

/** What the long-press menu knows about the page it was opened from. */
data class PageMenu(
    /** The page's place: 0 is the Campamento, 1 onwards the laderas. */
    val page: Int,
    val placed: List<PlacedWidget>,
    /** How many apps are on it. */
    val apps: Int = 0,
) {
    val title: String get() = pageName(page)
    /** Only laderas can be taken away, never the Campamento. */
    val removable: Boolean get() = page > 0
}

/** Long press on a home page's background: widgets for this page, the laderas themselves, and dots. */
@Composable
fun CampMenuSheet(
    page: PageMenu,
    dotsAllowed: Boolean,
    onAdd: () -> Unit,
    onNewPage: () -> Unit,
    onRemovePage: () -> Unit,
    onEdit: () -> Unit,
    onRemove: (Int) -> Unit,
    onAllowDots: () -> Unit,
    onDismiss: () -> Unit,
) {
    VivacSheet(onDismiss) {
        Text(page.title, style = Type.section, modifier = Modifier.padding(bottom = 8.dp).semantics { heading() })
        Row52("Añadir widget aquí", Glyph.PLUS, Ink.accentText, onAdd)
        Row52("Nueva ladera", Glyph.LADERA, Ink.accentText, onNewPage)
        if (page.placed.isNotEmpty()) Row52("Ordenar widgets", Glyph.GRID, Ink.accentText, onEdit)
        if (page.removable) {
            Row52("Quitar esta ladera", Glyph.LADERA, REMOVE, onRemovePage)
            Text(
                removalNote(page.placed.size, page.apps),
                style = Type.small,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
            )
        }
        page.placed.forEach { w -> Row52("Quitar «${w.label}»", Glyph.SQUARE, REMOVE) { onRemove(w.id) } }
        if (!dotsAllowed) {
            Row52("Activar puntos de aviso", Glyph.DOT, Ink.accentText, onAllowDots)
            Text(
                "Android pide darle a vivac acceso a las notificaciones. vivac solo mira de qué app es cada aviso, nunca su texto.",
                style = Type.small,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp),
            )
        }
    }
}

/** What else goes when a ladera is taken away: its widgets do, its apps stay in the Petate. */
internal fun removalNote(widgets: Int, apps: Int): String {
    val gone = when (widgets) {
        0 -> null
        1 -> "Se quita también su widget."
        else -> "Se quitan también sus $widgets widgets."
    }
    val kept = if (apps > 0) "Sus apps siguen en el petate." else null
    return listOfNotNull(gone, kept).joinToString(" ").ifEmpty { "Está vacía." }
}

/** The colour of taking something away. */
private val REMOVE = Color(0xFFBD6161)

@Composable
fun WidgetPickerSheet(options: List<WidgetOption>, onPick: (WidgetOption) -> Unit, onDismiss: () -> Unit) {
    VivacSheet(onDismiss) {
        Text("Añadir widget", style = Type.section, modifier = Modifier.semantics { heading() })
        Text("${options.size} widgets de tus apps", style = Type.mono, modifier = Modifier.padding(bottom = 8.dp))
        LazyColumn(Modifier.heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(options, key = { it.key }) { option ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button, onClickLabel = "Añadir ${option.label}") { onPick(option) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val app = InstalledApp(option.appLabel, option.appPackage, isSystem = false)
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Ink.field), contentAlignment = Alignment.Center) {
                        AppFace(app, Ink.tileTones[Pack.toneIndex(app, Ink.tileTones.size)])
                    }
                    Column(Modifier.weight(1f)) {
                        Text(option.label, style = Type.body)
                        Text(option.appLabel, style = Type.small)
                    }
                    if (option.cells.isNotEmpty()) Text(option.cells, style = Type.mono)
                }
            }
        }
    }
}

@Composable
private fun Row52(label: String, glyph: String, glyphColor: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LineIcon(glyph, glyphColor, 20.dp)
        Text(label, style = Type.body)
    }
}

/** Where a page sits, in words: the Campamento, or the ladera's number. */
fun pageName(page: Int) = if (page == 0) "Campamento" else "Ladera $page"

/**
 * Long press on a widget: its card. Its size in cells, its place among the things on its page, which page it
 * is on (or a new ladera), and taking it away.
 */
@Composable
fun WidgetMenuSheet(
    label: String,
    cols: Int,
    rows: Int,
    page: Int,
    pages: Int,
    first: Boolean,
    last: Boolean,
    onResize: (cols: Int, rows: Int) -> Unit,
    onShift: (Int) -> Unit,
    onMove: (Int) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    VivacSheet(onDismiss) {
        Text("WIDGET · ${pageName(page).uppercase()}", style = Type.cota.copy(fontSize = 10.sp))
        Text(label, style = Type.title.copy(fontSize = 26.sp, lineHeight = 30.sp), modifier = Modifier.padding(bottom = 10.dp).semantics { heading() })

        Caption("ANCHURA")
        Stepper(
            value = if (cols == 1) "1 columna" else "$cols columnas",
            less = "Más estrecho" to (cols > 1),
            more = "Más ancho" to (cols < Grid.COLUMNS),
            onLess = { onResize(cols - 1, rows) },
            onMore = { onResize(cols + 1, rows) },
        )

        Caption("ALTURA")
        Stepper(
            value = if (rows == 1) "1 fila" else "$rows filas",
            less = "Más bajo" to (rows > 1),
            more = "Más alto" to (rows < Grid.MAX_ROWS),
            onLess = { onResize(cols, rows - 1) },
            onMore = { onResize(cols, rows + 1) },
        )

        Caption("ORDEN EN LA PÁGINA")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Antes", on = false, enabled = !first, modifier = Modifier.weight(1f)) { onShift(-1) }
            Choice("Después", on = false, enabled = !last, modifier = Modifier.weight(1f)) { onShift(+1) }
        }

        Caption("LLEVAR A")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(pages) { p -> Choice(pageName(p), on = p == page, enabled = p != page) { onMove(p) } }
            Choice("Ladera nueva", on = false, enabled = true) { onMove(pages) }
        }

        Box(Modifier.padding(top = 14.dp)) {
            Row52("Quitar del campamento", Glyph.SQUARE, Ink.accentText, onRemove)
        }
    }
}

/** One size, in words, between its minus and plus steps; each step is named for TalkBack and dims at the limit. */
@Composable
private fun Stepper(value: String, less: Pair<String, Boolean>, more: Pair<String, Boolean>, onLess: () -> Unit, onMore: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Step(Glyph.MINUS, less.first, enabled = less.second, onClick = onLess)
        Text(value, style = Type.figure.copy(fontSize = 20.sp), modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Step(Glyph.PLUS, more.first, enabled = more.second, onClick = onMore)
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = Type.cota.copy(fontSize = 10.sp), modifier = Modifier.padding(top = 12.dp, bottom = 6.dp).semantics { heading() })
}

/** A round 48dp step button, its glyph named for TalkBack. */
@Composable
private fun Step(glyph: String, name: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .border(1.dp, if (enabled) Ink.borderControl else Ink.field, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) { LineIcon(glyph, if (enabled) Ink.text else Ink.borderControl, 22.dp) }
}

/** A pill choice: coral when it is where things are, outlined otherwise; dimmed when it would do nothing. */
@Composable
private fun Choice(text: String, on: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (on) Ink.primary else Ink.surface)
            .border(1.dp, if (on) Ink.primary else if (enabled) Ink.borderControl else Ink.field, RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
            color = when { on -> Ink.onPrimary; enabled -> Ink.text; else -> Ink.borderControl },
        )
    }
}

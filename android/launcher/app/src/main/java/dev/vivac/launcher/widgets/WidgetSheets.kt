package dev.vivac.launcher.widgets

import androidx.compose.foundation.background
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
    /** "Campamento" for the first page, "Pantalla N" for the others. */
    val title: String,
    /** Only pages after the Campamento can be taken away. */
    val removable: Boolean,
    val placed: List<PlacedWidget>,
)

/** Long press on a home screen's background: widgets for this screen, screens themselves, and dots. */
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
        Row52("Nueva pantalla", PAGES, Ink.accentText, onNewPage)
        if (page.placed.isNotEmpty()) Row52("Ordenar widgets", Glyph.GRID, Ink.accentText, onEdit)
        if (page.removable) {
            Row52("Quitar esta pantalla", PAGES, REMOVE, onRemovePage)
            val count = page.placed.size
            Text(
                when (count) {
                    0 -> "Está vacía."
                    1 -> "Se quita también su widget."
                    else -> "Se quitan también sus $count widgets."
                },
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

/** The colour of taking something away. */
private val REMOVE = Color(0xFFBD6161)

/** Two screens, one behind the other. */
private const val PAGES = "M4 7h11v13H4z M8 4h12v13"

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

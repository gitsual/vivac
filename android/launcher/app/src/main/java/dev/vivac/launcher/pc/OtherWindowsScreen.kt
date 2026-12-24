package dev.vivac.launcher.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type
import kotlin.math.roundToInt

/** What is being carried to another desktop: the window and where on the screen the finger is. */
private data class Carry(val win: NativeWindow, val title: String, val at: Offset)

private fun NativeWindow.name() = title.ifEmpty { cls }

/**
 * The computer's windows by desktop, behind the «Otras ventanas» button of page -3: ten pills for the ten desktops of the
 * set in view (the one open is the inverted block, one that needs you is lit) and under them its windows as cards. A
 * computer that tells of the other ten too (`caps.rest`) gets all twenty, in four rows of five, and no button to trade
 * the sets: every desktop is already there. A card shows the window's title and
 * class, never terminal text (the one terminal of the phone is the session screen's). A tap on a card focuses the window on
 * the computer, the cross closes it, the dots handle is carried to a pill to move it there. "Ver 1–10" swaps the two sets,
 * also while a window is held over it. Looking at a pill sends nothing.
 */
@Composable
fun OtherWindowsScreen(
    model: Workspaces,
    online: Boolean,
    onFocus: (String) -> Unit,
    onClose: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    onSwap: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val base = model.set
    var picked by remember(base) { mutableStateOf<Int?>(null) }
    val all = model.caps?.rest == true
    val desks = if (all) (1..20).toList() else (base until base + 10).toList()
    val viewing = picked ?: model.shown.takeIf { it in desks } ?: base
    val occupied = model.occupied()
    val sessions = if (online) model.shownSessions().groupBy { it.ws } else emptyMap()

    var origin by remember { mutableStateOf(Offset.Zero) }
    val pills = remember { mutableMapOf<Int, Rect>() }
    var swap by remember { mutableStateOf<Rect?>(null) }
    var carry by remember { mutableStateOf<Carry?>(null) }
    var hover by remember { mutableStateOf<Int?>(null) }
    var overSwap by remember { mutableStateOf(false) }
    // The window being carried stays listed when the desktop in view changes under it, or the finger would lose it.
    val windows = if (!online) emptyList() else model.windows(viewing).let { here -> carry?.win?.takeIf { c -> here.none { it.addr == c.addr } }?.let { here + it } ?: here }
    val other = if (base == 11) "1–10" else "11–20"

    fun letGo() { carry = null; hover = null; overSwap = false }

    fun hit(at: Offset) {
        val onButton = swap?.contains(at) == true
        if (online && onButton && !overSwap) { onSwap(); pills.clear() } // the new pills report their places as they come
        overSwap = onButton
        hover = pills.entries.firstOrNull { it.value.contains(at) }?.key
    }

    Box(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(48.dp).clip(Round).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
                    contentAlignment = Alignment.Center,
                ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
                Column(Modifier.weight(1f)) {
                    Text("Otras ventanas", style = Type.section)
                    Text(if (carry != null) "SUELTA EN UN ESCRITORIO" else "escritorios ${desks.first()}–${desks.last()}", style = Type.cota.copy(color = if (carry != null) Ink.accentText else Ink.textMuted))
                }
                if (!all) Row(
                    Modifier
                        .heightIn(min = 48.dp)
                        .onGloballyPositioned { swap = it.boundsInRoot() }
                        .clip(Round)
                        .border(1.dp, if (overSwap) Ink.primary else Ink.borderControl, Round)
                        .clickable(enabled = online, role = Role.Button) { onSwap(); pills.clear() }
                        .semantics { contentDescription = "Ver los escritorios $other" }
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineIcon(Glyph.SWAP, Ink.text, 20.dp)
                    Text("Ver $other", style = Type.label)
                }
            }
            for (row in desks.chunked(5)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (id in row) key(id) {
                        val target = carry != null && hover == id
                        val active = id == viewing && !target
                        val has = id in occupied
                        val kind = SessionModel.attention(sessions[id].orEmpty())
                        val drawn = deskStyle(kind, id == viewing, target)
                        // A plain pill keeps its thin outline, the only one of the three places that has one.
                        val style = if (kind == Attention.NONE && !active && !target) drawn.copy(border = Ink.borderControl, borderWidth = 1.dp) else drawn
                        Box(
                            Modifier
                                .weight(1f)
                                .height(48.dp)
                                .onGloballyPositioned { pills[id] = it.boundsInRoot() }
                                .deskFrame(style, Round)
                                .clickable(enabled = online, role = Role.Tab) { picked = id }
                                .semantics { contentDescription = "Escritorio $id" + deskSuffix(kind); selected = active; this[DeskStyleKey] = style },
                            contentAlignment = Alignment.Center,
                        ) {
                            val muted = !has && style.fill == Ink.field
                            Text("$id" + if (has) " •" else "", style = Type.label.copy(color = if (muted) Ink.textMuted else style.content), maxLines = 1)
                            DeskMarkIcon(style, Modifier.align(Alignment.TopEnd).padding(4.dp))
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (w in windows) key(w.addr) {
                    val chosen = w.addr == model.focus
                    var handleAt by remember(w.addr) { mutableStateOf(Offset.Zero) }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 72.dp)
                            .alpha(if (carry?.win?.addr == w.addr) 0.3f else 1f)
                            .clip(Round)
                            .background(Ink.surface)
                            .border(1.dp, if (chosen) Ink.primary else Ink.borderControl, Round)
                            .padding(start = 16.dp, end = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clickable(enabled = online, role = Role.Button) { onFocus(w.addr) }
                                .semantics { contentDescription = "Ir a ${w.name()}"; selected = chosen },
                            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                        ) {
                            Text(w.name(), style = Type.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (chosen) Text("Seleccionada", style = Type.label.copy(color = Ink.onPrimary), maxLines = 1, modifier = Modifier.background(Ink.primary).padding(horizontal = 6.dp, vertical = 1.dp))
                                Text(w.cls, style = Type.mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Box(
                            Modifier
                                .size(48.dp)
                                .onGloballyPositioned { handleAt = it.positionInRoot() }
                                .semantics { contentDescription = "Llevar ${w.name()} a otro escritorio" }
                                .pointerInput(w.addr, online) {
                                    if (!online) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = { at -> val root = handleAt + at; carry = Carry(w, w.name(), root); hit(root) },
                                        onDrag = { change, delta ->
                                            change.consume()
                                            carry?.let { c -> val next = c.at + delta; carry = c.copy(at = next); hit(next) }
                                        },
                                        onDragEnd = {
                                            val c = carry
                                            val to = hover
                                            val from = c?.let { model.deskOf(it.win.addr) }
                                            if (c != null && to != null && to != from) onMove(c.win.addr, to)
                                            letGo()
                                        },
                                        onDragCancel = ::letGo,
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) { LineIcon(Glyph.MORE, Ink.textMuted, 24.dp) }
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(Round)
                                .clickable(enabled = online, role = Role.Button) { onClose(w.addr) }
                                .semantics { contentDescription = "Cerrar ${w.name()}" },
                            contentAlignment = Alignment.Center,
                        ) { LineIcon(Glyph.CLOSE, Ink.textMuted, 20.dp) }
                    }
                }
                if (!online) Text("Buscando el ordenador…", style = Type.section, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
                else if (windows.isEmpty()) Text("Escritorio $viewing vacío", style = Type.small, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(24.dp))
            }
        }
        carry?.let { c ->
            Box(
                Modifier
                    .offset { IntOffset((c.at.x - origin.x - 84.dp.toPx()).roundToInt(), (c.at.y - origin.y - 28.dp.toPx()).roundToInt()) }
                    .size(168.dp, 56.dp)
                    .clip(Round)
                    .background(Ink.raised)
                    .border(2.dp, Ink.primary, Round)
                    .padding(horizontal = 14.dp)
                    .testTag("native:ghost"),
                contentAlignment = Alignment.CenterStart,
            ) { Text(c.title, style = Type.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

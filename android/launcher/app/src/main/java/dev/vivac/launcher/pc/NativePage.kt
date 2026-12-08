package dev.vivac.launcher.pc

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What is being carried to another desktop: the window and where on the page the finger is. */
private data class Carry(val win: NativeWindow, val title: String, val at: Offset) { val addr get() = win.addr }

/**
 * The computer's workspaces as a page of vivac's own: ten pills for the ten desktops (a dot where something is
 * open), and under them the windows of the one in view as cards. A tap on a card's header focuses its window on the
 * computer, the cross closes it, the six dots are carried to a pill to move it there, and a tap on the card's body asks
 * for one picture of the window ([picture]; never streamed). "Ver 1–10" swaps the two sets on the computer and shows the one that becomes the phone's.
 */
@Composable
fun NativePage(
    model: Workspaces,
    /** Asks the computer to trade the two sets of desktops; what is in view follows the set it answers with. */
    onSwap: () -> Unit,
    onFocus: (String) -> Unit,
    onClose: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    picture: suspend (String) -> ByteArray?,
    modifier: Modifier = Modifier,
) {
    val base = model.set
    var picked by remember(base) { mutableStateOf<Int?>(null) }
    val viewing = picked ?: model.shown.takeIf { it in base until base + 10 } ?: base
    val occupied = model.occupied()
    val pictures = remember { mutableStateMapOf<String, androidx.compose.ui.graphics.ImageBitmap?>() }
    val unseen = remember { mutableStateMapOf<String, Boolean>() }
    val scope = rememberCoroutineScope()

    var origin by remember { mutableStateOf(Offset.Zero) }
    val pills = remember { mutableMapOf<Int, Rect>() }
    var swap by remember { mutableStateOf<Rect?>(null) }
    var carry by remember { mutableStateOf<Carry?>(null) }
    // The window being carried stays in the list when the desktop in view changes under it, or the finger would lose it.
    val windows = model.windows(viewing).let { here -> carry?.win?.takeIf { c -> here.none { it.addr == c.addr } }?.let { here + it } ?: here }
    var hover by remember { mutableStateOf<Int?>(null) }
    var overSwap by remember { mutableStateOf(false) }

    fun letGo() { carry = null; hover = null; overSwap = false }

    fun hit(at: Offset) {
        val onButton = swap?.contains(at) == true
        if (onButton && !overSwap) { onSwap(); pills.clear() } // the new pills report their places as they come
        overSwap = onButton
        hover = pills.entries.firstOrNull { it.value.contains(at) }?.key
    }

    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                val label = if (carry != null) "Suelta en un escritorio" else "Ordenador · ${base}–${base + 9}"
                Text(label.uppercase(), style = Type.cota.copy(color = if (carry != null) Ink.accentText else Ink.textMuted))
                val rangeLabel = "${if (base == 11) 1 else 11}–${if (base == 11) 10 else 20}"
                Text(
                    "Ver $rangeLabel",
                    style = Type.label,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .onGloballyPositioned { swap = it.boundsInRoot() }
                        .semantics { contentDescription = "Ver los escritorios $rangeLabel" }
                        .background(Ink.field, RoundedCornerShape(14.dp))
                        .border(1.dp, if (overSwap) Ink.primary else Ink.borderControl, RoundedCornerShape(14.dp))
                        .clickable { onSwap(); pills.clear() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                )
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (id in base until base + 10) androidx.compose.runtime.key(id) {
                    val target = carry != null && hover == id
                    val active = id == viewing && !target
                    val has = id in occupied
                    Column(
                        Modifier
                            .weight(1f)
                            .height(44.dp)
                            .onGloballyPositioned { pills[id] = it.boundsInRoot() }
                            .scale(if (target) 1.12f else 1f)
                            .semantics { contentDescription = "Escritorio $id" + if (active) ", abierto" else "" }
                            .background(if (target) Ink.raised else if (active) Ink.primary else Ink.field, RoundedCornerShape(12.dp))
                            .border(if (target) 2.dp else 1.dp, if (target) Ink.primary else if (active) Ink.primary else Ink.field, RoundedCornerShape(12.dp))
                            .clickable { picked = id },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Text("$id", style = Type.label.copy(color = if (active) Ink.onPrimary else if (has) Ink.text else Ink.textMuted), maxLines = 1)
                        Box(Modifier.size(4.dp).background(if (has) (if (active) Ink.onPrimary else Ink.primary) else androidx.compose.ui.graphics.Color.Transparent, CircleShape))
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (w in windows) androidx.compose.runtime.key(w.addr) {
                    var handleAt by remember(w.addr) { mutableStateOf(Offset.Zero) }
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .alpha(if (carry?.addr == w.addr) 0.3f else 1f)
                            .background(Ink.surface, RoundedCornerShape(28.dp))
                            .border(1.dp, Ink.field, RoundedCornerShape(28.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier.weight(1f).clickable { onFocus(w.addr) }.semantics { contentDescription = "Ir a ${w.title.ifEmpty { w.cls }}" },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.size(40.dp).background(Ink.field, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                                    Text(">_", style = Type.mono.copy(color = Ink.accentText))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(w.title.ifEmpty { w.cls }, style = Type.body.copy(fontSize = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(w.cls, style = Type.mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .onGloballyPositioned { handleAt = it.positionInRoot() }
                                    .semantics { contentDescription = "Llevar ${w.title.ifEmpty { w.cls }} a otro escritorio" }
                                    .background(Ink.field, RoundedCornerShape(14.dp))
                                    .border(1.dp, Ink.borderControl, RoundedCornerShape(14.dp))
                                    .pointerInput(w.addr) {
                                        detectDragGestures(
                                            onDragStart = { at -> val root = handleAt + at; carry = Carry(w, w.title.ifEmpty { w.cls }, root); hit(root) },
                                            onDrag = { change, delta ->
                                                change.consume()
                                                carry?.let { c -> val next = c.at + delta; carry = c.copy(at = next); hit(next) }
                                            },
                                            onDragEnd = {
                                                val c = carry
                                                val to = hover
                                                if (c != null && to != null) onMove(c.addr, to)
                                                letGo()
                                            },
                                            onDragCancel = ::letGo,
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("⋮⋮", style = Type.label.copy(color = Ink.textMuted))
                            }
                            Box(
                                Modifier
                                    .width(44.dp)
                                    .height(52.dp)
                                    .semantics { contentDescription = "Cerrar ${w.title.ifEmpty { w.cls }}" }
                                    .clickable { onClose(w.addr) },
                                contentAlignment = Alignment.Center,
                            ) { Text("✕", style = Type.body.copy(color = Ink.textMuted)) }
                        }
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(Ink.deep, RoundedCornerShape(20.dp))
                                .clickable {
                                    scope.launch {
                                        // A window on a desktop that is not in view: bring the desktop first.
                                        if (viewing != model.shown) onFocus(w.addr)
                                        val bytes = picture(w.addr)
                                        val bitmap = bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                                        pictures[w.addr] = bitmap?.asImageBitmap()
                                        unseen[w.addr] = bitmap == null
                                    }
                                }
                                .padding(12.dp)
                                .testTag("native:body:${w.addr}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            val shot = pictures[w.addr]
                            if (shot != null) Image(shot, contentDescription = "Ventana ${w.title}", Modifier.fillMaxSize())
                            else Text(if (unseen[w.addr] == true) "Sin imagen" else "Toca para ver la ventana", style = Type.small, textAlign = TextAlign.Center)
                        }
                    }
                }
                if (windows.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Escritorio $viewing vacío", style = Type.section, textAlign = TextAlign.Center)
                    Text("Lo que abras en él en el ordenador sale aquí.", style = Type.small, textAlign = TextAlign.Center)
                }
            }
        }
        carry?.let { c ->
            Box(
                Modifier
                    .offset { IntOffset((c.at.x - origin.x - 84.dp.toPx()).roundToInt(), (c.at.y - origin.y - 28.dp.toPx()).roundToInt()) }
                    .size(168.dp, 56.dp)
                    .background(Ink.raised, RoundedCornerShape(20.dp))
                    .border(1.5.dp, Ink.primary, RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp)
                    .testTag("native:ghost"),
                contentAlignment = Alignment.CenterStart,
            ) { Text(c.title, style = Type.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

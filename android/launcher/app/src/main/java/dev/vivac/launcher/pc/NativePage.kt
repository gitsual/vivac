package dev.vivac.launcher.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type
import kotlin.math.roundToInt

/** What is being carried to another desktop: the window and where on the page the finger is. */
private data class Carry(val win: NativeWindow, val title: String, val at: Offset) { val addr get() = win.addr }

/**
 * The computer's workspaces as a page of vivac's own: ten pills for the ten desktops (a dot where something is
 * open), and under them the windows of the one in view as cards. A tap on a card's header focuses its window on the
 * computer, the cross closes it, the six dots are carried to a pill to move it there. A card's body is the text its
 * terminal shows ([Workspaces.text], the last lines that fit), or the app and title of a window that is not one; never
 * a picture. "Ver 1–10" swaps the two sets on the computer and shows the one that becomes the phone's. Above it all,
 * one thin bar: the route, then the "Pantalla" and "Ordenador" switches (each only with its callback).
 */
@Composable
fun NativePage(
    model: Workspaces,
    /** Asks the computer to trade the two sets of desktops; what is in view follows the set it answers with. */
    onSwap: () -> Unit,
    onFocus: (String) -> Unit,
    onClose: (String) -> Unit,
    onMove: (String, Int) -> Unit,
    /** Which desktop the page looks at now (the shown one at first, then each pill); the computer sends that one's text. */
    onViewing: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
    /** The way to the computer ("USB", "Wi‑Fi", "Tailscale"), in the bar's chip; null, no chip. */
    route: String? = null,
    /** Whether the phone is the computer's extra screen, as far as vivac knows. */
    screenOn: Boolean = false,
    /** Turns the phone's screen mode on the computer on or off; null hides that switch. */
    setScreen: ((Boolean) -> Unit)? = null,
    /** Switches the whole computer link off; null hides that switch. */
    setLink: ((Boolean) -> Unit)? = null,
    /** Whether the computer answers; if not, the page is there but disabled, apart from its switches. */
    online: Boolean = true,
    /** Whether the computer link is switched on (the "Ordenador" switch); off, the route chip says so and nothing is looked for. */
    link: Boolean = true,
) {
    val base = model.set
    var picked by remember(base) { mutableStateOf<Int?>(null) }
    val viewing = picked ?: model.shown.takeIf { it in base until base + 10 } ?: base
    val occupied = model.occupied()
    LaunchedEffect(viewing) { onViewing(viewing) }

    var origin by remember { mutableStateOf(Offset.Zero) }
    val pills = remember { mutableMapOf<Int, Rect>() }
    var swap by remember { mutableStateOf<Rect?>(null) }
    var carry by remember { mutableStateOf<Carry?>(null) }
    // The window being carried stays in the list when the desktop in view changes under it, or the finger would lose it.
    val windows = if (!online) emptyList() else model.windows(viewing).let { here -> carry?.win?.takeIf { c -> here.none { it.addr == c.addr } }?.let { here + it } ?: here }
    var hover by remember { mutableStateOf<Int?>(null) }
    var overSwap by remember { mutableStateOf(false) }

    fun letGo() { carry = null; hover = null; overSwap = false }

    fun hit(at: Offset) {
        val onButton = swap?.contains(at) == true
        if (online && onButton && !overSwap) { onSwap(); pills.clear() } // the new pills report their places as they come
        overSwap = onButton
        hover = pills.entries.firstOrNull { it.value.contains(at) }?.key
    }

    Box(modifier.onGloballyPositioned { origin = it.positionInRoot() }) {
        Column(Modifier.fillMaxSize()) {
            if (route != null || !link || setScreen != null || setLink != null) Row(
                Modifier.fillMaxWidth().height(40.dp).background(Ink.deep.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                    .padding(start = 8.dp, end = 2.dp).testTag("pc:switches"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val chip = if (!link) "Apagado" else route
                if (chip != null) Text(
                    chip,
                    style = Type.cota.copy(color = if (link) Ink.okText else Ink.textMuted),
                    modifier = Modifier.border(1.dp, if (link) Ink.ok else Ink.borderControl, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 1.dp),
                )
                // The screen mode is the computer's to switch, so it waits for it.
                if (setScreen != null) BarToggle("Pantalla", "Pantalla del móvil", screenOn, setScreen, Modifier.weight(1f), enabled = online)
                if (setLink != null) {
                    Box(Modifier.width(1.dp).height(20.dp).background(Ink.field))
                    BarToggle("Ordenador", "Conexión con el ordenador", link, setLink, Modifier.weight(1f))
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().alpha(if (online) 1f else 0.4f)) {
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
                        .clickable(enabled = online) { onSwap(); pills.clear() }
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
                            .clickable(enabled = online) { picked = id },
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
                    val chosen = w.addr == model.focus
                    var handleAt by remember(w.addr) { mutableStateOf(Offset.Zero) }
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .alpha(if (carry?.addr == w.addr) 0.3f else 1f)
                            .background(Ink.surface, RoundedCornerShape(28.dp))
                            .border(if (chosen) 2.dp else 1.dp, if (chosen) Ink.primary else Ink.field, RoundedCornerShape(28.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier.weight(1f).clickable(enabled = online) { onFocus(w.addr) }.semantics { contentDescription = "Ir a ${w.title.ifEmpty { w.cls }}"; selected = chosen },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.size(40.dp).background(Ink.field, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
                                    Text(">_", style = Type.mono.copy(color = toneOf(w)))
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(w.title.ifEmpty { w.cls }, style = Type.body.copy(fontSize = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (chosen) {
                                            Text(
                                                "Seleccionada",
                                                style = Type.label.copy(color = Ink.onPrimary),
                                                maxLines = 1,
                                                modifier = Modifier.background(Ink.primary, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                        Text(w.cls, style = Type.mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Box(
                                Modifier
                                    .size(52.dp)
                                    .onGloballyPositioned { handleAt = it.positionInRoot() }
                                    .semantics { contentDescription = "Llevar ${w.title.ifEmpty { w.cls }} a otro escritorio" }
                                    .background(Ink.field, RoundedCornerShape(14.dp))
                                    .border(1.dp, Ink.borderControl, RoundedCornerShape(14.dp))
                                    .pointerInput(w.addr, online) {
                                        if (!online) return@pointerInput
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
                                    .clickable(enabled = online) { onClose(w.addr) },
                                contentAlignment = Alignment.Center,
                            ) { Text("✕", style = Type.body.copy(color = Ink.textMuted)) }
                        }
                        BoxWithConstraints(
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(Ink.deep, RoundedCornerShape(20.dp))
                                .padding(12.dp)
                                .semantics(mergeDescendants = true) {}
                                .testTag("native:body:${w.addr}"),
                            contentAlignment = if (model.text[w.addr] != null) Alignment.BottomStart else Alignment.Center,
                        ) {
                            val lines = model.text[w.addr]
                            if (lines != null) {
                                // The tail of the screen is what matters: every line wrapped to the card's width (a mono glyph is
                                // 0.6 em wide), then as many of the last rows as fit inside the padding; the bottom is the prompt.
                                val density = LocalDensity.current
                                val style = Type.mono
                                val glyph = with(density) { style.fontSize.toPx() * 0.6f }
                                val rowPx = with(density) { style.lineHeight.toPx() }
                                val cols = (with(density) { (maxWidth - 24.dp).toPx() } / glyph).toInt().coerceAtLeast(1)
                                val fit = (with(density) { (maxHeight - 24.dp).toPx() } / rowPx).toInt().coerceAtLeast(1)
                                val tone = toneOf(w)
                                Text(
                                    buildAnnotatedString {
                                        tailRows(lines, cols, fit).forEachIndexed { i, line ->
                                            if (i > 0) append("\n")
                                            val (prompt, rest) = promptSplit(line)
                                            withStyle(SpanStyle(color = tone)) { append(prompt) }
                                            append(rest)
                                        }
                                    },
                                    Modifier.fillMaxWidth(),
                                    style = style.copy(color = Ink.text),
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                )
                            } else Text(listOf(w.cls, w.title).filter { it.isNotEmpty() }.joinToString(" · "), style = Type.small, textAlign = TextAlign.Center)
                        }
                    }
                }
                if (windows.isEmpty()) Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!online) {
                        Text(if (link) "Buscando el ordenador…" else "Conexión con el ordenador apagada", style = Type.section, textAlign = TextAlign.Center)
                        if (!link) Text("Enciende «Ordenador» arriba para volver a conectar.", style = Type.small, textAlign = TextAlign.Center)
                    } else {
                        Text("Escritorio $viewing vacío", style = Type.section, textAlign = TextAlign.Center)
                        Text("Lo que abras en él en el ordenador sale aquí.", style = Type.small, textAlign = TextAlign.Center)
                    }
                }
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

/** The colour of a terminal window: Claude Code's coral, a shell's green, anything else glacier blue. */
private fun toneOf(w: NativeWindow): Color = when {
    "claude" in w.title.lowercase() || "claude" in w.cls.lowercase() || w.title.startsWith("✳") -> Ink.tileTones[1]
    w.cls.lowercase().contains("kitty") -> Ink.tileTones[3]
    else -> Ink.tileTones[2]
}

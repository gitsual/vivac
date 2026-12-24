package dev.vivac.launcher.pc

import androidx.compose.ui.layout.layout
import dev.vivac.launcher.ui.HALO_REACH
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.core.PageView
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type
import dev.vivac.launcher.ui.AgentState
import dev.vivac.launcher.ui.HeaderAction
import dev.vivac.launcher.ui.LinkBar
import dev.vivac.launcher.ui.LinkSwitch
import dev.vivac.launcher.ui.PageHeader
import dev.vivac.launcher.ui.PendingButton
import dev.vivac.launcher.ui.SessionRow

/**
 * Page -3, the computer's agent sessions: the pager rail, the header (with the swap of desktop sets), the thin link bar
 * (route, then the "Pantalla" and "Ordenador" switches, each only with its callback) and the sessions grouped by desktop,
 * most urgent first. The list holds no terminal: a row opens the session screen ([onOpen]); on a computer without the
 * session feed the rows are its plain kitty windows and a tap only focuses ([onFocus]). Offline the page stays, with
 * its controls disabled but the switches. With a computer that moves sessions (`caps.move`, [onMove]) the list is the
 * twenty desktops in order, the empty ones as outlined gaps between those that hold sessions: a row held and carried
 * onto any of them, empty or not, sends its session there, and the list scrolls when the finger nears its edges.
 */
@Composable
fun NativePage(
    model: Workspaces,
    /** The pages that exist, in pager order, for the rail. */
    views: List<PageView>,
    showPage: (Int) -> Unit,
    /** Asks the computer to trade the two sets of desktops; what is in view follows the set it answers with. */
    onSwap: () -> Unit,
    onOpen: (PcSession) -> Unit,
    onFocus: (String) -> Unit,
    onNewSession: () -> Unit,
    /** Opens the screen of the computer's other windows (desktops, move, close). */
    onOthers: () -> Unit,
    /** Opens the computer's touchpad and keyboard; null (no touchpad), no button. */
    onTouchpad: (() -> Unit)? = null,
    onGames: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** The way to the computer ("USB", "Wi‑Fi", "Tailscale"); null, no route. */
    route: String? = null,
    /** Whether the phone is the computer's extra screen, as far as vivac knows. */
    screenOn: Boolean = false,
    /** Turns the phone's screen mode on the computer on or off; null hides that switch. */
    setScreen: ((Boolean) -> Unit)? = null,
    /** Switches the whole computer link off; null hides that switch. */
    setLink: ((Boolean) -> Unit)? = null,
    /** Whether the computer answers; if not, the page is there but disabled, apart from its switches. */
    online: Boolean = true,
    /** Whether the computer link is switched on (the "Ordenador" switch). */
    link: Boolean = true,
    /** What was seen the last time the computer answered, shown greyed while it does not. */
    lastSeen: LastSeen? = null,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    /** Sends a session to a desktop of the computer (1–20). */
    onMove: (PcSession, Int) -> Unit = { _, _ -> },
    /** Closes a session's terminal on the computer, once the person confirmed it. */
    onClose: (PcSession) -> Unit = {},
) {
    val canClose = online && model.caps?.close == true && model.caps.send
    var closing by remember { mutableStateOf<PcSession?>(null) }
    closing?.let { s -> ClosePrompt(s.title, onCancel = { closing = null }) { closing = null; onClose(s) } }
    val sessions = if (online) model.shownSessions() else emptyList()
    val groups = SessionModel.group(sessions)
    val others = model.otherWindows()
    val other = if (model.set == 11) "1–10" else "11–20"
    val routeText = if (!link) "Apagado" else if (!online) "Buscando…" else route.orEmpty()
    val switches = listOfNotNull(
        setScreen?.let { LinkSwitch(Glyph.PHONE, "Pantalla", screenOn, enabled = online, description = "Pantalla del móvil", onChange = it) },
        setLink?.let { LinkSwitch(Glyph.PC, "Ordenador", link, description = "Conexión con el ordenador", onChange = it) },
    )
    val canMove = online && model.caps?.move == true && model.caps.send
    var origin by remember { mutableStateOf(Offset.Zero) }
    val places = remember { mutableMapOf<Int, Rect>() }
    var carry by remember { mutableStateOf<Pair<PcSession, Offset>?>(null) }
    /** The desktop whose place in the list (its block of sessions, or its gap) is under that point, if any. */
    fun deskAt(at: Offset): Int? = places.entries.firstOrNull { it.value.contains(at) }?.key
    val scroll = rememberScrollState()
    var view by remember { mutableStateOf(Rect.Zero) }
    var scrolled by remember { mutableStateOf(0) }
    val edge = with(LocalDensity.current) { EDGE_ZONE.toPx() }
    val speed = with(LocalDensity.current) { EDGE_SPEED.toPx() }
    val pull by remember(edge) { derivedStateOf { carry?.let { edgePull(it.second.y, view.top, view.bottom, edge) } ?: 0f } }
    // A carried session held near the top or the bottom of the list scrolls it, faster the nearer, until it ends.
    LaunchedEffect(pull > 0f, pull < 0f) {
        if (pull == 0f) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val moved = scroll.scrollBy(pull * speed * (now - last) / 1e9f)
            last = now
            if (moved == 0f) break
            scrolled++
        }
    }
    // Read again after each scrolled frame: the places moved under a finger that did not.
    val hover = scrolled.let { carry?.second?.let(::deskAt) }
    Box(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader(
            "Ordenador", if (carry != null) "SUELTA EN UN ESCRITORIO" else "escritorios ${model.set}–${model.set + 9}",
            HeaderAction(Glyph.SWAP, "Ver $other: cambiar los juegos de escritorios", enabled = online, onClick = onSwap),
        )
      // The list is as much wider than the page as the halo of a waiting session reaches, so its sides are not cut.
      Column(Modifier.weight(1f).onGloballyPositioned { view = it.boundsInRoot() }.widerBy(HALO_REACH).verticalScroll(scroll).padding(horizontal = HALO_REACH), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (route != null || !link || switches.isNotEmpty()) LinkBar(if (online) Glyph.WIFI else Glyph.NOWIFI, routeText, switches)
        if (onTouchpad != null) TouchpadButton(onTouchpad)
        if (onGames != null) GamesButton(onGames)
        Column(Modifier.alpha(if (online) 1f else 0.4f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!online) {
                Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (link) "Buscando el ordenador…" else "Conexión con el ordenador apagada", style = Type.section, textAlign = TextAlign.Center)
                    if (!link) Text("Enciende «Ordenador» arriba para volver a conectar.", style = Type.small, textAlign = TextAlign.Center)
                }
                if (lastSeen == null) Text("Sin sesiones guardadas", style = Type.small)
                else {
                    Text("Vistas por última vez ${lastSeen.clock(zone)}", style = Type.cota)
                    lastSeen.sessions.groupBy { it.ws }.toSortedMap().forEach { (ws, list) ->
                        Text("Escritorio $ws", style = Type.cota, modifier = Modifier.padding(top = 4.dp))
                        list.forEach { SessionRow(it.agent, it.title, null, "", {}, offline = true) }
                    }
                }
            } else {
                if (screenOn) SessionRow("none", "Pantalla del móvil", null, "", { setScreen?.invoke(false) }, mirror = true)
                val spans = if (canMove) SessionModel.spans(groups) else groups.map { DeskSpan.Held(it.first, it.second) }
                spans.forEach { span ->
                  if (span is DeskSpan.Free) key(span.ids.first()) { FreeDesks(span.ids, hover) { id, at -> places[id] = at } }
                  else if (span is DeskSpan.Held) key(span.ws) {
                    val ws = span.ws
                    val list = span.sessions
                    val landing = hover == ws && carry?.first?.ws != ws
                    Column(
                        if (!canMove) Modifier else Modifier
                            .onGloballyPositioned { places[ws] = it.boundsInRoot() }
                            .then(if (landing) Modifier.border(2.dp, Ink.primary, RoundedCornerShape(16.dp)) else Modifier)
                            .semantics { contentDescription = "Destino: escritorio $ws, ${list.size} " + if (list.size == 1) "sesión" else "sesiones" },
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                    DeskHeader(ws, SessionModel.attention(list))
                    list.forEach { s ->
                        key(s.w) {
                            var at by remember { mutableStateOf(Offset.Zero) }
                            SessionRow(
                                s.agent, s.title, AgentState.of(s.state), s.last, { if (model.fallback) onFocus(s.addr) else onOpen(s) },
                                Modifier
                                    .onGloballyPositioned { at = it.positionInRoot() }
                                    .alpha(if (carry?.first?.w == s.w) 0.3f else 1f)
                                    .pointerInput(s.w, canMove) {
                                        if (!canMove) return@pointerInput
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { touch -> carry = s to (at + touch) },
                                            onDrag = { change, delta -> change.consume(); carry = carry?.let { it.first to (it.second + delta) } },
                                            onDragEnd = { carry?.let { (held, at) -> deskAt(at)?.takeIf { it != held.ws }?.let { onMove(held, it) } }; carry = null },
                                            onDragCancel = { carry = null },
                                        )
                                    },
                                onClose = if (canClose) ({ closing = s }) else null,
                            )
                        }
                    }
                    }
                  }
                }
                if (groups.isEmpty()) Text("Sin sesiones de agentes abiertas", style = Type.small)
            }
            OthersButton(others, online, onOthers)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Ink.text)
                    .clickable(enabled = online, role = Role.Button, onClick = onNewSession)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LineIcon(Glyph.PLUS, Ink.onPrimary, 20.dp)
                Text("Nueva sesión en el ordenador", style = Type.body.copy(color = Ink.onPrimary))
            }
            PendingButton("Ir a las sesiones del móvil", Glyph.PHONE)
        }
      }
    }
        carry?.let { (held, at) ->
            Box(
                Modifier
                    .offset { IntOffset((at.x - origin.x - 84.dp.toPx()).roundToInt(), (at.y - origin.y - 28.dp.toPx()).roundToInt()) }
                    .size(168.dp, 56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Ink.raised)
                    .border(2.dp, Ink.primary, RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp)
                    .testTag("session:ghost"),
                contentAlignment = Alignment.CenterStart,
            ) { Text(held.title, style = Type.label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Makes the node [room] wider than its place on each side, centred on it: what it clips reaches that much further. */
private fun Modifier.widerBy(room: androidx.compose.ui.unit.Dp) = layout { measurable, constraints ->
    val extra = room.roundToPx()
    val placed = measurable.measure(constraints.copy(minWidth = constraints.minWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(placed.width - 2 * extra, placed.height) { placed.place(-extra, 0) }
}

/** Asked before a session is closed: a slip of the finger must not end an agent's work. */
@Composable
private fun ClosePrompt(title: String, onCancel: () -> Unit, onClose: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Ink.raised,
        title = { Text("¿Cerrar esta sesión?", style = Type.section) },
        text = { Text("«$title» se cierra en el ordenador, con lo que el agente esté haciendo.", style = Type.body) },
        confirmButton = { androidx.compose.material3.TextButton(onClose, Modifier.heightIn(min = 48.dp)) { Text("Cerrar sesión", style = Type.body.copy(color = Ink.accentText)) } },
        dismissButton = { androidx.compose.material3.TextButton(onCancel, Modifier.heightIn(min = 48.dp)) { Text("Cancelar", style = Type.body) } },
    )
}

/** How near an edge of the list a carried session starts to scroll it, and how fast it goes at the edge itself. */
private val EDGE_ZONE = 72.dp
private val EDGE_SPEED = 900.dp

/**
 * How hard the edges of a list from [top] to [bottom] pull a finger at [y]: nothing in the middle, growing to -1 at
 * the top edge and to 1 at the bottom one over [zone]; nothing for a list with no height.
 */
internal fun edgePull(y: Float, top: Float, bottom: Float, zone: Float): Float = when {
    bottom <= top || zone <= 0f -> 0f
    y < top + zone -> -((top + zone - y) / zone).coerceAtMost(1f)
    y > bottom - zone -> ((y - (bottom - zone)) / zone).coerceAtMost(1f)
    else -> 0f
}

/**
 * A run of empty desktops in its place in the list, ten to a row at most: each only outlined, a gap a carried session
 * can be dropped in, and the one it is held over marked as where it will land.
 */
@Composable
private fun FreeDesks(ids: List<Int>, hover: Int?, placed: (Int, Rect) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (row in ids.chunked(10)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (id in row) key(id) {
                    val drawn = deskStyle(Attention.NONE, selected = false, target = hover == id)
                    val style = if (hover != id) drawn.copy(fill = Color.Transparent, content = Ink.textMuted, border = Ink.borderControl, borderWidth = 1.dp) else drawn
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .onGloballyPositioned { placed(id, it.boundsInRoot()) }
                            .deskFrame(style, RoundedCornerShape(12.dp))
                            .semantics {
                                contentDescription = "Destino: escritorio $id, vacío"
                                this[DeskStyleKey] = style
                            },
                        contentAlignment = Alignment.Center,
                    ) { Text("$id", style = Type.label.copy(color = style.content), maxLines = 1) }
                }
                repeat(10 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun TouchpadButton(open: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Ink.borderControl, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = open)
            .semantics { contentDescription = "Touchpad y teclado del ordenador" }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(Glyph.PAD, Ink.text, 20.dp)
        Text("Touchpad", style = Type.body, modifier = Modifier.weight(1f))
        LineIcon(Glyph.CHEV, Ink.textMuted, 20.dp)
    }
}

@Composable
private fun OthersButton(others: List<NativeWindow>, enabled: Boolean, open: () -> Unit) {
    val names = others.joinToString(", ") { it.title.ifEmpty { it.cls } }.ifEmpty { "ninguna" }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Ink.borderControl, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = open)
            .semantics { contentDescription = "Otras ventanas: $names" }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(Glyph.SQUARE, Ink.text, 20.dp)
        Text("Otras ventanas", style = Type.body, modifier = Modifier.weight(1f))
        LineIcon(Glyph.CHEV, Ink.textMuted, 20.dp)
    }
}

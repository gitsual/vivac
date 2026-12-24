package dev.vivac.launcher.pc

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type
import dev.vivac.launcher.ui.agentGlyph
import dev.vivac.launcher.ui.dashedFrame

internal val Round = RoundedCornerShape(16.dp)

/**
 * One agent session of the computer, full screen: the desktops that have sessions (the open one's sessions under it when
 * there are several), the title with the agent's own status rows, Claude's permission mode, then the pinned window's
 * conversation (when the computer sends it; «Pantalla» swaps in the raw screen) or ONE terminal with its output (swipe
 * either to move between sessions), the permission card when the agent is asking, and the composer. Everything is sent to window [w]
 * by name through [session]; the focused window of the computer is never touched. Without `caps.send`, or offline, every
 * control that sends is disabled.
 */
@Composable
fun PcSessionScreen(
    model: Workspaces,
    w: String,
    session: NativeSession,
    online: Boolean,
    onSelect: (PcSession) -> Unit,
    onBack: () -> Unit,
    voice: VoicePort?,
    modifier: Modifier = Modifier,
    /** Whether the keyboard is up; a long text then takes the room of the secondary rows. */
    keyboard: Boolean = WindowInsets.ime.getBottom(LocalDensity.current) > 0,
    /** The window's unsent text; the caller keeps it to find it again after leaving the screen. */
    draft: Draft = remember(w) { Draft() },
    /** The phone's status line (the hour, the notices), over the row of desktops; a long text takes its room too. */
    top: (@Composable () -> Unit)? = null,
    /** How media is picked and uploaded; absent, the composer has no attach button. */
    attach: AttachPort? = null,
    /** Puts text on the clipboard: a long press on a message, or on the terminal, copies it. Absent, nothing is copied. */
    onCopy: ((String) -> Unit)? = null,
) {
    val tabs = model.sessions.filter { it.agent != "none" }.sortedWith(compareBy({ it.ws }, { it.w }))
    val current = model.sessions.firstOrNull { it.w == w }
    val canSend = online && model.caps?.send == true
    val at = tabs.indexOfFirst { it.w == w }
    val term = model.term?.takeIf { it.w == w }
    val desks = tabs.groupBy { it.ws }
    val hist = model.hist?.takeIf { it.w == w }
    val mode = term?.mode?.takeIf { model.caps?.mode == true && current?.agent == "claude" }
    var lines by remember(w) { mutableIntStateOf(0) }
    val long = isLong(lines, keyboard, current?.ask != null)
    // A plain terminal: no agent's prompt to mirror, its own keys, and on a computer that says so its colours and completion.
    val shell = current?.agent == "term"
    val completes = shell && model.caps?.tty == true
    val tty = model.tty?.takeIf { shell && it.w == w }
    Column(modifier.fillMaxSize().imePadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (top != null && !long) top()
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(Round).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
                contentAlignment = Alignment.Center,
            ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                desks.forEach { (ws, list) ->
                    Desk(ws, list, w, if (online) SessionModel.attention(list) else Attention.NONE, onSelect)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // The desktop and the agent are already in the row above: the title alone, on one line.
            Text(current?.title ?: "Sesión cerrada", style = Type.section, maxLines = 1, overflow = TextOverflow.Ellipsis)
            term?.ctx?.takeUnless { long }?.let { ContextBar(it) }
            // The selectors and the bar say the mode, the model, the context and the agents: never their footer rows.
            term?.foot?.takeUnless { long }?.filterNot { MODE_ROW.containsMatchIn(it) || AGENT_ROW.containsMatchIn(it) || (term.model != null && it.contains(" │ ")) }
                ?.forEach { Text(it, style = Type.cota, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        val modelName = term?.model?.takeIf { model.caps?.model == true && current?.agent == "claude" }
        val agents = model.agents?.takeIf { it.first == w && model.caps?.agents == true && current?.agent == "claude" }?.second.orEmpty()
        if (!long && (mode != null || modelName != null || agents.isNotEmpty())) {
            Controls(
                w, mode, modelName, canSend, canSend && current?.state == "turn" && term?.input == "",
                model.models?.takeIf { it.first == w }?.second,
                pickMode = { session.mode(w, it) }, askModels = { session.requestModels(w) }, pickModel = { session.setModel(w, it) },
                agents = agents, agent = hist?.ag, pickAgent = { session.agent(w, it) }, online = online,
                stopAgent = if (model.caps?.agstop == true && canSend) ({ id -> session.stopAgent(w, id) }) else null,
                stopped = model.agx?.takeIf { it.w == w },
            )
        }
        if (online && model.caps?.send != true) Text("Requiere PC actualizado", style = Type.small)
        // The terminal and the question share what is left, so the composer keeps its row even with the keyboard up.
        BoxWithConstraints(Modifier.weight(1f)) {
            val askMax = maxHeight * 0.7f
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val swiped = { step: Int -> tabs.getOrNull(at + step)?.takeIf { at >= 0 }?.let(onSelect); Unit }
                if (hist != null) Conversation(hist.entries, Modifier.weight(1f), swiped, hist.queue, canSend, onCopy) { session.key(w, "up") }
                else if (tty != null) TtyView(tty, Modifier.weight(1f), swiped, onCopy)
                else Terminal(term?.lines, Modifier.weight(1f), swiped, onCopy)
                if (shell) TermKeys(canSend) { key ->
                    // A computer that completes takes the line from the field and answers with the one to put there (`n comp`).
                    when {
                        !completes || key !in COMPLETING -> session.key(w, key)
                        key != "tab" -> session.complete(w, key)
                        draft.field.text.isNotEmpty() -> session.complete(w, key, draft.field.text)
                    }
                }
                current?.ask?.let {
                    Box(Modifier.heightIn(max = askMax).verticalScroll(rememberScrollState())) {
                        AskCard(it, canSend, model.caps?.send == true) { k -> session.key(w, k, it.id) }
                    }
                }
            }
        }
        Composer(canSend && current != null, w, session, voice, mirror = model.caps?.edit == true && !shell, remote = term?.input, stoppable = !shell && (current?.state == "working" || current?.state == "needs"),
            modifier = Modifier.leavingRoomForTerminal(8.dp), onLines = { lines = it }, asking = current?.ask != null, draft = draft, awake = current?.state == "turn",
            // Only where it can arrive: a computer that stores media, and an agent whose prompt takes a pasted file.
            attach = attach?.takeIf { model.caps?.media == true && current?.agent in MEDIA_AGENTS }, att = model.att?.takeIf { it.w == w }, files = model.caps?.files == true,
            enter = shell, completed = model.comp?.takeIf { completes && it.w == w })
    }
}

/**
 * The keys a terminal needs that the phone's keyboard does not have: stop the command, complete, the earlier and the
 * later command, and Esc. Each is its own 48 dp button, sharing the row alike.
 */
@Composable
private fun TermKeys(enabled: Boolean, press: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TERM_KEYS.forEach { (label, name, key) ->
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(Round).background(Brand.noche800).border(1.dp, Ink.borderControl, Round)
                    .clickable(enabled = enabled, role = Role.Button) { press(key) }.semantics { contentDescription = "Tecla $name" },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = Type.label.copy(color = if (enabled) Ink.text else Ink.textMuted), maxLines = 1) }
        }
    }
}

/** What each terminal key shows, how it is read aloud, and the key it presses. */
/** The keys that, on a computer that completes, act on the line the field holds and not on the shell's. */
private val COMPLETING = setOf("tab", "up", "down")

private val TERM_KEYS = listOf(Triple("Ctrl+C", "Ctrl+C", "ctrl+c"), Triple("Tab", "Tab", "tab"), Triple("↑", "Subir", "up"), Triple("↓", "Bajar", "down"), Triple("Esc", "Esc", "esc"))

/** The agents whose prompt takes a pasted file. */
private val MEDIA_AGENTS = setOf("claude", "codex")

/**
 * One desktop with sessions: its number, the one of the open session ([w]) inverted, lit when one of its sessions needs
 * you. A tap opens its only session; with several («×N») it opens a menu of them by title to pick from.
 */
@Composable
private fun Desk(ws: Int, sessions: List<PcSession>, w: String, kind: Attention, onPick: (PcSession) -> Unit) {
    val open = sessions.any { it.w == w }
    val style = deskStyle(kind, open)
    val soft = if (style.fill == Brand.noche800) Brand.papel300 else style.content
    var menu by remember(ws) { mutableStateOf(false) }
    Box {
        Box(
            Modifier
                .heightIn(min = 44.dp)
                .deskFrame(style, RoundedCornerShape(14.dp))
                .selectable(selected = open, role = Role.Tab) { if (sessions.size > 1) menu = true else onPick(sessions.first()) }
                .semantics {
                    contentDescription = "Escritorio $ws: " + sessions.joinToString(", ") { it.title } + deskSuffix(kind)
                    this[DeskStyleKey] = style
                }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                LineIcon(agentGlyph(sessions.first().agent), soft, 16.dp)
                Text("$ws", style = Type.body.copy(color = style.content))
                if (sessions.size > 1) Text("×${sessions.size} ▾", style = Type.cota.copy(color = soft))
            }
            DeskMarkIcon(style, Modifier.align(Alignment.TopEnd).offset(11.dp, 3.dp))
        }
        androidx.compose.material3.DropdownMenu(menu, { menu = false }, Modifier.background(Ink.surface)) {
            sessions.forEach { s ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(s.title, style = Type.body.copy(color = if (s.w == w) Brand.papel100 else Ink.text), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Text(if (s.w == w) "✓" else " ", style = Type.body.copy(color = Brand.glaciar400)) },
                    onClick = { menu = false; onPick(s) },
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Sesión ${s.title}"; selected = s.w == w },
                )
            }
        }
    }
}

/** Claude's permission modes as the person reads them, in the order of its Shift+Tab cycle. */
/** Claude's footer row for a mode, after [termGlyphs] («▶▶ bypass permissions on …», «▌ plan mode on»). */
private val MODE_ROW = Regex("""^(▶▶|⏵⏵|▌|⏸)\s*[a-z ]+ on\b""")

/** A row of Claude's list of agents under its footer («● main», «◯ name  what it does»). */
private val AGENT_ROW = Regex("""^[●◯○◉]\s+\S""")

internal val MODE_NAMES = mapOf("auto" to "Automático", "manual" to "Manual", "edits" to "Aceptar ediciones", "plan" to "Plan", "bypass" to "Bypass")

/** How full Claude's context is: a thin bar (warmer as it fills) and the percentage. */
@Composable
private fun ContextBar(pct: Int) {
    val color = if (pct >= 90) Brand.frontal400 else if (pct >= 70) Brand.frontal300 else Brand.glaciar400
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "Contexto usado: $pct %" },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(Brand.noche800)) {
            Box(Modifier.fillMaxWidth(pct / 100f).fillMaxHeight().clip(CircleShape).background(color))
        }
        Text("$pct % contexto", style = Type.cota)
    }
}

/**
 * The selectors of a Claude session, sharing the row alike: «Modo», «Modelo» and, when it launched agents, the
 * conversation shown (its own, «Principal», or one agent's), each a dropdown with the current choice ticked. A mode is reached with Shift+Tab, so one not reached in a few seconds is not in this
 * session's cycle and the screen says so. Models are read from Claude's own picker when the list opens, which the
 * computer does only from an idle, empty prompt ([modelReady]); the pick holds for that session only.
 */
@Composable
private fun Controls(
    w: String,
    mode: String?,
    modelName: String?,
    enabled: Boolean,
    modelReady: Boolean,
    models: List<String>?,
    pickMode: (String) -> Unit,
    askModels: () -> Unit,
    pickModel: (String) -> Unit,
    /** The agents this session launched; with any, a third selector goes to each one's conversation. */
    agents: List<SubAgent> = emptyList(),
    /** The agent whose conversation is shown; null, the session's own. */
    agent: String? = null,
    pickAgent: (String?) -> Unit = {},
    online: Boolean = true,
    /** Stops the agent shown; null where the computer can not. */
    stopAgent: ((String) -> Unit)? = null,
    /** The computer's last answer to that. */
    stopped: AgStop? = null,
) {
    var asking by remember(w) { mutableStateOf<SubAgent?>(null) }
    var wanted by remember(w) { mutableStateOf<String?>(null) }
    var notice by remember(w) { mutableStateOf<String?>(null) }
    val now by androidx.compose.runtime.rememberUpdatedState(mode)
    LaunchedEffect(wanted) {
        val want = wanted ?: return@LaunchedEffect
        delay(6_000)
        if (now != want) notice = "${MODE_NAMES[want]} no está disponible en esta sesión"
        wanted = null
    }
    if (wanted != null && mode == wanted) { wanted = null; notice = null }
    // Three selectors leave no room for the words «Modo» and «Modelo»: each then shows its choice alone.
    val tight = agents.isNotEmpty() && mode != null && modelName != null
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mode != null) {
                val name = MODE_NAMES[mode] ?: mode
                Select("select-mode", if (tight) name else "Modo: $name", enabled, "Modo de permisos: $name. Cambiar", MODE_NAMES.toList(), mode, Modifier.weight(1f), onOpen = { notice = null }) { key ->
                    if (key != mode) { wanted = key; pickMode(key) }
                }
            }
            if (modelName != null) {
                Select(
                    "select-model", if (tight) modelName else "Modelo: $modelName", modelReady,
                    if (modelReady) "Modelo: $modelName. Cambiar" else "Modelo: $modelName. Se cambia con Claude en espera",
                    models?.map { it to it }, modelName, Modifier.weight(1f), onOpen = { notice = null; askModels() },
                ) { name -> if (name != modelName) pickModel(name) }
            }
            if (agents.isNotEmpty()) {
                val shown = agents.firstOrNull { it.id == agent }?.name ?: "Principal"
                Select(
                    "select-agent", shown, online, "Conversación: $shown. Cambiar",
                    listOf("" to "Principal") + agents.map { it.id to if (it.desc.isEmpty()) it.name else "${it.name} · ${it.desc}" },
                    agent.orEmpty(), Modifier.weight(1f), onOpen = { notice = null },
                ) { id -> if (id != agent.orEmpty()) pickAgent(id.ifEmpty { null }) }
            }
        }
        val shownAgent = agents.firstOrNull { it.id == agent }
        if (agent != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Lo que escribas va a la conversación principal", Modifier.weight(1f), style = Type.small)
            if (stopAgent != null && shownAgent != null) Box(
                Modifier.heightIn(min = 48.dp).clip(Round).background(Brand.noche800).border(1.dp, Ink.borderControl, Round)
                    .clickable(role = Role.Button) { asking = shownAgent }.padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Detener agente", style = Type.label.copy(color = Ink.accentText)) }
        }
        stopped?.let { answer ->
            val name = agents.firstOrNull { it.id == answer.id }?.name ?: answer.id
            Text(
                when { answer.ok -> "«$name» detenido"; answer.why == "missing" -> "«$name» ya no está en marcha"; else -> "No se pudo detener «$name»" },
                style = Type.small.copy(color = Ink.accentText),
            )
        }
        notice?.let { Text(it, style = Type.small.copy(color = Ink.accentText)) }
    }
    asking?.let { one ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { asking = null },
            containerColor = Ink.raised,
            title = { Text("¿Detener este agente?", style = Type.section) },
            text = { Text("«${one.name}» deja lo que esté haciendo en el ordenador. La sesión principal sigue.", style = Type.body) },
            confirmButton = { androidx.compose.material3.TextButton({ asking = null; stopAgent?.invoke(one.id) }, Modifier.heightIn(min = 48.dp)) { Text("Detener", style = Type.body.copy(color = Ink.accentText)) } },
            dismissButton = { androidx.compose.material3.TextButton({ asking = null }, Modifier.heightIn(min = 48.dp)) { Text("Cancelar", style = Type.body) } },
        )
    }
}

/** One dropdown: the current choice on a 48 dp field with ▾; its list ticks [current]; null [options] reads as loading. */
@Composable
private fun Select(
    tag: String,
    label: String,
    enabled: Boolean,
    description: String,
    options: List<Pair<String, String>>?,
    current: String?,
    modifier: Modifier,
    onOpen: () -> Unit,
    pick: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(tag)
                .clip(Round)
                .background(Brand.noche800)
                .border(1.dp, if (open) Brand.papel100 else Ink.borderControl, Round)
                .clickable(enabled = enabled, role = Role.DropdownList) { open = true; onOpen() }
                .semantics { contentDescription = description }
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f), style = Type.label.copy(color = if (enabled) Ink.text else Ink.textMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("▾", style = Type.section.copy(color = Ink.textMuted))
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }, Modifier.background(Ink.surface)) {
            if (options == null) {
                androidx.compose.material3.DropdownMenuItem(text = { Text("Leyendo modelos…", style = Type.small) }, onClick = {}, enabled = false)
            } else options.forEach { (key, name) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(name, style = Type.body.copy(color = if (key == current) Brand.papel100 else Ink.text)) },
                    leadingIcon = { Text(if (key == current) "✓" else " ", style = Type.body.copy(color = Brand.glaciar400)) },
                    onClick = { open = false; pick(key) },
                )
            }
        }
    }
}

/**
 * The pinned Claude's conversation, newest at the bottom: what the person typed in a bubble on the right, the replies
 * as plain text, tool calls as one muted line. Scrolling up reads back; every new turn brings it down to the newest
 * (the list keeps the item in view by key, so without this a new turn would land below the screen), and a horizontal
 * swipe asks for the next or previous session, as on the terminal.
 */
@Composable
internal fun Conversation(
    entries: List<HistEntry>,
    modifier: Modifier,
    swiped: (Int) -> Unit,
    /** The prompts waiting in Claude's queue, under the conversation; a tap on one takes them back to be edited. */
    queue: List<String> = emptyList(),
    canEdit: Boolean = false,
    /** A long press on a message copies its text, as it was written. */
    onCopy: ((String) -> Unit)? = null,
    onEditQueue: () -> Unit = {},
) {
    var drag by remember { mutableStateOf(0f) }
    val reach = with(LocalDensity.current) { 64.dp.toPx() }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val newest = entries.lastOrNull()?.id to queue.size
    LaunchedEffect(newest) { if (newest.first != null || newest.second > 0) list.animateScrollToItem(0) }
    // Replies are parsed once, ahead of the scroll and off the main thread; a miss is parsed where it is drawn.
    val replies = remember { RichCache() }
    LaunchedEffect(entries) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            entries.asReversed().asSequence().filter { it.r == "a" }.take(100).forEach { replies.get(it.t) }
        }
    }
    androidx.compose.foundation.lazy.LazyColumn(
        modifier
            .fillMaxWidth()
            .testTag("conversation")
            .clip(RoundedCornerShape(18.dp))
            .background(Brand.noche950)
            .border(1.dp, Brand.noche850, RoundedCornerShape(18.dp))
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = { if (drag <= -reach) swiped(1) else if (drag >= reach) swiped(-1) },
                ) { _, delta -> drag += delta }
            },
        state = list,
        reverseLayout = true,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom),
    ) {
        items(queue.size, key = { "queue-${queue.size - 1 - it}" }) { Waiting(queue[queue.size - 1 - it], canEdit, onEditQueue) }
        items(entries.asReversed(), key = { it.id }) { Turn(it, replies, onCopy) }
    }
}

/** What a tool call does, from its name ("Bash · …"): cmd, edit, read, search, agent, web or other. */
internal fun toolKind(t: String): String {
    val name = t.substringBefore(" · ").trim()
    return when {
        name in setOf("Bash", "BashOutput", "KillShell", "Monitor") -> "cmd"
        name in setOf("Edit", "Write", "MultiEdit", "NotebookEdit") -> "edit"
        name == "Read" -> "read"
        name in setOf("Grep", "Glob", "LS", "ToolSearch") -> "search"
        name in setOf("Agent", "Task", "Workflow", "Skill") -> "agent"
        name.startsWith("Web") -> "web"
        else -> "other"
    }
}

/** Each kind's name and colour: the same everywhere, so a glance says what Claude is doing. */
private val KINDS = mapOf(
    "cmd" to ("Comando" to Brand.cima),
    "edit" to ("Edición" to Brand.frontal300),
    "read" to ("Lectura" to Brand.glaciar400),
    "search" to ("Búsqueda" to Brand.papel500),
    "agent" to ("Agente" to Brand.papel300),
    "web" to ("Web" to Brand.cimaSubtle),
    "other" to ("Herramienta" to Brand.noche500),
)

/**
 * A prompt that waits in Claude's queue: a dashed bubble on the right that says so. A tap takes what waits back into
 * the prompt (Claude's Up arrow), where the message field shows it to be changed and sent again.
 */
@Composable
private fun Waiting(text: String, canEdit: Boolean, onEdit: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .heightIn(min = 48.dp)
                .testTag("hist-queued")
                .clip(RoundedCornerShape(16.dp))
                .drawBehind { dashedFrame(Brand.papel500, 16.dp) }
                .clickable(enabled = canEdit, role = Role.Button, onClick = onEdit)
                .semantics(mergeDescendants = true) { contentDescription = "En cola: $text. Editar" }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(if (canEdit) "EN COLA · TOCA PARA EDITAR" else "EN COLA", style = Type.cota.copy(color = Brand.papel300))
            Text(text, style = Type.body.copy(color = Ink.textMuted))
        }
    }
}

@Composable
private fun Turn(e: HistEntry, replies: RichCache, onCopy: ((String) -> Unit)?) {
    when (e.r) {
        // What the person wrote: a blue-edged bubble on the right; faint while it is only on the phone.
        "u" -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Text(
                e.t,
                Modifier
                    .widthIn(max = 300.dp)
                    .testTag("hist-u")
                    .copyOnLongPress(e.t, onCopy)
                    .semantics { contentDescription = "Tu mensaje: ${e.t}" }
                    .alpha(if (e.pending) 0.6f else 1f)
                    .clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                    .background(Brand.noche800)
                    .border(1.dp, Brand.glaciar400, RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                style = Type.body.copy(color = Ink.text),
            )
        }
        // A tool call: a coloured bar and the kind's name, then what it acts on.
        "t" -> {
            val kind = toolKind(e.t)
            val (name, color) = KINDS.getValue(kind)
            val hint = e.t.substringAfter(" · ", "").ifEmpty { e.t.substringBefore(" · ") }
            Row(
                Modifier.fillMaxWidth().testTag("hist-t-$kind").copyOnLongPress(e.t, onCopy).semantics(mergeDescendants = true) {}.height(androidx.compose.foundation.layout.IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.width(3.dp).fillMaxHeight().clip(CircleShape).background(color))
                Text(name, style = Type.cota.copy(color = color))
                Text(hint, Modifier.weight(1f), style = Type.mono.copy(color = Ink.textMuted), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        // Claude's reply: its Markdown, drawn block by block.
        else -> RichReply(remember(e.t) { replies.get(e.t) }, Modifier.testTag("hist-a").copyOnLongPress(e.t, onCopy))
    }
}

/** The one terminal of the screen: the tail of [lines] that fits, mono 12/16; a horizontal swipe asks for the next or previous session. */
@Composable
internal fun Terminal(lines: List<String>?, modifier: Modifier, swiped: (Int) -> Unit, onCopy: ((String) -> Unit)? = null) {
    var drag by remember { mutableStateOf(0f) }
    val reach = with(LocalDensity.current) { 64.dp.toPx() }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .testTag("terminal")
            .copyOnLongPress(lines.orEmpty().joinToString("\n"), onCopy)
            .clip(RoundedCornerShape(18.dp))
            .background(Brand.noche950)
            .border(1.dp, Brand.noche850, RoundedCornerShape(18.dp))
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onDragEnd = { if (drag <= -reach) swiped(1) else if (drag >= reach) swiped(-1) },
                ) { _, delta -> drag += delta }
            }
            .padding(10.dp),
        contentAlignment = if (lines != null) Alignment.BottomStart else Alignment.Center,
    ) {
        if (lines == null) {
            Text("Esperando el texto de la sesión…", style = Type.small)
        } else {
            val density = LocalDensity.current
            val glyph = with(density) { Type.mono.fontSize.toPx() * 0.6f }
            val rowPx = with(density) { Type.mono.lineHeight.toPx() }
            val cols = (with(density) { (maxWidth - 20.dp).toPx() } / glyph).toInt().coerceAtLeast(1)
            val fit = (with(density) { (maxHeight - 20.dp).toPx() } / rowPx).toInt().coerceAtLeast(1)
            Text(tailRows(lines, cols, fit).joinToString("\n"), Modifier.fillMaxWidth(), style = Type.mono.copy(color = Ink.text), softWrap = false, overflow = TextOverflow.Clip)
        }
    }
}

/** The agent's question with one 48 dp button for each option it printed; each answers that very prompt once. */
@Composable
private fun AskCard(ask: Ask, canSend: Boolean, serverCanSend: Boolean, answer: (String) -> Unit) {
    var answered by remember(ask.id) { mutableStateOf(false) }
    var more by remember(ask.id) { mutableStateOf(false) }
    val enabled = canSend && !answered
    val shown = if (more) ask.opts else ask.opts.take(3)
    Column(
        Modifier.fillMaxWidth().testTag("ask-card").clip(RoundedCornerShape(24.dp)).border(1.dp, Brand.frontal400, RoundedCornerShape(24.dp)).background(Ink.surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            LineIcon(Glyph.NEEDS, Ink.accentText, 16.dp)
            Text("Te necesita", style = Type.cota.copy(color = Ink.accentText))
        }
        if (ask.q.isNotEmpty()) Text(ask.q, style = Type.body)
        if (ask.cmd.isNotEmpty()) Text(ask.cmd, style = Type.mono.copy(color = Ink.text), maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().background(Brand.noche950, RoundedCornerShape(12.dp)).padding(12.dp))
        shown.forEach { o ->
            AskButton(o.label, enabled, if (serverCanSend) o.label else "${o.label}, requiere PC actualizado") { answered = true; answer(o.k) }
        }
        if (ask.opts.size > 3 && !more) AskButton("Más", true, "Más opciones") { more = true }
    }
}

@Composable
private fun AskButton(label: String, enabled: Boolean, description: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(Round)
            .border(1.dp, Ink.borderControl, Round)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { Text(label, style = Type.body.copy(color = if (enabled) Ink.text else Ink.textMuted), maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/**
 * The message field, the mic and Enviar; all go to window [w] by name, and none exists for Ctrl+C. While the agent
 * can be halted ([stoppable]) and nothing is typed, Enviar is a stop square that presses Esc; text brings Enviar back,
 * so a message can still be queued. With [mirror] (`caps.edit`) the field IS the agent's prompt: it shows what is
 * typed there ([remote]) and each change edits it, so Enviar only presses Enter. Without it the field is sent as a
 * line, then Enter. A terminal's field ([enter]) is never the shell's line: it goes whole when sent, and sent empty
 * it presses Enter alone, which answers a «Press Enter to continue»; [completed] is a line the computer puts in it.
 */
@Composable
internal fun Composer(
    enabled: Boolean,
    w: String,
    session: NativeSession,
    voice: VoicePort?,
    mirror: Boolean = false,
    remote: String? = null,
    stoppable: Boolean = true,
    modifier: Modifier = Modifier,
    /** The agent waits for the person to write here: the card is lit. */
    awake: Boolean = false,
    /** How many lines the text takes in the field, each time it is laid out. */
    onLines: (Int) -> Unit = {},
    /** A question is waiting above: the field then stops at [ASKING_LINES], so its answers stay in reach. */
    asking: Boolean = false,
    draft: Draft = remember(w) { Draft() },
    /** How media is attached to the message; null, there is no attach button. */
    attach: AttachPort? = null,
    /** The computer's word on the attachments last sent to this window. */
    att: Att? = null,
    /** The computer stores any file, not only media: the attach button offers «Archivos» too. */
    files: Boolean = false,
    /** Sending an empty field presses Enter: a terminal's, where a bare Enter is an answer. */
    enter: Boolean = false,
    /** The line the computer last wanted in this field: a completion, or a command of the shell's history. */
    completed: Comp? = null,
) {
    val sync = draft.sync
    val box = draft.attachments
    val attached by box.items.collectAsState()
    val attachNotice by box.notice.collectAsState()
    LaunchedEffect(box, att) { att?.let(box::landed) }
    // The message waits for what is still on its way to the computer; what is there goes with it.
    val uploading = attach != null && attached.any { it.state is AttachState.Preparing || it.state is AttachState.Uploading }
    val carries = attach != null && attached.any { it.state is AttachState.Ready }
    var field by draft::field
    val text = field.text
    // Text that comes from the computer puts the cursor at its end, where the person goes on typing.
    fun show(now: String) { field = TextFieldValue(now, TextRange(now.length)) }
    // Each answer fills the field once, the same text twice too; one that was already there when the field came is old.
    val filled = remember(draft) { intArrayOf(completed?.n ?: 0) }
    LaunchedEffect(draft, completed) { completed?.takeIf { it.n != filled[0] }?.let { filled[0] = it.n; show(it.t) } }
    val voiceState = voice?.note?.state?.collectAsState()?.value ?: VoiceState.Idle
    // Held: the finger is still on the microphone. Hands-free: locked or paused, with its own buttons.
    val held = voiceState is VoiceState.Recording && !voiceState.locked
    val handsFree = voiceState != VoiceState.Idle && !held
    val seconds = voiceSeconds(voice?.note, voiceState)
    // What the computer shows fills the field; while the person types, or a message is on its way, it waits and looks again.
    LaunchedEffect(draft, mirror, remote) {
        if (!mirror) return@LaunchedEffect
        repeat(LOOKS) {
            sync.heard(remote)?.let { now -> show(now); return@LaunchedEffect }
            delay(1_600)
        }
    }
    /** Right arrow puts Claude's suggestion in its prompt, and does nothing to text that was already typed there. */
    fun accept(): Boolean = !sync.borrowed || session.key(w, "right") { draft.lose("") }.also { if (it) sync.accepted() }
    /** Makes the computer's prompt read [now]; refused, the difference stays pending. */
    fun deliver(now: String) { sync.typed(now) { erase, add -> accept() && session.edit(w, erase, add) { draft.lose("") } } }
    val bytes = text.toByteArray().size
    val tooLong = bytes > Pad.MAX_TEXT_BYTES
    fun send() {
        val text = field.text
        // The card already says why; cut to fit, the message would arrive short without anyone knowing.
        if (text.toByteArray().size > Pad.MAX_TEXT_BYTES) return
        val files = if (attach != null && !box.busy) box.readyIds() else emptyList()
        if (attach != null && box.busy) return
        // Enter only once the computer has the text; refused, the field keeps it.
        if (mirror) {
            deliver(text)
            if (sync.pending || !accept()) return
        } else if (text.isEmpty() && files.isEmpty()) { if (enter) session.key(w, "enter"); return }
        else if (text.isNotEmpty() && !session.text(w, text)) return
        if (files.isEmpty()) {
            if (!session.key(w, "enter") { draft.lose(text) }) return
        } else {
            // The computer pastes the files after the text and presses Enter itself, once the agent shows them.
            box.sent()
            if (!session.attach(w, files) { box.unsent(); draft.lose(text) }) { box.unsent(); return }
        }
        if (mirror) sync.sent()
        // The prompt shows in the conversation now; the computer's copy replaces it when its transcript has it.
        session.echo(w, text)
        show("")
    }
    // The link dropped before the computer read it: the message is back in the field, to be sent again.
    val lost by draft.lost.collectAsState()
    LaunchedEffect(draft, lost) {
        if (lost.isEmpty()) return@LaunchedEffect
        draft.recover()
        if (mirror) deliver(field.text)
    }
    // An edit refused while the computer was away goes as soon as it is back.
    LaunchedEffect(draft, enabled, mirror) { if (enabled && mirror && sync.pending) deliver(field.text) }
    // The computer writes each edit in about a quarter of a second and drops what does not fit in its queue of 16, Enter
    // included: one edit for each key would overflow it, so the keys of a while go together.
    var resting by remember(draft) { mutableStateOf(false) }
    LaunchedEffect(draft, resting) {
        if (!resting) return@LaunchedEffect
        do {
            delay(EDIT_EVERY_MS)
            val more = sync.pending
            if (more) deliver(field.text)
        } while (more && !sync.pending)
        resting = false
    }
    // Leaving for another session: what is still waiting goes to the window it was written for.
    androidx.compose.runtime.DisposableEffect(draft, mirror) { onDispose { if (mirror && sync.pending) deliver(draft.field.text) } }
    fun change(now: TextFieldValue) {
        if (now.text.contains('\n')) { change(TextFieldValue(now.text.replace("\n", ""))); send(); return }
        field = now
        if (!mirror) return
        if (resting) { sync.typed(now.text) { _, _ -> false }; return }
        deliver(now.text)
        resting = true
    }
    if (handsFree && voice != null) return VoiceDraft(voice.note, voiceState, seconds)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (attach != null && (attached.isNotEmpty() || attachNotice != null)) AttachRow(attached, attachNotice, { attach.retry(box, it) }, { attach.remove(box, it) })
    ComposerCard(
        text,
        Type.body,
        Modifier.testTag("composer-card"),
        attach = attach?.let { port -> { AttachButton(port, box, enabled && !held, files) } },
        field = if (held) null else { place ->
            BasicTextField(
                field,
                ::change,
                place.heightIn(min = 48.dp).testTag("composer"),
                enabled = enabled,
                textStyle = Type.body,
                cursorBrush = SolidColor(Ink.text),
                onTextLayout = { onLines(it.lineCount) },
                maxLines = if (asking) ASKING_LINES else Int.MAX_VALUE,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                decorationBox = { field ->
                    Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (text.isEmpty()) Text("Mensaje", style = Type.body.copy(color = Ink.textMuted))
                        field()
                    }
                },
            )
        },
        strip = when {
            held -> ({ VoiceStrip(seconds, "‹ Desliza para cancelar") { LineIcon(Glyph.LOCK, Ink.textMuted, 18.dp) } })
            tooLong -> ({ TooLong(bytes) })
            else -> null
        },
        mic = { MicButton(voice, w, enabled && voice != null, held) },
        send = {
            // One button, two faces: with something to halt and nothing to send it presses Esc, which halts the agent.
            if (stoppable && text.isEmpty() && !carries) IconButton(Glyph.STOP, "Detener (Esc)", enabled && !held, primary = true) { session.key(w, "esc") }
            else IconButton(Glyph.SEND, "Enviar", enabled && !held && !uploading && (mirror || enter || text.isNotEmpty() || carries), primary = true) { send() }
        },
        awake = awake && enabled,
    )
    }
}

/** Why a message will not go: its size against the limit, in the card's button row. */
@Composable
private fun TooLong(bytes: Int) {
    Box(contentAlignment = Alignment.Center) {
        Text("Demasiado largo: $bytes / ${Pad.MAX_TEXT_BYTES} bytes", style = Type.small.copy(color = Ink.accentText), maxLines = 2)
    }
}

/** The seconds of the note in sight, kept moving while it records; the same timer sends the note at its cap. */
@Composable
private fun voiceSeconds(note: VoiceNote?, state: VoiceState): Int {
    var seconds by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(note, state) {
        seconds = note?.seconds() ?: 0
        while (note != null && state is VoiceState.Recording) {
            delay(250)
            note.tick()
            seconds = note.seconds()
        }
    }
    // Leaving vivac closes the microphone but keeps the note, paused, for the way back.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle, note) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) note?.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return seconds
}

/** The recording in sight: a dot, the time, and what is going on; [trailing] closes the line. */
@Composable
private fun VoiceStrip(seconds: Int, status: String, modifier: Modifier = Modifier, live: Boolean = true, trailing: @Composable () -> Unit = {}) {
    Row(
        modifier.heightIn(min = 48.dp).clip(Round).border(1.dp, if (live) Ink.primary else Ink.borderControl, Round).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (live) Ink.primary else Ink.textMuted))
        Text(Voice.clock(seconds), Modifier.testTag("voice-time"), style = Type.body.copy(fontFamily = dev.vivac.launcher.theme.Faces.mono))
        Text(status, Modifier.weight(1f), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing()
    }
}

/** A note that no longer needs the finger: delete it, pause or go on, hear it, send it. */
@Composable
private fun VoiceDraft(note: VoiceNote, state: VoiceState, seconds: Int) {
    val playing by note.playing.collectAsState()
    val paused = state is VoiceState.Paused
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        IconButton(Glyph.TRASH, "Borrar dictado", true) { note.discard() }
        VoiceStrip(seconds, if (paused) "En pausa" else "Grabando", Modifier.weight(1f), live = !paused)
        if (paused) IconButton(Glyph.MIC, "Seguir grabando", true) { note.resume() }
        else IconButton(Glyph.PAUSE, "Pausar dictado", true) { note.pause() }
        if (playing) IconButton(Glyph.STOP, "Parar la escucha", true) { note.listen() }
        else IconButton(Glyph.PLAY, "Escuchar dictado", true) { note.listen() }
        IconButton(Glyph.SEND, "Enviar dictado", true, primary = true) { note.send() }
    }
}

/**
 * The microphone: hold it to record and let go to send; slide left to cancel, up to leave it recording hands-free.
 * A short tap also leaves it recording hands-free.
 */
@Composable
private fun MicButton(voice: VoicePort?, w: String, enabled: Boolean, held: Boolean) {
    val reach = with(LocalDensity.current) { HOLD_REACH.toPx() }
    fun begin(port: VoicePort, then: () -> Unit = {}) = port.permission.ask { ok ->
        if (!ok) port.say("Sin permiso de micrófono")
        else { port.note.aim = w; if (port.note.record()) then() else { port.note.aim = null; port.say("No se pudo abrir el micrófono") } }
    }
    Box(
        Modifier
            .size(48.dp)
            .clip(Round)
            .background(if (held) Ink.primary else Ink.surface)
            .border(1.dp, Ink.borderControl, Round)
            .semantics {
                contentDescription = "Dictar"; role = Role.Button
                // Without a finger to hold (a screen reader), it records hands-free.
                if (!enabled || voice == null) disabled() else onClick { begin(voice) { voice.note.lock() }; true }
            }
            .then(if (!enabled || voice == null) Modifier else Modifier.pointerInput(voice, w) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var pressed = true
                    // Android may ask for the microphone first: by then the finger is gone and nothing is recorded.
                    begin(voice) { if (!pressed) voice.note.discard() }
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) {
                            pressed = false
                            if (change.uptimeMillis - down.uptimeMillis < HOLD_TAP_MS) voice.note.lock() else voice.note.release()
                            break
                        }
                        val moved = change.position - down.position
                        when (HoldMove.of(moved.x, moved.y, reach)) {
                            HoldMove.Cancel -> { pressed = false; voice.note.discard(); break }
                            HoldMove.Lock -> { pressed = false; voice.note.lock(); break }
                            HoldMove.Hold -> {}
                        }
                    }
                }
            }),
        contentAlignment = Alignment.Center,
    ) { LineIcon(Glyph.MIC, if (held) Ink.onPrimary else if (enabled) Ink.text else Ink.textMuted, 20.dp) }
}

private const val ASKING_LINES = 5
private const val EDIT_EVERY_MS = 500L
/** How many times the computer's prompt is looked at, 1.6 s apart: past the longest time [InputSync] holds it back. */
private const val LOOKS = 5
private val HOLD_REACH = 72.dp
private const val HOLD_TAP_MS = 300L

@Composable
internal fun IconButton(glyph: String, description: String, enabled: Boolean, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .clip(Round)
            .background(if (primary) Ink.text else Ink.surface)
            .border(1.dp, Ink.borderControl, Round)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { LineIcon(glyph, if (primary) Ink.onPrimary else if (enabled) Ink.text else Ink.textMuted, 20.dp) }
}

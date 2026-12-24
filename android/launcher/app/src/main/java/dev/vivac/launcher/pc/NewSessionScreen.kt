package dev.vivac.launcher.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Glyph
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.LineIcon
import dev.vivac.launcher.theme.Type
import dev.vivac.launcher.ui.PendingButton
import dev.vivac.launcher.ui.agentGlyph

/** An agent the form offers: its wire name and how it reads. Hermes is listed but can not be launched yet. */
private enum class Choice(val wire: String, val named: String, val launchable: Boolean) {
    CLAUDE("claude", "Claude Code", true),
    CODEX("codex", "Codex", true),
    TERM("term", "Terminal", true),
    WEB("web", "Navegador", true),
    HERMES("hermes", "Hermes", false),
}

/**
 * Starts an agent on the computer: pick one the computer says it can launch and one of the folders it listed, then open.
 * Opening the screen asks for the folders. The button sends `s new AGENT IDX` for the choice and nothing else; without
 * `caps.launch`, folders or a link it is disabled. A desktop that already has a window or a session is the lighter block
 * with a dot by its number; a free one is dim. A computer with `caps.webnew` also offers its browser, which takes no
 * folder and opens with `s new web`. A computer with `caps.newws` is also told the desktop the window goes to, and
 * answers whether a window showed up: the screen waits for that, goes back when one did and says so when none did. What is not built (the phone mode, Hermes with qwen4, the GPU) says «Pendiente».
 */
@Composable
fun NewSessionScreen(model: Workspaces, session: NativeSession, online: Boolean, modifier: Modifier = Modifier, onBack: () -> Unit) {
    LaunchedEffect(session) { session.requestDirs() }
    val launch = model.caps?.launch.orEmpty()
    val dirs = model.dirs.orEmpty()
    var chosen by remember { mutableStateOf<Choice?>(null) }
    var folder by remember { mutableStateOf<Int?>(null) }
    val agent = chosen ?: Choice.entries.firstOrNull { it.launchable && it.wire in launch } ?: Choice.CLAUDE
    val dir = folder ?: dirs.firstOrNull()?.i
    val web = model.caps?.webnew == true
    val browser = agent == Choice.WEB
    val places = model.caps?.newws == true
    var desk by remember { mutableStateOf<Int?>(null) }
    val busy = model.busy()
    var asked by remember { mutableStateOf<Int?>(null) }  // how many answers there were when this launch was sent
    val answer = model.launched?.takeIf { a -> asked?.let { a.n > it } == true }
    val waiting = asked != null && answer == null
    LaunchedEffect(answer) { if (answer?.ok == true) onBack() }
    val ready = online && !waiting && if (browser) web else agent.launchable && agent.wire in launch && dir != null && dirs.any { it.i == dir }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(48.dp).clip(Round).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Volver" },
            contentAlignment = Alignment.Center,
        ) { LineIcon(Glyph.BACK, Ink.text, 24.dp) }
        Column {
            Text("Nueva sesión", style = Type.figure)
            Text("desde la página Ordenador", style = Type.cota)
        }
        Text("Dónde se procesa", style = Type.cota)
        PendingButton("En el móvil", Glyph.PHONE)
        Option("En el ordenador", Glyph.PC, on = true, enabled = true, pending = false) { }
        Text("Con qué", style = Type.cota)
        // the browser and the terminal only where the computer opens them
        Choice.entries.filter { (it != Choice.WEB || web) && (it != Choice.TERM || "term" in launch) }.forEach { c ->
            Option(c.named, agentGlyph(c.wire), c == agent, enabled = c == Choice.WEB || !c.launchable || c.wire in launch, pending = !c.launchable) { chosen = c }
        }
        PendingButton("Hermes + qwen4-35b-a3b", Glyph.HERMES)
        PendingButton("GPU del ordenador", Glyph.GPU)
        if (!browser) {
            Text("Carpeta del PC", style = Type.cota)
            if (dirs.isEmpty()) Text("Esperando las carpetas del ordenador…", style = Type.small)
            dirs.forEach { d -> Option(d.label, Glyph.FOLDER, d.i == dir, enabled = true, pending = false) { folder = d.i } }
        }
        if (places) {
            Text("Escritorio", style = Type.cota)
            Option("El que esté a la vista", Glyph.PC, desk == null, enabled = true, pending = false) { desk = null }
            (1..20).chunked(5).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { n -> Desk(n, desk == n, n in busy, Modifier.weight(1f)) { desk = n } }
                }
            }
        }
        if (answer?.ok == false) Text("No se abrió ninguna ventana en el ordenador", style = Type.small)
        val label = when {
            waiting -> desk?.let { "Abriendo en el escritorio $it…" } ?: "Abriendo…"
            browser -> "Abrir el navegador en el ordenador"
            else -> "Abrir ${agent.named} en el ordenador"
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(Round)
                .background(if (ready) Ink.text else Ink.surface)
                .border(1.dp, Ink.borderControl, Round)
                .clickable(enabled = ready, role = Role.Button) {
                    if (places) asked = model.launched?.n ?: 0
                    if (browser) session.launchWeb(desk) else session.launch(agent.wire, dir ?: 0, desk)
                    if (!places) onBack()
                }
                .semantics { if (!agent.launchable) contentDescription = "$label, pendiente" }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { Text(label, style = Type.body.copy(color = if (ready) Ink.onPrimary else Ink.textMuted)) }
    }
}

/**
 * One desktop of the computer's twenty, by its number: the chosen one is the inverted block. A [busy] one (a window or a
 * session is on it) is the lighter block with a dot by its number, as in «Otras ventanas»; a free one is dim.
 */
@Composable
private fun Desk(n: Int, on: Boolean, busy: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(Round)
            .background(if (on) Brand.papel100 else if (busy) Ink.field else Ink.surface)
            .border(1.dp, if (on) Brand.papel100 else Ink.borderControl, Round)
            .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "Escritorio $n" + if (busy) ", ocupado" else "" },
        contentAlignment = Alignment.Center,
    ) { Text("$n" + if (busy) " •" else "", style = Type.body.copy(color = if (on) Brand.noche900 else if (busy) Ink.text else Ink.textMuted), maxLines = 1) }
}

/** A choice in a group: the chosen one is the inverted block. A pending choice can be looked at but its button stays off. */
@Composable
private fun Option(label: String, glyph: String, on: Boolean, enabled: Boolean, pending: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(Round)
            .background(if (on) Brand.papel100 else Ink.surface)
            .border(1.dp, if (on) Brand.papel100 else Ink.borderControl, Round)
            .selectable(selected = on, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { if (pending) contentDescription = "$label, pendiente" }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(glyph, if (on) Brand.noche900 else if (enabled) Ink.text else Ink.textMuted, 20.dp)
        Text(label, style = Type.body.copy(color = if (on) Brand.noche900 else if (enabled) Ink.text else Ink.textMuted), modifier = Modifier.weight(1f))
        if (pending) Text("Pendiente", style = Type.cota.copy(color = if (on) Brand.noche900 else Ink.textMuted))
    }
}

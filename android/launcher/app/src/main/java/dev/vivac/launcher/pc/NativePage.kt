package dev.vivac.launcher.pc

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import dev.vivac.launcher.ui.PageRail
import dev.vivac.launcher.ui.PendingButton
import dev.vivac.launcher.ui.SessionRow

/**
 * Page -3, the computer's agent sessions: the pager rail, the header (with the swap of desktop sets), the thin link bar
 * (route, then the "Pantalla" and "Ordenador" switches, each only with its callback) and the sessions grouped by desktop,
 * most urgent first. The list holds no terminal: a row opens the session screen ([onOpen]); on a computer without the
 * session feed the rows are its plain kitty windows and a tap only focuses ([onFocus]). Offline the page stays, with
 * its controls disabled but the switches.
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
) {
    val sessions = if (online) model.shownSessions() else emptyList()
    val groups = SessionModel.group(sessions)
    val needs = sessions.any { it.state == "needs" }
    val others = model.otherWindows()
    var othersOpen by remember { mutableStateOf(false) }
    val other = if (model.set == 11) "1–10" else "11–20"
    val routeText = if (!link) "Apagado" else if (!online) "Buscando…" else route.orEmpty()
    val switches = listOfNotNull(
        setScreen?.let { LinkSwitch(Glyph.PHONE, "Pantalla", screenOn, enabled = online, description = "Pantalla del móvil", onChange = it) },
        setLink?.let { LinkSwitch(Glyph.PC, "Ordenador", link, description = "Conexión con el ordenador", onChange = it) },
    )
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PageRail(views, PageView.Native, if (needs) setOf(PageView.Native) else emptySet(), showPage)
        PageHeader(
            "Ordenador", "escritorios ${model.set}–${model.set + 9}",
            HeaderAction(Glyph.SWAP, "Ver $other: cambiar los juegos de escritorios", enabled = online, onClick = onSwap),
        )
        if (route != null || !link || switches.isNotEmpty()) LinkBar(if (online) Glyph.WIFI else Glyph.NOWIFI, routeText, switches)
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
                groups.forEach { (ws, list) ->
                    Text("Escritorio $ws", style = Type.cota, modifier = Modifier.padding(top = 4.dp))
                    list.forEach { s ->
                        SessionRow(s.agent, s.title, AgentState.of(s.state), s.last, { if (model.fallback) onFocus(s.addr) else onOpen(s) })
                    }
                }
                if (groups.isEmpty()) Text("Sin sesiones de agentes abiertas", style = Type.small)
            }
            OthersButton(others, othersOpen, online) { othersOpen = !othersOpen }
            if (othersOpen && online) {
                if (others.isEmpty()) Text("Ninguna otra ventana", style = Type.small)
                others.forEach { w ->
                    val name = w.title.ifEmpty { w.cls }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(role = Role.Button) { onFocus(w.addr) }
                            .semantics { contentDescription = "Ir a $name" }
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { Text(name, style = Type.body, maxLines = 1) }
                }
            }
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

@Composable
private fun OthersButton(others: List<NativeWindow>, open: Boolean, enabled: Boolean, toggle: () -> Unit) {
    val names = others.joinToString(", ") { it.title.ifEmpty { it.cls } }.ifEmpty { "ninguna" }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, Ink.borderControl, RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = toggle)
            .semantics { contentDescription = "Otras ventanas: $names" }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LineIcon(Glyph.SQUARE, Ink.text, 20.dp)
        Text("Otras ventanas", style = Type.body, modifier = Modifier.weight(1f))
        LineIcon(if (open) Glyph.MINUS else Glyph.CHEV, Ink.textMuted, 20.dp)
    }
}

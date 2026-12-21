package dev.vivac.launcher.pc

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.ajustes.Toggle
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type
import dev.vivac.launcher.ui.PageHeader

/**
 * Page -2, the puesto: how the phone reaches the computer. The way there top to bottom (what does not work is drawn
 * faint, its link dashed), the first thing in the way, the pairing, and the switches that decide it: the computer link
 * and Tailscale over mobile data.
 */
@Composable
fun PuestoPage(
    model: PuestoModel,
    link: Boolean,
    setLink: (Boolean) -> Unit,
    tsOnCell: Boolean,
    setTsOnCell: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** The computer's saved sessions and power words; null (not answered, or an old computer), neither section shows. */
    host: PcHost? = null,
    onSave: () -> Unit = {},
    onLoad: (Int) -> Unit = {},
    onPower: (String) -> Unit = {},
) {
    // One thing asked at a time: a session to load ("load:I") or a power word ("power:W"); a second tap does it.
    var asking by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PageHeader("Puesto", "del móvil al ordenador")
        model.warning?.let { Warning(it) }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ink.surface).padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            model.hops.forEachIndexed { i, hop ->
                HopRow(hop)
                if (i < model.hops.lastIndex) Link(solid = hop.lit && model.hops[i + 1].lit)
            }
        }
        Text(model.paired, style = Type.small)
        Toggle("Ordenador", "Conexión con el ordenador: touchpad, escritorios y sesiones.", link) { setLink(!link) }
        Toggle(
            "Tailscale con datos móviles",
            "Buscar el ordenador por Tailscale también con datos móviles, que gasta datos. Apagado, solo por Wi-Fi o cable.",
            tsOnCell,
        ) { setTsOnCell(!tsOnCell) }
        if (host != null) {
            Section("Sesiones del ordenador")
            Button("Guardar sesión ahora", onClick = onSave)
            if (host.snaps.isEmpty()) Text("No hay sesiones guardadas.", style = Type.small)
            host.snaps.forEach { snap ->
                val key = "load:${snap.i}"
                Choice(snap.label(), selected = asking == key) { asking = if (asking == key) null else key }
                if (asking == key) Confirm(
                    "Abre en el ordenador las ventanas de esa sesión, además de las que ya hay.",
                    "Cargar esta sesión",
                    { asking = null; onLoad(snap.i) },
                ) { asking = null }
            }
            if (host.power.isNotEmpty()) {
                Section("Energía del ordenador")
                host.power.forEach { word ->
                    val (name, yes, note) = POWER_TEXT.getValue(word)
                    val key = "power:$word"
                    Choice(name, selected = asking == key) { asking = if (asking == key) null else key }
                    if (asking == key) Confirm(note, yes, { asking = null; onPower(word) }) { asking = null }
                }
            }
        }
    }
}

/** For each power word: its button, the button that does it, and what it means for the phone. */
private val POWER_TEXT = mapOf(
    "off" to Triple("Apagar", "Sí, apagar", "Guarda la sesión y apaga el ordenador. No podrás volver a encenderlo desde el móvil."),
    "reboot" to Triple("Reiniciar", "Sí, reiniciar", "Guarda la sesión y reinicia el ordenador. Vuelve solo en un par de minutos."),
    "suspend" to Triple("Suspender", "Sí, suspender", "Suspende el ordenador. No podrás volver a despertarlo desde el móvil."),
)

@Composable
private fun Section(title: String) {
    Text(title, style = Type.cota, modifier = Modifier.padding(top = 10.dp).semantics { heading() })
}

@Composable
private fun Button(title: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Ink.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(title, style = Type.body.copy(color = Ink.accentText)) }
}

/** A row that asks before acting: selected, it is outlined and its confirmation shows under it. */
@Composable
private fun Choice(title: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Ink.surface)
            .border(1.5.dp, if (selected) Ink.primary else Ink.surface, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(title, style = Type.body) }
}

@Composable
private fun Confirm(note: String, yes: String, onYes: () -> Unit, onNo: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(note, style = Type.small)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                yes,
                style = Type.body.copy(color = Ink.deep),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Ink.primary)
                    .clickable(role = Role.Button, onClick = onYes)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
            Text(
                "Cancelar",
                style = Type.body,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .border(1.5.dp, Ink.borderControl, RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClick = onNo)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun Warning(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.5.dp, Ink.primary, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) { Text(text, style = Type.body) }
}

@Composable
private fun HopRow(hop: Hop) {
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "${hop.name}: ${hop.detail}" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Lit: a filled dot; not working: an empty ring, never colour alone.
        Box(
            Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(if (hop.lit) Ink.primary else Ink.deep)
                .border(1.5.dp, if (hop.lit) Ink.primary else Ink.borderControl, CircleShape),
        )
        Column(Modifier.weight(1f)) {
            Text(hop.name, style = Type.section.copy(color = if (hop.lit) Ink.text else Ink.textMuted))
            Text(hop.detail, style = Type.small)
        }
    }
}

/** The line between two hops, under the dots' centre: solid when both work, dashed when either does not. */
@Composable
private fun Link(solid: Boolean) {
    Canvas(Modifier.padding(start = 6.dp).width(2.dp).height(22.dp)) {
        drawLine(
            if (solid) Ink.primary else Ink.borderControl,
            Offset(size.width / 2, 0f),
            Offset(size.width / 2, size.height),
            strokeWidth = size.width,
            pathEffect = if (solid) null else PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
        )
    }
}

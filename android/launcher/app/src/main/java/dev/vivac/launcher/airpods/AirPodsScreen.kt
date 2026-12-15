package dev.vivac.launcher.airpods

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Contours
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type

private val CELL = RoundedCornerShape(18.dp)
private val PILL = RoundedCornerShape(999.dp)
private const val LOW = 20

/** The parts in the order the screen shows them, by name. */
private val PARTS = listOf(Part.LEFT to "Izquierdo", Part.RIGHT to "Derecho", Part.CASE to "Estuche")

/** The modes in the order the screen shows them: two rows of two. */
private val MODES = listOf(ListeningMode.OFF, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE, ListeningMode.NOISE)

/**
 * The AirPods' own screen: each part's charge and the listening mode, once vivac is linked to them; until then,
 * where it stands. Opened only from their switch in the shade.
 */
@Composable
fun AirPodsScreen(state: AirPodsState, onMode: (ListeningMode) -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Ink.deep)) {
        Contours(Modifier.fillMaxSize(), color = Ink.surface)
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("VIVAC · AURICULARES", style = Type.cota.copy(fontSize = 10.sp), modifier = Modifier.weight(1f))
                Pill("Cerrar", onClose)
            }
            Text("AirPods", style = Type.title.copy(fontSize = 44.sp, lineHeight = 46.sp, letterSpacing = (-0.04).em, color = Brand.papel50), modifier = Modifier.semantics { heading() })
            when (state) {
                AirPodsState.Resting -> Standing("En reposo. vivac no les pide nada hasta que tú lo digas.", "Conectar", onRetry)
                AirPodsState.Reaching -> Text("Conectando…", style = Type.body)
                is AirPodsState.Lost -> Standing(state.why, "Reintentar", onRetry)
                is AirPodsState.Linked -> Linked(state, onMode)
            }
        }
    }
}

@Composable
private fun Standing(line: String, button: String, onClick: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(line, style = Type.body)
        Pill(button, onClick)
    }
}

@Composable
private fun Linked(state: AirPodsState.Linked, onMode: (ListeningMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PARTS.forEach { (part, name) -> Cell(name, state.battery[part], Modifier.weight(1f)) }
    }
    Text("MODO DE ESCUCHA", style = Type.cota.copy(fontSize = 10.sp, color = Ink.measure), modifier = Modifier.padding(top = 8.dp).semantics { heading() })
    MODES.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { mode -> ModeButton(mode, chosen = state.mode == mode, Modifier.weight(1f)) { onMode(mode) } }
        }
    }
}

/** One part's charge: its name, the figure, and a bar that turns coral when low. Away, a dash. */
@Composable
private fun Cell(name: String, charge: Charge?, modifier: Modifier) {
    val spoken = when {
        charge == null -> "$name, sin datos"
        charge.charging -> "$name, ${charge.level} %, cargando"
        else -> "$name, ${charge.level} %"
    }
    Column(
        modifier
            .clip(CELL)
            .background(Ink.surface)
            .border(1.dp, Ink.field, CELL)
            .clearAndSetSemantics { contentDescription = spoken }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(name.uppercase(), style = Type.cota.copy(fontSize = 10.sp), maxLines = 1, softWrap = false)
        // One size for every figure, small enough that "100" and its sign fit a third of the screen on one line.
        Row(verticalAlignment = Alignment.Bottom) {
            Text(charge?.level?.toString() ?: "—", style = Type.figure.copy(fontSize = 20.sp, lineHeight = 26.sp), maxLines = 1, softWrap = false)
            if (charge != null) Text(" %", style = Type.small.copy(fontSize = 12.sp, lineHeight = 22.sp), maxLines = 1, softWrap = false)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(PILL).background(Ink.field)) {
            if (charge != null) {
                Box(Modifier.fillMaxWidth(charge.level / 100f).height(6.dp).clip(PILL).background(if (charge.level < LOW) Ink.primary else Ink.ok))
            }
        }
        Text(if (charge?.charging == true) "Cargando" else " ", style = Type.small)
    }
}

/** A listening mode: glacier-filled when it is the one the AirPods are in. */
@Composable
private fun ModeButton(mode: ListeningMode, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .heightIn(min = 56.dp)
            .clip(CELL)
            .background(if (chosen) Ink.measure else Ink.surface)
            .border(1.dp, if (chosen) Ink.measure else Ink.field, CELL)
            .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(mode.title, style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp, color = if (chosen) Ink.deep else Ink.text))
    }
}

@Composable
private fun Pill(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = Type.body,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(PILL)
            .clickable(role = Role.Button, onClick = onClick)
            .border(1.dp, Ink.borderControl, PILL)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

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
) {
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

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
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
private const val STEP = 10

/** The parts in the order the screen shows them, by name. */
private val PARTS = listOf(Part.LEFT to "Izquierdo", Part.RIGHT to "Derecho", Part.CASE to "Estuche")

/** The modes in the order the screen shows them: two rows of two. */
private val MODES = listOf(ListeningMode.OFF, ListeningMode.TRANSPARENCY, ListeningMode.ADAPTIVE, ListeningMode.NOISE)

/** What the AirPods' screen can ask for. */
data class AirPodsActions(
    val mode: (ListeningMode) -> Unit = {},
    val set: (Setting, Int) -> Unit = { _, _ -> },
    val rename: (String) -> Unit = {},
    /** Reach for them again (or for the first time). */
    val retry: () -> Unit = {},
    val close: () -> Unit = {},
    /** Start listening to the air for them. */
    val seek: () -> Unit = {},
    val stopSeeking: () -> Unit = {},
    /** Show their last place on the map. */
    val showPlace: () -> Unit = {},
    /** Play the call through them, and stop it. */
    val ring: () -> Unit = {},
    val quiet: () -> Unit = {},
    /** Place one of the two in the room, and stop placing. */
    val locate: (Part) -> Unit = {},
    val stopLocating: () -> Unit = {},
)

/**
 * What the screen has for finding them: whether this phone [offered] it at all, the [search] by signal while
 * one is under way, the [place] the phone was at when they last dropped off it, and whether the call is [ringing].
 */
data class Finding(val offered: Boolean = false, val search: Search? = null, val place: Place? = null, val ringing: Boolean = false, val locating: Locating? = null)

/**
 * The AirPods' own screen: each part's charge, the listening mode and the settings they report, once vivac is
 * linked to them; until then, where it stands. A part that is silent now (in the closed case, say) shows the
 * charge [remembered] from the last time it spoke, faint, with how long ago that was at [now]. While a search by
 * signal is under way the screen is that reading alone.
 */
@Composable
fun AirPodsScreen(state: AirPodsState, act: AirPodsActions, remembered: Map<Part, Remembered> = emptyMap(), now: Long = 0, find: Finding = Finding()) {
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
                Pill("Cerrar", act.close)
            }
            Text("AirPods", style = Type.title.copy(fontSize = 44.sp, lineHeight = 46.sp, letterSpacing = (-0.04).em, color = Brand.papel50), modifier = Modifier.semantics { heading() })
            if (find.search != null) {
                Seeking(find.search, find.locating, now, find.ringing, act)
            } else {
                when (state) {
                    AirPodsState.Resting -> Standing("En reposo. vivac no les pide nada hasta que tú lo digas.", "Conectar", act.retry)
                    AirPodsState.Reaching -> Text("Conectando…", style = Type.body)
                    is AirPodsState.Lost -> Standing(state.why, "Reintentar", act.retry)
                    is AirPodsState.Linked -> Linked(state, remembered, now, act)
                }
                if (find.offered) Find(find.place, find.ringing, now, act)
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
private fun Linked(state: AirPodsState.Linked, remembered: Map<Part, Remembered>, now: Long, act: AirPodsActions) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PARTS.forEach { (part, name) ->
            val live = state.battery[part]
            Cell(name, live ?: remembered[part]?.charge, old = if (live == null) remembered[part]?.let { AirPodsMemory.ago(now, it.at) } else null, Modifier.weight(1f))
        }
    }
    if (state.ears.isNotEmpty()) Text("Ahora: " + state.ears.joinToString(" · ") { it.title }, style = Type.small)
    Heading("MODO DE ESCUCHA")
    MODES.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { mode -> ModeButton(mode, chosen = state.mode == mode, Modifier.weight(1f)) { act.mode(mode) } }
        }
    }
    // Only what this pair reported: not every model has every setting.
    val shown = Setting.entries.filter { it in state.settings }
    if (shown.isNotEmpty()) {
        Heading("AJUSTES")
        shown.forEach { setting -> SettingRow(setting, state.settings.getValue(setting)) { act.set(setting, it) } }
    }
    if (state.name != null) {
        Heading("NOMBRE")
        Name(state.name, state.model.orEmpty(), act.rename)
    }
}

/** The way into finding them: where they last dropped off the phone, and the search by signal. */
@Composable
private fun Find(place: Place?, ringing: Boolean, now: Long, act: AirPodsActions) {
    Heading("ENCONTRAR")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CELL).background(Ink.surface).border(1.dp, Ink.field, CELL).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (place == null) {
            Text("Aún no hay un último sitio guardado.", style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp), modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        } else {
            Column(Modifier.weight(1f)) {
                Text("Último sitio", style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp))
                Text("${AirPodsMemory.ago(now, place.at)} · a menos de ${place.radius} m", style = Type.small.copy(fontSize = 11.sp, lineHeight = 16.sp))
            }
            Pill("Mapa", act.showPlace)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Buscar por señal", act.seek)
        Ring(ringing, act)
    }
    Text(SOUND_LIMIT, style = Type.small)
}

/** What can sound, said plainly beside the button. */
private const val SOUND_LIMIT = "Suenan los auriculares que estén fuera del estuche y conectados al teléfono. El estuche no puede sonar desde vivac."

/** The call's button: starts it, or stops it while it sounds. */
@Composable
private fun Ring(ringing: Boolean, act: AirPodsActions) {
    if (ringing) Pill("Parar el sonido", act.quiet) else Pill("Hacer sonar", act.ring)
}

/** The weakest and the strongest signal the bar spans, in dBm. */
private const val FAINT = -100f
private const val FULL = -40f

/** The two that speak for themselves, in the order the screen shows them. */
private val SPEAKERS = listOf(Part.LEFT to "Izquierdo", Part.RIGHT to "Derecho")

/**
 * The search by signal: each AirPod's own reading side by side (how near it seems, whether that is growing,
 * the strength itself), and, on request, one of them placed in the room. Signal alone tells near from far and
 * nothing about which way; placing needs a walk with the phone.
 */
@Composable
private fun Seeking(search: Search, locating: Locating?, now: Long, ringing: Boolean, act: AirPodsActions) {
    Heading("BUSCAR POR SEÑAL")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SPEAKERS.forEach { (part, name) -> Reading(name, search.trail(part, now), Modifier.weight(1f)) }
    }
    if (locating == null) {
        Text("Ve hacia donde la señal crezca. El estuche no tiene voz propia: se le oye por el auricular que lleve dentro.", style = Type.small)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SPEAKERS.forEach { (part, name) -> Pill("Situar ${name.lowercase()}") { act.locate(part) } }
        }
    } else {
        Placing(locating, SPEAKERS.first { it.first == locating.part }.second, act.stopLocating)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Dejar de buscar", act.stopSeeking)
        Ring(ringing, act)
    }
}

/** One AirPod's reading: its name, how near it seems, a bar for the strength, and which way it is going. */
@Composable
private fun Reading(name: String, trail: Trail?, modifier: Modifier) {
    val near = trail?.near
    val level = trail?.level
    val reach by androidx.compose.animation.core.animateFloatAsState(
        if (level == null) 0f else ((level.toFloat() - FAINT) / (FULL - FAINT)).coerceIn(0.02f, 1f), label = "reach",
    )
    Column(
        modifier
            .clip(CELL)
            .background(Ink.surface)
            .border(1.dp, Ink.field, CELL)
            .clearAndSetSemantics { contentDescription = if (near == null) "$name: sin señal." else "$name: ${near.title}. ${trail.trend.title}." }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name.uppercase(), style = Type.cota.copy(fontSize = 10.sp), maxLines = 1, softWrap = false)
        Text(
            near?.title ?: "Sin señal",
            style = Type.title.copy(fontSize = 20.sp, lineHeight = 24.sp, color = if (near == null) Ink.textMuted else Brand.papel50),
            maxLines = 1, softWrap = false,
        )
        Box(Modifier.fillMaxWidth().height(8.dp).clip(PILL).background(Ink.field)) {
            Box(Modifier.fillMaxWidth(reach).height(8.dp).clip(PILL).background(Ink.measure))
        }
        Text(
            if (trail == null || level == null) " " else "${trail.trend.title} · ${Math.round(level)} dBm",
            style = Type.small.copy(fontSize = 11.sp, lineHeight = 16.sp), maxLines = 1, softWrap = false,
        )
    }
}

/** How many readings a walk needs before its fix is worth showing a margin for. */
private const val ENOUGH = 60

/**
 * One AirPod being placed in the room. Until the walk has covered enough ground it says what to do; then it
 * gives the way (how far, which side, how much higher or lower), with the margin the readings leave.
 */
@Composable
private fun Placing(locating: Locating, name: String, onStop: () -> Unit) {
    val fix = locating.fix
    val pose = locating.pose
    Heading("SITUAR · ${name.uppercase()}")
    Column(
        Modifier.fillMaxWidth().clip(CELL).background(Ink.surface).border(1.dp, Ink.field, CELL).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (pose == null) {
            Text("Buscando dónde está el móvil…", style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp))
            Text("Apunta la cámara a la habitación, con luz.", style = Type.small)
        } else if (fix == null) {
            Text("Camina despacio por la habitación", style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp))
            Text("Con el móvil en la mano, subiéndolo y bajándolo de vez en cuando. Lecturas: ${locating.survey.readings}.", style = Type.small)
        } else {
            val guide = fix.from(pose)
            Text(guide.line, style = Type.title.copy(fontSize = 24.sp, lineHeight = 32.sp, color = Brand.papel50))
            Text(guide.height, style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp))
            Text(
                "Margen de unos ${"%.1f".format(fix.margin).replace('.', ',')} m · ${locating.survey.readings} lecturas" +
                    if (locating.survey.readings < ENOUGH) " · sigue caminando" else "",
                style = Type.small,
            )
        }
    }
    Pill("Dejar de situar", onStop)
}

@Composable
private fun Heading(text: String) {
    Text(text, style = Type.cota.copy(fontSize = 10.sp, color = Ink.measure), modifier = Modifier.padding(top = 8.dp).semantics { heading() })
}

/**
 * One part's charge: its name, the figure, and a bar that turns coral when low. With nothing known, a dash;
 * with only an [old] reading, that reading faint and how long ago it was.
 */
@Composable
private fun Cell(name: String, charge: Charge?, old: String?, modifier: Modifier) {
    val spoken = when {
        charge == null -> "$name, sin datos"
        old != null -> "$name, ${charge.level} %, $old"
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
        Row(Modifier.alpha(if (old != null) 0.5f else 1f), verticalAlignment = Alignment.Bottom) {
            Text(charge?.level?.toString() ?: "—", style = Type.figure.copy(fontSize = 20.sp, lineHeight = 26.sp), maxLines = 1, softWrap = false)
            if (charge != null) Text(" %", style = Type.small.copy(fontSize = 12.sp, lineHeight = 22.sp), maxLines = 1, softWrap = false)
        }
        Box(Modifier.fillMaxWidth().height(6.dp).clip(PILL).background(Ink.field)) {
            if (charge != null) {
                Box(Modifier.fillMaxWidth(charge.level / 100f).height(6.dp).clip(PILL).alpha(if (old != null) 0.5f else 1f).background(if (charge.level < LOW) Ink.primary else Ink.ok))
            }
        }
        Text(old ?: if (charge?.charging == true) "Cargando" else " ", style = Type.small.copy(fontSize = 11.sp, lineHeight = 16.sp), maxLines = 1, softWrap = false)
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

/** One setting, changed the way its kind calls for: a switch, a level with less and more, or a speed that a tap turns. */
@Composable
private fun SettingRow(setting: Setting, value: Int, onChange: (Int) -> Unit) {
    val row = Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CELL).background(Ink.surface).border(1.dp, Ink.field, CELL)
    val title: @Composable (Modifier) -> Unit = { Text(setting.title, style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp), modifier = it) }
    when (setting.kind) {
        Kind.TOGGLE -> {
            val on = value == Setting.ON
            Row(
                row.toggleable(value = on, role = Role.Switch) { onChange(if (it) Setting.ON else Setting.OFF) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                title(Modifier.weight(1f))
                Text(if (on) "Sí" else "No", style = Type.body.copy(fontSize = 15.sp, color = if (on) Ink.measure else Ink.textMuted))
            }
        }
        Kind.LEVEL -> Row(row.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            title(Modifier.weight(1f))
            Step("−", "Menos: ${setting.title}") { onChange(value - STEP) }
            Text("$value", style = Type.body.copy(fontSize = 15.sp), modifier = Modifier.widthIn(min = 28.dp).testTag("level:${setting.name}"))
            Step("+", "Más: ${setting.title}") { onChange(value + STEP) }
        }
        Kind.SPEED -> Row(
            row.clickable(role = Role.Button) { onChange((value + 1) % Setting.SPEEDS.size) }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            title(Modifier.weight(1f))
            Text(Setting.SPEEDS.getOrElse(value) { "$value" }, style = Type.body.copy(fontSize = 15.sp, color = Ink.measure))
        }
    }
}

@Composable
private fun Step(sign: String, spoken: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(PILL).border(1.dp, Ink.borderControl, PILL)
            .clickable(role = Role.Button, onClick = onClick).clearAndSetSemantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) { Text(sign, style = Type.body) }
}

/** What they are called and their model; "Cambiar" opens a field to type another name. */
@Composable
private fun Name(name: String, model: String, onRename: (String) -> Unit) {
    var typing by remember { mutableStateOf<String?>(null) }
    val draft = typing
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(CELL).background(Ink.surface).border(1.dp, Ink.field, CELL).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (draft == null) {
            Column(Modifier.weight(1f)) {
                Text(name, style = Type.body.copy(fontSize = 15.sp, lineHeight = 20.sp))
                if (model.isNotBlank()) Text("Modelo $model", style = Type.small.copy(fontSize = 11.sp, lineHeight = 16.sp))
            }
            Pill("Cambiar") { typing = name }
        } else {
            BasicTextField(
                draft, { typing = it }, singleLine = true, textStyle = Type.body.copy(fontSize = 15.sp), cursorBrush = SolidColor(Ink.measure),
                modifier = Modifier.weight(1f).testTag("airpods:name").semantics { contentDescription = "Nombre nuevo" },
            )
            Pill("Guardar") { onRename(draft); typing = null }
        }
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

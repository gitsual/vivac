package dev.vivac.launcher.ajustes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.vivac.launcher.core.Gesture
import dev.vivac.launcher.core.IconPackInfo
import dev.vivac.launcher.core.IconStyle
import dev.vivac.launcher.pc.ModelFailure
import dev.vivac.launcher.pc.ModelState
import dev.vivac.launcher.pc.SpeechModel
import dev.vivac.launcher.theme.Brand
import dev.vivac.launcher.theme.Contours
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type

/** Everything vivac lets you choose, as the settings screen shows it. */
data class SettingsState(
    val locked: Boolean,
    val wallpaper: Boolean,
    val labels: Boolean,
    val tintWidgets: Boolean = true,
    val columns: Int,
    val dotsAllowed: Boolean,
    val counts: Boolean,
    val swipeUp: Gesture,
    val swipeDown: Gesture,
    val doubleTapLock: Boolean,
    val ownShade: Boolean = false,
    /** Whether vivac talks to the computer (touchpad and screen pages). */
    val pcLink: Boolean = true,
    /** Whether Tailscale may be dialled over mobile data (it spends data). */
    val tsOnCell: Boolean = false,
    /** Android refuses vivac the network (the Network permission is revoked). */
    val pcDenied: Boolean = false,
    /** Whether the computer answers now: updating from it needs it. */
    val pcOnline: Boolean = false,
    /** An update from the computer is downloading now. */
    val updating: Boolean = false,
    val isHome: Boolean,
    val iconStyle: IconStyle = IconStyle.GLYPHS,
    val iconPack: String? = null,
    val packs: List<IconPackInfo> = emptyList(),
    val contacts: Boolean = false,
    /** Apps a gesture can open, with the ones chosen for each swipe. */
    val apps: List<dev.vivac.launcher.apps.InstalledApp> = emptyList(),
    val swipeUpApp: String? = null,
    val swipeDownApp: String? = null,
    val calendar: Boolean = false,
    val files: Boolean = false,
    val protectHidden: Boolean = false,
    val blurSheets: Boolean = true,
    val blurWallpaper: Boolean = false,
    val camps: List<String> = emptyList(),
    val twoFinger: Map<dev.vivac.launcher.core.TwoFinger, Pair<Gesture, String?>> = emptyMap(),
    val currentCamp: String? = null,
    val veil: dev.vivac.launcher.core.Veil = dev.vivac.launcher.core.Veil.MEDIO,
    /** The speech models, or null where dictation is not wired. */
    val speech: SpeechChoice? = null,
)

/** The speech models as settings shows them: the chosen one, where each stands and which waits for a yes. */
class SpeechChoice(val selected: SpeechModel, val states: Map<SpeechModel, ModelState>, val asking: SpeechModel? = null)

/** What each choice on the settings screen does. */
class SettingsActions(
    val toggleLock: () -> Unit = {},
    val toggleWallpaper: () -> Unit = {},
    val changeWallpaper: () -> Unit = {},
    val paintLock: () -> Unit = {},
    val toggleProtectHidden: () -> Unit = {},
    val toggleFiles: () -> Unit = {},
    val chooseVeil: (dev.vivac.launcher.core.Veil) -> Unit = {},
    val useLockAdmin: () -> Unit = {},
    val toggleBlurSheets: () -> Unit = {},
    val toggleBlurWallpaper: () -> Unit = {},
    val saveCamp: (String) -> Unit = {},
    val importLayout: () -> Unit = {},
    val chooseTwoFinger: (dev.vivac.launcher.core.TwoFinger, Gesture, String?) -> Unit = { _, _, _ -> },
    val switchCamp: (String) -> Unit = {},
    val deleteCamp: (String) -> Unit = {},
    val restoreLock: () -> Unit = {},
    val toggleLabels: () -> Unit = {},
    val toggleTintWidgets: () -> Unit = {},
    val setColumns: (Int) -> Unit = {},
    val allowDots: () -> Unit = {},
    val toggleCounts: () -> Unit = {},
    val setSwipeUp: (Gesture, String?) -> Unit = { _, _ -> },
    val setSwipeDown: (Gesture, String?) -> Unit = { _, _ -> },
    val toggleDoubleTap: () -> Unit = {},
    val toggleOwnShade: () -> Unit = {},
    val togglePcLink: () -> Unit = {},
    val toggleTsOnCell: () -> Unit = {},
    val updateFromPc: () -> Unit = {},
    val backUp: () -> Unit = {},
    val restore: () -> Unit = {},
    val becomeHome: () -> Unit = {},
    val close: () -> Unit = {},
    val chooseIcons: (IconStyle) -> Unit = {},
    val chooseIconPack: (String) -> Unit = {},
    val toggleContacts: () -> Unit = {},
    val toggleCalendar: () -> Unit = {},
    val chooseSpeechModel: (SpeechModel) -> Unit = {},
    val downloadModel: (SpeechModel) -> Unit = {},
    val confirmDownload: () -> Unit = {},
    val declineDownload: () -> Unit = {},
    val deleteModel: (SpeechModel) -> Unit = {},
)

/** vivac's settings: one screen, grouped as the camp is (home, petate, notices, gestures, copies). */
@Composable
fun SettingsScreen(state: SettingsState, act: SettingsActions) {
    Box(Modifier.fillMaxSize().background(Ink.deep)) {
        Contours(Modifier.fillMaxSize(), color = Ink.surface)
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("VIVAC · AJUSTES", style = Type.cota.copy(fontSize = 10.sp), modifier = Modifier.weight(1f))
                Choice("Cerrar", on = false, onClick = act.close)
            }
            Text("Ajustes", style = Type.title.copy(fontSize = 44.sp, lineHeight = 46.sp, letterSpacing = (-0.04).em, color = Brand.papel50), modifier = Modifier.semantics { heading() })

            Section("CAMPAMENTO")
            if (!state.isHome) Toggle("vivac como app de inicio", "Ahora usas otra; los atajos y «Añadir a inicio» solo llegan a la app de inicio.", false, act.becomeHome)
            Toggle("Bloquear el campamento", "Nada se arrastra mientras esté bloqueado.", state.locked, act.toggleLock)
            Toggle("Fondo del teléfono", "Tu fondo de pantalla detrás, con el velo de la noche encima.", state.wallpaper, act.toggleWallpaper)
            if (state.wallpaper) {
                Action("Cambiar el fondo de pantalla", act.changeWallpaper)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Velo de la noche", style = Type.body, modifier = Modifier.weight(1f))
                    dev.vivac.launcher.core.Veil.entries.forEach { v -> Choice(v.title, state.veil == v) { act.chooseVeil(v) } }
                }
                Toggle("Desenfocar tu fondo", "Tu fondo, borroso detrás del campamento.", state.blurWallpaper, act.toggleBlurWallpaper)
            }
            Toggle("Desenfocar detrás de los menús", "El campamento se difumina mientras un menú está abierto.", state.blurSheets, act.toggleBlurSheets)
            Toggle("Nombres bajo las apps", "Sin nombres, TalkBack los sigue leyendo.", state.labels, act.toggleLabels)
            Toggle("Widgets con los colores de vivac", "Tiñe cada widget: su negro pasa a ser el de las tarjetas y su blanco, el papel.", state.tintWidgets, act.toggleTintWidgets)

            Section("PANTALLA DE BLOQUEO")
            Action("Poner la noche de vivac", act.paintLock)
            Action("Volver a tu fondo", act.restoreLock)

            Section("ICONOS")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconStyle.entries.forEach { st -> Choice(st.title, state.iconStyle == st) { act.chooseIcons(st) } }
            }
            if (state.iconStyle == IconStyle.PACK) {
                if (state.packs.isEmpty()) {
                    Text("No hay ningún pack de iconos instalado. Busca «icon pack» en tu tienda de apps.", style = Type.small)
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.packs.forEach { p -> Choice(p.label, state.iconPack == p.packageName) { act.chooseIconPack(p.packageName) } }
                    }
                }
            }
            if (state.iconStyle != IconStyle.GLYPHS) Text("Las apps sin icono en este estilo siguen con su glifo de vivac.", style = Type.small)

            Section("PETATE")
            Toggle("Buscar en contactos", "El buscador del petate también encuentra personas. Android te pedirá permiso.", state.contacts, act.toggleContacts)
            Toggle("Buscar en el calendario", "Y tus próximos eventos, hasta medio año.", state.calendar, act.toggleCalendar)
            Toggle("Buscar en fotos, vídeos y música", "Por su nombre. Android te pedirá permiso; los documentos quedan fuera del alcance de una app.", state.files, act.toggleFiles)
            Toggle("Pedir huella para ver las ocultas", "El chip «Ocultas» pide tu huella o tu PIN. Quitarlo también.", state.protectHidden, act.toggleProtectHidden)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Columnas", style = Type.body, modifier = Modifier.weight(1f))
                listOf(4, 5).forEach { n -> Choice("$n", state.columns == n) { act.setColumns(n) } }
            }

            Section("AVISOS")
            if (!state.dotsAllowed) Action("Activar los puntos de aviso", act.allowDots)
            Toggle("Número de avisos", "En vez del punto, cuántos tiene cada app.", state.counts, act.toggleCounts)
            Toggle("Barra y avisos de vivac en todas las apps", "La barra de vivac tapa la de Android y, al bajar la cortina, se abre Avisos. Usa el servicio de accesibilidad de vivac, que no lee nada.", state.ownShade, act.toggleOwnShade)

            Section("ORDENADOR")
            Toggle("Conexión con el ordenador", "Con ella van el touchpad y los escritorios 11–20 del ordenador, a la izquierda del campamento. Apagada, se detiene todo: vivac no busca el ordenador y el ordenador no le empuja nada.", state.pcLink, act.togglePcLink)
            if (state.pcDenied) Text("vivac no tiene permiso de red: actívalo en los ajustes de la app.", style = Type.small.copy(color = Ink.accentText))
            Toggle("Tailscale con datos móviles", "Buscar el ordenador por Tailscale también con datos móviles, que gasta datos. Apagado, solo por Wi-Fi o cable.", state.tsOnCell, act.toggleTsOnCell)
            dev.vivac.launcher.pc.UpdateButton(state.updating, state.pcOnline, act.updateFromPc, Modifier.fillMaxWidth())

            state.speech?.let { speech ->
                Section("DICTADO")
                Text("Modelos para transcribir la voz en el móvil. Se descargan una vez y se quedan aquí.", style = Type.small)
                speech.states.forEach { (model, modelState) ->
                    ModelEntry(model, modelState, chosen = model == speech.selected, asking = model == speech.asking, act = act)
                }
            }

            Section("GESTOS")
            GestureRow("Deslizar hacia arriba", state.swipeUp, state.swipeUpApp, state.apps, act.setSwipeUp)
            GestureRow("Deslizar hacia abajo", state.swipeDown, state.swipeDownApp, state.apps, act.setSwipeDown)
            state.twoFinger.forEach { (t, chosen) ->
                GestureRow(t.title, chosen.first, chosen.second, state.apps) { g, app -> act.chooseTwoFinger(t, g, app) }
            }
            Toggle("Doble toque apaga la pantalla", "Usa el servicio de accesibilidad de vivac, que no lee nada.", state.doubleTapLock, act.toggleDoubleTap)
            Action("Apagar sin Accesibilidad", act.useLockAdmin)
            Text("Como administrador de dispositivo. Android pedirá el PIN, no la huella, al desbloquear después.", style = Type.small)

            Section("COPIA")
            Action("Guardar una copia del campamento", act.backUp)
            Action("Restaurar una copia", act.restore)
            Action("Importar de Nova o Lawnchair", act.importLayout)

            Section("PERFILES")
            Text("Guarda el campamento entero con un nombre y cambia entre ellos. Los widgets se quedan como están.", style = Type.small)
            state.camps.forEach { p ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { Choice(p, state.currentCamp == p) { act.switchCamp(p) } }
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(role = Role.Button) { act.deleteCamp(p) }
                            .semantics { contentDescription = "Borrar el perfil $p" },
                        contentAlignment = Alignment.Center,
                    ) { Text("×", style = Type.body.copy(color = Ink.textMuted)) }
                }
            }
            CampSaver(act.saveCamp)
        }
    }
}

/** One speech model: choosing it, its size and state, and the one thing that can be done with it now. */
@Composable
private fun ModelEntry(model: SpeechModel, state: ModelState, chosen: Boolean, asking: Boolean, act: SettingsActions) {
    val size = "${(model.bytes + MB / 2) / MB} MB"
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("model ${model.name}")
            .clip(RoundedCornerShape(16.dp))
            .background(Ink.surface)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Choice(if (model == SpeechModel.SMALL) "Preciso (small)" else "Rápido (base)", chosen) { act.chooseSpeechModel(model) }
        Text("$size · ${describe(model, state)}", style = Type.small)
        if (asking) {
            Text("Estás con datos móviles o en una red de uso limitado. ¿Descargar $size?", style = Type.small.copy(color = Ink.accentText))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Descargar ahora", false, act.confirmDownload)
                Choice("Cancelar", false, act.declineDownload)
            }
            return@Column
        }
        when (state) {
            is ModelState.Missing -> Choice(if (state.partial > 0) "Reanudar" else "Descargar", false) { act.downloadModel(model) }
            is ModelState.Failed -> Choice("Reintentar", false) { act.downloadModel(model) }
            // The chosen one is what dictation needs; only the other can go.
            ModelState.Ready -> if (!chosen) Choice("Borrar", false) { act.deleteModel(model) }
            is ModelState.Downloading, ModelState.Verifying -> Unit
        }
    }
}

private fun describe(model: SpeechModel, state: ModelState) = when (state) {
    is ModelState.Missing -> if (state.partial > 0) "A medias (${state.partial * 100 / model.bytes} %)" else "Sin descargar"
    is ModelState.Downloading -> "Descargando ${state.done * 100 / state.total} %"
    ModelState.Verifying -> "Comprobando…"
    ModelState.Ready -> "Descargado"
    is ModelState.Failed -> when (state.why) {
        ModelFailure.Network -> "La descarga se ha cortado"
        ModelFailure.NoSpace -> "No hay espacio libre suficiente"
        ModelFailure.Corrupt -> "El archivo llegó dañado"
    }
}

private const val MB = 1_000_000L

@Composable
private fun Section(title: String) {
    Text(title, style = Type.cota.copy(fontSize = 10.sp), modifier = Modifier.padding(top = 14.dp).semantics { heading() })
}

@Composable
internal fun Toggle(title: String, detail: String, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Ink.surface)
            .clickable(role = Role.Switch, onClick = onClick)
            .semantics(mergeDescendants = true) { selected = on }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.body)
            Text(detail, style = Type.small)
        }
        // On: a coral bar with its word, never colour alone.
        Text(
            if (on) "SÍ" else "NO",
            style = Type.cota.copy(fontSize = 11.sp, color = if (on) Ink.deep else Ink.text),
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(if (on) Ink.primary else Ink.deep)
                .border(1.5.dp, if (on) Ink.primary else Ink.borderControl, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun Action(title: String, onClick: () -> Unit) {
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

/** A swipe's action; "Abrir una app" adds a search over your apps to choose which. */
@Composable
private fun GestureRow(title: String, current: Gesture, app: String?, apps: List<dev.vivac.launcher.apps.InstalledApp>, onPick: (Gesture, String?) -> Unit) {
    var query by rememberSaveable(title) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val chosen = apps.firstOrNull { it.packageName == app }?.label
        Text(if (current == Gesture.APP && chosen != null) "$title: $chosen" else title, style = Type.body)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Gesture.entries.forEach { g -> Choice(g.title, current == g) { onPick(g, app) } }
        }
        if (current == Gesture.APP) {
            androidx.compose.foundation.text.BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = Type.body,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Ink.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ink.surface)
                    .border(1.5.dp, Ink.primary, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 11.dp)
                    .semantics { contentDescription = "Qué app abre: $title" },
            )
            dev.vivac.launcher.petate.Pack.search(apps, query).take(5).forEach { a ->
                Choice(a.label, a.packageName == app) { onPick(Gesture.APP, a.packageName) }
            }
        }
    }
}

@Composable
private fun Choice(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 44.dp)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = Type.body.copy(color = if (on) Ink.deep else Ink.text),
            modifier = Modifier
                .height(36.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (on) Ink.primary else Ink.deep)
                .border(1.5.dp, if (on) Ink.primary else Ink.borderControl, RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }
}

/** A name field and a button: saves the camp as it is now under that name. */
@Composable
private fun CampSaver(onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    val save = { onSave(name); name = "" }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.text.BasicTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            textStyle = Type.body,
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Ink.primary),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { save() }),
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Ink.deep)
                .border(1.dp, Ink.borderControl, RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 13.dp)
                .semantics { contentDescription = "Nombre del perfil" },
        )
        Choice("Guardar perfil", false, save)
    }
}

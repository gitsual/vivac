package dev.vivac.launcher.pc

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type
import kotlinx.coroutines.delay

/** Smallest height of anything a finger presses on the computer's pages. */
val PC_TOUCH = 52.dp

/** Whether the microphone may be used: [ask] answers at once when it already may, else asks Android first. */
fun interface MicPermission {
    fun ask(result: (Boolean) -> Unit)
}

/** The real [MicPermission]: RECORD_AUDIO checked, and requested at runtime when missing. */
@Composable
fun rememberMicPermission(): MicPermission {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> pending?.invoke(ok); pending = null }
    return remember(context, launcher) {
        MicPermission { result ->
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) result(true)
            else { pending = result; launcher.launch(Manifest.permission.RECORD_AUDIO) }
        }
    }
}

/** What the voice bar needs: the note, the permission to use the microphone, and a way to tell the user. */
class VoicePort(val note: VoiceNote, val permission: MicPermission, val say: (String) -> Unit)

/** The bar's face for a [VoiceState]: the main button's label, the recording line, and whether discarding is possible. */
data class VoiceLook(val main: String, val status: String?, val canDiscard: Boolean) {
    companion object {
        fun of(state: VoiceState, seconds: Int) = when (state) {
            VoiceState.Idle -> VoiceLook("Grabar", null, false)
            is VoiceState.Recording -> VoiceLook("Enviar", "Grabando $seconds s", true)
        }
    }
}

/**
 * Speaking replaces typing: "Grabar" starts a voice note (asking for the microphone the first time), "Enviar" stops
 * and sends it to the computer, "Descartar" drops it. While recording a one-second ticker shows the seconds and lets
 * the note send itself at its cap.
 */
@Composable
fun VoiceBar(port: VoicePort, modifier: Modifier = Modifier) {
    val state by port.note.state.collectAsState()
    // Leaving the app mid-note drops it: a microphone left open behind the user's back keeps nothing worth sending.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, port.note) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) port.note.discard() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(state) {
        while (state is VoiceState.Recording) {
            seconds = port.note.seconds()
            delay(1000)
            port.note.tick()
        }
    }
    val look = VoiceLook.of(state, seconds)
    val main = {
        if (state is VoiceState.Recording) port.note.send()
        else port.permission.ask { ok ->
            when {
                !ok -> port.say("Sin permiso de micrófono")
                !port.note.record() -> port.say("No se pudo usar el micrófono")
                else -> seconds = 0
            }
        }
    }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PcButton(look.main, Modifier.weight(1f), onClick = main)
        look.status?.let { Text(it, style = Type.label.copy(color = Ink.accentText)) }
        PcButton("Descartar", enabled = look.canDiscard) { port.note.discard() }
    }
}

/** "Pantalla del móvil": the phone as the computer's extra screen, on or off. The whole row is the toggle. */
@Composable
fun ScreenToggle(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = PcToggle("Pantalla del móvil", on, onChange, modifier)

/** "Conexión con el ordenador": the whole link to the computer (touchpad and screen), on or off. */
@Composable
fun LinkToggle(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) = PcToggle("Conexión con el ordenador", on, onChange, modifier)

/**
 * A compact switch for the thin bar of the computer's screen: a short [label] shown, the full [description] spoken, a
 * small switch in VIVAC's colours (not Material's). The whole cell is the toggle, 40 dp tall like the bar.
 */
@Composable
fun BarToggle(label: String, description: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(
        modifier
            .height(40.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = description }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = Type.label, maxLines = 1)
        Box(
            Modifier.size(36.dp, 22.dp)
                .background(if (on) Ink.primary else Ink.field, RoundedCornerShape(11.dp))
                .border(1.5.dp, if (on) Ink.primary else Ink.borderControl, RoundedCornerShape(11.dp))
                .padding(horizontal = 3.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(if (on) 16.dp else 10.dp).background(if (on) Ink.onPrimary else Ink.borderControl, CircleShape))
        }
    }
}

/** A big switch row for the computer's pages; the whole row is the toggle. */
@Composable
fun PcToggle(label: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .heightIn(min = PC_TOUCH)
            .background(Ink.deep.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .toggleable(on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Two lines at most, so two switches share a row on a phone held upright.
        Text(label, style = Type.label, maxLines = 2, modifier = Modifier.weight(1f, fill = false))
        Switch(on, onCheckedChange = null)
    }
}

/** A large, framed text button for the computer's pages. */
@Composable
fun PcButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(
        onClick,
        modifier.heightIn(min = PC_TOUCH).background(Ink.field, RoundedCornerShape(14.dp)).border(1.dp, Ink.borderControl, RoundedCornerShape(14.dp)),
        enabled = enabled,
    ) { Text(label, style = Type.label) }
}

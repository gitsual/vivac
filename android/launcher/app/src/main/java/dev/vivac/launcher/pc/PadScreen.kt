package dev.vivac.launcher.pc

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type

/**
 * The computer's page, left of the camp: the whole middle is a touchpad for the computer's mouse, with its two
 * buttons, a line to type into the computer and the keys a phone keyboard lacks. Its head says which computer and
 * how it is reached, and is where a swipe turns back to the camp (the pad itself keeps every finger).
 */
@Composable
fun PadScreen(state: PcState.Online, send: (String) -> Unit, onLeave: () -> Unit, modifier: Modifier = Modifier) {
    val out by rememberUpdatedState(send)
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(state.host, style = Type.section, modifier = Modifier.weight(1f))
            Text(
                state.route.label,
                style = Type.cota.copy(color = Ink.okText),
                modifier = Modifier.border(1.dp, Ink.ok, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            TextButton(onClick = onLeave) { Text("Campamento", style = Type.label.copy(color = Ink.accentText)) }
        }
        val slop = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
        val gestures = remember(slop) { PadGestures({ out(it) }, slop) }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Ink.raised, RoundedCornerShape(24.dp))
                .border(1.dp, Ink.borderControl, RoundedCornerShape(24.dp))
                .testTag("pad")
                .pointerInput(gestures) {
                    awaitPointerEventScope {
                        while (true) {
                            // Waking up now and then lets a finger held still become a drag.
                            val event = withTimeoutOrNull(50) { awaitPointerEvent() }
                            if (event == null) { gestures.tick(SystemClock.uptimeMillis()); continue }
                            for (c in event.changes) {
                                val id = c.id.value
                                when {
                                    c.pressed && !c.previousPressed -> gestures.down(id, c.position.x, c.position.y, c.uptimeMillis)
                                    c.pressed -> gestures.move(id, c.position.x, c.position.y, c.uptimeMillis)
                                    c.previousPressed -> gestures.up(id, c.uptimeMillis)
                                }
                                c.consume()
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Un dedo mueve el ratón · toca para clic\ndos dedos desplazan · mantén y arrastra",
                style = Type.small,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(24.dp),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PadButton("Clic", Modifier.weight(1f)) { out(Pad.click(Button.LEFT)) }
            PadButton("Clic derecho", Modifier.weight(1f)) { out(Pad.click(Button.RIGHT)) }
        }
        var text by remember { mutableStateOf("") }
        val typeIt = { Pad.type(text)?.let(out); text = "" }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                text,
                { text = it },
                Modifier.weight(1f).testTag("type"),
                singleLine = true,
                textStyle = Type.body,
                placeholder = { Text("Escribir en el ordenador", style = Type.small) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { typeIt() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Ink.primary,
                    unfocusedBorderColor = Ink.borderControl,
                    cursorColor = Ink.primary,
                ),
            )
            PadButton("Enviar") { typeIt() }
        }
        LazyRow(Modifier.fillMaxWidth().testTag("keys"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PadKeys.ALL) { (label, combo) -> PadButton(label) { out(Pad.key(combo)) } }
        }
    }
}

@Composable
private fun PadButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    TextButton(
        onClick,
        modifier.background(Ink.field, RoundedCornerShape(14.dp)).border(1.dp, Ink.borderControl, RoundedCornerShape(14.dp)),
    ) { Text(label, style = Type.label) }
}

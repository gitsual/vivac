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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type

/**
 * The computer's page, left of the camp: the whole middle is a touchpad for the computer's mouse, with its two
 * buttons, a voice bar to dictate to it, the keys a phone keyboard lacks and the toggle that makes the phone its screen. Its head says which computer and
 * how it is reached, and is where a swipe turns back to the camp (the pad itself keeps every finger).
 */
@Composable
fun PadScreen(
    state: PcState.Online,
    send: (String) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    /** Speaking to the computer; absent, no voice bar. */
    voice: VoicePort? = null,
    /** Whether the phone is the computer's extra screen now (its screen session is online). */
    screenOn: Boolean = false,
    setScreen: (Boolean) -> Unit = {},
    /** Switches the whole computer link off (or on); null hides the switch. */
    setLink: ((Boolean) -> Unit)? = null,
    /** The way out's label: "Campamento" as a page of its own, "Volver" when opened from the Ordenador page. */
    leave: String = "Campamento",
) {
    val out by rememberUpdatedState(send)
    // Optimistic: the toggle shows what was asked until the session catches up, or for SCREEN_WAIT_MS at most.
    var wanted by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(screenOn) { if (wanted == screenOn) wanted = null }
    LaunchedEffect(wanted) { if (wanted != null) { delay(SCREEN_WAIT_MS); wanted = null } }
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(state.host, style = Type.section, modifier = Modifier.weight(1f))
            Text(
                state.route.label,
                style = Type.cota.copy(color = Ink.okText),
                modifier = Modifier.border(1.dp, Ink.ok, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
            TextButton(onClick = onLeave, modifier = Modifier.heightIn(min = PC_TOUCH)) { Text(leave, style = Type.label.copy(color = Ink.accentText)) }
        }
        Row(Modifier.fillMaxWidth().testTag("pc:switches"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ScreenToggle(wanted ?: screenOn, { wanted = it; setScreen(it) }, Modifier.weight(1f))
            setLink?.let { LinkToggle(true, it, Modifier.weight(1f)) }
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
            PcButton("Clic", Modifier.weight(1f)) { out(Pad.click(Button.LEFT)) }
            PcButton("Clic derecho", Modifier.weight(1f)) { out(Pad.click(Button.RIGHT)) }
        }
        voice?.let { VoiceBar(it) }
        LazyRow(Modifier.fillMaxWidth().testTag("keys"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(PadKeys.ALL) { (label, combo) -> PcButton(label) { out(Pad.key(combo)) } }
        }
    }
}

/** How long the screen toggle shows a request the computer has not yet followed. */
const val SCREEN_WAIT_MS = 6_000L

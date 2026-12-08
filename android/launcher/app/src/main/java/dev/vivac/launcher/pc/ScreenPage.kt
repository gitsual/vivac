package dev.vivac.launcher.pc

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Ink
import dev.vivac.launcher.theme.Type

/** Width of the strips at the page's left and right edges that leave a swipe to the pager, to turn the page. */
val SCREEN_EDGE = 24.dp

/** Travel of two fingers per wheel step: about a line of text on the computer. */
val SCREEN_SCROLL_STEP = 16.dp

/** One bitmap and one pixel array, reused frame after frame and made anew only when the computer's size changes. */
private class FrameCanvas {
    private var pixels = IntArray(0)
    private var bitmap: Bitmap? = null
    private var image: ImageBitmap? = null

    fun draw(frame: RfbFrame): ImageBitmap? {
        val w = frame.width
        val h = frame.height
        if (w <= 0 || h <= 0) return null
        if (bitmap?.width != w || bitmap?.height != h) {
            pixels = IntArray(w * h)
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { image = it.asImageBitmap() }
        }
        // The frame may have grown since its size was read: keep the last picture until the next frame.
        if (frame.copyInto(pixels)) bitmap!!.setPixels(pixels, 0, w, 0, 0, w, h)
        return image
    }
}

/**
 * The computer's screen, filling its page: the picture aspect-fit, touches driving its pointer ([ScreenTouch]),
 * and a keyboard behind a corner button. Strips [SCREEN_EDGE] wide at the left and right edges are left alone, so a
 * swipe that starts there turns the page.
 */
@Composable
fun ScreenPage(session: ScreenSession, modifier: Modifier = Modifier) {
    val state by session.state.collectAsState()
    val tick by session.frames.collectAsState()
    val density = LocalDensity.current
    val edge = with(density) { SCREEN_EDGE.toPx() }
    val step = with(density) { SCREEN_SCROLL_STEP.toPx() }
    val slop = with(density) { 8.dp.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var typing by remember { mutableStateOf(false) }
    val canvas = remember { FrameCanvas() }
    Box(modifier.fillMaxSize().background(Ink.deep)) {
        val online = state as? ScreenState.Online
        val frame = session.frame
        val fit = online?.let { Fit.of(size.width.toFloat(), size.height.toFloat(), it.width, it.height) }
        val image = if (online != null && frame != null) remember(tick, online) { canvas.draw(frame) } else null
        val touch = remember { mutableStateOf<ScreenTouch?>(null) }
        if (fit != null) touch.value = touch.value?.also { it.fit = fit } ?: ScreenTouch(fit, step, slop, LONG_PRESS_MS)
        Canvas(
            Modifier
                .fillMaxSize()
                .testTag("screen")
                .onSizeChanged { size = it }
                .pointerInput(edge) {
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)
                        // From an edge strip the fingers are the pager's.
                        if (first.position.x < edge || first.position.x > this.size.width - edge) return@awaitEachGesture
                        val t = touch.value ?: return@awaitEachGesture
                        first.consume()
                        t.update(first.uptimeMillis, listOf(Pt(first.position.x, first.position.y))).forEach { session.pointer(it.mask, it.x, it.y) }
                        do {
                            val e = awaitPointerEvent()
                            e.changes.forEach { it.consume() }
                            val down = e.changes.filter { it.pressed }.map { Pt(it.position.x, it.position.y) }
                            val at = e.changes.maxOf { it.uptimeMillis }
                            t.update(at, down).forEach { session.pointer(it.mask, it.x, it.y) }
                        } while (down.isNotEmpty())
                    }
                },
        ) {
            if (image != null && fit != null) drawImage(
                image,
                dstOffset = IntOffset(fit.left.toInt(), fit.top.toInt()),
                dstSize = IntSize(fit.width.toInt(), fit.height.toInt()),
            )
        }
        if (online == null) Text(
            "Esperando la pantalla del ordenador",
            Modifier.align(Alignment.Center).padding(24.dp),
            style = Type.body,
        )
        Column(Modifier.align(Alignment.BottomEnd).padding(horizontal = SCREEN_EDGE, vertical = 8.dp), horizontalAlignment = Alignment.End) {
            if (typing) Keyboard(session)
            TextButton(
                onClick = { typing = !typing },
                modifier = Modifier.background(Ink.deep.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).semantics { contentDescription = "Teclado" },
            ) { Text("⌨", style = Type.label.copy(color = Ink.accentText)) }
        }
    }
}

/** A line typed on the computer, and the keys a phone keyboard lacks. */
@Composable
private fun Keyboard(session: ScreenSession) {
    var line by remember { mutableStateOf("") }
    val send = { if (line.isNotEmpty()) session.type(line); line = "" }
    Column(
        Modifier.fillMaxWidth().background(Ink.deep.copy(alpha = 0.9f), RoundedCornerShape(12.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                line, { line = it },
                Modifier.weight(1f).testTag("screen-line"),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
            )
            TextButton(onClick = send) { Text("Enviar", style = Type.label.copy(color = Ink.accentText)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Intro" to Keysyms.RETURN, "Borrar" to Keysyms.BACKSPACE, "Esc" to Keysyms.ESCAPE, "Tab" to Keysyms.TAB).forEach { (label, sym) ->
                TextButton(onClick = { session.press(sym) }) { Text(label, style = Type.label.copy(color = Ink.accentText)) }
            }
        }
    }
}

private const val LONG_PRESS_MS = 500L


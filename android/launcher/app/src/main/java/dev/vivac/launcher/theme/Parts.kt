package dev.vivac.launcher.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Line icons from the design: SVG path data on a 24-unit grid, 1.75 stroke, round caps. */
object Glyph {
    const val SLIDERS = "M4 7h10M18 7h2M4 17h4M12 17h8M16 5v4M10 15v4"
    const val GRID = "M5 5h4v4H5z M15 5h4v4h-4z M5 15h4v4H5z M15 15h4v4h-4z"
    const val PROMPT = "M4 17l6-6-6-6M12 19h8"
    const val WEB = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18 M3 12h18 M12 3c3 3 3 15 0 18 M12 3c-3 3-3 15 0 18"
    const val SEARCH = "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14z M20 20l-4-4"
    const val ARROW = "M5 12h14M13 6l6 6-6 6"
    const val INFO = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z M12 11v6 M12 7.5v.5"
    const val SQUARE = "M5 5h14v14H5z"
    /** Stop: a rounded square, as on any player's stop button. */
    const val STOP = "M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z"
    const val PLUS = "M12 5v14M5 12h14"
    const val MINUS = "M5 12h14"
    const val CHECK = "M5 12l5 5l9-10"
    const val WIFI = "M2 9a15 15 0 0 1 20 0 M5 12.5a10 10 0 0 1 14 0 M8.5 16a5 5 0 0 1 7 0 M12 19.5h.01"
    const val VOLUME = "M4 9h4l5-4v14l-5-4H4z M16.5 8.5a5 5 0 0 1 0 7 M19 6a9 9 0 0 1 0 12"
    const val TORCH = "M8 3h8v4l-2 4v10h-4V11L8 7z M12 13v2"
    const val BELL = "M6 16V11a6 6 0 0 1 12 0v5l2 2H4z M10 20a2 2 0 0 0 4 0"
    const val CLOSE = "M6 6l12 12M18 6L6 18"
    const val REPLY = "M10 8L4 13l6 5 M4 13h10a6 6 0 0 1 6 6"
    const val SEND = "M4 12l16-8-6 16-3-7z"
    const val LOCK = "M6 11h12v9H6z M9 11V8a3 3 0 0 1 6 0v3"
    const val EYE_OFF = "M3 3l18 18 M10.6 6.1A9.6 9.6 0 0 1 12 6c5 0 9 6 9 6a15 15 0 0 1-3 3.4 M6.6 7.6C4.3 9.2 3 12 3 12s4 6 9 6a8.6 8.6 0 0 0 4-1"
    const val EYE = "M3 12s4-6 9-6 9 6 9 6-4 6-9 6-9-6-9-6z M12 9.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z"
    const val DOT = "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z"
    const val DOCK = "M3 17h18 M6 13h3v4H6z M10.5 13h3v4h-3z M15 13h3v4h-3z"
    const val TENT = "M3 20L12 4l9 16z M12 20v-6"
    const val LADERA = "M3 20l6-10 3 5 3-4 6 9z M9 10V6"
    const val PETATE = "M6 8h12l-1 12H7z M9 8V6a3 3 0 0 1 6 0v2 M9 13h6"

    // The ux pass: agents, states, places and actions, copied from the design's icon sheet (ux.py).
    const val CLAUDE = "M12 3v18 M3 12h18 M5.6 5.6l12.8 12.8 M18.4 5.6L5.6 18.4"
    const val CODEX = "M12 3l7.8 4.5v9L12 21l-7.8-4.5v-9z M9 9.5l2.5 2.5L9 14.5 M13 15h2.5"
    const val HERMES = "M12 3v18 M12 7C10 4.5 6 4.5 3 6c2.5 2 6 2.5 9 1 M12 7c2-2.5 6-2.5 9-1-2.5 2-6 2.5-9 1 M9 11.5c0 1.6 6 1.6 6 3.2S9 16.3 9 18"
    const val NEEDS = "M8 13V6.5a1.5 1.5 0 0 1 3 0V11 M11 10.5V4.5a1.5 1.5 0 0 1 3 0V11 M14 10.5V6a1.5 1.5 0 0 1 3 0v8a7 7 0 0 1-12.6 4.2L2.8 15.5a1.6 1.6 0 0 1 2.6-1.9L8 16"
    const val TURN = "M4 17l6-6-6-6 M12 19h8"
    const val WORKING = "M6 3h12 M6 21h12 M7 3c0 5 10 5 10 9s-10 4-10 9 M17 3c0 5-10 5-10 9s10 4 10 9"
    const val LISTEN = "M12 11.5v1 M8.5 8.5a5 5 0 0 0 0 7 M15.5 8.5a5 5 0 0 1 0 7 M5.6 5.6a9 9 0 0 0 0 12.8 M18.4 5.6a9 9 0 0 1 0 12.8"
    const val RESUME = "M4 12a8 8 0 1 0 2.3-5.7 M4 4v4h4"
    const val PHONE = "M7 3h10v18H7z M11 18h2"
    const val PC = "M3 4h18v12H3z M8 20h8 M12 16v4"
    const val GPU = "M2 7h20v10H2z M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0 M5 17v3 M8 17v3"
    const val NOWIFI = "M2 9a15 15 0 0 1 6-3.4 M13.5 5.1A15 15 0 0 1 22 9 M8.5 16a5 5 0 0 1 7 0 M12 19.5h.01 M3 3l18 18"
    const val FOLDER = "M3 6h6l2 2h10v11H3z"
    const val BACK = "M15 5l-7 7 7 7"
    const val FORWARD = "M9 5l7 7-7 7"
    const val CHEV = "M9 5l7 7-7 7"
    const val MORE = "M5 12h.01 M12 12h.01 M19 12h.01"
    const val PAUSE = "M9 6v12 M15 6v12"
    const val PLAY = "M8 5l11 7-11 7z"
    const val TRASH = "M5 7h14 M10 7V4h4v3 M7 7l1 13h8l1-13 M10 11v5 M14 11v5"
    const val CLIP = "M21 11.5l-8.8 8.8a5.6 5.6 0 0 1-8-8l8.8-8.8a3.8 3.8 0 0 1 5.4 5.4l-8.8 8.8a1.9 1.9 0 0 1-2.7-2.7l8.1-8.1"
    const val IMAGE = "M4 5h16v14H4z M4 16l4.5-4.5 4 4 3-3 4.5 4.5 M15 9h.01"
    const val VIDEO = "M3 6h13v12H3z M16 10.5l5-3v9l-5-3"
    const val NOTE = "M9 17.5V5l10-2v12.5 M9 17.5a3 3 0 1 1-6 0a3 3 0 1 1 6 0z M19 15.5a3 3 0 1 1-6 0a3 3 0 1 1 6 0z"
    const val CAMERA = "M3 8h4l2-3h6l2 3h4v11H3z M12 10a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z"
    const val MIC = "M9 6a3 3 0 0 1 6 0v5a3 3 0 0 1-6 0z M5 11a7 7 0 0 0 14 0 M12 18v3"
    const val CHECK_ALL = "M2 12l5 5 9-10 M11 16l1 1 9-10"
    const val PAD = "M4 4h16v12H4z M4 12h16 M12 12v4"
    const val SWAP = "M4 8h14 M14 4l4 4-4 4 M20 16H6 M10 12l-4 4 4 4"
    const val CLOCK = "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0 M12 7v5l3.5 2"
    /** The camp as the page rail draws it: the tent with its door open (the older [TENT] stays for the camp's own use). */
    const val CAMP = "M2 20h20 M4 20L12 6l8 14 M12 6l-1.5-2.5 M12 6l1.5-2.5 M9 20l3-6 3 6"
}

@Composable
fun LineIcon(path: String, color: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val parsed = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(parsed, color, style = Stroke(width = 1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Your settings for every tile: names under them, and notification counts instead of dots. */
val LocalLabels = androidx.compose.runtime.compositionLocalOf { true }
val LocalShowCounts = androidx.compose.runtime.compositionLocalOf { false }

/**
 * The tile used everywhere: a monogram or icon over a toned square, label below. On the Campamento's route
 * it carries its pitch ([badge], "L1"); [border] outlines it on the night ground.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppTile(
    label: String,
    background: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    dot: Boolean = false,
    border: Color? = null,
    badge: String? = null,
    labelColor: Color = Ink.text,
    tile: Dp = 56.dp,
    /** Replaces the tile's own tap and long press, for tiles that can also be dragged (see the Campamento). */
    gestures: Modifier? = null,
    /** Notifications waiting; drawn as a number instead of the dot when you chose counts. */
    count: Int = 0,
    content: @Composable () -> Unit,
) {
    val number = if (LocalShowCounts.current && count > 0) count else 0
    val showLabel = LocalLabels.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .then(
                gestures ?: Modifier.combinedClickable(role = Role.Button, onClickLabel = "Abrir $label", onLongClickLabel = onLongClick?.let { "Opciones de $label" }, onLongClick = onLongClick, onClick = onClick),
            )
            .semantics {
                if (number > 0) stateDescription = "$number avisos" else if (dot) stateDescription = "con avisos"
                // With names hidden, TalkBack still reads them.
                if (!showLabel) contentDescription = label
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // A badge hangs over the tile's top edge; the tile moves down to make room so nothing is clipped.
        Box(Modifier.size(width = tile, height = if (badge != null) tile + BADGE_OVERHANG else tile)) {
            val shape = RoundedCornerShape(tile / 3)
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .size(tile)
                    .clip(shape)
                    .background(background)
                    .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier),
                contentAlignment = Alignment.Center,
            ) { content() }
            if (badge != null) {
                Text(
                    badge,
                    style = Type.mono.copy(fontSize = 9.sp, lineHeight = 12.sp, color = Ink.deep),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = 4.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Ink.accentText)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
            // Notification count: the number on a coral pill, ringed like the dot.
            if (number > 0) {
                Text(
                    if (number > 99) "99+" else number.toString(),
                    style = Type.mono.copy(fontSize = 10.sp, lineHeight = 12.sp, color = Ink.deep, textAlign = TextAlign.Center),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 5.dp, y = (-4).dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Ink.deep)
                        .padding(2.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(Ink.primary)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            } else if (dot) {
            // Notification dot: coral with a ring of the page colour so it reads on any icon.
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 3.dp, y = (-3).dp)
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Ink.deep)
                        .padding(2.5.dp)
                        .clip(CircleShape)
                        .background(Ink.primary),
                )
            }
        }
        if (showLabel) {
            Text(
                label,
                style = Type.label.copy(color = labelColor),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** How far a pitch badge rises above its tile. */
val BADGE_OVERHANG = 6.dp

@Composable
fun Monogram(text: String, color: Color) {
    Text(text, style = Type.monogram, color = color)
}

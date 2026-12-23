package dev.vivac.launcher.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.vivac.launcher.theme.Brand

/** The light of something that is awake: where the agent waits for the person to write. */
val AwakeColor: Color = Brand.papel100

/** Publishes whether a node is drawn awake, for tests; screen readers do not speak it (the state's word says it). */
val AwakeKey = SemanticsPropertyKey<Boolean>("Awake")

/** How far each ring of the halo sits outside the edge, in dp, and how much of the light it keeps. */
private val RINGS = listOf(1.5f to 0.34f, 3.5f to 0.18f, 5.5f to 0.08f)

/**
 * With [awake], a soft halo around a shape of [corner] radius: three rings of [AwakeColor] that fade outwards. It is
 * drawn outside the node's own bounds, so it goes before any clip. Says whether it is awake either way.
 */
fun Modifier.awakeHalo(awake: Boolean, corner: Dp): Modifier =
    semantics { this[AwakeKey] = awake }.then(if (awake) Modifier.drawBehind { halo(corner) } else Modifier)

/** How far the halo reaches outside its shape: what a scrolling list must leave free at its sides not to cut it. */
val HALO_REACH = (RINGS.maxOf { it.first } + 2.5f).dp

/** The halo's rings around the scope's own rectangle, outside it. */
internal fun DrawScope.halo(corner: Dp) {
    for ((out, alpha) in RINGS) {
        val grow = out.dp.toPx()
        drawRoundRect(
            AwakeColor.copy(alpha = alpha),
            topLeft = Offset(-grow, -grow),
            size = Size(size.width + 2 * grow, size.height + 2 * grow),
            cornerRadius = CornerRadius(corner.toPx() + grow),
            style = Stroke(2.dp.toPx()),
        )
    }
}

package dev.vivac.launcher.pc

import kotlin.math.abs
import kotlin.math.hypot

/** A point in the computer's framebuffer. */
data class FramePoint(val x: Int, val y: Int)

/** A touch point on the page, in view pixels. */
data class Pt(val x: Float, val y: Float)

/** One RFB pointer event: buttons held ([mask], bit 0 left, 2 right, 3..6 wheel up/down/left/right) at a framebuffer point. */
data class PointerOut(val mask: Int, val x: Int, val y: Int)

/** Where a frame of [frameW] x [frameH] is drawn, aspect-fit and centred, in the view: [left], [top], [width], [height]. */
data class Fit(val left: Float, val top: Float, val width: Float, val height: Float, val frameW: Int, val frameH: Int) {
    /** The framebuffer point under the view point ([x], [y]), clamped into the frame (the bars count as its edge). */
    fun toFrame(x: Float, y: Float): FramePoint = FramePoint(
        ((x - left) / width * frameW).toInt().coerceIn(0, frameW - 1),
        ((y - top) / height * frameH).toInt().coerceIn(0, frameH - 1),
    )

    companion object {
        /** The aspect-fit of a frame in a view; null when either has no area. */
        fun of(viewW: Float, viewH: Float, frameW: Int, frameH: Int): Fit? {
            if (viewW <= 0f || viewH <= 0f || frameW <= 0 || frameH <= 0) return null
            val scale = minOf(viewW / frameW, viewH / frameH)
            val w = frameW * scale
            val h = frameH * scale
            return Fit((viewW - w) / 2f, (viewH - h) / 2f, w, h, frameW, frameH)
        }
    }
}

/**
 * Touches on the computer's screen, turned into its pointer: a tap clicks left where it lands, a press held
 * [longPressMs] without moving clicks right at once ([onHold], fired by a timer while the finger is still down;
 * after it the touch is spent, moving and lifting send nothing more), one finger moving past [slopPx] drags with the left
 * button held, and two fingers scroll one wheel step per [stepPx] they travel, the content following the fingers
 * as on any touchscreen. Fed the fingers down after every touch event (none when the last one lifts).
 */
class ScreenTouch(var fit: Fit, private val stepPx: Float, private val slopPx: Float, private val longPressMs: Long) {
    private enum class Mode { IDLE, PENDING, HELD, DRAG, SCROLL }

    private var mode = Mode.IDLE
    private var startAt = 0L
    private var start = Pt(0f, 0f)
    private var last = Pt(0f, 0f)
    private var accX = 0f
    private var accY = 0f

    fun update(timeMs: Long, fingers: List<Pt>): List<PointerOut> {
        val out = mutableListOf<PointerOut>()
        if (fingers.isEmpty()) {
            when (mode) {
                Mode.PENDING -> {
                    val p = fit.toFrame(start.x, start.y)
                    val button = if (timeMs - startAt >= longPressMs) RIGHT else LEFT
                    out += PointerOut(button, p.x, p.y); out += PointerOut(0, p.x, p.y)
                }
                Mode.DRAG -> fit.toFrame(last.x, last.y).let { out += PointerOut(0, it.x, it.y) }
                else -> Unit
            }
            mode = Mode.IDLE
            return out
        }
        if (mode == Mode.HELD) return out
        if (mode == Mode.IDLE) { mode = Mode.PENDING; startAt = timeMs; start = fingers[0]; last = start }
        if (fingers.size >= 2) {
            val mid = Pt((fingers[0].x + fingers[1].x) / 2f, (fingers[0].y + fingers[1].y) / 2f)
            if (mode == Mode.PENDING) { mode = Mode.SCROLL; accX = 0f; accY = 0f; last = mid; return out }
            if (mode == Mode.SCROLL) {
                accX += mid.x - last.x; accY += mid.y - last.y; last = mid
                val at = fit.toFrame(mid.x, mid.y)
                // Fingers up pull the content up: the view goes down (button 5); left likewise goes right (button 7).
                out += steps(accY, WHEEL_DOWN, WHEEL_UP, at).also { accY -= (it.size / 2) * stepPx * sign(accY) }
                out += steps(accX, WHEEL_RIGHT, WHEEL_LEFT, at).also { accX -= (it.size / 2) * stepPx * sign(accX) }
            }
            return out
        }
        val f = fingers[0]
        if (mode == Mode.PENDING && hypot(f.x - start.x, f.y - start.y) > slopPx) {
            mode = Mode.DRAG
            fit.toFrame(start.x, start.y).let { out += PointerOut(LEFT, it.x, it.y) }
        }
        if (mode == Mode.DRAG) { last = f; fit.toFrame(f.x, f.y).let { out += PointerOut(LEFT, it.x, it.y) } }
        return out
    }

    /** The hold timer: a finger still waiting, unmoved, for [longPressMs] by [timeMs] clicks right now, once. */
    fun onHold(timeMs: Long): List<PointerOut> {
        if (mode != Mode.PENDING || timeMs - startAt < longPressMs) return emptyList()
        mode = Mode.HELD
        val p = fit.toFrame(start.x, start.y)
        return listOf(PointerOut(RIGHT, p.x, p.y), PointerOut(0, p.x, p.y))
    }

    private fun sign(v: Float) = if (v < 0f) -1f else 1f

    private fun steps(acc: Float, ifNegative: Int, ifPositive: Int, at: FramePoint): List<PointerOut> {
        val n = (abs(acc) / stepPx).toInt()
        val button = if (acc < 0f) ifNegative else ifPositive
        return List(n) { listOf(PointerOut(button, at.x, at.y), PointerOut(0, at.x, at.y)) }.flatten()
    }

    companion object {
        const val LEFT = 1
        const val RIGHT = 4
        const val WHEEL_UP = 8
        const val WHEEL_DOWN = 16
        const val WHEEL_LEFT = 32
        const val WHEEL_RIGHT = 64
    }
}

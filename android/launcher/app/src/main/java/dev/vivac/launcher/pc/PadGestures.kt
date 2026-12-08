package dev.vivac.launcher.pc

import kotlin.math.hypot

/**
 * Fingers on the pad, turned into the computer's mouse: one finger moves the pointer, a tap clicks (two fingers the
 * right button, three the middle), two fingers scroll as a touch screen does, and holding still then moving drags.
 * Pure: the screen feeds it touches and times, it [out]puts [Pad] orders.
 */
class PadGestures(
    private val out: (String) -> Unit,
    /** How far (px) a finger goes before it is a move and not a tap. */
    private val slop: Float,
    /** Pointer pixels per finger pixel. */
    private val speed: Float = 1.6f,
    /** Fine wheel units per finger pixel. */
    private val scrollPerPx: Float = 4f,
    private val longPressMs: Long = 450,
) {
    private class Finger(val startX: Float, val startY: Float) { var x = startX; var y = startY }

    private val fingers = mutableMapOf<Long, Finger>()
    private var most = 0
    private var moved = false
    private var dragging = false
    private var since = 0L
    private var restX = 0f
    private var restY = 0f

    fun down(id: Long, x: Float, y: Float, t: Long) {
        if (fingers.isEmpty()) { most = 0; moved = false; dragging = false; since = t; restX = 0f; restY = 0f }
        fingers[id] = Finger(x, y)
        most = maxOf(most, fingers.size)
    }

    fun move(id: Long, x: Float, y: Float, t: Long) {
        val f = fingers[id] ?: return
        tick(t)
        if (!moved) {
            if (hypot(x - f.startX, y - f.startY) <= slop) return
            moved = true
        }
        val dx = x - f.x
        val dy = y - f.y
        f.x = x; f.y = y
        if (most >= 2) {
            // Each finger's share: together they make the whole travel. The page follows the fingers.
            val share = fingers.size.toFloat()
            emit(-dx / share * scrollPerPx, dy / share * scrollPerPx, Pad::scroll)
        } else {
            emit(dx * speed, dy * speed, Pad::move)
        }
    }

    fun up(id: Long, @Suppress("UNUSED_PARAMETER") t: Long) {
        fingers.remove(id) ?: return
        if (fingers.isNotEmpty()) return
        when {
            dragging -> out(Pad.press(Button.LEFT, false))
            !moved -> out(Pad.click(if (most == 1) Button.LEFT else if (most == 2) Button.RIGHT else Button.MIDDLE))
        }
    }

    /** Time passing with a finger down and still: long enough, and the left button goes down for a drag. */
    fun tick(t: Long) {
        if (fingers.size != 1 || most != 1 || moved || dragging || t - since < longPressMs) return
        dragging = true
        out(Pad.press(Button.LEFT, true))
    }

    /** Whole units only; what is left over waits for the next move. */
    private fun emit(x: Float, y: Float, order: (Int, Int) -> String) {
        restX += x; restY += y
        val ix = restX.toInt()
        val iy = restY.toInt()
        if (ix == 0 && iy == 0) return
        restX -= ix; restY -= iy
        out(order(ix, iy))
    }
}

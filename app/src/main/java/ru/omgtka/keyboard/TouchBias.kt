package ru.omgtka.keyboard

import kotlin.math.abs

/**
 * Estimate thumb drift from the centres of unambiguous letter taps. Keep
 * only two running averages per side, never keys or a list of touches.
 * The view may use the result only to split a gap between painted letters.
 */
internal class TouchBias {
    private class Side {
        var count = 0
        var x = 0f
        var y = 0f

        fun reset() {
            count = 0
            x = 0f
            y = 0f
        }

        fun observe(dx: Float, dy: Float) {
            count = (count + 1).coerceAtMost(12)
            x += (dx - x) / count
            y += (dy - y) / count
        }
    }

    private val left = Side()
    private val right = Side()
    private var lastContact = 0L

    fun reset() {
        left.reset()
        right.reset()
        lastContact = 0L
    }

    fun begin(time: Long) {
        if (time - lastContact !in 0L..8000L) reset()
        lastContact = time
    }

    fun observe(onLeft: Boolean, dx: Float, dy: Float, keyWidth: Float, keyHeight: Float) {
        if (abs(dx) > keyWidth * .35f || abs(dy) > keyHeight * .35f) return
        (if (onLeft) left else right).observe(dx, dy)
    }

    fun adjustment(onLeft: Boolean, horizontal: Boolean, density: Float): Float {
        val side = if (onLeft) left else right
        if (side.count < 8) return 0f
        val offset = if (horizontal) side.x else side.y
        // A dead zone suppresses ordinary scatter. Blend in any remaining
        // drift gradually, capped well inside the 6 dp / 10 dp gaps.
        val limit = (if (horizontal) 1.5f else 2f) * density
        val excess = offset - offset.coerceIn(-density, density)
        return (excess * .6f).coerceIn(-limit, limit)
    }
}

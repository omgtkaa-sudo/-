package ru.omgtka.keyboard

import kotlin.math.abs

/**
 * Estimate thumb drift from the centres of unambiguous letter taps. Keep
 * only means, spread and an expiry time per side, never keys or a list of touches.
 * The view may use the result only to split a gap between painted letters.
 */
internal class TouchBias {
    private class Side {
        var count = 0
        var lastSample = 0L
        var x = 0f
        var y = 0f
        var varianceX = 0f
        var varianceY = 0f

        fun reset() {
            count = 0
            lastSample = 0L
            x = 0f
            y = 0f
            varianceX = 0f
            varianceY = 0f
        }

        fun expire(time: Long) {
            if (count != 0 && time - lastSample !in 0L..8000L) reset()
        }

        fun observe(dx: Float, dy: Float, time: Long) {
            lastSample = time
            count = (count + 1).coerceAtMost(12)
            val weight = 1f / count
            val deltaX = dx - x
            val deltaY = dy - y
            x += deltaX * weight
            y += deltaY * weight
            // Same weight as the mean, including after the warm-up. An old
            // hand position fades away without keeping individual samples.
            varianceX = (1f - weight) * (varianceX + weight * deltaX * deltaX)
            varianceY = (1f - weight) * (varianceY + weight * deltaY * deltaY)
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
        // A busy right thumb must not keep an idle left thumb's estimate alive.
        if (time < lastContact) reset()
        left.expire(time)
        right.expire(time)
        lastContact = time
    }

    fun observe(onLeft: Boolean, dx: Float, dy: Float, keyWidth: Float, keyHeight: Float) {
        if (!keyWidth.isFinite() || !keyHeight.isFinite() || keyWidth <= 0f || keyHeight <= 0f ||
            !dx.isFinite() || !dy.isFinite() || abs(dx) > keyWidth * .35f || abs(dy) > keyHeight * .35f) return
        (if (onLeft) left else right).observe(dx, dy, lastContact)
    }

    fun adjustment(onLeft: Boolean, horizontal: Boolean, density: Float): Float {
        val side = if (onLeft) left else right
        if (side.count < 8 || density <= 0f || !density.isFinite()) return 0f
        val offset = if (horizontal) side.x else side.y
        // A dead zone suppresses ordinary scatter. Blend in any remaining
        // drift gradually, capped well inside the 6 dp / 10 dp gaps.
        val limit = (if (horizontal) 1.5f else 2f) * density
        val excess = offset - offset.coerceIn(-density, density)
        if (excess == 0f) return 0f
        val variance = if (horizontal) side.varianceX else side.varianceY
        val signal = offset * offset * (side.count - 1)
        // A handful of taps landing on opposite edges can produce a large
        // average. Compare the mean to the estimated scatter of that mean.
        // The dead zone limits the actual shift, not this consistency check.
        if (signal <= 6f * variance) return 0f
        val shift = (excess * .6f).coerceIn(-limit, limit)
        return if (signal >= 8f * variance) shift else shift * ((signal / variance - 6f) * .5f)
    }

    fun adjustmentAt(x: Float, width: Float, horizontal: Boolean, density: Float): Float {
        if (!x.isFinite() || !width.isFinite() || width <= 0f || x < 0f || x > width) return 0f
        val centre = width * .5f
        if (abs(x - centre) > 3f * density) return adjustment(x < centre, horizontal, density)
        // Both thumbs reach the gap between T and Y. Switching the estimate
        // at its midpoint could make a left-to-right scan read T, Y, T, Y.
        val a = adjustment(true, horizontal, density)
        val b = adjustment(false, horizontal, density)
        return when {
            a > 0f && b > 0f -> minOf(a, b)
            a < 0f && b < 0f -> maxOf(a, b)
            else -> 0f
        }
    }
}

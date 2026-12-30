package ru.omgtka.keyboard

import org.junit.Assert.*
import org.junit.Test
import java.util.Random

class AdaptiveTouchTest {
    private val bias = TouchBias()
    private fun sample(left: Boolean, x: Float, y: Float, scale: Float = 1f) {
        bias.observe(left, x * scale, y * scale, 24f * scale, 44f * scale)
    }

    @Test fun aSmallMajorityOfOppositeEdgeTapsIsNotSteadyDrift() {
        for (direction in listOf(1f, -1f)) {
            bias.reset()
            repeat(8) { sample(true, if (it % 4 == 0) -6f * direction else 6f * direction, 5f) }
            assertEquals(0f, bias.adjustment(true, true, 1f), 0f)
            assertEquals(2f, bias.adjustment(true, false, 1f), 0f)
            assertEquals(0f, bias.adjustment(false, false, 1f), 0f)
        }
    }

    @Test fun isolatedOutliersOnOneAxisCannotEraseReliableEvidenceOnTheOther() {
        repeat(8) { sample(true, -4f, if (it < 2) 12f else 0f) }
        assertEquals(-1.5f, bias.adjustment(true, true, 1f), 0f)
        assertEquals(0f, bias.adjustment(true, false, 1f), 0f)
        repeat(64) { sample(true, 4f, -6f) }
        assertEquals(1.5f, bias.adjustment(true, true, 1f), 0f)
        assertEquals(-2f, bias.adjustment(true, false, 1f), 0f)
    }

    @Test fun aBusyThumbDoesNotPreserveStaleOffsetsForTheOtherOne() {
        repeat(8) {
            bias.begin(100L + it * 100L)
            sample(true, 5f, 4f)
        }
        repeat(8) {
            bias.begin(1_800L + it * 1_000L)
            sample(false, -5f, -6f)
        }
        assertEquals(1.5f, bias.adjustment(true, true, 1f), 0f)
        bias.begin(8_801L)
        assertEquals(0f, bias.adjustment(true, true, 1f), 0f)
        assertEquals(0f, bias.adjustment(true, false, 1f), 0f)
        assertEquals(-1.5f, bias.adjustment(false, true, 1f), 0f)
        assertEquals(-2f, bias.adjustment(false, false, 1f), 0f)
        bias.begin(8_700L)
        assertEquals(0f, bias.adjustment(false, true, 1f), 0f)
    }

    @Test fun aSharedGapUsesOneConsistentBoundaryAtAnyDensity() {
        for (scale in listOf(1f, 1.5f, 2.625f, 3f, 4f)) {
            val mid = 180f * scale
            fun correction(x: Float) = bias.adjustmentAt(mid + x * scale, mid * 2f, true, scale) / scale
            bias.reset()
            repeat(8) { sample(true, -5f, 0f, scale) }
            assertEquals(0f, correction(-.5f), .001f)
            repeat(8) { sample(false, 5f, 0f, scale) }
            for (dx in -12..12) assertEquals(0f, correction(dx * .25f), .001f)
            assertEquals(-1.5f, correction(-20f), .001f)
            assertEquals(1.5f, correction(20f), .001f)
            bias.reset()
            repeat(8) {
                sample(true, 3f, 0f, scale)
                sample(false, 6f, 0f, scale)
            }
            for (dx in -12..12) assertEquals(1.2f, correction(dx * .25f), .001f)
        }
    }

    @Test fun invalidGeometryCannotInfluenceFutureTaps() {
        repeat(12) {
            sample(true, Float.NaN, 0f)
            sample(true, 1f, Float.POSITIVE_INFINITY)
            bias.observe(true, 4f, 5f, Float.NaN, 44f)
            bias.observe(true, 4f, 5f, 24f, Float.POSITIVE_INFINITY)
        }
        repeat(7) { sample(true, 5f, 5f) }
        assertEquals(0f, bias.adjustment(true, true, 1f), 0f)
        sample(true, 5f, 5f)
        assertEquals(1.5f, bias.adjustment(true, true, 1f), 0f)
        assertEquals(0f, bias.adjustmentAt(Float.NaN, 360f, true, 1f), 0f)
        assertEquals(0f, bias.adjustmentAt(10f, 360f, true, 0f), 0f)
        val detector = KeyHitDetector<Int>()
        detector.update(listOf(KeyHitDetector.Target(1, 15f, 5f, 49f, 3f, 27f)))
        assertNull(detector.nearest(15f, 25f, 360f, 216f, Float.NaN))
        assertNull(detector.nearest(15f, 25f, 0f, 216f, 1f))
        assertNull(detector.nearest(15f, 25f, 360f, Float.NaN, 1f))
    }

    @Test fun noisyButCentredSamplesRarelyMoveTheBoundaryAndRealDriftStillWorks() {
        val random = Random(31_420L)
        var noise = 0
        var drift = 0
        repeat(2_000) {
            bias.reset()
            repeat(12) {
                val centred = (random.nextFloat() - .5f) * 14f
                val shifted = -4f + (random.nextFloat() - .5f) * 4f
                sample(true, centred, 0f)
                sample(false, shifted, 0f)
            }
            if (bias.adjustment(true, true, 1f) != 0f) noise++
            if (bias.adjustment(false, true, 1f) < -1f) drift++
        }
        assertTrue("Unexpected shifts for centred noise: $noise", noise < 100)
        assertTrue("Consistent shifts recognised: $drift", drift > 1_940)
    }
}

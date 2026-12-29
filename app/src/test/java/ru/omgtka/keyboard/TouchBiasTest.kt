package ru.omgtka.keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchBiasTest {
    private val bias = TouchBias()
    private fun sample(dx:Float,dy:Float = 0f) = bias.observe(true,dx,dy,24f,44f)
    private fun x() = bias.adjustment(true,true,1f)

    @Test fun noVerticalOrHorizontalChangeForNoiseOrIsolatedOutliers() {
        repeat(20) { sample(11f,14f) } // too close to the right edge
        repeat(7) { sample(7f) }
        assertEquals(0f,x(),0f)
        bias.reset()
        repeat(50) { sample(6f,.9f);sample(-6f,.9f) }
        assertEquals(0f,x(),0f)
        assertEquals(0f,bias.adjustment(true,false,1f),0f)
    }

    @Test fun biasIsBoundedSeparatedBySideAndReversible() {
        repeat(8) { sample(8f,-12f) }
        assertEquals(1.5f,x(),0f)
        assertEquals(-2f,bias.adjustment(true,false,1f),0f)
        assertEquals(0f,bias.adjustment(false,true,1f),0f)
        repeat(20) { sample(-8f) }
        assertEquals(-1.5f,x(),0f)
    }

    @Test fun aLongBreakDropsEarlierHandPosition() {
        repeat(10) {
            bias.begin(100L*it)
            sample(5f)
        }
        bias.begin(1100L)
        assertEquals(1.5f,x(),0f)
        bias.begin(9200L)
        assertEquals(0f,x(),0f)
    }
}

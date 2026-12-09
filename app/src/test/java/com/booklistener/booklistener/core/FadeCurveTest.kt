package com.booklistener.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v2.2.31 起播渐入曲线：前慢后快、单调、到 85% 进度满幅。 */
class FadeCurveTest {

    @Test
    fun gain_isMonotonic_andReachesFull() {
        var last = -1f
        for (i in 0..100) {
            val g = FadeCurve.gain(i / 100f)
            assertTrue("gain must not decrease at $i", g >= last)
            assertTrue("gain must stay within 0..1 at $i", g in 0f..1f)
            last = g
        }
        assertEquals(1f, FadeCurve.gain(1f), 0.0001f)
    }

    @Test
    fun gain_startsAudibleButQuiet() {
        assertEquals(FadeCurve.FADE_START_GAIN, FadeCurve.gain(0f), 0.0001f)
    }

    @Test
    fun gain_halfTimeIsAboutOneThird() {
        val half = FadeCurve.gain(0.5f)
        assertTrue("half-time gain should be 0.25..0.40, was $half", half in 0.25f..0.40f)
        // 关键：明显低于线性（0.5），否则还是"开头就到位的突然感"
        assertTrue(half < 0.5f)
    }

    @Test
    fun secondsNormalizedToAllowedSteps() {
        assertEquals(30, FadeCurve.normalizeSeconds(3))
        assertEquals(30, FadeCurve.normalizeSeconds(30))
        assertEquals(60, FadeCurve.normalizeSeconds(75))
        assertTrue(FadeCurve.normalizeSeconds(999) in FadeCurve.ALLOWED_SECONDS)
        assertEquals(FadeCurve.DEFAULT_SECONDS, 30)
    }
}

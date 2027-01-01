package io.github.roc9579.biliflow.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FineSeekSensitivityTest {

    @Test
    fun slowDragUsesMinScaleAndFastDragUsesMaxScale() {
        assertEquals(FineSeekSensitivity.MinScale, FineSeekSensitivity.scaleFor(0f), 0.001f)
        assertEquals(FineSeekSensitivity.MinScale, FineSeekSensitivity.scaleFor(250f), 0.001f)
        assertEquals(FineSeekSensitivity.MaxScale, FineSeekSensitivity.scaleFor(2_000f), 0.001f)
        assertEquals(FineSeekSensitivity.MaxScale, FineSeekSensitivity.scaleFor(9_000f), 0.001f)
    }

    @Test
    fun scaleIsMonotonicWithVelocityAndSignAgnostic() {
        val a = FineSeekSensitivity.scaleFor(400f)
        val b = FineSeekSensitivity.scaleFor(1_200f)
        assertTrue(b > a)
        assertEquals(a, FineSeekSensitivity.scaleFor(-400f), 0.0001f)
    }

    @Test
    fun fullWidthSwipeTimeEqualsWindowRegardlessOfDuration() {
        val v = 800f
        val expected = FineSeekSensitivity.windowMsFor(v)
        for (duration in longArrayOf(30_000L, 61_000L, 135_000L, 7_200_000L)) {
            val delta = FineSeekSensitivity.fractionDelta(1080f, 1080f, duration, v)
            // 整屏滑动带来的进度时间（ms）恒等于 windowMs
            assertEquals(expected, delta * duration, 0.5f)
        }
    }

    @Test
    fun sameSwipeCoversMoreWithHigherVelocity() {
        val slow = FineSeekSensitivity.fractionDelta(100f, 1080f, 120_000L, 200f)
        val fast = FineSeekSensitivity.fractionDelta(100f, 1080f, 120_000L, 1_600f)
        assertTrue(fast > slow * 1.5f)
    }

    @Test
    fun invalidDurationOrWidthReturnsZero() {
        assertEquals(0f, FineSeekSensitivity.fractionDelta(100f, 1080f, 0L, 500f), 0f)
        assertEquals(0f, FineSeekSensitivity.fractionDelta(100f, 0f, 60_000L, 500f), 0f)
    }
}

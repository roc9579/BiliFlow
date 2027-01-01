package io.github.roc9579.biliflow.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 统一播放策略单测（v0.36.1）：所有受支持机型（OP8 / 8gen3）共用同一套参数，
 * 仅封面高度随屏幕分辨率等比换算；不再存在低 / 中 / 高档位差异。
 */
class PlaybackTuningTest {

    @Test
    fun `unified policy uses five slots plus one preload path`() {
        val t = PlaybackTuning(screenHeightPx = 2400)
        assertEquals(1, t.preloadSlots)
        assertEquals(2, t.previewSlots)
        assertEquals(2, t.standbySlots)
        assertEquals(6, t.maxActivePlayers)
    }

    @Test
    fun `buffer watermarks stay consistent`() {
        val t = PlaybackTuning(screenHeightPx = 2400)
        // 主槽位上限必须高于 15s 预载启动水位，否则预载门控永远不满足
        assertTrue(t.mainMaxBufferMs >= t.preloadMinBufferedAheadMs)
        assertEquals(20_000, t.mainMaxBufferMs)
        assertEquals(1_500, t.mainBufferForPlaybackMs)
        assertEquals(15_000L, t.preloadMinBufferedAheadMs)
        assertEquals(5_000L, t.preloadStopAheadMs)
        assertTrue(t.preloadStopAheadMs < t.preloadMinBufferedAheadMs)
        // 预载路与辅助槽位缓冲收紧，不抢当前视频带宽
        assertEquals(1_500, t.preloadMinBufferMs)
        assertEquals(3_000, t.preloadMaxBufferMs)
        assertTrue(t.preloadMaxBufferMs <= t.mainMaxBufferMs)
        assertEquals(2_000, t.auxMaxBufferMs)
        assertEquals(350L, t.preloadIdleDelayMs)
    }

    @Test
    fun `capture and prefetch use unified quarter-res policy`() {
        val t = PlaybackTuning(screenHeightPx = 2400)
        assertTrue(t.captureFrames)
        assertEquals(4, t.freezeFrameDivisor)
        assertEquals(6, t.maxFreezeFrames)
        assertEquals(3, t.prefetchCoverLimit)
        // 滑动期间不释放预载，保持与 OP8 验证过的行为一致
        assertEquals(false, t.releasePreloadOnScroll)
    }

    @Test
    fun `only cover size differs with screen resolution`() {
        val op8 = PlaybackTuning(screenHeightPx = 2400)
        val gen3 = PlaybackTuning(screenHeightPx = 3200)
        // 除屏幕分辨率外，所有策略字段必须完全一致（OP8 与 8gen3 同一条路径）
        assertEquals(op8.copy(screenHeightPx = 3200), gen3)

        // 2400 / 3.5 = 685；3200 / 3.5 = 914；16:9 宽度按比例换算
        assertEquals(685, op8.coverTargetHeightPx)
        assertEquals(685 * 16 / 9, op8.coverRequestWidthPx)
        assertEquals(914, gen3.coverTargetHeightPx)
        assertEquals(914 * 16 / 9, gen3.coverRequestWidthPx)
    }

    @Test
    fun `cover height clamps to minimum on low resolution screens`() {
        val small = PlaybackTuning(screenHeightPx = 720)
        // 720 / 3.5 = 205 → 最小高度 240
        assertEquals(240, small.coverTargetHeightPx)
        assertEquals(240 * 16 / 9, small.coverRequestWidthPx)
    }
}

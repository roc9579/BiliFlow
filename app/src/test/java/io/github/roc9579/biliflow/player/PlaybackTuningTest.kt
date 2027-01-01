package io.github.roc9579.biliflow.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设备分级与低端机降载策略的纯逻辑单测（不依赖 Android 运行时）。 */
class PlaybackTuningTest {

    @Test
    fun `low ram device is always low tier`() {
        assertEquals(
            DeviceTier.LOW,
            DeviceTuning.selectTier(memoryClassMb = 512, lowRamDevice = true, totalMemMb = 8000)
        )
    }

    @Test
    fun `small heap or 3gb device maps to low tier`() {
        assertEquals(DeviceTier.LOW, DeviceTuning.selectTier(128, false, 2048))
        assertEquals(DeviceTier.LOW, DeviceTuning.selectTier(256, false, 3072))
        assertEquals(DeviceTier.LOW, DeviceTuning.selectTier(192, false, 8192))
    }

    @Test
    fun `4gb device maps to mid tier`() {
        assertEquals(DeviceTier.MID, DeviceTuning.selectTier(256, false, 3800))
        assertEquals(DeviceTier.MID, DeviceTuning.selectTier(384, false, 8192))
    }

    @Test
    fun `flagship device maps to high tier`() {
        assertEquals(DeviceTier.HIGH, DeviceTuning.selectTier(512, false, 8192))
        assertEquals(DeviceTier.HIGH, DeviceTuning.selectTier(512, false, 12000))
    }

    @Test
    fun `debug override forces tier`() {
        assertEquals(DeviceTier.LOW, DeviceTuning.selectTier(512, false, 12000, override = 1))
        assertEquals(DeviceTier.MID, DeviceTuning.selectTier(512, false, 12000, override = 2))
        assertEquals(DeviceTier.HIGH, DeviceTuning.selectTier(128, false, 2048, override = 3))
        // 非法 / 0 值回退自动分级
        assertEquals(DeviceTier.HIGH, DeviceTuning.selectTier(512, false, 12000, override = 9))
    }

    @Test
    fun `low tier keeps at most one preload slot and releases it on scroll`() {
        val tuning = DeviceTuning.buildTuning(DeviceTier.LOW, 128, true, 2400)
        assertTrue(tuning.preloadSlots <= 1)
        // 低端机不启用预览 / 保留槽位：只允许主槽位 + 预载路
        assertEquals(0, tuning.previewSlots)
        assertEquals(0, tuning.standbySlots)
        assertEquals(2, tuning.maxActivePlayers)
        assertTrue(tuning.releasePreloadOnScroll)
        // 低端机跳过抓帧（读回耗时实测可达数十毫秒），保留 ≤1/4 下采样策略给需要时启用
        assertFalse(tuning.captureFrames)
        assertTrue(tuning.freezeFrameDivisor >= 4)
        // 低端关闭全屏模糊，封面按显示高度降采样（≤ 屏幕高度 1/4）
        assertFalse(tuning.softBlurEnabled)
        assertTrue(tuning.coverTargetHeightPx <= 2400 / 4)
        assertTrue(tuning.coverTargetHeightPx <= 480)
        // 预载缓冲上限收紧到 2s（单条约 800KB–1.5MB），远低于主槽位上限；低端水位门槛（8s 启动 / 3s 停）
        assertTrue(tuning.preloadMaxBufferMs <= 2_000)
        assertTrue(tuning.preloadMinBufferedAheadMs <= 8_000)
        assertTrue(tuning.preloadStopAheadMs < tuning.preloadMinBufferedAheadMs)
    }

    @Test
    fun `role based buffers keep main above preload gate and aux slots short`() {
        // v0.30.0：主槽位缓冲上限高于 15s 预载启动水位（否则预载门控永远不满足）；
        // 预览 / 待命槽位只保留 2s 前方缓冲，首帧后停载。
        val mid = DeviceTuning.buildTuning(DeviceTier.MID, 256, false, 2400)
        assertTrue(mid.mainMaxBufferMs >= mid.preloadMinBufferedAheadMs)
        assertTrue(mid.mainMaxBufferMs <= 25_000)
        assertEquals(2_000, mid.auxMaxBufferMs)
        assertTrue(mid.preloadMaxBufferMs <= 3_000)
        val high = DeviceTuning.buildTuning(DeviceTier.HIGH, 512, false, 2400)
        assertTrue(high.mainMaxBufferMs >= high.preloadMinBufferedAheadMs)
        assertTrue(high.mainMaxBufferMs <= 25_000)
        assertEquals(2_000, high.auxMaxBufferMs)
        val low = DeviceTuning.buildTuning(DeviceTier.LOW, 128, true, 2400)
        assertTrue(low.mainMaxBufferMs >= low.preloadMinBufferedAheadMs)
    }

    @Test
    fun `mid tier keeps one preload slot and quarter-res capture`() {
        val tuning = DeviceTuning.buildTuning(DeviceTier.MID, 256, false, 2400)
        assertEquals(1, tuning.preloadSlots)
        // 中端启用预览 + 保留 + 2 个来源待命槽位（主 + 2 预览 + 2 待命 + 1 预载）
        assertEquals(2, tuning.previewSlots)
        assertEquals(2, tuning.standbySlots)
        assertEquals(6, tuning.maxActivePlayers)
        assertEquals(4, tuning.freezeFrameDivisor)
        assertFalse(tuning.softBlurEnabled)
        assertTrue(tuning.coverTargetHeightPx <= 2400 / 3)
    }

    @Test
    fun `high tier keeps one preload slot standby slots and quarter-res capture`() {
        val tuning = DeviceTuning.buildTuning(DeviceTier.HIGH, 512, false, 2400)
        // 主 + 预览 + 保留 + 2 来源待命已占 5 路解码器：预载只留 1 路，避免 7 路并发解码挤掉动画帧
        assertEquals(1, tuning.preloadSlots)
        assertEquals(2, tuning.previewSlots)
        assertEquals(2, tuning.standbySlots)
        assertEquals(6, tuning.maxActivePlayers)
        // 冻结帧统一 1/4 下采样（≤1/4 约束），不再按 1/2 读回
        assertEquals(4, tuning.freezeFrameDivisor)
        assertTrue(tuning.softBlurEnabled)
        assertTrue(tuning.coverTargetHeightPx <= 2400 / 2)
    }

    @Test
    fun `hardware codec and refresh rate cap tier conservatively`() {
        // P2-3：5 槽位 + 1 预载路需要 ≥6 路硬件实例；不足时降级
        assertEquals(DeviceTier.LOW, DeviceTuning.capTierByHardware(DeviceTier.HIGH, 3, 60, 512))
        assertEquals(DeviceTier.MID, DeviceTuning.capTierByHardware(DeviceTier.HIGH, 5, 60, 512))
        assertEquals(DeviceTier.HIGH, DeviceTuning.capTierByHardware(DeviceTier.HIGH, 8, 120, 512))
        // 120Hz 屏 + 堆 ≤384MB 不硬撑 HIGH
        assertEquals(DeviceTier.MID, DeviceTuning.capTierByHardware(DeviceTier.HIGH, 8, 120, 384))
        // 已在中端的设备不会被 120Hz 降到低端
        assertEquals(DeviceTier.MID, DeviceTuning.capTierByHardware(DeviceTier.MID, 8, 120, 256))
    }

    @Test
    fun `cover request size keeps 16_9 aspect and minimum height`() {
        val low = DeviceTuning.buildTuning(DeviceTier.LOW, 128, true, 720)
        // 720/5 = 144 → 最小高度 240
        assertEquals(240, low.coverTargetHeightPx)
        assertEquals(240 * 16 / 9, low.coverRequestWidthPx)
        val high = DeviceTuning.buildTuning(DeviceTier.HIGH, 512, false, 2400)
        assertEquals(960, high.coverTargetHeightPx)
        assertEquals(960 * 16 / 9, high.coverRequestWidthPx)
    }
}

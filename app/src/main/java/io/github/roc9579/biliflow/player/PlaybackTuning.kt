package io.github.roc9579.biliflow.player

import android.content.Context

/**
 * 统一播放策略（v0.36.1）：所有受支持机型共用同一套参数，不再按内存 / 刷新率 / 解码器实例数分档。
 *
 * 背景：OP8（基准）与 8gen3 的运行差异此前集中在 LOW / MID / HIGH 三档参数表（缓冲上限、
 * 预载路数、槽位数、抓帧、封面尺寸、模糊开关）。同一套槽位架构下这些差异收益很小，却让
 * 每次改动都要在两台机型上分别验证。现在只保留一条策略：OP8 实测稳定的参数直接作为全局值；
 * 仅封面请求尺寸随屏幕高度等比缩放（1440p 屏等比取更大封面，属于分辨率换算，不是性能分档）。
 * 极低端机（无法承载 5 槽位 + 1 预载）不再单独适配。
 *
 * 固定槽位：1 主 + 2 预览/保留（与主槽位三角色互换）+ 2 来源待命（其余两张来源卡片常驻已解码首帧）
 * + 1 预载路（只写共享磁盘缓存，不参与渲染）。
 * 缓冲水位：主播放器前方缓冲 ≥ [preloadMinBufferedAheadMs] 才启动预载，< [preloadStopAheadMs] 立即停。
 */
data class PlaybackTuning(
    /** 屏幕高度（像素）：仅用于按分辨率等比计算封面请求高度。 */
    val screenHeightPx: Int,
    /** 允许同时存在的预载 Player 上限（不含播放槽位）。 */
    val preloadSlots: Int = 1,
    /** 除主播放外的预览 / 保留槽位（下一张预览 + 上一张保留；与主槽位三角色互换）。 */
    val previewSlots: Int = 2,
    /** 相邻来源常驻待命槽位（其余两张来源卡片各占 1 个，切源时与主槽位直接角色互换）。 */
    val standbySlots: Int = 2,
    /** 预载 Player 的 LoadControl 缓冲上下限（毫秒）。 */
    val preloadMinBufferMs: Int = 1_500,
    val preloadMaxBufferMs: Int = 3_000,
    /** 主槽位缓冲上限（毫秒）：20s，高于 15s 预载启动水位，又不会像默认 50s 那样占满带宽与磁盘缓存。 */
    val mainMaxBufferMs: Int = 20_000,
    /** 主槽位起播缓冲阈值（毫秒）。 */
    val mainBufferForPlaybackMs: Int = 1_500,
    /** 预览 / 保留 / 来源待命槽位缓冲上限（毫秒）：只用于首帧预解码与短时预览。 */
    val auxMaxBufferMs: Int = 2_000,
    /** 主播放器前方缓冲达到该水位（≥）才允许启动预载，避免起播阶段抢带宽。 */
    val preloadMinBufferedAheadMs: Long = 15_000L,
    /** 主播放器前方缓冲低于该水位（<）时立即停掉正在运行的预载。 */
    val preloadStopAheadMs: Long = 5_000L,
    /** 滑动停止后延迟多久再启动预载，避开落定动画与首帧渲染。 */
    val preloadIdleDelayMs: Long = 350L,
    /** 滑动 / fling 期间是否释放预载 Player（统一 false：保留已缓冲的预载实例，减少重建开销）。 */
    val releasePreloadOnScroll: Boolean = false,
    /** 是否允许抓取当前帧作冻结占位（后台线程、按 [freezeFrameDivisor] 下采样）。 */
    val captureFrames: Boolean = true,
    /** 抓帧下采样分母：1/4 分辨率（≤1/4 约束）。 */
    val freezeFrameDivisor: Int = 4,
    /** 内存中最多保留多少条视频的冻结帧。 */
    val maxFreezeFrames: Int = 6,
    /** 一次最多预取多少张封面进 Coil 内存缓存。 */
    val prefetchCoverLimit: Int = 3
) {
    /** 允许同时存在的 ExoPlayer 总数上限：主槽位 + 预览 / 保留 + 来源待命槽位 + 预载路（= 6）。 */
    val maxActivePlayers: Int get() = 1 + previewSlots + standbySlots + preloadSlots

    /** 封面占位请求高度：按屏幕高度等比降采样（下限 240px），避免全尺寸封面进内存。 */
    val coverTargetHeightPx: Int
        get() = (screenHeightPx / CoverHeightDivisor).toInt().coerceAtLeast(240)

    /** 与 [coverTargetHeightPx] 成 16:9 的封面请求宽度（B 站封面主体为 16:9）。 */
    val coverRequestWidthPx: Int get() = (coverTargetHeightPx * 16 / 9).coerceAtLeast(1)

    private companion object {
        const val CoverHeightDivisor = 3.5f
    }
}

/**
 * 统一播放策略入口：所有受支持机型检测结果相同（仅封面高度随屏幕分辨率换算）。
 */
object DeviceTuning {
    fun detect(context: Context): PlaybackTuning {
        val screenH = context.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return PlaybackTuning(screenHeightPx = screenH)
    }
}

package io.github.roc9579.biliflow.player

import android.app.ActivityManager
import android.content.Context
import kotlin.math.roundToInt

/** 设备播放分级：只影响预载强度、抓帧分辨率与封面占位尺寸，不改变任何交互语义。 */
enum class DeviceTier(val label: String) {
    LOW("LOW"),
    MID("MID"),
    HIGH("HIGH")
}

/**
 * 低端机播放降载策略（纯数据，可在单测中直接断言各档上限）。
 *
 * 约束（v0.28.0 起）：播放槽位固定为 1 主 + [previewSlots] 个预览 / 保留槽位 + [standbySlots] 个来源待命槽位
 * （角色互换，实例不重建）；待命槽位常驻解码相邻来源的当前视频首帧，切源时直接升级为主播放，
 * 实现抖音式「视频 / 文案 / 右侧栏均已就绪」的无感切换；低端 0 个待命 / 预览槽位（仅主槽位）。
 * 预载路只写共享磁盘缓存，不参与渲染；低端最多 1 路预载，滑动 / fling 期间释放
 * 预载 Player，回到空闲且主播放器缓冲达标后再按需重建。
 * 缓冲水位：当前视频前方缓冲 ≥ [preloadMinBufferedAheadMs] 才启动预载，< [preloadStopAheadMs] 立即停。
 */
data class PlaybackTuning(
    val tier: DeviceTier,
    val memoryClassMb: Int,
    val lowRamDevice: Boolean,
    /** 允许同时存在的预载 Player 上限（不含播放槽位）；低端 1、中端 1、高端 2。 */
    val preloadSlots: Int,
    /**
     * 除主播放外的预览 / 保留槽位数量（角色互换模型）：低端 0（仅主槽位，禁用预览与保留），
     * 中高端 2（预览 = 下一张卡片，保留 = 上一张主卡片；两个槽位与主槽位三角色互换）。
     */
    val previewSlots: Int = 0,
    /**
     * 相邻来源常驻待命槽位数量（v0.28.0）：低端 0，中高端 2（推荐 / 关注 / 热门 中除当前来源外的两张卡片）。
     * 每个待命槽位静音暂停在已解码首帧，切源时与主槽位直接角色互换，不 setMediaSource / 不 prepare。
     */
    val standbySlots: Int = 0,
    /** 预载 Player 的 LoadControl 缓冲上下限（毫秒）：按短视频 800KB–1.5MB 预算收紧，避免抢当前带宽。 */
    val preloadMinBufferMs: Int,
    val preloadMaxBufferMs: Int,
    /**
     * 主槽位缓冲上限（毫秒，v0.30.0）：默认 LoadControl 上限 50s 过大——主播放器会持续拉流占带宽、
     * 把 256MB 磁盘缓存刷掉，也挤占待命 / 预览槽位的起播带宽。压到 12–25s，仍满足 15s 预载水位。
     */
    val mainMaxBufferMs: Int = 20_000,
    /** 主槽位起播缓冲阈值（毫秒）：bufferForPlayback，越小起播越快。 */
    val mainBufferForPlaybackMs: Int = 1_500,
    /**
     * 预览 / 保留 / 来源待命槽位缓冲上限（毫秒，v0.30.0）：只用于首帧预解码与短时预览，
     * 首帧渲染后 pause() 即停载（RoleLoadControl 在 playWhenReady=false 时返回 false）；
     * 播放中只维持 2s 前方缓冲。不再允许每个待命槽位各自缓冲到 50s。
     */
    val auxMaxBufferMs: Int = 2_000,
    /** 主播放器前方缓冲达到该水位（≥）才允许启动预载，避免起播阶段与预载抢带宽。 */
    val preloadMinBufferedAheadMs: Long,
    /** 主播放器前方缓冲低于该水位（<）时立即停掉正在运行的预载，把带宽全部还给当前视频。 */
    val preloadStopAheadMs: Long,
    /** 滑动停止后延迟多久再启动预载，避开落定动画与首帧渲染最吃资源的时刻。 */
    val preloadIdleDelayMs: Long,
    /** 滑动 / fling 期间是否直接释放预载 Player（低端 true：滑动中活跃 ExoPlayer 恒为 1）。 */
    val releasePreloadOnScroll: Boolean,
    /** 是否允许抓取 TextureView 帧作为占位底图（始终在后台线程、按 [freezeFrameDivisor] 下采样）。 */
    val captureFrames: Boolean,
    /** 抓帧下采样分母：统一 4 表示 1/4 分辨率（≤1/4 约束）；低端 captureFrames=false 不抓帧。 */
    val freezeFrameDivisor: Int,
    /** 内存中最多保留多少条视频的冻结帧。 */
    val maxFreezeFrames: Int,
    /** 封面占位请求的目标高度（像素）：按实际显示高度降采样，禁止 Size.ORIGINAL 全尺寸进内存。 */
    val coverTargetHeightPx: Int,
    /** 柔和占位是否启用全屏 RenderEffect 模糊（低 / 中端关闭，用低分辨率封面自然虚化替代）。 */
    val softBlurEnabled: Boolean,
    /** 一次最多预取多少张封面进 Coil 内存缓存。 */
    val prefetchCoverLimit: Int,
    /** P2-3：硬件视频解码器最大并发实例数（MediaCodecList.getMaxSupportedInstances）。 */
    val maxCodecInstances: Int = 8,
    /** P2-3：屏幕刷新率（Hz），高刷屏对同一帧耗时更敏感。 */
    val refreshHz: Int = 60,
    /** P1-1：当前系统是否启用 SurfaceView 直通合成（API 34+）。 */
    val surfaceViewEnabled: Boolean = false
) {
    /** 设备分级允许同时存在的 ExoPlayer 总数上限：主槽位 + 预览 / 保留 + 来源待命槽位 + 预载路。 */
    val maxActivePlayers: Int get() = 1 + previewSlots + standbySlots + preloadSlots

    /** 与 [coverTargetHeightPx] 成 16:9 的封面请求宽度（B 站封面主体为 16:9）。 */
    val coverRequestWidthPx: Int get() = (coverTargetHeightPx * 16 / 9).coerceAtLeast(1)
}

/**
 * 按设备内存等级自动选择 [PlaybackTuning]。
 *
 * 分级依据：`ActivityManager.isLowRamDevice`、`memoryClass`（应用可用堆上限，随设备 RAM 档位变化）
 * 与 `MemoryInfo.totalMem` 三者取更保守的一档；低端机阈值：低内存标记 / 堆 ≤192MB / 总内存 ≤3GB。
 * 测试与真机对比时可用 [io.github.roc9579.biliflow.data.SettingsStore.preloadTierOverride] 强制档位。
 */
object DeviceTuning {
    fun detect(context: Context, override: Int = 0): PlaybackTuning {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryClass = am?.memoryClass ?: 128
        val lowRam = am?.isLowRamDevice ?: false
        val totalMemMb = runCatching {
            val info = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(info)
            (info.totalMem / (1024L * 1024L)).toInt()
        }.getOrDefault(0)
        val screenH = context.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val refreshHz = runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager
            @Suppress("DEPRECATION")
            (wm?.defaultDisplay?.refreshRate ?: 60f).roundToInt().coerceIn(30, 240)
        }.getOrDefault(60)
        val maxCodecInstances = hardwareVideoCodecInstances()
        val systemTier = capTierByHardware(
            selectTier(memoryClass, lowRam, totalMemMb),
            maxCodecInstances,
            refreshHz,
            memoryClass
        )
        val tier = when (override) {
            1 -> DeviceTier.LOW
            2 -> DeviceTier.MID
            3 -> DeviceTier.HIGH
            else -> systemTier
        }
        return buildTuning(
            tier = tier,
            memoryClassMb = memoryClass,
            lowRamDevice = lowRam,
            screenHeightPx = screenH,
            maxCodecInstances = maxCodecInstances,
            refreshHz = refreshHz,
            surfaceViewEnabled = android.os.Build.VERSION.SDK_INT >= 34
        )
    }

    /** 查询硬件视频解码器最大并发实例数；取最小的那个（最保守），异常时回退 8。 */
    private fun hardwareVideoCodecInstances(): Int {
        if (android.os.Build.VERSION.SDK_INT < 23) return 8
        return runCatching {
            val infos = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
            val limits = infos.filter { info ->
                !info.isEncoder &&
                    !info.isSoftwareOnly &&
                    info.supportedTypes.any { it.startsWith("video/") }
            }.flatMap { info ->
                info.supportedTypes.filter { it.startsWith("video/") }.mapNotNull { type ->
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        runCatching { info.getCapabilitiesForType(type)?.maxSupportedInstances }.getOrNull()
                    } else null
                }
            }.filter { it > 0 }
            (limits.minOrNull() ?: 8).coerceIn(1, 32)
        }.getOrDefault(8)
    }

    /**
     * P2-3 纯函数：按解码器实例数与高刷屏对内存档位做保守封顶（用户 override 优先，不受此影响）。
     * 5 固定槽位 + 1 预载路需要至少 6 路硬件实例；不足 6 路时压到 MID（减少待命槽位），
     * 不足 4 路时压到 LOW；120Hz 屏 + 堆 ≤384MB 也压到 MID，避免高刷帧预算被并发解码打穿。
     */
    internal fun capTierByHardware(
        baseTier: DeviceTier,
        maxCodecInstances: Int,
        refreshHz: Int,
        memoryClassMb: Int
    ): DeviceTier {
        if (maxCodecInstances < 4) return DeviceTier.LOW
        if (maxCodecInstances < 6 || (refreshHz >= 120 && memoryClassMb <= 384)) {
            return if (baseTier == DeviceTier.HIGH) DeviceTier.MID else baseTier
        }
        return baseTier
    }

    /**
     * 纯函数：按内存等级与覆盖档位选择设备分级（便于单测直接覆盖阈值）。
     * 低端：低内存标记 / 堆 ≤192MB / 总内存 ≤3GB；中端：堆 ≤384MB / 总内存 ≤5GB；其余高端。
     */
    internal fun selectTier(
        memoryClassMb: Int,
        lowRamDevice: Boolean,
        totalMemMb: Int,
        override: Int = 0
    ): DeviceTier {
        val systemTier = when {
            lowRamDevice || memoryClassMb <= 192 || totalMemMb in 1..3072 -> DeviceTier.LOW
            memoryClassMb <= 384 || totalMemMb in 1..5120 -> DeviceTier.MID
            else -> DeviceTier.HIGH
        }
        return when (override) {
            1 -> DeviceTier.LOW
            2 -> DeviceTier.MID
            3 -> DeviceTier.HIGH
            else -> systemTier
        }
    }

    /** 纯函数：由分级与屏幕高度构造策略（真机对比与单测都走这里，保证策略只有一份）。 */
    internal fun buildTuning(
        tier: DeviceTier,
        memoryClassMb: Int,
        lowRamDevice: Boolean,
        screenHeightPx: Int,
        maxCodecInstances: Int = 8,
        refreshHz: Int = 60,
        surfaceViewEnabled: Boolean = false
    ): PlaybackTuning {
        val screenH = screenHeightPx.coerceAtLeast(1)
        return when (tier) {
            DeviceTier.LOW -> PlaybackTuning(
                tier = tier,
                memoryClassMb = memoryClassMb,
                lowRamDevice = lowRamDevice,
                preloadSlots = 1,
                // 低端机只用主槽位：禁用下一张预览、上一张保留与来源待命槽位（省解码器与内存）
                previewSlots = 0,
                standbySlots = 0,
                preloadMinBufferMs = 1_000,
                preloadMaxBufferMs = 2_000,
                mainMaxBufferMs = 12_000,
                mainBufferForPlaybackMs = 1_500,
                auxMaxBufferMs = 2_000,
                // 低端机缓冲水位门槛更低（8s 启动 / 3s 立即停），必要时预载一路都不跑
                preloadMinBufferedAheadMs = 8_000L,
                preloadStopAheadMs = 3_000L,
                preloadIdleDelayMs = 450L,
                releasePreloadOnScroll = true,
                // 低端机完全跳过 TextureView 读回（实测 1/4 下采样抓帧仍需数十至上百毫秒 GPU→CPU 读回），
                // 占位统一用降采样封面，滑动 / 转场主线程与 GPU 都不再被读回打断
                captureFrames = false,
                freezeFrameDivisor = 4,
                maxFreezeFrames = 4,
                coverTargetHeightPx = (screenH / 5).coerceAtLeast(240),
                softBlurEnabled = false,
                prefetchCoverLimit = 2,
                maxCodecInstances = maxCodecInstances,
                refreshHz = refreshHz,
                surfaceViewEnabled = surfaceViewEnabled
            )
            DeviceTier.MID -> PlaybackTuning(
                tier = tier,
                memoryClassMb = memoryClassMb,
                lowRamDevice = lowRamDevice,
                preloadSlots = 1,
                // 中端启用预览 + 保留 + 两个来源待命槽位（三张来源卡片常驻已解码首帧，切源零重载）
                previewSlots = 2,
                standbySlots = 2,
                preloadMinBufferMs = 1_500,
                preloadMaxBufferMs = 3_000,
                mainMaxBufferMs = 20_000,
                mainBufferForPlaybackMs = 1_500,
                auxMaxBufferMs = 2_000,
                // 中端：当前视频前方缓冲 ≥15s 才启动预载，<5s 立即停
                preloadMinBufferedAheadMs = 15_000L,
                preloadStopAheadMs = 5_000L,
                preloadIdleDelayMs = 350L,
                releasePreloadOnScroll = false,
                captureFrames = true,
                freezeFrameDivisor = 4,
                maxFreezeFrames = 6,
                coverTargetHeightPx = (screenH / 3.5f).toInt().coerceAtLeast(240),
                softBlurEnabled = false,
                prefetchCoverLimit = 3,
                maxCodecInstances = maxCodecInstances,
                refreshHz = refreshHz,
                surfaceViewEnabled = surfaceViewEnabled
            )
            DeviceTier.HIGH -> PlaybackTuning(
                tier = tier,
                memoryClassMb = memoryClassMb,
                lowRamDevice = lowRamDevice,
                // 高端同样只留 1 路预载：主 + 预览 + 保留 + 2 来源待命已占 5 路解码器，
                // 2 路预载会把并发解码推到 7 路，1440p 高分屏上预览解码被挤慢、动画掉帧（8gen3 实测）
                preloadSlots = 1,
                previewSlots = 2,
                standbySlots = 2,
                preloadMinBufferMs = 1_500,
                preloadMaxBufferMs = 3_000,
                mainMaxBufferMs = 25_000,
                mainBufferForPlaybackMs = 2_000,
                auxMaxBufferMs = 2_000,
                // 高端：同样 ≥15s 启动、<5s 立即停，不抢当前视频带宽
                preloadMinBufferedAheadMs = 15_000L,
                preloadStopAheadMs = 5_000L,
                preloadIdleDelayMs = 250L,
                releasePreloadOnScroll = false,
                captureFrames = true,
                // 统一 1/4 下采样抓帧（≤1/4 约束），避免高分辨率读回阻塞 GPU
                freezeFrameDivisor = 4,
                maxFreezeFrames = 8,
                coverTargetHeightPx = (screenH / 2.5f).toInt().coerceAtLeast(240),
                softBlurEnabled = true,
                prefetchCoverLimit = 4,
                maxCodecInstances = maxCodecInstances,
                refreshHz = refreshHz,
                surfaceViewEnabled = surfaceViewEnabled
            )
        }
    }
}

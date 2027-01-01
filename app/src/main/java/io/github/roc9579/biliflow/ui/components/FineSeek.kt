package io.github.roc9579.biliflow.ui.components

/**
 * 帧级精细调节灵敏度（v0.35.5）：时间域 + 力度自适应。
 *
 * - 基础档：手指横向滑过整屏宽度对应 [BaseWindowMs] 毫秒进度（与视频总时长无关，
 *   长视频不会「滑一点就跳一大段」）；
 * - 力度自适应：按拖动速度（px/s）动态缩放——慢速微调更精细（[MinScale]，方便逐帧对齐），
 *   快速滑动放大（[MaxScale]）以便长距离移动时不用反复倒手。
 */
object FineSeekSensitivity {
    /** 基础灵敏度：整屏宽滑动对应约 2.6s（v0.35.3 1.5s → v0.35.5 2.0s → v0.35.6 2.6s，阻尼进一步降低）。 */
    const val BaseWindowMs: Float = 2_600f
    /** 慢速微调倍率（≤ [SlowVelocityPxPerSec]）。 */
    const val MinScale: Float = 0.85f
    /** 快速滑动倍率（≥ [FastVelocityPxPerSec]）。 */
    const val MaxScale: Float = 1.9f
    const val SlowVelocityPxPerSec: Float = 250f
    const val FastVelocityPxPerSec: Float = 2_000f

    /** 按当前拖动速度（取绝对值 px/s）返回灵敏度倍率：[MinScale]..[MaxScale] 线性过渡。 */
    fun scaleFor(velocityPxPerSec: Float): Float {
        val v = kotlin.math.abs(velocityPxPerSec)
        val t = ((v - SlowVelocityPxPerSec) / (FastVelocityPxPerSec - SlowVelocityPxPerSec))
            .coerceIn(0f, 1f)
        return MinScale + (MaxScale - MinScale) * t
    }

    /** 本次滑动速度下「整屏宽度」对应的进度毫秒数。 */
    fun windowMsFor(velocityPxPerSec: Float): Float = BaseWindowMs * scaleFor(velocityPxPerSec)

    /**
     * 把一次手指位移（px）换算成进度比例增量（带符号：向右滑为负/回退，向左滑为正/前进由调用方取反使用）。
     * @param durationMs 视频总时长（≤0 时返回 0，由调用方跳过）
     */
    fun fractionDelta(
        dxPx: Float,
        widthPx: Float,
        durationMs: Long,
        velocityPxPerSec: Float
    ): Float {
        if (durationMs <= 0L || widthPx <= 0f) return 0f
        return dxPx / widthPx * (windowMsFor(velocityPxPerSec) / durationMs)
    }
}

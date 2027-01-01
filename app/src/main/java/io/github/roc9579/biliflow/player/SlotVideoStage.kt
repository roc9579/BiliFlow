package io.github.roc9579.biliflow.player

import android.content.Context
import android.graphics.Color
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/**
 * M-3 落地整合（ROADMAP 主线）：视频槽位层迁出 Compose 的原生舞台。
 *
 * 背景：v0.31.0 失败根因是「SurfaceView 放在 Compose graphicsLayer 内，RenderNode 的
 * alpha / translation 不传播到独立 HWC 层」；`SurfaceViewProbeActivity` 已验证在**原生 View
 * 层级**下三项能力全部可用（位置随 View.translationY 同步 / setAlpha 渐隐 / visibility 恢复）。
 * 本组件把 5 个固定槽位的 PlayerView（SurfaceView 直通合成）收进一个原生容器，
 * 由 FeedScreen 的帧循环把与旧 graphicsLayer 完全一致的轨道数学同步到 View 属性：
 *
 * - translationX / translationY：横向切源轨道 + 竖向 Pager 轨道（与旧值逐帧一致）
 * - alpha：**直接作用在 SurfaceView 上**（容器 RenderNode alpha 不传播，这正是探针验证的结论）
 * - 黑底 backing：视频未就绪时撤掉黑底，透出下层旧页冻结底图（等价旧 `background(Transparent)`）
 * - zoom：主槽位捏合缩放（整层 scale，中心 pivot 与旧实现一致）
 * - sheetLift：评论面板展开时视频上挤（作用在 PlayerView 内层，黑底保持满屏，与旧实现一致）
 *
 * 空闲时所有输入不变，applyTransform 内部按值比较后跳过写入，不产生任何重组。
 */
class SlotVideoStage(context: Context, val slotCount: Int) : FrameLayout(context) {

    private val layers = Array(slotCount) { FrameLayout(context) }
    private val playerViews = Array(slotCount) {
        PlayerView(context).apply {
            useController = false
            // 首帧渲染前黑色快门改透明：加载阶段让下层占位 / 旧页底图透出，避免黑屏
            setShutterBackgroundColor(Color.TRANSPARENT)
            setKeepContentOnPlayerReset(true)
        }
    }
    private val backingColors = IntArray(slotCount) { Color.BLACK }
    private val surfaceAlphas = FloatArray(slotCount) { 1f }

    init {
        for (slot in 0 until slotCount) {
            layers[slot].setBackgroundColor(Color.BLACK)
            layers[slot].addView(
                playerViews[slot],
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            )
            // 注意：容器 alpha 恒为 1。Android 15+ 的 SurfaceView alpha 与视图层级同步，
            // 容器 alpha 会与 SurfaceView.alpha 相乘导致画面消失（v0.33.0 首测踩坑）；
            // 可见性统一由 applyTransform 写 SurfaceView.alpha + 槽位黑底控制。
            layers[slot].alpha = 1f
            addView(layers[slot], LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    /** 绑定固定槽位的 ExoPlayer（槽位与实例一一对应，运行期只换内容不换视图）。 */
    fun setPlayer(slot: Int, player: ExoPlayer?) {
        playerViews[slot.coerceIn(0, slotCount - 1)].player = player
    }

    /** 槽位承载画面的 SurfaceView（供 PixelCopy 抓帧）。 */
    fun videoSurface(slot: Int): View? = playerViews[slot.coerceIn(0, slotCount - 1)].videoSurfaceView

    /**
     * 每帧同步一个槽位的图层属性；所有字段按值比较，未变化时不写 View 属性（空闲零开销）。
     *
     * @param alpha 角色可见性（直接设在 SurfaceView 上）
     * @param backingOpaque 槽位黑底是否实心（主角色无画面时撤掉，透出下层底图）
     * @param scale 主角色捏合缩放（其余 1f）
     * @param sheetLift 评论面板上挤位移（px，作用在 PlayerView 上，黑底保持满屏）
     */
    fun applyTransform(
        slot: Int,
        translationX: Float,
        translationY: Float,
        alpha: Float,
        backingOpaque: Boolean,
        scale: Float,
        sheetLift: Float
    ) {
        val index = slot.coerceIn(0, slotCount - 1)
        val layer = layers[index]
        if (layer.translationX != translationX) layer.translationX = translationX
        if (layer.translationY != translationY) layer.translationY = translationY
        if (layer.scaleX != scale) layer.scaleX = scale
        if (layer.scaleY != scale) layer.scaleY = scale
        val surface = playerViews[index].videoSurfaceView
        if (surface != null && surfaceAlphas[index] != alpha) {
            surfaceAlphas[index] = alpha
            // RenderNode alpha 不传播到 SurfaceView 的独立层，必须直接设在 SurfaceView 上
            if (surface is SurfaceView) surface.alpha = alpha else surface.alpha = alpha
        }
        val targetBacking = if (backingOpaque && alpha > 0.01f) Color.BLACK else Color.TRANSPARENT
        if (backingColors[index] != targetBacking) {
            backingColors[index] = targetBacking
            layers[index].setBackgroundColor(targetBacking)
        }
        if (surface != null && surface.translationY != sheetLift) surface.translationY = sheetLift
    }
}

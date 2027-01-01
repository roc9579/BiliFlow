package io.github.roc9579.biliflow.player

import android.content.Context
import android.graphics.Color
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
 * - 可见性：**用位移移出屏幕，不用 SurfaceView.alpha**。Android 13 及以下 `SurfaceView.setAlpha`
 *   不会传播到独立 Surface 层（SurfaceFlinger 图层 alpha 恒为 1，OP8 / API 33 实测），
 *   仅 Android 14+ 生效（8gen3 / API 36 验证）；旧实现按 alpha 隐藏槽位导致多个视频层叠在一起：
 *   保留槽位（上一张主卡片）停在屏内 alpha=0 却完全可见，索引更高时直接盖住当前主画面——
 *   表现为画面错乱 / 视频滑走了声音还在。隐藏统一把层移到屏幕下方（translation 在旧系统可靠同步）。
 * - 黑底 backing：视频未就绪时撤掉黑底，透出下层旧页冻结底图（等价旧 `background(Transparent)`）
 * - zoom：主槽位捏合缩放（整层 scale，中心 pivot 与旧实现一致）
 * - sheetLift：评论面板展开时视频上挤（作用在 PlayerView 上——SurfaceView 自身 translation 在旧系统
 *   不一定跟随；黑底在 layer 上保持满屏，与旧实现一致）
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
            // v0.35.0：不再在 reset / stop 时保留旧帧（旧值为 true）。切页回退主槽位重载时旧视频
            // 画面会留在 SurfaceView 上，从新视频更窄的画幅上下黑边露出来（用户截图「上一个视频的画面残留」）；
            // 画面过渡统一交给 Compose 占位（当前视频冻结帧 / 封面），stop() 后旧帧立即清空
            setKeepContentOnPlayerReset(false)
        }
    }
    private val backingColors = IntArray(slotCount) { Color.BLACK }

    init {
        for (slot in 0 until slotCount) {
            layers[slot].setBackgroundColor(Color.BLACK)
            layers[slot].addView(
                playerViews[slot],
                LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            )
            // 初始停到屏幕外：第一帧轨道同步前不露出任何槽位（避免多槽位叠在屏内闪黑/闪帧）。
            // 容器 alpha 恒为 1：Android 15+ 容器 alpha 会与 SurfaceView alpha 同步相乘，
            // 且可见性已改由位移控制，alpha 不再参与隐藏。
            layers[slot].alpha = 1f
            layers[slot].translationY = PARK_Y
            addView(layers[slot], LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    /** 绑定固定槽位的 ExoPlayer（槽位与实例一一对应，运行期只换内容不换视图）。 */
    fun setPlayer(slot: Int, player: ExoPlayer?) {
        playerViews[slot.coerceIn(0, slotCount - 1)].player = player
    }

    /** 槽位承载画面的 SurfaceView（供 PixelCopy 抓帧）。 */
    fun videoSurface(slot: Int): View? = playerViews[slot.coerceIn(0, slotCount - 1)].videoSurfaceView

    private fun parkY(): Float = if (height > 0) height + 8f else PARK_Y

    /**
     * 每帧同步一个槽位的图层属性；所有字段按值比较，未变化时不写 View 属性（空闲零开销）。
     *
     * @param visible 该槽位当前是否可见（不可见 → 整层移到屏幕下方，屏幕外不参与合成）
     * @param backingOpaque 槽位黑底是否实心（主角色无画面时撤掉，透出下层底图）
     * @param scale 主角色捏合缩放（其余 1f）
     * @param sheetLift 评论面板上挤位移（px，作用在 PlayerView 上，黑底保持满屏）
     */
    fun applyTransform(
        slot: Int,
        translationX: Float,
        translationY: Float,
        visible: Boolean,
        backingOpaque: Boolean,
        scale: Float,
        sheetLift: Float
    ) {
        val index = slot.coerceIn(0, slotCount - 1)
        val layer = layers[index]
        // 不可见一律停到屏幕下方（横向归零）：绝不依赖 SurfaceView.alpha
        val tx = if (visible) translationX else 0f
        val ty = if (visible) translationY else parkY()
        val sc = if (visible) scale else 1f
        if (layer.translationX != tx) layer.translationX = tx
        if (layer.translationY != ty) layer.translationY = ty
        if (layer.scaleX != sc) layer.scaleX = sc
        if (layer.scaleY != sc) layer.scaleY = sc
        val targetBacking = if (backingOpaque && visible) Color.BLACK else Color.TRANSPARENT
        if (backingColors[index] != targetBacking) {
            backingColors[index] = targetBacking
            layer.setBackgroundColor(targetBacking)
        }
        val lift = if (visible) sheetLift else 0f
        val playerView = playerViews[index]
        if (playerView.translationY != lift) playerView.translationY = lift
    }

    private companion object {
        /** 尚未布局（height=0）时的屏幕外停放位置 */
        const val PARK_Y = 100_000f
    }
}

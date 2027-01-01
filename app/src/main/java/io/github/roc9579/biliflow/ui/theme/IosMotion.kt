package io.github.roc9579.biliflow.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.PI

/**
 * Apple 流体界面动效规范（WWDC 流体交互 + HIG「有目的、可中断、有层级」）：
 *
 * 1. 弹簧优先：页面推入 / 退出 / 抽屉 / 弹层 / 拖拽回弹全部用物理弹簧，不再用固定时长 tween。
 *    参数对齐 Apple 官方交互参数（response = 周期，stiffness = (2π / response)²）：
 *    - 页面推入与视差让位：阻尼 1.0 / 响应 0.4s（临界阻尼，无过冲）
 *    - 底部弹层与评论面板：阻尼 0.8 / 响应 0.3s（轻微弹性）
 *    - 同层内容切换：阻尼 1.0 / 响应 0.28s
 *    - 收起 / 退出：阻尼 1.0 / 响应 0.25s（干脆、不拖沓）
 * 2. 可打断：所有转场基于 Compose Transition / Animatable，动画中途反向会从当前位置与当前速度继续。
 * 3. 速度移交与动量投射：拖拽结束把手势速度传入回弹 / 抛出动画；抛动是否关闭由
 *    [project] 计算惯性落点决定，而非只看拖拽距离。
 * 4. 橡胶边界：面板向上越界拖拽使用 [rubberBand] 逐级衰减，不硬截断。
 * 5. 无障碍：全部动画走 Compose 动画管线，自动遵循系统「移除动画 / 动画时长缩放为 0」。
 * 6. 材质：弹层使用半透明压暗遮罩模拟 iOS 景深；真实背景模糊（backdrop blur）受 Compose
 *    限制未引入第三方库，以不透明度与层级阴影替代。
 */
object IosMotion {
    // —— 弹簧物理参数（对齐 Apple 官方交互参数）——
    const val DAMPING_PAGE = 1.0f
    const val RESPONSE_PAGE = 0.40f
    const val DAMPING_SHEET = 0.8f
    const val RESPONSE_SHEET = 0.30f
    const val DAMPING_TAB = 1.0f
    const val RESPONSE_TAB = 0.28f
    const val DAMPING_EXIT = 1.0f
    const val RESPONSE_EXIT = 0.25f

    // 仅用于淡入淡出 / 内容展开等不适用弹簧的场合
    const val PUSH_MS = 420
    const val POP_MS = 320
    const val SHEET_MS = 400
    const val FADE_MS = 220
    const val EXPAND_MS = 300

    /** iOS 标准缓动（近似 ease-out），用于淡入淡出。 */
    val Standard: Easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    /** 强调缓出，用于弹层底部的自然落位。 */
    val Decelerate: Easing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1f)

    /** 强调缓入，用于弹层 / 拖拽的快速抛出。 */
    val Accelerate: Easing = CubicBezierEasing(0.4f, 0.0f, 1.0f, 1f)

    /** 响应时间 → 刚度：stiffness = (2π / response)²，让 Compose 弹簧与 Apple response 参数一一对应。 */
    private fun stiffness(response: Float): Float {
        val omega = (2.0 * PI / response).toFloat()
        return omega * omega
    }

    /** 页面推入 / 底层视差让位（临界阻尼 1.0，响应 0.4s）。 */
    val PageSpring: SpringSpec<Float> = spring(dampingRatio = DAMPING_PAGE, stiffness = stiffness(RESPONSE_PAGE))

    /** 底部面板 / 评论区上滑与回弹（阻尼 0.8，响应 0.3s）。 */
    val SheetSpring: SpringSpec<Float> = spring(dampingRatio = DAMPING_SHEET, stiffness = stiffness(RESPONSE_SHEET))

    /** 同层 Tab / 内容切换（临界阻尼，响应 0.28s）。 */
    val TabSpring: SpringSpec<Float> = spring(dampingRatio = DAMPING_TAB, stiffness = stiffness(RESPONSE_TAB))

    /** 收起 / 退出（临界阻尼，响应 0.25s）。 */
    val ExitSpring: SpringSpec<Float> = spring(dampingRatio = DAMPING_EXIT, stiffness = stiffness(RESPONSE_EXIT))

    /**
     * 上下滑翻页吸附弹簧（v0.30.0 抖音式“快而稳”）：刚度 600（响应约 0.256s）、阻尼 0.9，
     * 临界阻尼略欠一点点——落定干脆、无明显过冲，用户松手几乎立刻“咬”住目标页。
     */
    val PagerSnapSpring: SpringSpec<Float> = spring(dampingRatio = 0.9f, stiffness = 600f)

    /** 点赞弹跳（欠阻尼，带一点弹性）。 */
    val LikeSpring: SpringSpec<Float> = spring(dampingRatio = 0.46f, stiffness = 520f)

    private fun offsetSpring(damping: Float, response: Float): SpringSpec<IntOffset> =
        spring(dampingRatio = damping, stiffness = stiffness(response))

    /** 同层内容位移用的弹簧（AnimatedContent 里手动指定方向时使用）。 */
    fun slideOffsetSpec(): SpringSpec<IntOffset> = offsetSpring(DAMPING_TAB, RESPONSE_TAB)

    /** 全屏页右侧整页推入（弹簧，可中途打断并携带当前位置与速度重定向）。 */
    fun pushEnter(): EnterTransition =
        slideInHorizontally(animationSpec = offsetSpring(DAMPING_PAGE, RESPONSE_PAGE)) { it }

    /** iOS 式整页退回：整页保持不透明向右滑出，立即露出下层抽屉 / 刷流，不先淡出成空屏。 */
    fun pushExit(): ExitTransition =
        slideOutHorizontally(animationSpec = offsetSpring(DAMPING_PAGE, RESPONSE_PAGE)) { it }

    /** 同层内容（搜索结果状态）淡入并轻微上移。 */
    fun tabEnter(): EnterTransition =
        fadeIn(tween(FADE_MS)) +
            slideInVertically(animationSpec = offsetSpring(DAMPING_TAB, RESPONSE_TAB)) { it / 14 }

    fun tabExit(): ExitTransition = fadeOut(tween(160))

    /** 抽屉子页（菜单 <-> 设置 / 关于）的推入推出转场。 */
    fun subPageTransform(forward: Boolean): ContentTransform {
        val enter = slideInHorizontally(animationSpec = offsetSpring(DAMPING_TAB, 0.34f)) {
            if (forward) it / 3 else -it / 3
        } + fadeIn(tween(FADE_MS, easing = Standard))
        val exit = slideOutHorizontally(animationSpec = offsetSpring(DAMPING_PAGE, RESPONSE_PAGE)) {
            if (forward) -it / 3 else it / 3
        } + fadeOut(tween(150, easing = Standard))
        return enter togetherWith exit
    }

    /** 评论区 / 底部弹层的弹簧上滑与干脆收起。 */
    fun sheetEnter(): EnterTransition =
        slideInVertically(animationSpec = offsetSpring(DAMPING_SHEET, RESPONSE_SHEET)) { it } +
            fadeIn(tween(180))

    fun sheetExit(): ExitTransition =
        slideOutVertically(animationSpec = offsetSpring(DAMPING_EXIT, RESPONSE_EXIT)) { it } +
            fadeOut(tween(200))

    /** 苹果动量投射：把释放速度换算为惯性滑行距离（px）。0.998 为普通滚动，0.99 更干脆。 */
    fun project(velocityPxPerSec: Float, decelerationRate: Float = 0.998f): Float =
        (velocityPxPerSec / 1000f) * decelerationRate / (1f - decelerationRate)

    /** 苹果橡胶边界：越界位移按阻力衰减（初始接近 1:1，越拉越沉），不会硬截断。 */
    fun rubberBand(overshoot: Float, dimension: Float, coefficient: Float = 0.55f): Float {
        if (overshoot <= 0f || dimension <= 0f) return 0f
        return (1f - 1f / (overshoot * coefficient / dimension + 1f)) * dimension
    }

    /**
     * 拖拽释放后是否应当关闭面板：
     * 已拖过阈值、惯性落点越过阈值、或释放速度本身足够快。
     */
    fun shouldDismiss(currentOffset: Float, releaseVelocity: Float, threshold: Float): Boolean {
        if (currentOffset > threshold) return true
        val projected = currentOffset + project(releaseVelocity)
        return projected > threshold || releaseVelocity > threshold * 4f
    }
}

/** iOS 式底部弹层圆角（24dp）。 */
val IosSheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/** iOS 式底部弹层遮罩。 */
val IosSheetScrim: Color = Color.Black.copy(alpha = 0.56f)

/** iOS 式短横条 drag handle。 */
@Composable
fun IosSheetDragHandle() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 36.dp, height = 5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.26f))
        )
    }
}

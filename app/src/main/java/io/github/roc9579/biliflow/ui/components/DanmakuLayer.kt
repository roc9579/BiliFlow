package io.github.roc9579.biliflow.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.roc9579.biliflow.data.model.DanmakuItem

/**
 * Compose Canvas 弹幕引擎：轨道预分配 + 按播放进度驱动，不拦触摸、不参与重组。
 *
 * - 由调用方决定绘制矩形：默认整块填充，也可上移到画面上方的黑边区（不遮挡视频）；
 * - `lanes > 0` 时固定轨道数并铺满区域高度，每行文字在轨道内垂直居中（默认 4 行）；
 * - 滚动 / 顶部 / 底部三类弹幕分轨道排布，同轨按「不追尾」间隔投放，超出轨道数即限制密度；
 * - 位置来自播放器的当前进度，暂停时弹幕同步静止，循环播放时自然重播；
 * - 左右与上下边缘使用遮罩柔和渐隐，不再叠加整块底色或底部装饰线；
 * - 播放中由帧时钟逐帧驱动重绘（只在绘制阶段读帧计数，不触发重组）；暂停 / 缓冲时停止帧回调，
 *   不再像常驻 infiniteRepeatable 那样在暂停时也每帧空转重绘。
 */
@Composable
fun DanmakuLayer(
    items: List<DanmakuItem>,
    positionMs: () -> Long,
    enabled: Boolean,
    lanes: Int = 0,
    opacity: Float = 0.9f,
    blockLevel: Int = 0,
    blockWords: List<String> = emptyList(),
    /** 是否正在播放：为 true 时逐帧重绘让弹幕滚动；暂停 / 缓冲时停止帧回调，弹幕静止且零绘制开销 */
    playing: Boolean = true,
    modifier: Modifier = Modifier
) {
    if (!enabled || items.isEmpty()) return
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    // 帧时钟：只在 Canvas 绘制阶段读取，逐帧失效重绘而不触发重组
    var frameTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        while (true) {
            withFrameNanos { frameTick++ }
        }
    }
    BoxWithConstraints(modifier = modifier) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        // 固定轨道模式下轨道高度由区域高度均分，文字在每条轨道内垂直居中
        val laneHeightPx = if (lanes > 0) heightPx / lanes else with(density) { 30.dp.toPx() }
        val topPaddingPx = if (lanes > 0) 0f else with(density) { 8.dp.toPx() }
        val bottomPaddingPx = if (lanes > 0) 0f else with(density) { 10.dp.toPx() }
        val laneCount = if (lanes > 0) lanes else ((heightPx * 0.62f) / laneHeightPx).toInt().coerceIn(1, 12)
        // v0.30.0：弹幕文本测量与轨道分配（对几千条弹幕逐条 TextMeasurer.measure，首次可达数十至数百 ms）
        // 不能在组合期同步跑在主线程——切到新视频时会把落定帧直接顶出 16.7ms 预算，表现为 "Slow UI thread"。
        // 改为在后台线程执行，准备好之前先不画弹幕，就绪后一次绘制。
        val prepared by produceState(
            initialValue = emptyList<PreparedDanmaku>(),
            items,
            widthPx,
            heightPx,
            laneCount,
            blockLevel,
            blockWords
        ) {
            value = withContext(Dispatchers.Default) {
                runCatching {
                    prepare(items, widthPx, laneCount, laneHeightPx, textMeasurer, density, blockLevel, blockWords)
                }.getOrDefault(emptyList())
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                // 离屏合成 + DstIn 遮罩：弹幕从左右边缘柔和淡入淡出，整体略降不透明度
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.07f to Color.White.copy(alpha = opacity),
                            0.93f to Color.White.copy(alpha = opacity),
                            1f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                    // 再叠一层纵向渐隐：上沿柔和淡入、贴画面处略收亮度，四边都不硬切
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.14f to Color.White,
                            0.9f to Color.White,
                            1f to Color.White.copy(alpha = 0.85f)
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            frameTick
            val nowSec = positionMs() / 1000f
            for (item in prepared) {
                val elapsed = nowSec - item.timeSec
                if (elapsed < 0f || elapsed > item.durationSec) continue
                val x = if (item.mode == 1) {
                    widthPx - (widthPx + item.widthPx) * (elapsed / item.durationSec)
                } else {
                    (widthPx - item.widthPx) * 0.5f
                }
                val textHeight = item.layout.size.height.toFloat()
                val laneCenterOffset = ((laneHeightPx - textHeight) * 0.5f).coerceAtLeast(0f)
                val y = if (item.mode == 4) {
                    heightPx - bottomPaddingPx - (item.lane + 1) * laneHeightPx + laneCenterOffset
                } else {
                    topPaddingPx + item.lane * laneHeightPx + laneCenterOffset
                }
                drawText(item.layout, topLeft = Offset(x, y))
            }
        }
    }
}

private data class PreparedDanmaku(
    val timeSec: Float,
    val mode: Int,
    val lane: Int,
    val widthPx: Float,
    val durationSec: Float,
    val layout: TextLayoutResult
)

/** 一次性测量文字并分配轨道；同轨投放间隔保证后一条不会追上前一条。 */
private fun prepare(
    items: List<DanmakuItem>,
    widthPx: Float,
    laneCount: Int,
    laneHeightPx: Float,
    textMeasurer: TextMeasurer,
    density: Density,
    blockLevel: Int,
    blockWords: List<String>
): List<PreparedDanmaku> {
    // 按时间排序后再贪心分配轨道；屏蔽等级与屏蔽词在此一次性过滤，绘制阶段不再判断
    val visible = items.sortedBy { it.timeSec }.filter { item ->
        val blockedType = blockLevel >= 1 && item.mode != 1
        val blockedColor = blockLevel >= 2 && (item.color and 0xFFFFFF) != 0xFFFFFF
        val blockedWord = blockWords.any { word -> item.text.contains(word, ignoreCase = true) }
        !blockedType && !blockedColor && !blockedWord
    }
    // 滚动与固定弹幕共用同一套轨道占用表：同一时刻一条轨道只放一条，避免文字叠在一起
    val free = FloatArray(laneCount)
    val gapPx = with(density) { 24.dp.toPx() }
    val result = ArrayList<PreparedDanmaku>(visible.size)
    for (item in visible) {
        val fontSizeSp = (item.fontSize / 25f * 15f).coerceIn(10f, 24f).sp
        val argb = 0xFF000000.toInt() or (item.color and 0xFFFFFF)
        val style = TextStyle(
            fontSize = fontSizeSp,
            color = Color(argb),
            shadow = Shadow(Color.Black, Offset(1.5f, 1.5f), blurRadius = 3f)
        )
        val layout = textMeasurer.measure(item.text, style)
        val width = layout.size.width.toFloat()
        if (width <= 0f) continue
        val duration = if (item.mode == 1) 8f else 4f
        var lane = -1
        for (i in 0 until laneCount) {
            if (free[i] <= item.timeSec) {
                lane = i
                break
            }
        }
        if (lane < 0) continue
        free[lane] = if (item.mode == 1) {
            val speed = (widthPx + width) / duration
            item.timeSec + (width + gapPx) / speed
        } else {
            item.timeSec + duration
        }
        result.add(
            PreparedDanmaku(
                timeSec = item.timeSec,
                mode = item.mode,
                lane = lane,
                widthPx = width,
                durationSec = duration,
                layout = layout
            )
        )
    }
    return result
}

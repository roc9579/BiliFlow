package io.github.roc9579.biliflow.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 缩略图条每格代表的时间（毫秒）与理想格宽（实际格宽按屏宽均分铺满整行）。 */
private const val StripStepMs = 1_000L
private val StripTargetCellWidth = 48.dp
private val StripMaxHeight = 52.dp
private val StripMinHeight = 26.dp
private const val StripMinCells = 5
private const val StripMaxCells = 9

/**
 * 进度条长按「精准调节」浮层（参考抖音/B 站帧级进度预览）：
 * - 中间：横向胶片缩略图条，**横向占满屏幕宽度**，当前时间居中，可左右拨动逐帧查看；
 * - 下方：`mm:ss.SSS · 帧 N`。
 *
 * v0.35.3：胶片条按屏幕宽度自适应格数（奇数格均分整行宽度），横屏 / 竖屏视频都按原始宽高比
 * 完整显示在格内，比例不变形。
 * 所有帧由 [FrameThumbnailLoader] 在后台按需解码并缓存，不打断主播放器。
 */
@Composable
fun FrameSeekPreview(
    loader: FrameThumbnailLoader?,
    centerMs: Long,
    durationMs: Long,
    fps: Int,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val thumbs = remember(loader) { mutableStateMapOf<Long, ImageBitmap>() }
    val safeDuration = durationMs.coerceAtLeast(0L)
    val safeCenter = centerMs.coerceIn(0L, safeDuration.coerceAtLeast(0L))
    val gridMs = (safeCenter / StripStepMs) * StripStepMs
    val thumbHeightPx = with(density) { StripMaxHeight.roundToPx() }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthDp = maxWidth
        // 铺满整行宽度：按目标格宽估算格数，取奇数格（保证当前时间格正好居中），格宽均分整行
        val rawCount = (widthDp / StripTargetCellWidth).toInt().coerceIn(StripMinCells, StripMaxCells)
        val cellCount = if (rawCount % 2 == 0) rawCount - 1 else rawCount
        val halfCells = (cellCount - 1) / 2
        val cellWidthDp = widthDp / cellCount

        // 按已解出的帧自适应胶片格高度：横屏贴合画幅（矮格），竖屏保持 52dp 高格
        val sampleFrame = thumbs.values.firstOrNull()
        val sampleAspect = if (sampleFrame != null && sampleFrame.height > 0) {
            sampleFrame.width.toFloat() / sampleFrame.height.toFloat()
        } else 0f
        val cellHeight = if (sampleAspect > 1.05f) {
            (cellWidthDp / sampleAspect).coerceIn(StripMinHeight, StripMaxHeight)
        } else {
            StripMaxHeight
        }

        // 缩略图条：加载中心前后各 halfCells 格（1 秒/格），命中缓存直接显示
        LaunchedEffect(loader, gridMs, safeDuration, halfCells) {
            if (loader == null) return@LaunchedEffect
            // 中心格优先加载（解码最慢，先出当前帧再补两侧）
            val order = buildList {
                add(0)
                for (k in 1..halfCells) { add(-k); add(k) }
            }
            // Retriever 冷启动 / 网络抖动失败时最多重试 3 轮（间隔 900ms）
            for (attempt in 0 until 3) {
                for (i in order) {
                    val t = (gridMs + i * StripStepMs).coerceIn(0L, safeDuration)
                    if (!thumbs.containsKey(t)) {
                        loader.frameAt(t, thumbHeightPx, exact = false)?.let { thumbs[t] = it }
                    }
                }
                if (thumbs.containsKey(gridMs.coerceIn(0L, safeDuration))) break
                if (attempt < 2) delay(900L)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black.copy(alpha = 0.86f))
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 横向胶片缩略图条：占满整行宽度，当前时间居中对齐
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .fillMaxWidth()
                    .height(cellHeight)
                    .background(Color.Black.copy(alpha = 0.72f))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val centerX = size.width / 2f
                    val ch = size.height
                    val cellW = size.width / cellCount
                    val cellRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    for (i in -halfCells..halfCells) {
                        val t = (gridMs + i * StripStepMs).coerceIn(0L, safeDuration)
                        val bmp = thumbs[t] ?: continue
                        // 格中心相对当前时间的偏移：当前时间始终在条中央
                        val dx = (t - safeCenter).toFloat() / StripStepMs * cellW
                        val left = centerX + dx - cellW / 2f
                        // 胶片格底：每格独立圆角深色底，格间留缝
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.07f),
                            topLeft = Offset(left + 1f, 0f),
                            size = Size(cellW - 2f, ch),
                            cornerRadius = cellRadius
                        )
                        // 横屏 / 竖屏都按原始宽高比等比缩放、居中完整放进胶片格（不拉伸变形）
                        val availW = (cellW - 4f).coerceAtLeast(1f)
                        val availH = (ch - 4f).coerceAtLeast(1f)
                        val scale = minOf(availW / bmp.width.toFloat(), availH / bmp.height.toFloat())
                        val dstW = (bmp.width * scale).roundToInt().coerceIn(1, availW.roundToInt().coerceAtLeast(1))
                        val dstH = (bmp.height * scale).roundToInt().coerceIn(1, availH.roundToInt().coerceAtLeast(1))
                        drawImage(
                            image = bmp,
                            dstOffset = IntOffset(
                                (left + (cellW - dstW) / 2f).roundToInt(),
                                ((ch - dstH) / 2f).roundToInt()
                            ),
                            dstSize = IntSize(dstW, dstH),
                            filterQuality = FilterQuality.Low
                        )
                    }
                    // 中央当前时间指示线
                    drawLine(
                        color = Color.White,
                        start = Offset(centerX, 0f),
                        end = Offset(centerX, ch),
                        strokeWidth = 2.dp.toPx()
                    )
                }
            }

            // 时间 · 帧号 · 提示
            Row(
                modifier = Modifier.padding(top = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatDurationMs(safeCenter)} · 帧 ${frameIndex(safeCenter, fps)}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "  左右滑动调帧 · 点空白退出",
                    color = BiliFlowTokens.BiliPink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

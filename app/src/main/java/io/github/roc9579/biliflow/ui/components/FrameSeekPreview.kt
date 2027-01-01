package io.github.roc9579.biliflow.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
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

/** 缩略图条每格代表的时间（毫秒）与格宽。 */
private const val StripStepMs = 1_000L
private val StripCellWidth = 48.dp
private val StripHeight = 52.dp
private const val StripHalfCells = 2

/**
 * 进度条长按「精准调节」浮层（参考抖音/B 站帧级进度预览）：
 * - 上方：当前时间点的精确帧大图（暂停后的画面预览）；
 * - 中间：横向胶片缩略图条，当前时间居中，可左右拨动逐帧查看；
 * - 下方：`mm:ss.SSS · 帧 N · 精准调节进度中`。
 *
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
    val thumbHeightPx = with(density) { StripHeight.roundToPx() }
    val thumbs = remember(loader) { mutableStateMapOf<Long, ImageBitmap>() }

    val safeDuration = durationMs.coerceAtLeast(0L)
    val safeCenter = centerMs.coerceIn(0L, safeDuration.coerceAtLeast(0L))
    val gridMs = (safeCenter / StripStepMs) * StripStepMs

    // 缩略图条：加载中心前后各 3 格（1 秒/格），命中缓存直接显示
    LaunchedEffect(loader, gridMs, safeDuration) {
        if (loader == null) return@LaunchedEffect
        // 中心格优先加载（解码最慢，先出当前帧再补两侧）
        val order = buildList {
            add(0)
            for (k in 1..StripHalfCells) { add(-k); add(k) }
        }
        for (i in order) {
            val t = (gridMs + i * StripStepMs).coerceIn(0L, safeDuration)
            if (!thumbs.containsKey(t)) {
                loader.frameAt(t, thumbHeightPx, exact = false)?.let { thumbs[t] = it }
            }
        }
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.86f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 横向胶片缩略图条：当前时间居中对齐，两侧滚动
        val cellW = with(density) { StripCellWidth.toPx() }
        val cellCount = StripHalfCells * 2 + 1
        Box(
            modifier = Modifier
                .padding(top = 6.dp)
                .width(StripCellWidth * cellCount)
                .height(StripHeight)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.72f))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val centerX = size.width / 2f
                val ch = size.height
                for (i in -StripHalfCells..StripHalfCells) {
                    val t = (gridMs + i * StripStepMs).coerceIn(0L, safeDuration)
                    val bmp = thumbs[t] ?: continue
                    // 格中心相对当前时间的偏移：当前时间始终在条中央
                    val dx = (t - safeCenter).toFloat() / StripStepMs * cellW
                    val left = centerX + dx - cellW / 2f
                    val dstW = (cellW - 2f).roundToInt().coerceAtLeast(1)
                    drawImage(
                        image = bmp,
                        dstOffset = IntOffset(left.roundToInt() + 1, 0),
                        dstSize = IntSize(dstW, ch.roundToInt()),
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

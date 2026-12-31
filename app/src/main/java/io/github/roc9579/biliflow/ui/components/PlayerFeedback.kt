package io.github.roc9579.biliflow.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import io.github.roc9579.biliflow.data.model.VideoItem
import io.github.roc9579.biliflow.player.DeviceTuning
import io.github.roc9579.biliflow.player.PlaybackTuning

/** 三点脉冲加载动画：替代原本静态的「缓冲中」文字提示。 */
@Composable
fun LoadingDots(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    dotSize: Dp = 7.dp
) {
    val transition = rememberInfiniteTransition(label = "loadingDots")
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(dotSize * 0.55f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { index ->
            val progress by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(
                        durationMillis = 520,
                        delayMillis = index * 140,
                        easing = FastOutSlowInEasing
                    ),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "loadingDot$index"
            )
            Box(
                modifier = Modifier
                    .size(dotSize)
                    .graphicsLayer {
                        val scale = 0.62f + 0.52f * progress
                        scaleX = scale
                        scaleY = scale
                        alpha = 0.45f + 0.55f * progress
                    }
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

/**
 * 视频加载占位：优先展示封面（近似首帧），无封面时用深色渐变 + 作者首字兜底，
 * 避免解析播放地址 / 解码首帧期间出现纯黑画面。
 */
@Composable
fun VideoPlaceholder(
    video: VideoItem?,
    modifier: Modifier = Modifier,
    /**
     * 柔和氛围占位：封面降采样并压暗，只作为加载期间的环境底色，
     * 不展示清晰的大图，避免切页 / 缓冲时画面像卡在静态海报上。
     */
    soft: Boolean = false,
    /** 设备分级策略：决定封面请求尺寸与是否启用全屏模糊；默认按本机内存自动分级。 */
    tuning: PlaybackTuning? = null
) {
    Box(
        modifier = modifier.background(
            Brush.verticalGradient(
                listOf(Color(0xFF251D29), Color(0xFF100C13))
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        val cover = video?.coverUrl.orEmpty()
        if (cover.isNotBlank()) {
            val context = LocalContext.current
            val activeTuning = remember(context, tuning) { tuning ?: DeviceTuning.detect(context) }
            // 占位底图降载：按实际显示高度（设备分级下采样）请求，不再用 Size.ORIGINAL 全尺寸进内存 /
            // 上传 GPU；与 FeedScreen.prefetchCovers 使用同一尺寸，Coil 内存缓存 key 才能命中。
            val coverSize = remember(activeTuning) {
                Size(activeTuning.coverRequestWidthPx, activeTuning.coverTargetHeightPx)
            }
            val request = remember(cover, coverSize) {
                ImageRequest.Builder(context)
                    .data(cover)
                    .size(coverSize)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    // 低 / 中端关闭全屏 RenderEffect 模糊（GPU 开销大），改用低分辨率封面自然虚化
                    .then(
                        if (soft && activeTuning.softBlurEnabled) Modifier.blur(18.dp) else Modifier
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Color.Black.copy(
                            alpha = when {
                                !soft -> 0.16f
                                activeTuning.softBlurEnabled -> 0.32f
                                else -> 0.46f
                            }
                        )
                    )
            )
        } else {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = video?.author?.trim()?.take(1)?.ifEmpty { "B" } ?: "B",
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

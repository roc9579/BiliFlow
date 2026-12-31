package io.github.roc9579.biliflow.ui.components

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import io.github.roc9579.biliflow.R
import io.github.roc9579.biliflow.player.PlaybackProgress
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * B 站播放器风格底部进度条：
 * - 右侧「当前时间 / 总时长」，拖动时切换为预览时间
 * - 三层轨道：半透明剩余、已缓冲浅白、已播放层（正常速度浅粉 / 倍速经典彩虹猫流动效果）
 * - 点击任意位置跳转、横向拖动只预览松手跳转；拖动时轨道加粗 + 白色滑块 + 上方时间气泡
 * - 文字、轨道高度、滑块、气泡尺寸均按屏幕宽度比例自适应，轨道用 weight 占满剩余宽度
 * - boosted 为真时（非 1 倍速播放）已播放层改为经典 Nyan Cat 六色阶梯像素彩虹尾迹向左流动 +
 *   像素「+」星星，进度头部用经典 Nyan Cat 6 帧精灵（34×21，黑描边灰猫 + 粉色 Pop-Tart）逐帧播放；
 *   拖动时显示白色滑块并暂回浅粉轨道
 * - horizontalPadding 由外层传入统一横向基准，让轨道左顶点与时间文字右缘对齐其它 UI
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoProgressBar(
    progress: PlaybackProgress,
    onSeek: (Long) -> Unit,
    boosted: Boolean = false,
    /** 视频帧率：长按精细调节时把时间换算成帧号显示（默认 30fps） */
    fps: Int = 30,
    /** 当前视频的播放地址：长按精细调节时用它后台解出时间轴缩略图与精确帧预览 */
    videoUrl: String? = null,
    /** 进入 / 退出长按精细预览（进入时暂停播放、退出时按需恢复） */
    onFinePreviewChange: (Boolean) -> Unit = {},
    /** 长按精细拖动时实时预览位置：让播放器暂停并 seek 到该帧，画面跟手变化 */
    onFinePreviewPosition: (Long) -> Unit = {},
    horizontalPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    var dragging by remember { mutableStateOf(false) }
    /** 长按进入帧级精细调节：拖动灵敏度降为 [FineSeekScale]，气泡同时显示毫秒与帧号 */
    var fineMode by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    // 帧预览加载器：视频地址变化（切视频 / 切清晰度）时重建，释放旧 Retriever
    val frameLoader = remember(videoUrl) {
        videoUrl?.takeIf { it.isNotBlank() }?.let { FrameThumbnailLoader(it) }
    }
    DisposableEffect(frameLoader) {
        frameLoader?.warmUp()
        onDispose { frameLoader?.release() }
    }

    val duration = progress.durationMs.coerceAtLeast(0L)
    val fraction = if (dragging) {
        dragFraction
    } else if (duration > 0L) {
        (progress.positionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (duration > 0L) {
        (progress.bufferedMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val positionText = if (dragging) (dragFraction * duration).toLong() else progress.positionMs

    val context = LocalContext.current
    // 经典 Nyan Cat 6 帧像素精灵：源自 nyan.cat 经典动画帧（参考
    // NoahClemmensen/spicetify-nyan-bar-synced 的 nyan_1..6.png，34×21 调色板 PNG），
    // 原画版权归 Nyan Cat 作者所有，仅作本非官方客户端的彩蛋展示
    val catFrames = remember(context) {
        val resIds = intArrayOf(
            R.drawable.nyan_frame_1,
            R.drawable.nyan_frame_2,
            R.drawable.nyan_frame_3,
            R.drawable.nyan_frame_4,
            R.drawable.nyan_frame_5,
            R.drawable.nyan_frame_6
        )
        resIds.map { id ->
            ContextCompat.getDrawable(context, id)!!.toBitmap().asImageBitmap()
        }
    }

    Box(
        modifier = modifier
            // 底部进度条声明系统手势排除区，避免横滑拖动被手势导航抢断
            .systemGestureExclusion()
    ) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
    // 长按精准调节浮层：放在进度条上方（Column 向上增高，外层底部对齐，进度条仍在原位）
    AnimatedVisibility(
        visible = fineMode && frameLoader != null && duration > 0L,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(120))
    ) {
        FrameSeekPreview(
            loader = frameLoader,
            centerMs = (dragFraction * duration).toLong(),
            durationMs = duration,
            fps = fps,
            modifier = Modifier.padding(bottom = 52.dp)
        )
    }
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth()
    ) {
        val w = maxWidth
        // 与外层顶栏 / 右侧栏 / 文案共用同一横向基准，保证左右端点对齐
        val sidePadding = horizontalPadding
        val timeFontSize = (w.value * 0.030f).coerceIn(10f, 14f).sp
        val bubbleFontSize = (w.value * 0.046f).coerceIn(15f, 22f).sp
        // 时间区按文字实际宽度收紧，去掉轨道末端与时间之间的大片空白；
        // 文字仍靠右与右侧圆形按钮右缘对齐，轨道因此向时间方向补齐
        val timeAreaWidth = (w * 0.24f).coerceIn(84.dp, 120.dp)
        // 常态保持细轨道，仅拖动时加粗作为反馈
        val barHeight = (w * 0.008f).coerceIn(3.dp, 6.dp)
        val activeBarHeight = barHeight * 1.7f
        val trackTouchHeight = (w * 0.075f).coerceIn(28.dp, 40.dp)
        val thumbSize = (w * 0.032f).coerceIn(10.dp, 16.dp)
        val bubbleOffset = trackTouchHeight * 0.6f
        val shownBarHeight = if (dragging) activeBarHeight else barHeight
        // 倍速彩虹猫彩蛋与细进度条保持同一视觉量级：彩虹尾迹略高于轨道，猫精灵小巧贴合
        val nyanTailHeight = (barHeight * 1.25f).coerceIn(5.dp, 8.dp)
        val nyanCatHeight = (barHeight * 2.7f).coerceIn(13.dp, 18.dp)
        val nyanLaneHeight = nyanCatHeight + 4.dp

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = sidePadding),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 轨道：手势与绘制都在这一层，宽度由 weight 自适应
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(trackTouchHeight)
                    .pointerInput(duration) {
                        val widthPx = size.width.toFloat().coerceAtLeast(1f)
                        val touchSlop = viewConfiguration.touchSlop
                        val longPressMs = viewConfiguration.longPressTimeoutMillis.coerceAtLeast(280L)
                        fun fractionAt(x: Float) = (x / widthPx).coerceIn(0f, 1f)
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            down.consume()
                            dragging = true
                            fineMode = false
                            dragFraction = fractionAt(down.position.x)
                            var finished = false
                            var longPressArmed = true
                            var fineAnchorX = down.position.x
                            var fineAnchorFraction = dragFraction
                            var lastX = down.position.x
                            var downAt = SystemClock.uptimeMillis()
                            var lastFineSeekAt = 0L
                            while (!finished) {
                                // 手指静止时不会有指针事件：长按窗口用超时等待，超时且未移动即进入精细模式
                                val event = if (!fineMode && longPressArmed) {
                                    val remain = (longPressMs - (SystemClock.uptimeMillis() - downAt)).coerceAtLeast(1L)
                                    withTimeoutOrNull(remain) { awaitPointerEvent() }
                                } else {
                                    awaitPointerEvent()
                                }
                                if (event == null) {
                                    fineMode = true
                                    onFinePreviewChange(true)
                                    fineAnchorX = lastX
                                    fineAnchorFraction = dragFraction
                                    // 进入精细模式先跳到当前预览位置（暂停态下画面停在该帧）
                                    if (duration > 0L) {
                                        onFinePreviewPosition((dragFraction * duration).toLong())
                                        lastFineSeekAt = SystemClock.uptimeMillis()
                                    }
                                    continue
                                }
                                val change = event.changes.firstOrNull { it.id == down.id }
                                if (change == null) {
                                    finished = true
                                    continue
                                }
                                lastX = change.position.x
                                if (!fineMode && longPressArmed && abs(lastX - down.position.x) > touchSlop) {
                                    longPressArmed = false
                                }
                                // 拖动过程只更新预览时间与滑块，不真正 seek，避免反复缓冲
                                dragFraction = if (fineMode) {
                                    // 帧级精细调节：整条轨道对应 1/FineSeekScale 的时长，每像素约 1 帧
                                    (fineAnchorFraction + (lastX - fineAnchorX) / widthPx * FineSeekScale)
                                        .coerceIn(0f, 1f)
                                } else {
                                    fractionAt(lastX)
                                }
                                // 精细模式拖动：节流 90ms 让播放器 seek 到预览帧，主画面跟手变化
                                if (fineMode && duration > 0L) {
                                    val now = SystemClock.uptimeMillis()
                                    if (now - lastFineSeekAt >= 90L) {
                                        lastFineSeekAt = now
                                        onFinePreviewPosition((dragFraction * duration).toLong())
                                    }
                                }
                                change.consume()
                                if (change.changedToUp() || !change.pressed) {
                                    // 抬手时统一跳转：点击即定位，拖动即落到松手位置（精细调节同样在松手时 seek）
                                    if (duration > 0L) onSeek((dragFraction * duration).toLong())
                                    finished = true
                                }
                            }
                            val wasFine = fineMode
                            dragging = false
                            fineMode = false
                            if (wasFine) onFinePreviewChange(false)
                        }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                val trackWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
                // 只在绘制阶段读取 state.value，避免每帧重组：
                // nyanFlow 驱动经典阶梯彩虹尾迹与像素星星向左流动
                val nyanFlow = rememberInfiniteTransition(label = "nyanFlow").animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(620, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "nyanFlowShift"
                )

                // 底色 + 缓冲层；倍速且非拖动时由经典阶梯彩虹尾迹覆盖已播放段
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(shownBarHeight)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.24f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(bufferedFraction)
                            .height(shownBarHeight)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.24f))
                    )
                    if (!boosted || dragging) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(shownBarHeight)
                                .clip(RoundedCornerShape(50))
                                .background(BiliFlowTokens.BiliPink)
                        )
                    }
                }

                // 倍速播放时的经典阶梯彩虹尾迹：随已播放长度延伸，向左流动
                if (boosted && !dragging) {
                    val tailH = with(LocalDensity.current) { nyanTailHeight.toPx() }
                    Canvas(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(fraction)
                            .height(nyanLaneHeight)
                    ) {
                        val top = (size.height - tailH) / 2f
                        drawNyanRainbowTail(flow = nyanFlow.value, tailHeight = tailH, top = top)
                    }
                }

                // 倍速播放时的经典 Nyan Cat 6 帧精灵：站在当前进度头部（拖动时让位给白色滑块）
                if (boosted && !dragging) {
                    val catHeightPx = with(LocalDensity.current) { nyanCatHeight.toPx() }
                    val catWidthPx = catHeightPx * (NyanSpriteWidth / NyanSpriteHeight)
                    NyanCatSprite(
                        frames = catFrames,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset {
                                // 精灵 34×21 中猫头中心约在 x=25，令猫头对齐进度头部，
                                // 左侧阶梯尾巴与 Pop-Tart 自然接上彩虹尾迹
                                val rawX = trackWidthPx * fraction - catWidthPx * 0.72f
                                IntOffset(
                                    rawX.coerceIn(0f, (trackWidthPx - catWidthPx).coerceAtLeast(0f)).roundToInt(),
                                    0
                                )
                            }
                            .size(width = with(LocalDensity.current) { catWidthPx.toDp() }, height = nyanCatHeight)
                    )
                }

                // 拖动滑块：跟随进度位置
                if (dragging) {
                    Box(
                        modifier = Modifier.fillMaxWidth(fraction),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Box(
                            modifier = Modifier
                                .requiredSize(thumbSize)
                                .clip(CircleShape)
                                .background(Color.White)
                        )
                    }

                    // 上方时间气泡（跟随滑块，边界内收敛）；长按精细模式追加毫秒与帧号
                    val bubbleText = if (fineMode) {
                        val ms = (fraction * duration).toLong()
                        "${formatDurationMs(ms)} · 帧 ${frameIndex(ms, fps)}"
                    } else {
                        formatDuration((fraction * duration).toLong())
                    }
                    val bubbleHalf = (bubbleFontSize.value * (if (fineMode) 4.6f else 1.9f)).dp
                    val bubbleX = (maxWidth * fraction - bubbleHalf)
                        .coerceIn(0.dp, (maxWidth - bubbleHalf * 2f).coerceAtLeast(0.dp))
                    if (!fineMode) Text(
                        text = bubbleText,
                        color = Color.White,
                        fontSize = bubbleFontSize,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f)),
                        modifier = Modifier
                            .offset(x = bubbleX, y = -bubbleOffset)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.48f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(Modifier.width(w * 0.012f))
            // 当前时间 / 总时长：固定在轨道右侧，靠右对齐避免拖动时轨道抖动
            Row(
                modifier = Modifier.width(timeAreaWidth),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatDuration(positionText),
                    color = if (dragging) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary,
                    fontSize = timeFontSize,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
                Text(
                    text = " / ${formatDuration(duration)}",
                    color = BiliFlowTokens.TextMuted,
                    fontSize = timeFontSize,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
    }
    }
}

/** 经典 Nyan Cat 彩虹六色：红橙黄绿蓝紫，取自经典像素彩虹尾迹。 */
private val NyanRainbowColors = listOf(
    Color(0xFFFF5555),
    Color(0xFFFF922B),
    Color(0xFFFFFF6E),
    Color(0xFF9EFF7D),
    Color(0xFF00BEFF),
    Color(0xFF9E7DFF)
)

/** 经典 34×21 精灵宽高比。 */
private const val NyanSpriteWidth = 34f
private const val NyanSpriteHeight = 21f

/**
 * 经典 Nyan Cat 阶梯像素彩虹尾迹：
 * 六条等高色带，每条色带上方 1/3 按 5:3 台阶宽度交替本色与上一条色带颜色（最上层交替透明），
 * 形成原版斜向阶梯边缘；整体随 [flow]（0..1 循环）向左流动，并叠加像素「+」星星。
 */
private fun DrawScope.drawNyanRainbowTail(flow: Float, tailHeight: Float, top: Float) {
    val w = size.width
    if (w <= 0f || tailHeight <= 0f) return
    val bandH = tailHeight / NyanRainbowColors.size
    val stepW = bandH * (5f / 3f)
    val period = stepW * 2f
    val shift = ((flow % 1f) + 1f) % 1f * period
    val firstStep = floor(shift / stepW).toInt() - 1
    val stepCount = ceil(w / stepW).toInt() + 3
    for (band in NyanRainbowColors.indices) {
        val y = top + band * bandH
        val own = NyanRainbowColors[band]
        val prev = if (band == 0) Color.Transparent else NyanRainbowColors[band - 1]
        // 色带下 2/3 为整行实色
        drawRect(own, topLeft = Offset(0f, y + bandH / 3f), size = Size(w, bandH * 2f / 3f + 0.5f))
        // 色带上 1/3 按台阶交替，形成斜向阶梯
        for (i in firstStep until firstStep + stepCount) {
            val left = i * stepW - shift
            if (left > w) break
            val c = if ((i and 1) == 0) own else prev
            if (c != Color.Transparent) {
                drawRect(c, topLeft = Offset(left, y), size = Size(stepW + 0.5f, bandH / 3f + 0.5f))
            }
        }
    }
    // 经典像素「+」星星：沿尾迹上方 / 下方随时间向左漂移
    val starUnit = (bandH * 0.45f).coerceAtLeast(1.5f)
    for (k in 0 until 3) {
        val p = ((1f - flow) + k * 0.33f) % 1f
        val sx = p * (w - starUnit * 3f).coerceAtLeast(0f)
        val sy = if (k % 2 == 0) top - starUnit * 2.4f else top + tailHeight + starUnit * 0.1f
        drawPixelStar(sx, sy, starUnit)
    }
}

private fun DrawScope.drawPixelStar(x: Float, y: Float, u: Float) {
    val white = Color.White.copy(alpha = 0.92f)
    drawRect(white, topLeft = Offset(x + u, y), size = Size(u, u))
    drawRect(white, topLeft = Offset(x, y + u), size = Size(u * 3f, u))
    drawRect(white, topLeft = Offset(x + u, y + u * 2f), size = Size(u, u))
}

/** 经典 Nyan Cat 6 帧精灵循环播放（100ms/帧），最近邻采样保持像素锐利。 */
@Composable
private fun NyanCatSprite(frames: List<ImageBitmap>, modifier: Modifier = Modifier) {
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(frames.size) {
        while (true) {
            delay(100)
            frame = (frame + 1) % frames.size
        }
    }
    Canvas(modifier = modifier) {
        val bitmap = frames[frame % frames.size]
        drawImage(
            image = bitmap,
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            filterQuality = FilterQuality.None
        )
    }
}

/** 长按精细调节的灵敏度：整条轨道对应总时长的 8%（约每像素 1 帧）。 */
private const val FineSeekScale = 0.08f

/** 帧号（从 0 开始）：按视频帧率把毫秒换算为帧索引。 */
internal fun frameIndex(ms: Long, fps: Int): Int {
    val f = fps.coerceIn(1, 120)
    return ((ms.coerceAtLeast(0L) * f) / 1000L).toInt()
}

/** mm:ss.SSS：精细调节气泡显示到毫秒。 */
internal fun formatDurationMs(ms: Long): String {
    val total = ms.coerceAtLeast(0L)
    val hours = total / 3600000L
    val minutes = (total % 3600000L) / 60000L
    val seconds = (total % 60000L) / 1000L
    val millis = total % 1000L
    return if (hours > 0L) {
        "%d:%02d:%02d.%03d".format(hours, minutes, seconds, millis)
    } else {
        "%02d:%02d.%03d".format(minutes, seconds, millis)
    }
}

/** mm:ss，超过一小时用 h:mm:ss，和 B 站控制栏一致。 */
private fun formatDuration(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}

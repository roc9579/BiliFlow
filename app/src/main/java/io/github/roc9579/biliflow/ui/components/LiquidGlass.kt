package io.github.roc9579.biliflow.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens

/** 非当前页降载（P1-4）：相邻页的玻璃控件只画单层渐变底，不分配高光装饰位图。 */
val LocalGlassReduced = staticCompositionLocalOf { false }

/**
 * 苹果风格 Liquid Glass 表面（v0.30.0 帧预算改造版）：
 * 高透玻璃底 + 弱高光描边（rim）+ 顶部镜面光带 + 透镜反光点 + 细内倒角。
 *
 * 性能约束：
 * - 不再使用 elevation 投影（视频上的投影不可见，却给每页 9 个控件增加 RenderThread 阴影绘制）；
 * - 玻璃装饰不再每帧逐个 replay 6 个绘制指令 + 裁剪层，而是按尺寸 / 高亮态预渲染成一张缓存位图
 *   （[buildGlassDecoration]），绘制阶段只做一次 drawImage；
 * - 背景 / 描边渐变按色彩参数 remember，避免每次重组重建 Brush。
 * 视频层不再挂整屏 AGSL 折射（见 GlassRefractionShader 文件头说明），折射由静态材质近似。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    /** 长按回调（如长按点赞一键三连）；与 [onClick] 共存时不会在长按结束后误触发点击 */
    onLongPress: (() -> Unit)? = null,
    shape: RoundedCornerShape = RoundedCornerShape(BiliFlowTokens.CornerMedium),
    tint: Color = BiliFlowTokens.Surface,
    highlighted: Boolean = false,
    // 选中高光的色彩：默认浅粉，顶栏来源胶囊传白色以与浅粉强调色区分
    accent: Color = BiliFlowTokens.BiliPink,
    // 不透明玻璃：弹层专用，避免背后的文案透过玻璃与弹层文字重叠
    opaque: Boolean = false,
    contentPadding: Dp = 0.dp,
    onBounds: ((Rect) -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val baseTint = if (highlighted) accent.copy(alpha = 0.34f) else tint
    val glassBrush = remember(opaque, baseTint) {
        if (opaque) {
            // 深色实底 + 极弱顶部反光：保留玻璃质感但完全不透视；底色统一为暖粉调深色
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color(0xFF302433),
                    0.45f to Color(0xFF211926),
                    1.0f to Color(0xFF171019)
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = 0.12f),
                    0.45f to baseTint.copy(alpha = 0.20f),
                    1.0f to baseTint.copy(alpha = 0.38f)
                )
            )
        }
    }
    val rimBrush = remember(highlighted, accent) {
        Brush.linearGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = 0.42f),
                0.4f to Color.White.copy(alpha = 0.06f),
                // 玻璃底缘高光：未选中为柔和强调色，选中 / 激活态更明显
                1.0f to if (highlighted) accent.copy(alpha = 0.55f)
                else accent.copy(alpha = 0.24f)
            ),
            start = Offset(0f, 0f),
            end = Offset(1400f, 1400f)
        )
    }
    // 关闭默认 ripple：未指定 shape 时 clickable 的水波纹边界是矩形，
    // 在深色玻璃上会闪出黑色方块；改用「中心内容按压弹跳」作为点击反馈
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val contentScale by animateFloatAsState(
        targetValue = if (pressed) 0.82f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessHigh
        ),
        label = "glass content bounce"
    )
    val clickModifier = when {
        onLongPress != null -> Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick ?: {},
            onLongClick = onLongPress
        )
        onClick != null -> Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
        else -> Modifier
    }
    val density = LocalDensity.current
    val reduced = LocalGlassReduced.current
    // 玻璃装饰位图按「实际尺寸 + 颜色状态」缓存（v0.30.0）：drawWithCache 的 block 每次重组都是新 lambda，
    // 会把缓存冲掉并在每帧重建位图；改为 remember 以尺寸 / 高亮 / 颜色为 key，重组与滚动都不再重建。
    // 非当前页（reduced=true）连位图都不分配，直接画单层渐变底。
    var glassSize by remember { mutableStateOf(IntSize.Zero) }
    val decoration = remember(glassSize, shape, glassBrush, rimBrush, reduced) {
        if (!reduced && glassSize.width > 0 && glassSize.height > 0) {
            val cornerPx = shape.topStart.toPx(
                Size(glassSize.width.toFloat(), glassSize.height.toFloat()),
                density
            )
            buildGlassDecoration(
                width = glassSize.width,
                height = glassSize.height,
                cornerPx = cornerPx,
                density = density,
                glassBrush = glassBrush,
                rimBrush = rimBrush
            )
        } else {
            null
        }
    }
    val boundsModifier = if (onBounds != null) {
        Modifier.onGloballyPositioned { onBounds(it.boundsInRoot()) }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(clickModifier)
            .then(boundsModifier)
            .onSizeChanged { glassSize = it }
            // 绘制阶段只有一次 drawImage（位图由 remember 缓存，不在 draw 里重建）；
            // reduced 模式直接画单层圆角渐变，省掉位图分配与上传
            .drawBehind {
                if (reduced) {
                    drawRoundRect(glassBrush, cornerRadius = CornerRadius(shape.topStart.toPx(size, this)))
                } else {
                    decoration?.let { drawImage(it) }
                }
            }
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        // 只让中心的图标/文字跳动，玻璃本体保持不动
        Box(
            modifier = Modifier.graphicsLayer {
                scaleX = contentScale
                scaleY = contentScale
            },
            contentAlignment = Alignment.Center,
            content = content
        )
    }
}

/**
 * 把玻璃本体（底、rim 描边、顶部镜面光带、透镜高光、内倒角）一次性画进 ARGB 位图并缓存。
 * 之后每帧只需 drawImage 一张小位图，滚动 / 动画时 RenderThread 的 draw op 数量降到 1。
 */
private fun buildGlassDecoration(
    width: Int,
    height: Int,
    cornerPx: Float,
    density: Density,
    glassBrush: Brush,
    rimBrush: Brush
): ImageBitmap {
    val w = width.toFloat()
    val h = height.toFloat()
    val image = ImageBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1))
    val canvas = Canvas(image)
    CanvasDrawScope().draw(density, LayoutDirection.Ltr, canvas, Size(w, h)) {
        val radius = cornerPx.coerceIn(0f, minOf(w, h) / 2f)
        val inset = 1.2.dp.toPx()
        val round = RoundRect(0f, 0f, w, h, CornerRadius(radius, radius))
        val shapePath = Path().apply { addRoundRect(round) }

        // 形状内部：玻璃底 + 顶部镜面光带 + 透镜反光点 + 内倒角（全部裁进圆角形状内）
        clipPath(shapePath) {
            drawRect(glassBrush)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.28f),
                        0.5f to Color.White.copy(alpha = 0.03f),
                        1.0f to Color.Transparent
                    ),
                    startY = 0f,
                    endY = h * 0.38f
                ),
                topLeft = Offset(0f, 0f),
                size = Size(w, h * 0.38f),
                cornerRadius = CornerRadius(radius, radius)
            )
            val lensCenter = Offset(w * 0.24f, h * 0.10f)
            val lensRadius = maxOf(w, h) * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.16f),
                        0.6f to Color.White.copy(alpha = 0.02f),
                        1.0f to Color.Transparent
                    ),
                    center = lensCenter,
                    radius = lensRadius
                ),
                radius = lensRadius,
                center = lensCenter
            )
            drawRoundRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color.White.copy(alpha = 0.24f),
                        0.55f to Color.White.copy(alpha = 0.02f),
                        1.0f to Color.Transparent
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                ),
                topLeft = Offset(inset, inset),
                size = Size((w - inset * 2f).coerceAtLeast(0f), (h - inset * 2f).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(
                    (radius - inset).coerceAtLeast(0f),
                    (radius - inset).coerceAtLeast(0f)
                ),
                style = Stroke(width = 0.8.dp.toPx())
            )
        }
        // rim 高光描边：沿形状内缘 1dp
        val rimInset = 0.5.dp.toPx()
        drawRoundRect(
            brush = rimBrush,
            topLeft = Offset(rimInset, rimInset),
            size = Size((w - rimInset * 2f).coerceAtLeast(0f), (h - rimInset * 2f).coerceAtLeast(0f)),
            cornerRadius = CornerRadius(
                (radius - rimInset).coerceAtLeast(0f),
                (radius - rimInset).coerceAtLeast(0f)
            ),
            style = Stroke(width = 1.dp.toPx())
        )
    }
    return image
}

package io.github.roc9579.biliflow.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * BiliFlow 自绘图标族：统一 24×24 视口、圆头圆角描边，造型对齐 B 站官方图标气质。
 *
 * - 顶栏 / 搜索 / 评论 / 爱心：线性图标，2px 等比描边；
 * - 互动五件套（点赞 / 不喜欢 / 投币 / 收藏 / 分享）：按 B 站官方形状重绘——
 *   点赞与不喜欢为「独立袖口 + 圆润掌部与拇指」的厚实剪影（不支持时线性、已触发时实心）；
 *   投币为圆环内「顶横 + 拱形巾 + 中竖」的币字符号；收藏为圆角饱满五角星；
 *   分享为官方同款右向弯尾实心箭头。
 * 所有图标只画几何路径，颜色交由 Compose `Icon(tint = ...)` 统一着色。
 */
object AppIcons {

    /** 三横线菜单：三条等长圆头横线，上下间距均衡，视觉重心居中。 */
    val Menu: ImageVector by lazy {
        strokeIcon("Menu") {
            moveTo(4f, 6.5f); lineTo(20f, 6.5f)
            moveTo(4f, 12f); lineTo(20f, 12f)
            moveTo(4f, 17.5f); lineTo(20f, 17.5f)
        }
    }

    /** 搜索放大镜：正圆镜片 + 45° 圆头手柄，手柄端点落在圆角安全区内。 */
    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            moveTo(4.5f, 10.8f)
            arcTo(6.3f, 6.3f, 0f, false, true, 17.1f, 10.8f)
            arcTo(6.3f, 6.3f, 0f, false, true, 4.5f, 10.8f)
            close()
            moveTo(15.25f, 15.25f)
            lineTo(19.6f, 19.6f)
        }
    }

    /** 评论气泡：圆角气泡 + 左下小尾巴 + 三颗圆点，与官方评论图标语义一致。 */
    val Comment: ImageVector by lazy {
        ImageVector.Builder(
            name = "Comment",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8f, 5f)
                lineTo(16f, 5f)
                quadTo(20f, 5f, 20f, 9f)
                lineTo(20f, 13f)
                quadTo(20f, 17f, 16f, 17f)
                lineTo(11.6f, 17f)
                lineTo(8.1f, 20.2f)
                quadTo(7.6f, 20.6f, 7.7f, 19.95f)
                lineTo(8.3f, 17f)
                quadTo(4f, 17f, 4f, 13f)
                lineTo(4f, 9f)
                quadTo(4f, 5f, 8f, 5f)
                close()
            }
            // 三颗圆点：用短圆弧闭合绘制，随 tint 一起着色
            path(
                fill = SolidColor(Color.White),
                strokeLineWidth = 0f
            ) {
                dot(8.2f, 11f, 1.05f)
                dot(12f, 11f, 1.05f)
                dot(15.8f, 11f, 1.05f)
            }
        }.build()
    }

    /** 实心爱心：评论区点赞状态。 */
    val HeartFilled: ImageVector by lazy {
        heartIcon("HeartFilled", filled = true)
    }

    /** 空心爱心：评论区未点赞状态，描边粗细与菜单 / 放大镜 / 评论图标一致。 */
    val HeartOutline: ImageVector by lazy {
        heartIcon("HeartOutline", filled = false)
    }

    /** B 站官方点赞：厚实拇指 + 独立袖口（实心，已点赞）。 */
    val ThumbUpFilled: ImageVector by lazy {
        thumbIcon("ThumbUpFilled", filled = true, down = false)
    }

    /** B 站官方点赞：厚实拇指 + 独立袖口（线性，未点赞）。 */
    val ThumbUpOutline: ImageVector by lazy {
        thumbIcon("ThumbUpOutline", filled = false, down = false)
    }

    /** B 站官方「不喜欢」：朝下的大拇指 + 独立袖口（线性）。 */
    val ThumbDownOutline: ImageVector by lazy {
        thumbIcon("ThumbDownOutline", filled = false, down = true)
    }

    /** B 站官方投币：圆环 + 官方币字（顶横、拱形巾、中竖）。 */
    val Coin: ImageVector by lazy {
        ImageVector.Builder(
            name = "Coin",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(2.8f, 12f)
                arcTo(9.2f, 9.2f, 0f, true, true, 21.2f, 12f)
                arcTo(9.2f, 9.2f, 0f, true, true, 2.8f, 12f)
                close()
            }
            // 官方「币」字符号：顶横 + 中竖 + 两侧向下外撇的拱形（∩）
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(7.0f, 6.9f); lineTo(17.0f, 6.9f)
                moveTo(12f, 6.9f); lineTo(12f, 17.5f)
                moveTo(7.8f, 17.2f)
                quadTo(8.5f, 11.4f, 12f, 11.15f)
                quadTo(15.5f, 11.4f, 16.2f, 17.2f)
            }
        }.build()
    }

    /** B 站官方收藏：饱满圆角五角星（实心，已收藏）。 */
    val StarFilled: ImageVector by lazy {
        starIcon("StarFilled", filled = true)
    }

    /** B 站官方收藏：饱满圆角五角星（线性，未收藏）。 */
    val StarOutline: ImageVector by lazy {
        starIcon("StarOutline", filled = false)
    }

    /** B 站官方分享：右向实心弯尾箭头（与官方底部操作栏一致）。 */
    val Share: ImageVector by lazy {
        ImageVector.Builder(
            name = "Share",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = SolidColor(Color.White),
                stroke = SolidColor(Color.White),
                strokeLineWidth = 0.6f,
                strokeLineJoin = StrokeJoin.Round,
                strokeLineCap = StrokeCap.Round
            ) {
                moveTo(13.6f, 8.9f)
                lineTo(13.6f, 5.0f)
                lineTo(21.3f, 11.5f)
                lineTo(13.6f, 18.0f)
                lineTo(13.6f, 14.3f)
                // 弯尾下缘：从箭头根部向左下方扫出
                curveTo(9.2f, 14.1f, 5.7f, 15.9f, 3.2f, 19.6f)
                // 弯尾上缘：自尾尖收回箭头根部
                curveTo(3.8f, 13.2f, 7.2f, 9.9f, 13.6f, 8.9f)
                close()
            }
        }.build()
    }

    /** 表情按钮（抖音风格线性笑脸）：圆脸 + 两只圆点眼 + 上扬嘴角，替代系统 emoji 字符。 */
    val Emoji: ImageVector by lazy {
        ImageVector.Builder(
            name = "Emoji",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(3.4f, 12f)
                arcTo(8.6f, 8.6f, 0f, true, true, 20.6f, 12f)
                arcTo(8.6f, 8.6f, 0f, true, true, 3.4f, 12f)
                close()
                // 微笑嘴角：从左侧略向下弯到右侧
                moveTo(8.1f, 13.9f)
                quadTo(12f, 17.6f, 15.9f, 13.9f)
            }
            path(
                fill = SolidColor(Color.White),
                strokeLineWidth = 0f
            ) {
                dot(8.7f, 9.6f, 1.05f)
                dot(15.3f, 9.6f, 1.05f)
            }
        }.build()
    }

    /** 静音图标：喇叭 + 斜杠（默认静音态提示，点击或按音量键解除）。 */
    val SpeakerMuted: ImageVector by lazy {
        ImageVector.Builder(
            name = "SpeakerMuted",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                // 喇叭本体
                moveTo(4.2f, 9.6f)
                lineTo(7.2f, 9.6f)
                lineTo(11.2f, 5.8f)
                lineTo(11.2f, 18.2f)
                lineTo(7.2f, 14.4f)
                lineTo(4.2f, 14.4f)
                close()
                // 静音斜杠（两条交叉线组成 X，比单斜杠更像「关掉声音」）
                moveTo(15f, 9.6f)
                lineTo(19.8f, 14.4f)
                moveTo(19.8f, 9.6f)
                lineTo(15f, 14.4f)
            }
        }.build()
    }

    private fun heartIcon(name: String, filled: Boolean): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = if (filled) SolidColor(Color.White) else null,
                stroke = if (filled) null else SolidColor(Color.White),
                strokeLineWidth = if (filled) 0f else 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 20.4f)
                curveTo(11.5f, 20.4f, 3.2f, 15.2f, 3.2f, 9.3f)
                curveTo(3.2f, 6.4f, 5.5f, 4.2f, 8.3f, 4.2f)
                curveTo(10f, 4.2f, 11.4f, 5.1f, 12f, 6.35f)
                curveTo(12.6f, 5.1f, 14f, 4.2f, 15.7f, 4.2f)
                curveTo(18.5f, 4.2f, 20.8f, 6.4f, 20.8f, 9.3f)
                curveTo(20.8f, 15.2f, 12.5f, 20.4f, 12f, 20.4f)
                close()
            }
        }.build()

    /**
     * B 站官方点赞 / 不喜欢大拇指：左侧独立袖口（圆角竖条）+ 右侧拇指与掌部连体剪影。
     * 掌部左下竖直、右上与右下圆角，拇指从掌部左上竖起并带圆头；[down] 时全部纵坐标按 24 中轴镜像。
     */
    private fun thumbIcon(name: String, filled: Boolean, down: Boolean): ImageVector {
        fun fy(y: Float): Float = if (down) 24f - y else y
        val fillColor = if (filled) SolidColor(Color.White) else null
        val strokeColor = if (filled) null else SolidColor(Color.White)
        val strokeWidth = if (filled) 0f else 1.75f
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // 袖口：圆角竖条，与掌部留出约 2.4 单位缝隙
            path(
                fill = fillColor,
                stroke = strokeColor,
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(4.4f, fy(10.4f))
                lineTo(5.4f, fy(10.4f))
                quadTo(6.1f, fy(10.4f), 6.1f, fy(11.1f))
                lineTo(6.1f, fy(19.5f))
                quadTo(6.1f, fy(20.2f), 5.4f, fy(20.2f))
                lineTo(4.4f, fy(20.2f))
                quadTo(3.1f, fy(20.2f), 3.1f, fy(18.9f))
                lineTo(3.1f, fy(11.7f))
                quadTo(3.1f, fy(10.4f), 4.4f, fy(10.4f))
                close()
            }
            // 掌部 + 拇指一体剪影
            path(
                fill = fillColor,
                stroke = strokeColor,
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(8.5f, fy(20.3f))
                lineTo(8.5f, fy(11.5f))
                quadTo(8.5f, fy(10.0f), 10.0f, fy(9.85f))
                lineTo(10.4f, fy(9.8f))
                lineTo(10.4f, fy(5.1f))
                quadTo(10.4f, fy(3.1f), 12.0f, fy(3.1f))
                quadTo(13.3f, fy(3.1f), 13.6f, fy(4.6f))
                lineTo(14.4f, fy(9.15f))
                lineTo(18.7f, fy(9.15f))
                quadTo(20.9f, fy(9.15f), 20.5f, fy(11.3f))
                lineTo(19.8f, fy(18.4f))
                quadTo(19.6f, fy(20.3f), 17.7f, fy(20.3f))
                close()
            }
        }.build()
    }

    /** B 站收藏五角星：饱满圆角五角星（外顶点倒圆 1.55、内凹角倒圆 0.7）。 */
    private fun starIcon(name: String, filled: Boolean): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                fill = if (filled) SolidColor(Color.White) else null,
                stroke = if (filled) null else SolidColor(Color.White),
                strokeLineWidth = if (filled) 0f else 1.75f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                roundedStar(
                    cx = 12f,
                    cy = 12.35f,
                    outer = if (filled) 9.25f else 9.0f,
                    inner = if (filled) 4.75f else 4.7f,
                    rOuter = 1.6f,
                    rInner = 0.7f
                )
            }
        }.build()

    /**
     * 在 [PathBuilder] 中画圆角五角星：10 个顶点交替取外 / 内半径，每个顶点用二次曲线倒圆。
     */
    private fun PathBuilder.roundedStar(
        cx: Float,
        cy: Float,
        outer: Float,
        inner: Float,
        rOuter: Float,
        rInner: Float
    ) {
        val pts = Array(10) { i ->
            val angle = Math.toRadians((-90 + i * 36).toDouble())
            val radius = if (i % 2 == 0) outer else inner
            (cx + radius * cos(angle)).toFloat() to (cy + radius * sin(angle)).toFloat()
        }
        fun offset(i: Int, toward: Int, radius: Float): Pair<Float, Float> {
            val (vx, vy) = pts[i]
            val (tx, ty) = pts[(i + toward + 10) % 10]
            val len = hypot(tx - vx, ty - vy).coerceAtLeast(1e-4f)
            return (vx + (tx - vx) / len * radius) to (vy + (ty - vy) / len * radius)
        }
        fun radiusAt(i: Int): Float = if (i % 2 == 0) rOuter else rInner

        val start = offset(0, -1, radiusAt(0))
        moveTo(start.first, start.second)
        for (i in 0 until 10) {
            val (vx, vy) = pts[i]
            val exit = offset(i, +1, radiusAt(i))
            quadTo(vx, vy, exit.first, exit.second)
            val entry = offset((i + 1) % 10, -1, radiusAt((i + 1) % 10))
            lineTo(entry.first, entry.second)
        }
        close()
    }

    private fun strokeIcon(
        name: String,
        block: PathBuilder.() -> Unit
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }.build()

    /** 在 PathBuilder 中以两段半圆画实心圆点。 */
    private fun PathBuilder.dot(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        close()
    }
}

package io.github.roc9579.biliflow.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeRenderEffect

/**
 * 【v0.30.0 起已弃用，不再接入渲染路径】
 * 原因：该效果必须挂在整块主视频容器（全屏 1440×3200）上，每个像素执行 6 次圆角矩形 SDF + 3 次
 * content.eval，静止播放时持续占用 GPU，转场开始/结束时挂载与摘除还会重建离屏层，是帧率主要瓶颈。
 * 视频之上的玻璃控件已改用 LiquidGlassSurface 的静态半透明材质 + rim 高光近似；
 * 保留本文件仅作历史记录，新代码禁止再把它挂到视频层或任何全屏图层。
 *
 * 苹果 Liquid Glass 的边缘光学折射近似：
 * 对玻璃圆角矩形边界内侧一条窄带做 SDF 梯度位移采样，使背后画面沿边缘产生透镜弯曲，
 * 并带轻微 RGB 色散；中心区域保持高透不变形。
 * 需要 Android 13+（AGSL RuntimeShader），低版本由调用方退回普通玻璃材质。
 */
private const val AGSL_GLASS_REFRACTION = """
uniform shader content;
uniform float4 rect0;
uniform float4 rect1;
uniform float4 rect2;
uniform float4 rect3;
uniform float4 rect4;
uniform float4 rect5;
uniform float edgeWidth;
uniform float refractStrength;

float sdRoundedBox(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
}

float2 lensOffset(float2 fc, float4 rect, float edge, float strength) {
    float2 center = rect.xy + rect.zw * 0.5;
    float2 halfSize = rect.zw * 0.5;
    float r = min(halfSize.x, halfSize.y);
    float2 p = fc - center;
    float d = sdRoundedBox(p, halfSize, r);
    if (d >= 0.0 || d <= -edge) {
        return float2(0.0, 0.0);
    }
    float t = clamp(-d / edge, 0.0, 1.0);
    float profile = sin(t * 3.14159265);
    float eps = 1.0;
    float2 grad = float2(
        sdRoundedBox(p + float2(eps, 0.0), halfSize, r) - sdRoundedBox(p - float2(eps, 0.0), halfSize, r),
        sdRoundedBox(p + float2(0.0, eps), halfSize, r) - sdRoundedBox(p - float2(0.0, eps), halfSize, r)
    );
    grad = normalize(grad + float2(0.0001, 0.0001));
    return grad * (profile * strength);
}

half4 main(float2 fc) {
    float2 offset = float2(0.0, 0.0);
    offset += lensOffset(fc, rect0, edgeWidth, refractStrength);
    offset += lensOffset(fc, rect1, edgeWidth, refractStrength);
    offset += lensOffset(fc, rect2, edgeWidth, refractStrength);
    offset += lensOffset(fc, rect3, edgeWidth, refractStrength);
    offset += lensOffset(fc, rect4, edgeWidth, refractStrength);
    offset += lensOffset(fc, rect5, edgeWidth, refractStrength);

    float len = length(offset);
    float2 samplePos = fc - offset;
    float2 dir = offset / (len + 0.0001);
    float dispersion = min(len * 0.12, 2.5);

    float red = content.eval(samplePos - dir * dispersion).r;
    float green = content.eval(samplePos).g;
    float blue = content.eval(samplePos + dir * dispersion).b;
    return half4(red, green, blue, 1.0);
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun buildEffect(rects: List<Rect>, edgePx: Float, strengthPx: Float): androidx.compose.ui.graphics.RenderEffect {
    val shader = RuntimeShader(AGSL_GLASS_REFRACTION)
    for (i in 0 until 6) {
        val r = rects.getOrNull(i) ?: Rect.Zero
        shader.setFloatUniform("rect$i", r.left, r.top, r.width, r.height)
    }
    shader.setFloatUniform("edgeWidth", edgePx)
    shader.setFloatUniform("refractStrength", strengthPx)
    return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
}

@Composable
fun rememberGlassRefractionEffect(
    rects: List<Rect>,
    edgePx: Float,
    strengthPx: Float
): androidx.compose.ui.graphics.RenderEffect? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        remember(rects, edgePx, strengthPx) { buildEffect(rects, edgePx, strengthPx) }
    } else {
        null
    }
}

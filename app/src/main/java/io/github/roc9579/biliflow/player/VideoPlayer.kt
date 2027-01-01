package io.github.roc9579.biliflow.player

import android.graphics.Color
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.github.roc9579.biliflow.R

/**
 * 单个共享 ExoPlayer 的全屏渲染容器。
 *
 * v0.31.0（P1-1）：API 34+ 改用 SurfaceView（HWC 直通合成，主 / 预览两路全屏纹理不再经 GPU 拷贝），
 * 并开启 Media3 的 Compose SurfaceSyncGroup 同步规避（androidx/media#1237 / #2158）；
 * API < 34 保持 TextureView（旧系统 SurfaceView 在滚动 / 图层变换下位置同步有 1 帧滞后风险）。
 */
@Composable
fun VideoPlayer(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    /** 暴露承载画面的 View（SurfaceView 或 TextureView），供转场瞬间抓帧作为过渡底图；释放时回调 null。 */
    onSurfaceView: ((View?) -> Unit)? = null
) {
    val useSurfaceView = Build.VERSION.SDK_INT >= 34
    AndroidView(
        modifier = modifier,
        factory = { context ->
            (LayoutInflater.from(context).inflate(
                if (useSurfaceView) R.layout.player_surface_view else R.layout.player_texture_view,
                null
            ) as PlayerView).apply {
                // 关闭首帧渲染前的黑色快门，让下层的封面 / 占位画面透出，避免加载阶段黑屏
                setShutterBackgroundColor(Color.TRANSPARENT)
                setKeepContentOnPlayerReset(true)
                if (useSurfaceView) setEnableComposeSurfaceSyncWorkaround(true)
                onSurfaceView?.invoke(videoSurfaceView)
            }
        },
        update = { view ->
            if (view.player != player) {
                view.player = player
            }
        },
        onRelease = { view ->
            view.player = null
            onSurfaceView?.invoke(null)
        }
    )
}

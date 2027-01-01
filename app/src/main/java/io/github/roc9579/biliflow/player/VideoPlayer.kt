package io.github.roc9579.biliflow.player

import android.graphics.Color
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
 * v0.31.1 显示正确性回退：8gen3 (API 36) 实测 SurfaceView + Media3 Compose workaround
 * 在多槽位 `graphicsLayer` 变换下存在 5 个独立 HWC 层无法跟随 Compose alpha/translation，
 * 表现为快速滑动 / 切源时「某一帧卡在屏幕中间」「UI 滑走但视频停在原地」及系统状态栏对比度异常；
 * 因此统一回退 TextureView（Compose 合成层内，严格跟随图层变换与 alpha），
 * 保留 `setKeepContentOnPlayerReset(true)` 减少重载黑帧。
 */
@Composable
fun VideoPlayer(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    /** 暴露承载画面的 TextureView，供转场瞬间抓帧作为过渡底图；释放时回调 null。 */
    onSurfaceView: ((View?) -> Unit)? = null
) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            (LayoutInflater.from(context).inflate(R.layout.player_texture_view, null) as PlayerView).apply {
                // 关闭首帧渲染前的黑色快门，让下层的封面 / 占位画面透出，避免加载阶段黑屏
                setShutterBackgroundColor(Color.TRANSPARENT)
                setKeepContentOnPlayerReset(true)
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

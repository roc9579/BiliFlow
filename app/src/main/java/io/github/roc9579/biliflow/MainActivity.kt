package io.github.roc9579.biliflow

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.WindowCompat
import io.github.roc9579.biliflow.data.SettingsStore
import io.github.roc9579.biliflow.player.FrameMetricsMonitor
import io.github.roc9579.biliflow.player.PlaybackService
import io.github.roc9579.biliflow.player.PlayerController
import io.github.roc9579.biliflow.ui.feed.FeedScreen
import io.github.roc9579.biliflow.ui.theme.BiliFlowTheme
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class MainActivity : ComponentActivity(), KoinComponent {

    private val pipMode = mutableStateOf(false)
    private val settings by lazy { SettingsStore(applicationContext) }
    private val controller: PlayerController by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 深色全屏刷流必须强制浅色系统栏图标：Android 16 / MIUI 在 edge-to-edge +
        // 透明状态栏下可能误判为浅色背景而把时间 / 信号渲染成黑色（黑底上不可见）
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        FrameMetricsMonitor.install(this)
        // 系统媒体会话 / 前台通知：服务与 App 共享同一个全局播放器
        startService(Intent(this, PlaybackService::class.java))
        setContent {
            BiliFlowTheme {
                FeedScreen(pipMode = pipMode.value)
            }
        }
    }

    override fun onDestroy() {
        FrameMetricsMonitor.uninstall(this)
        super.onDestroy()
    }

    /** 静音态下按音量加 / 减键解除静音（随后仍按系统默认行为调整媒体音量）。 */
    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
        ) {
            controller.unmuteIfMuted()
        }
        return super.onKeyDown(keyCode, event)
    }

    /** 离开前台立即暂停：后台播放默认关闭，只有用户在设置中主动开启或处于小窗时才允许继续。 */
    override fun onStop() {
        super.onStop()
        if (!settings.backgroundPlayEnabled && !isInPictureInPictureMode) {
            controller.player.pause()
        }
    }

    /** 用户按 Home / 上滑离开时进入画中画：默认关闭，仅设置中主动开启后生效。 */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!settings.pipEnabled) return
        if (isInPictureInPictureMode || isFinishing || isDestroyed) return
        val supportsPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        if (!supportsPip) return
        try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        } catch (_: Exception) {
            // 系统不支持或当前状态不允许小窗时静默留在后台，不影响播放服务
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode.value = isInPictureInPictureMode
    }
}

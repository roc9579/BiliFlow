package io.github.roc9579.biliflow.player

import android.app.PendingIntent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * M3 媒体会话服务：把当前主播放器暴露给系统，
 * 由 MediaSessionService 统一管理前台通知与耳机 / 蓝牙媒体按键。
 *
 * v0.27.0 起播放器改为双槽位「角色互换」：切源 / 前进翻页时预览槽位直接升级为主槽位，
 * `controller.player` 指向的物理实例会变化；本服务监听 `controller.mainSlot`，
 * 角色互换后把 MediaSession 重建并改绑到新的主播放器（旧会话只解绑不释放播放器）。
 *
 * 只做播放控制（播放 / 暂停 / 进度），不实现通知栏切视频，
 * 避免系统侧进度与 VerticalPager 的页面状态不同步。
 */
class PlaybackService : MediaSessionService(), KoinComponent {

    private val controller: PlayerController by inject()
    private var session: MediaSession? = null
    private var sessionActivity: PendingIntent? = null
    // 用 Main（而非 Main.immediate）：角色互换后的会话重建排队到下一帧消息，不阻塞切源主路径
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        sessionActivity = launchIntent?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE)
        }
        rebuildSession()
        // 主 / 预览槽位角色互换后：媒体会话改绑新的主播放器（恢复操作：重建会话即可，绝不重建 ExoPlayer）
        scope.launch {
            controller.mainSlot.drop(1).collect {
                rebuildSession()
                android.util.Log.d(
                    "BiliFlowPlayback",
                    "session rebind mainSlot=${controller.currentMainSlot} " +
                        "player=${System.identityHashCode(controller.player)}"
                )
            }
        }
    }

    private fun rebuildSession() {
        session?.release()
        val builder = MediaSession.Builder(this, controller.player)
        sessionActivity?.let { builder.setSessionActivity(it) }
        session = builder.build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        scope.cancel()
        // 只释放会话；ExoPlayer 属于 App 级单例，由应用生命周期统一管理
        session?.release()
        session = null
        super.onDestroy()
    }
}

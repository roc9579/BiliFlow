package io.github.roc9579.biliflow.ui.feed

import android.app.Application
import io.github.roc9579.biliflow.util.AppLog as Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import io.github.roc9579.biliflow.data.FeedRepository
import io.github.roc9579.biliflow.data.SettingsStore
import io.github.roc9579.biliflow.data.model.PlayStreams
import io.github.roc9579.biliflow.data.model.VideoItem
import io.github.roc9579.biliflow.data.remote.BiliApiClient
import io.github.roc9579.biliflow.player.PlaybackState
import io.github.roc9579.biliflow.player.PlayerController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/** 步骤1：显式播放状态机，UI 按状态渲染，不用一堆布尔值组合。 */
sealed interface PlayState {
    data object Idle : PlayState
    data object Loading : PlayState
    data object Playing : PlayState
    data object Paused : PlayState
    data class Error(val msg: String) : PlayState
}

/** ViewModel 向页面发出的、需要更新 Compose 本地状态的副作用。 */
sealed interface FeedUiEffect {
    /** 双击画面中央打开评论区（UX_SPEC §4）：不暂停播放，由页面展开评论区并收起其它面板。 */
    data class OpenComments(val videoId: String) : FeedUiEffect
}

/** 一次播放切换的结果，供页面同步清晰度档位与会话记忆。 */
data class PlayLoadResult(
    val streams: PlayStreams,
    val fromUrlCache: Boolean,
    val cacheKey: String
)

/**
 * Activity 作用域共享 ViewModel：全屏刷流唯一的播放状态与事件归属。
 *
 * 步骤2：唯一 ExoPlayer 挂在共享 ViewModel，切页 / 切 Tab 都不重建。
 * 说明：播放器由 App 级单例 [PlayerController] 持有，与前台 MediaSessionService 共用同一实例，
 * 因此是「比 Activity 更长的唯一归属」，避免旋转 / 切后台产生第二个 Player；
 * 恢复操作：黑屏或被系统回收时只重新 `setMediaItem` 当前页，绝不 new ExoPlayer；
 * 进程销毁时由 [PlayerController.release] 统一释放解码器。
 *
 * 步骤3：playUrl 在 ViewModel 内用 `Map<cacheKey, PlayStreams>` 缓存（key 含 bvid / cid / qn），
 * 回滑同一视频直接命中缓存起播，不再请求接口。
 *
 * 步骤4：显式状态 + 唯一事件入口，UI 只调这里。
 */
class FeedViewModel(application: Application) : AndroidViewModel(application), KoinComponent {

    val controller: PlayerController by inject()
    val repository: FeedRepository by inject()
    val settings: SettingsStore by inject()
    val apiClient: BiliApiClient by inject()

    /** 当前主播放器：双槽位角色互换模型下始终读到「此刻承担主播放」的那一路（实例随互换变化，永不重建）。 */
    val player: ExoPlayer get() = controller.player

    private val _state = MutableStateFlow<PlayState>(PlayState.Idle)
    val state: StateFlow<PlayState> = _state.asStateFlow()

    /** 控制器原始状态：仅用于自动连播的 Ended 判定，UI 不直接依赖。 */
    val rawState: StateFlow<PlaybackState> = controller.state

    private val _effects = MutableSharedFlow<FeedUiEffect>(extraBufferCapacity = 8)
    val effects: SharedFlow<FeedUiEffect> = _effects.asSharedFlow()

    /** 步骤3：playurl 缓存，回滑同一视频不得再次请求。 */
    private val urlCache = LinkedHashMap<String, PlayStreams>()

    /**
     * playUrl 跨会话磁盘缓存（M-2）：冷启动二次进入直接跳过 playUrl 网络解析。
     * 官方签名 URL 有时效，TTL 取保守的 45 分钟；起播失败时按 bvid 前缀整组失效。
     * 存独立 prefs 文件（playurl_cache），与 SettingsStore 的用户偏好分离，可整体清除。
     */
    private val diskCachePrefs by lazy {
        getApplication<Application>().getSharedPreferences("playurl_cache", android.content.Context.MODE_PRIVATE)
    }

    /** 磁盘缓存条目 TTL：官方 CDN 签名 URL 实际有效期数小时，取 45 分钟保守值保证不播过期地址。 */
    private val diskCacheTtlMs = 45L * 60 * 1000

    private fun diskCacheGet(key: String): PlayStreams? {
        val raw = diskCachePrefs.getString(key, null) ?: return null
        val timestamp = diskCachePrefs.getLong("$key.t", 0L)
        val now = System.currentTimeMillis()
        if (timestamp <= 0L || now - timestamp > diskCacheTtlMs) {
            diskCachePrefs.edit().remove(key).remove("$key.t").apply()
            return null
        }
        val parsed = PlayStreams.fromJson(raw)
        // 签名 URL 自带 deadline：接近 / 超过失效时间直接作废重新解析（比固定 TTL 更准）
        if (parsed == null || parsed.isExpired(now)) {
            diskCachePrefs.edit().remove(key).remove("$key.t").apply()
            return null
        }
        return parsed
    }

    private fun diskCachePut(key: String, streams: PlayStreams) {
        runCatching {
            diskCachePrefs.edit()
                .putString(key, streams.toJson())
                .putLong("$key.t", System.currentTimeMillis())
                .apply()
            // 上限 32 条：超出时按插入顺序清理最旧的（prefs 无序，简单粗暴整体重建）
            val all = diskCachePrefs.all.keys.filterNot { it.endsWith(".t") }
            if (all.size > 32) {
                val sorted = all
                    .map { it to (diskCachePrefs.getLong("$it.t", 0L)) }
                    .sortedBy { it.second }
                sorted.take(all.size - 32).forEach { (k, _) ->
                    diskCachePrefs.edit().remove(k).remove("$k.t").apply()
                }
            }
        }
    }

    /** 起播失败恢复操作：按 bvid 前缀清掉内存与磁盘缓存，重试时重新解析。 */
    fun invalidatePlayUrl(video: VideoItem) {
        val prefix = "${video.bvid}_"
        synchronized(urlCache) { urlCache.keys.removeAll { it.startsWith(prefix) } }
        runCatching {
            diskCachePrefs.all.keys.filter { it.startsWith(prefix) }
                .forEach { diskCachePrefs.edit().remove(it).apply() }
        }
    }

    init {
        viewModelScope.launch {
            controller.state.collect { raw ->
                _state.value = when (raw) {
                    PlaybackState.Idle -> PlayState.Idle
                    PlaybackState.Loading, PlaybackState.Buffering -> PlayState.Loading
                    PlaybackState.Ready, PlaybackState.Playing -> PlayState.Playing
                    PlaybackState.Paused, PlaybackState.Ended -> PlayState.Paused
                    is PlaybackState.Error -> PlayState.Error(raw.message)
                }
            }
        }
    }

    /** 稳定缓存键：同一 bvid / cid / 清晰度只解析一次 playUrl。 */
    fun cacheKey(video: VideoItem, partCid: Long, qn: Int): String =
        "${video.bvid}_${if (partCid > 0L) partCid else video.cid}_$qn"

    fun cachedPlayUrl(video: VideoItem, partCid: Long, qn: Int): PlayStreams? =
        synchronized(urlCache) { urlCache[cacheKey(video, partCid, qn)] }

    private fun putPlayUrl(key: String, streams: PlayStreams) {
        synchronized(urlCache) {
            urlCache.remove(key)
            urlCache[key] = streams
            while (urlCache.size > 48) urlCache.remove(urlCache.keys.first())
        }
    }

    /**
     * 步骤3 + 步骤6：取播放地址，命中内存 / 磁盘缓存直接返回不请求网络；未命中才走官方 resolvePlayback。
     * 预取下一页与正式切页共用同一份缓存，避免重复请求。
     * 解析成功后立即对视频 / 音频 CDN 做 Range 预连接（M-2）：连接进共享 OkHttp 连接池，
     * 播放器首次请求数据直接复用，省去 DNS+TCP+TLS 建连。
     */
    suspend fun playUrl(video: VideoItem, partCid: Long, qn: Int): PlayStreams? {
        val key = cacheKey(video, partCid, qn)
        val hit = cachedPlayUrl(video, partCid, qn)
        if (hit != null) {
            if (!hit.isExpired()) {
                Log.d(TAG, "playUrl HIT key=$key player=${System.identityHashCode(player)}")
                return hit
            }
            // 内存缓存里的签名地址已过期：作废后重新解析（旧实现内存缓存无过期检查，长会话必 403）
            synchronized(urlCache) { urlCache.remove(key) }
            Log.d(TAG, "playUrl EXPIRED key=$key player=${System.identityHashCode(player)}")
        }
        diskCacheGet(key)?.let { fromDisk ->
            synchronized(urlCache) { urlCache[key] = fromDisk }
            Log.d(TAG, "playUrl DISK HIT key=$key player=${System.identityHashCode(player)}")
            preconnectCdn(fromDisk)
            return fromDisk
        }
        val target = if (partCid > 0L) video.copy(cid = partCid) else video
        val resolved = try {
            repository.resolvePlayback(target, qn)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // 页面已切走 / 预取被取消：正常取消直接向上传播，不当作解析失败
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "playUrl resolve failed key=$key: ${e.message}")
            null
        }
        if (resolved != null) {
            putPlayUrl(key, resolved)
            diskCachePut(key, resolved)
            preconnectCdn(resolved)
        }
        Log.d(TAG, "playUrl MISS key=$key hit=${resolved != null} player=${System.identityHashCode(player)}")
        return resolved
    }

    /** 解析成功后后台预连接 CDN（异步、限时、静默失败）：连接进入共享 OkHttp 连接池供播放器复用。 */
    private fun preconnectCdn(streams: PlayStreams) {
        viewModelScope.launch(Dispatchers.IO) {
            kotlinx.coroutines.withTimeoutOrNull(4_000L) {
                // 只预连接排序后的首选地址（非 mcdn 优先）；故障切换由播放器 FailoverDataSource 兜底
                apiClient.preconnect(streams.allVideoUrls.firstOrNull() ?: streams.videoUrl)
                streams.allAudioUrls.firstOrNull()?.let { apiClient.preconnect(it) }
            }
        }
    }

    /** 步骤6：预取下一页 playUrl 进 ViewModel 缓存，滑到时直接命中。 */
    suspend fun prefetchPlayUrls(videos: List<VideoItem>, qn: Int): Map<String, PlayStreams> {
        val result = LinkedHashMap<String, PlayStreams>()
        videos.forEach { video ->
            if (video.localResId != null || video.bvid.isEmpty()) return@forEach
            playUrl(video, 0L, qn)?.let { result[video.id] = it }
        }
        return result
    }

    /**
     * 步骤2 + 步骤4：页面切换的唯一入口。
     * 只调用 `setMediaSource` / `setMediaItem`（通过 [PlayerController.loadStreams]），
     * 不重建 Player、不新建 PlayerView；失败转 Error，重试也只换 mediaItem。
     */
    suspend fun onPageChanged(
        video: VideoItem,
        partCid: Long = 0L,
        speed: Float = 1f,
        qn: Int = 0,
        startPositionMs: Long = 0L,
        remembered: PlayStreams? = null,
        title: String = video.title,
        author: String = "@${video.author}",
        cacheKeyPrefix: String = ""
    ): PlayLoadResult? {
        val key = cacheKey(video, partCid, qn)
        val streams = remembered ?: playUrl(video, partCid, qn)
        if (streams == null) {
            _state.value = PlayState.Error("无法获取该视频的播放地址")
            return null
        }
        if (remembered == null) putPlayUrl(key, streams)
        val fromCache = cachedPlayUrl(video, partCid, qn) != null
        // 恢复操作：若 Surface 被系统回收导致黑屏，只重新设置当前页 mediaItem，Player 实例不变
        controller.loadStreams(
            streams = streams,
            speed = speed,
            startPositionMs = startPositionMs,
            title = title,
            author = author,
            cacheKey = if (cacheKeyPrefix.isNotEmpty()) {
                "${cacheKeyPrefix}_${streams.currentQn}"
            } else {
                "${video.bvid}_${if (partCid > 0L) partCid else video.cid}_${streams.currentQn}"
            },
            videoId = video.id
        )
        Log.d(
            TAG,
            "onPageChanged fromUrlCache=$fromCache player=${System.identityHashCode(player)} " +
                "tier=${controller.tuning.tier.label} players=${controller.activePlayerCount()}"
        )
        return PlayLoadResult(streams, fromCache, key)
    }

    /** 步骤4 + 恢复操作：失败重试只替换当前 mediaItem，绝不重建 Player。 */
    fun retryCurrent(video: VideoItem, speed: Float = 1f) {
        val resId = video.localResId
        if (resId != null) {
            controller.load(
                MediaItem.fromUri("android.resource://${getApplication<Application>().packageName}/$resId"),
                speed = speed
            )
            return
        }
        viewModelScope.launch {
            onPageChanged(video, speed = speed)
        }
    }

    // 步骤4：唯一事件入口，UI 只发事件；播放动作不经过 Composable 状态组合。
    fun onGestureAction(action: GestureAction, currentVideo: VideoItem?) {
        when (action) {
            GestureAction.TogglePlay -> controller.togglePlay()
            GestureAction.SeekBack -> controller.seekTo(
                (player.currentPosition - 10_000L).coerceAtLeast(0L)
            )
            GestureAction.SeekForward -> {
                val duration = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                controller.seekTo((player.currentPosition + 10_000L).coerceAtMost(duration))
            }
            GestureAction.OpenComments -> {
                if (currentVideo != null) _effects.tryEmit(FeedUiEffect.OpenComments(currentVideo.id))
            }
            GestureAction.Ignore -> Unit
        }
    }

    override fun onCleared() {
        // 唯一 Player 与前台 MediaSessionService 共享，不在此处 release；
        // 进程退出时由系统回收，PlayerController.release() 是唯一释放入口。
        super.onCleared()
    }

    private companion object {
        const val TAG = "BiliFlowPlayback"
    }
}

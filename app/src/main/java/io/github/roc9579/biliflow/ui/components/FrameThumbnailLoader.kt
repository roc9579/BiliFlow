package io.github.roc9579.biliflow.ui.components

import android.graphics.Bitmap
import io.github.roc9579.biliflow.util.AppLog as Log
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * 进度条长按精细调节的帧预览加载器：
 * 用 [MediaMetadataRetriever] 按时间点取真实视频帧（不建解码器 / Player，不影响当前播放）。
 * - 缩略图条走 OPTION_CLOSEST_SYNC（关键帧，快），一格一格缓存；
 * - 中央大图走 OPTION_CLOSEST（精确到帧，慢一些），拖动停止后再取，避免频繁解码。
 * 所有取帧串行在 IO 线程执行（同一 Retriever 不支持并发），结果进 LruCache。
 */
class FrameThumbnailLoader(urls: List<String>) {
    /** 单地址兼容构造（首帧抓取等只关心一个地址的场景） */
    constructor(url: String) : this(listOf(url))

    private val candidates: List<String> = urls.filter { it.isNotBlank() }.distinct()
    private val mutex = Mutex()
    private val cache = LruCache<String, ImageBitmap>(64)
    private var retriever: MediaMetadataRetriever? = null
    /**
     * setDataSource 全部候选都失败时记录失败时刻：冷却期内直接返回 null（避免每帧都卡在网络超时上），
     * 冷却期过后允许重试（v0.35.2：旧实现失败一次就永久放弃，一次网络抖动就让整条视频的帧队列全空）。
     */
    @Volatile
    private var failedAtMs = 0L
    /** 异步释放后不再接受 warmUp / frameAt（避免线程池关闭时的 rejected 警告） */
    @Volatile
    private var released = false
    private val sourceExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BiliFlowThumb").apply { isDaemon = true }
    }

    /**
     * 建立 Retriever（单飞）：按候选 CDN 顺序逐个尝试 setDataSource，单个超时 2.6s。
     * @param force true 时忽略失败冷却期（warmUp / 长按重新进入时强制重试）
     */
    @Synchronized
    private fun ensureRetriever(force: Boolean = false): MediaMetadataRetriever? {
        retriever?.let { return it }
        if (released) return null
        val now = android.os.SystemClock.uptimeMillis()
        if (!force && failedAtMs > 0L && now - failedAtMs < RetryCooldownMs) return null
        if (candidates.isEmpty()) return null
        val started = now
        val headers = mapOf(
            "Referer" to "https://www.bilibili.com/",
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        )
        // 最多尝试前两个候选：首选超时 / 拒绝时换备用节点，避免在最慢节点上耗光长按等待
        for (url in candidates.take(2)) {
            val cand = MediaMetadataRetriever()
            val ok = runCatching {
                val future = sourceExecutor.submit { cand.setDataSource(url, headers) }
                future.get(2600L, java.util.concurrent.TimeUnit.MILLISECONDS)
                true
            }.getOrElse {
                if (released) return null
                // 部分 DASH / 签名流不支持 MediaMetadataRetriever，属于预览功能的预期降级，只打 debug
                Log.d("BiliFlowPlayback", "thumb setDataSource failed: ${it.javaClass.simpleName}: ${it.message}")
                false
            }
            if (ok) {
                retriever = cand
                failedAtMs = 0L
                Log.d("BiliFlowPlayback", "thumb retriever ready costMs=${android.os.SystemClock.uptimeMillis() - started}")
                return cand
            }
            runCatching { cand.release() }
        }
        failedAtMs = android.os.SystemClock.uptimeMillis()
        Log.d("BiliFlowPlayback", "thumb retriever failed costMs=${failedAtMs - started}")
        return null
    }

    /**
     * 预热：提前建好 Retriever（首次 setDataSource 需要探测 / 下载头部，可能耗时 1~2s），
     * 长按进入精准调节时就能直接取帧，不再等首次探测。
     * 长按进入时传 force=true，允许对之前网络抖动失败的节点再试一次。
     */
    fun warmUp(force: Boolean = false) {
        if (released) return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { ensureRetriever(force) }
    }

    /**
     * 取 [timeMs] 处的画面，按 [targetHeightPx] 等比缩放。
     * @param exact true 用精确帧（OPTION_CLOSEST），false 用最近关键帧（OPTION_CLOSEST_SYNC，快）
     */
    suspend fun frameAt(timeMs: Long, targetHeightPx: Int, exact: Boolean): ImageBitmap? {
        if (released) return null
        val safeMs = timeMs.coerceAtLeast(0L)
        val key = "${if (exact) "e" else "k"}_${safeMs}_${targetHeightPx.coerceAtLeast(1)}"
        cache.get(key)?.let { return it }
        Log.d("BiliFlowPlayback", "thumb request ms=$safeMs exact=$exact h=$targetHeightPx")
        return withContext(Dispatchers.IO) {
            val r = ensureRetriever(force = false) ?: return@withContext null
            mutex.withLock {
                cache.get(key)?.let { return@withLock it }
                val t0 = android.os.SystemClock.uptimeMillis()
                val bmp = runCatching {
                    val option = if (exact) {
                        MediaMetadataRetriever.OPTION_CLOSEST
                    } else {
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    }
                    val frame = r.getFrameAtTime(safeMs * 1000L, option) ?: return@runCatching null
                    val h = targetHeightPx.coerceAtLeast(1)
                    val w = (frame.width * h / frame.height.coerceAtLeast(1)).coerceAtLeast(1)
                    val scaled = Bitmap.createScaledBitmap(frame, w, h, true)
                    if (scaled !== frame) frame.recycle()
                    scaled.asImageBitmap()
                }.onFailure {
                    Log.w("BiliFlowPlayback", "thumb frameAt failed ms=$safeMs exact=$exact: ${it.message}")
                }.getOrNull()
                Log.d("BiliFlowPlayback", "thumb frame ms=$safeMs exact=$exact ok=${bmp != null} costMs=${android.os.SystemClock.uptimeMillis() - t0}")
                bmp?.also { cache.put(key, it) }
            }
        }
    }

    fun release() {
        released = true
        runCatching { retriever?.release() }
        retriever = null
        failedAtMs = 0L
        runCatching { sourceExecutor.shutdownNow() }
        cache.evictAll()
    }

    private companion object {
        /** 所有候选取帧失败后的重试冷却，防止拖动调帧时每帧都卡在 2.6s 超时上 */
        const val RetryCooldownMs = 2_500L
    }

    /**
     * 异步释放（v0.30.0）：进度条切视频 / 换页时 onDispose 在组合阶段运行于主线程，
     * MediaMetadataRetriever.release() 为原生销毁调用，直接同步释放会阻塞 UI 帧。
     */
    fun releaseAsync() {
        runCatching {
            CoroutineScope(Dispatchers.IO).launch { release() }
        }
    }
}

package io.github.roc9579.biliflow.ui.components

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.roc9579.biliflow.util.AppLog as Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * 进度条长按精细调节的帧预览加载器：
 * 用 [MediaMetadataRetriever] 按时间点取真实视频帧（不建解码器 / Player，不影响当前播放）。
 * - 缩略图条走 OPTION_CLOSEST_SYNC（关键帧，快），一格一格缓存；
 * - 所有取帧串行在独立解码线程执行（同一 Retriever 不支持并发），结果进 LruCache。
 *
 * 健壮性（v0.35.6）：
 * - setDataSource 按候选 CDN 顺序尝试（每个 2.6s 超时），全部失败进入冷却后可重试；
 * - getFrameAtTime 加超时：网络流偶发卡住时不让解码线程与互斥锁永久卡死（旧实现会阻塞后续所有取帧），
 *   超时后丢弃当前 Retriever 并轮换到下一个候选节点重建，旧 daemon 线程自行结束。
 */
class FrameThumbnailLoader(urls: List<String>) {
    /** 单地址兼容构造（首帧抓取等只关心一个地址的场景） */
    constructor(url: String) : this(listOf(url))

    private val candidates: List<String> = urls.filter { it.isNotBlank() }.distinct()
    private val mutex = Mutex()
    private val cache = LruCache<String, ImageBitmap>(64)
    private var retriever: MediaMetadataRetriever? = null
    /** 当前 Retriever 对应的单线程解码执行器（随 Retriever 一起重建） */
    private var decodeExecutor: ExecutorService? = null
    /** 候选节点轮换偏移：解码超时 / 节点失败后换下一个候选 */
    private var urlRotation = 0
    /**
     * setDataSource 全部候选都失败时记录失败时刻：冷却期内直接返回 null（避免每帧都卡在网络超时上），
     * 冷却期过后允许重试。
     */
    @Volatile
    private var failedAtMs = 0L
    /** 异步释放后不再接受 warmUp / frameAt（避免线程池关闭时的 rejected 警告） */
    @Volatile
    private var released = false
    private val sourceExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BiliFlowThumbSrc").apply { isDaemon = true }
    }

    /**
     * 建立 Retriever（单飞）：按候选 CDN 轮换顺序尝试 setDataSource，单个超时 2.6s。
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
        // 从轮换偏移开始最多尝试两个候选：首选超时 / 拒绝时换备用节点
        val ordered = candidates.indices.map { candidates[(it + urlRotation) % candidates.size] }
        for (url in ordered.take(2)) {
            val cand = MediaMetadataRetriever()
            val ok = runCatching {
                val future = sourceExecutor.submit { cand.setDataSource(url, headers) }
                future.get(2600L, TimeUnit.MILLISECONDS)
                true
            }.getOrElse {
                if (released) return null
                // 部分 DASH / 签名流不支持 MediaMetadataRetriever，属于预览功能的预期降级，只打 debug
                Log.d("BiliFlowPlayback", "thumb setDataSource failed: ${it.javaClass.simpleName}: ${it.message}")
                false
            }
            if (ok) {
                retriever = cand
                decodeExecutor = Executors.newSingleThreadExecutor { r ->
                    Thread(r, "BiliFlowThumbDec").apply { isDaemon = true }
                }
                failedAtMs = 0L
                Log.d("BiliFlowPlayback", "thumb retriever ready costMs=${android.os.SystemClock.uptimeMillis() - started}")
                return cand
            }
            runCatching { cand.release() }
        }
        failedAtMs = android.os.SystemClock.uptimeMillis()
        urlRotation = (urlRotation + 1) % candidates.size
        Log.d("BiliFlowPlayback", "thumb retriever failed costMs=${failedAtMs - started}")
        return null
    }

    /** 丢弃当前 Retriever 与解码执行器（超时 / 节点异常时），可选轮换到下一个候选节点。 */
    @Synchronized
    private fun invalidateRetriever(rotate: Boolean) {
        // 不在挂死的 Retriever 上同步 release（避免与仍在 native 取帧的旧线程竞争）；直接丢引用由旧线程结束后回收
        retriever = null
        decodeExecutor = null
        failedAtMs = 0L
        if (rotate && candidates.isNotEmpty()) {
            urlRotation = (urlRotation + 1) % candidates.size
        }
    }

    /**
     * 预热：提前建好 Retriever（首次 setDataSource 需要探测 / 下载头部，可能耗时 1~2s），
     * 长按进入精准调节时就能直接取帧，不再等首次探测。
     * 长按进入时传 force=true，允许对之前网络抖动失败的节点再试一次。
     */
    fun warmUp(force: Boolean = false) {
        if (released) return
        CoroutineScope(Dispatchers.IO).launch { ensureRetriever(force) }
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
            mutex.withLock {
                if (released) return@withLock null
                cache.get(key)?.let { return@withLock it }
                val r: MediaMetadataRetriever
                val exec: ExecutorService
                synchronized(this@FrameThumbnailLoader) {
                    r = ensureRetriever(force = false) ?: return@withLock null
                    exec = decodeExecutor ?: return@withLock null
                }
                val t0 = android.os.SystemClock.uptimeMillis()
                val future: Future<ImageBitmap?> = exec.submit<ImageBitmap?> {
                    runCatching {
                        val option = if (exact) {
                            MediaMetadataRetriever.OPTION_CLOSEST
                        } else {
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                        }
                        val frame = r.getFrameAtTime(safeMs * 1000L, option) ?: return@submit null
                        val h = targetHeightPx.coerceAtLeast(1)
                        val w = (frame.width * h / frame.height.coerceAtLeast(1)).coerceAtLeast(1)
                        val scaled = Bitmap.createScaledBitmap(frame, w, h, true)
                        if (scaled !== frame) frame.recycle()
                        scaled.asImageBitmap()
                    }.onFailure {
                        Log.w("BiliFlowPlayback", "thumb frameAt failed ms=$safeMs exact=$exact: ${it.message}")
                    }.getOrNull()
                }
                val bmp = try {
                    future.get(FrameDecodeTimeoutMs, TimeUnit.MILLISECONDS)
                } catch (te: TimeoutException) {
                    // 取帧卡住（常见于该 CDN 节点数据读取停滞）：不自锁，丢弃该 Retriever 换下一候选重建
                    future.cancel(true)
                    Log.w(
                        "BiliFlowPlayback",
                        "thumb frameAt timeout ms=$safeMs after ${FrameDecodeTimeoutMs}ms -> rotate candidate"
                    )
                    invalidateRetriever(rotate = true)
                    return@withLock null
                } catch (ee: ExecutionException) {
                    Log.w("BiliFlowPlayback", "thumb frameAt error ms=$safeMs: ${ee.cause?.javaClass?.simpleName}: ${ee.cause?.message}")
                    null
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    null
                }
                Log.d(
                    "BiliFlowPlayback",
                    "thumb frame ms=$safeMs exact=$exact ok=${bmp != null} costMs=${android.os.SystemClock.uptimeMillis() - t0}"
                )
                bmp?.also { cache.put(key, it) }
            }
        }
    }

    @Synchronized
    fun release() {
        released = true
        runCatching { retriever?.release() }
        retriever = null
        decodeExecutor = null
        failedAtMs = 0L
        runCatching { sourceExecutor.shutdownNow() }
        cache.evictAll()
    }

    private companion object {
        /** 所有候选取帧失败后的重试冷却，防止拖动调帧时每帧都卡在 2.6s 超时上 */
        const val RetryCooldownMs = 2_500L
        /** 单帧解码超时：健康节点 50~150ms；网络卡死时 2.6s 内放弃并轮换候选 */
        const val FrameDecodeTimeoutMs = 2_600L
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

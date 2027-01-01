package io.github.roc9579.biliflow.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import io.github.roc9579.biliflow.util.AppLog as Log
import java.io.IOException

/**
 * 多候选 CDN 地址容错数据源（v0.35.0）。
 *
 * 背景：B 站 playurl 每条流同时下发 `baseUrl` 与若干 `backupUrl`。真机（OnePlus 8 / Android 13）
 * 抓到大量「播放失败：Source error」，根因是首选地址落在不可达或拒绝服务的 mcdn 节点：
 * - `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED`：`ConnectException ... mcdn.bilivideo.cn:8082 ECONNREFUSED`
 * - `ERROR_CODE_IO_BAD_HTTP_STATUS`：`InvalidResponseCodeException: Response code: 403`
 * 旧实现只取 `baseUrl`，一个节点坏掉整条视频就报错。
 *
 * 本数据源在播放器内部透明切换候选：`open()` 失败（连接被拒 / 超时 / HTTP 4xx/5xx）时按顺序换
 * 下一个地址重试；`read()` 中途断流时从已读位置继续换下一个地址。全部候选都失败才把异常抛给
 * ExoPlayer（此时才由上层错误自愈重新解析 playUrl）。上层播放器 / 缓存键 / 进度完全无感知。
 *
 * 缓存层（CacheDataSource）包裹在本数据源之外，它拿到的 DataSpec.uri 始终是首选地址，
 * 因此缓存 key 稳定；本类只改写真正发往 CDN 的请求 URI。
 */
@UnstableApi
class FailoverDataSource(
    /** 候选地址（已按可靠性排序，首选在前） */
    private val uris: List<Uri>,
    private val upstreamFactory: DataSource.Factory
) : BaseDataSource(/* isNetwork = */ true) {

    private var upstream: DataSource? = null
    private var baseSpec: DataSpec? = null
    private var candidates: List<Uri> = emptyList()
    private var index = -1
    private var currentUri: Uri? = null
    /** 自本次 open 以来累计读取的字节数（跨候选切换累计，用于断流续读的 DataSpec 偏移） */
    private var bytesFromStart = 0L
    private var transferActive = false

    override fun getUri(): Uri? = currentUri

    override fun open(dataSpec: DataSpec): Long {
        baseSpec = dataSpec
        candidates = buildCandidates(dataSpec.uri)
        bytesFromStart = 0L
        index = -1
        transferInitializing(dataSpec)
        var failure: IOException? = null
        for (i in candidates.indices) {
            var candidate: DataSource? = null
            try {
                candidate = upstreamFactory.createDataSource()
                val length = candidate.open(dataSpec.withUri(candidates[i]))
                upstream = candidate
                index = i
                currentUri = candidates[i]
                if (i > 0) {
                    Log.i(TAG, "failover open ok #${i + 1}/${candidates.size} host=${candidates[i].host}")
                }
                bytesFromStart = 0L
                transferActive = true
                transferStarted(dataSpec)
                return length
            } catch (e: IOException) {
                candidate?.let { runCatching { it.close() } }
                // 播放器主动 stop / 切页取消请求造成的 InterruptedIOException 不算节点失败，直接向上抛
                if (isCancellation(e)) throw e
                failure = e
                Log.w(TAG, "failover open #${i + 1}/${candidates.size} host=${candidates[i].host} " +
                    "failed: ${e.javaClass.simpleName}: ${e.message?.take(90)}")
            }
        }
        Log.w(TAG, "failover exhausted candidates=${candidates.size} urls=${uris.size}")
        throw failure ?: IOException("No available stream url")
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        while (true) {
            val ds = upstream ?: return C.RESULT_END_OF_INPUT
            try {
                val read = ds.read(buffer, offset, length)
                if (read > 0) {
                    bytesTransferred(read)
                    bytesFromStart += read
                }
                return read
            } catch (e: IOException) {
                // 读取中途断流 / 突发 403：从当前位置换下一个候选地址续读，全部失败才上报；
                // 播放器主动取消（stop / seek）导致的 InterruptedIOException 不做故障切换
                closeUpstream()
                if (isCancellation(e) || !switchToNext()) throw e
            }
        }
    }

    override fun close() {
        closeUpstream()
        if (transferActive) {
            transferActive = false
            transferEnded()
        }
        currentUri = null
        baseSpec = null
        candidates = emptyList()
        index = -1
        bytesFromStart = 0L
    }

    /** 是否为播放器主动取消 / 停止造成的读中断（区别于连接超时 SocketTimeoutException）。 */
    private fun isCancellation(error: Throwable): Boolean {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is java.io.InterruptedIOException && cause !is java.net.SocketTimeoutException) return true
            if (cause is java.io.IOException) {
                val msg = cause.message?.lowercase().orEmpty()
                if (msg.contains("canceled") || msg.contains("cancelled") || msg.contains("interrupted")) return true
            }
            cause = cause.cause
        }
        return false
    }

    private fun closeUpstream() {
        val ds = upstream ?: return
        upstream = null
        runCatching { ds.close() }
    }

    /** 从当前候选之后的地址里挑下一个可用节点，并从已读位置继续打开。 */
    private fun switchToNext(): Boolean {
        val spec = baseSpec ?: return false
        val readSoFar = bytesFromStart
        for (i in index + 1 until candidates.size) {
            val remaining: Long = if (spec.length != LENGTH_UNSET) {
                (spec.length - readSoFar).coerceAtLeast(0L)
            } else {
                LENGTH_UNSET
            }
            if (spec.length != LENGTH_UNSET && remaining == 0L) return false
            val nextSpec = spec.buildUpon()
                .setUri(candidates[i])
                .setPosition(spec.position + readSoFar)
                .setLength(remaining)
                .build()
            var candidate: DataSource? = null
            try {
                candidate = upstreamFactory.createDataSource()
                candidate.open(nextSpec)
                upstream = candidate
                index = i
                currentUri = candidates[i]
                Log.i(TAG, "failover switch ok #${i + 1}/${candidates.size} host=${candidates[i].host} " +
                    "pos=${spec.position + readSoFar}")
                return true
            } catch (e: IOException) {
                // 该候选也不可用，关闭后继续尝试下一个
                candidate?.let { runCatching { it.close() } }
                Log.w(TAG, "failover switch #${i + 1}/${candidates.size} host=${candidates[i].host} " +
                    "failed: ${e.javaClass.simpleName}: ${e.message?.take(90)}")
            }
        }
        return false
    }

    private companion object {
        /** DataSpec.length 为 Long，而 media3 的 C.LENGTH_UNSET 为 Int(-1) */
        const val LENGTH_UNSET: Long = -1L
        const val TAG = "BiliFlowPlayback"
    }

    private fun buildCandidates(primary: Uri): List<Uri> {
        val ordered = LinkedHashSet<Uri>()
        ordered += primary
        uris.forEach { ordered += it }
        return ordered.toList()
    }
}

/** 为每次打开生成一个 [FailoverDataSource] 的工厂（CacheDataSource 会按需多次创建）。 */
@UnstableApi
class FailoverDataSourceFactory(
    private val uris: List<Uri>,
    private val upstreamFactory: DataSource.Factory
) : DataSource.Factory {
    override fun createDataSource(): DataSource = FailoverDataSource(uris, upstreamFactory)
}

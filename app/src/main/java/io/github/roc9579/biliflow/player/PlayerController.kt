package io.github.roc9579.biliflow.player

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import io.github.roc9579.biliflow.util.AppLog as Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import io.github.roc9579.biliflow.data.SettingsStore
import io.github.roc9579.biliflow.data.model.PlayStreams
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 预加载请求：把某条视频的开头数据写入共享磁盘缓存。 */
data class PreloadRequest(
    val streams: PlayStreams,
    val cacheKey: String,
    val title: String = "",
    val author: String = ""
)

data class PlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val bufferedMs: Long = 0L
)

/**
 * 槽位角色化 LoadControl（v0.30.0 帧/带宽预算）：
 * - 主槽位：min 4s / max [PlaybackTuning.mainMaxBufferMs]（12–25s，替代默认 50s）/ 起播 1.5–2s / 重缓冲 3s；
 * - 辅助槽位（预览 / 保留 / 来源待命）：前方缓冲只保留 [PlaybackTuning.auxMaxBufferMs]（2s），
 *   起播阈值 1s；**`playWhenReady=false` 时一律停载**——首帧渲染后 pause() 即拉闸，
 *   不再像默认 50s 上限那样在后台继续把整条视频拉进缓存（5 路并发抢带宽 / 刷掉磁盘缓存）。
 * 角色互换只改 [mainRole]（volatile 标记），不重建 LoadControl / ExoPlayer。
 * 恢复操作：若停载导致起播变慢，只需调大对应档位的 max 缓冲值，不改任何调用方。
 */
private class SlotLoadControl(tuning: PlaybackTuning) : LoadControl {
    private val auxMaxUs = tuning.auxMaxBufferMs.coerceAtLeast(1_000) * 1_000L
    private val auxStartUs = 1_000L * 1_000L
    private val delegate: DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            4_000,
            tuning.mainMaxBufferMs.coerceAtLeast(8_000),
            tuning.mainBufferForPlaybackMs.coerceAtLeast(500),
            3_000
        )
        .build()

    @Volatile
    var mainRole: Boolean = false

    override fun onPrepared(playerId: PlayerId) = delegate.onPrepared(playerId)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<ExoTrackSelection>
    ) = delegate.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onStopped(playerId: PlayerId) = delegate.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) = delegate.onReleased(playerId)

    override fun getAllocator(playerId: PlayerId): Allocator = delegate.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId): Long = delegate.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId): Boolean =
        delegate.retainBackBufferFromKeyframe(playerId)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        if (!parameters.playWhenReady) {
            // 辅助槽位（待命 / 预览首帧就绪后暂停）立即停载，把带宽让给主槽位
            if (!mainRole) return false
            // v0.35.2：主槽位暂停态仍允许少量加载（≤ 2s）。暂停态点击进度条 / 精细调帧 seek
            // 到未缓冲位置时需要读回关键帧解码出目标帧；若完全停载，播放器会一直停在
            // BUFFERING、画面永远不刷新（真机日志：seek 后 state 一直为 2）。
            if (parameters.rebuffering) return true
            return parameters.bufferedDurationUs < auxMaxUs && delegate.shouldContinueLoading(parameters)
        }
        if (!mainRole) {
            return parameters.bufferedDurationUs < auxMaxUs && delegate.shouldContinueLoading(parameters)
        }
        return delegate.shouldContinueLoading(parameters)
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (!mainRole) {
            val speed = parameters.playbackSpeed.coerceAtLeast(0.1f)
            return parameters.bufferedDurationUs >= (auxStartUs / speed).toLong()
        }
        return delegate.shouldStartPlayback(parameters)
    }

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long
    ): Boolean = delegate.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)
}

/**
 * App 级全局 Player 容器：通过 StateFlow 对外暴露显式播放状态与进度。
 *
 * M2 增加 DASH 音视频合并与 CDN 请求头（Referer / UA / Cookie），
 * 让真实 playurl 产出的分离流能在同一个播放器里正常播放。
 *
 * M15 增加共享磁盘媒体缓存（SimpleCache）与独立的不出声预加载播放器。
 *
 * v0.20.0 低端机降载（只动预载与可观测性，不动主 Player 与 playUrl 归属）：
 * - 预载 Player 不再在构造时一次性创建 3 个，而是按 [PlaybackTuning.preloadSlots] 懒创建，
 *   低端机最多 1 路；超过上限 / 关闭预载 / 取消预载时立即 release 多余实例。
 * - 滑动 / fling 期间暂停预载（低端直接释放预载 Player），停稳后等主 Player 进入 READY 且
 *   前方缓冲达标（[PlaybackTuning.preloadMinBufferedAheadMs]）才重新启动预载。
 * - 恢复操作：预载路失败、被系统回收或主 Player 接管同一缓存 key 时只 stop / release 预载槽位，
 *   绝不动主 Player；后续空闲时按需重建预载路即可。
 *
 * v0.23.0 可观测与水位控制：
 * - 主播放器前方缓冲 ≥ [PlaybackTuning.preloadMinBufferedAheadMs] 才启动预载，
 *   运行中一旦 < [PlaybackTuning.preloadStopAheadMs] 立即停预载（preload PAUSE event=lowBuffer），
 *   水位恢复且空闲后自动重启；日志带 preloadStarts / preloadCancels / lowBufferStops 计数。
 * - activePlayerCount() 恒 ≤ [PlaybackTuning.maxActivePlayers]（主槽位 + 分级预载路）。
 *
 * v0.27.0 三槽位「角色互换」（抖音级切源 / 切页，不再有唯一主 Player 锁死）：
 * - 持有三个固定物理槽位 [slotPlayers]（各绑定一个常驻 PlayerView，运行期绝不新建 / 重建）：
 *   「主播放」出画面 / 出声 / 绑定媒体会话与手势；「预览」静音预解码下一张卡片（首帧后暂停）；
 *   「保留」是上一张主卡片（静音暂停、保留已解码画面与进度）。[player] / [previewPlayer] 等
 *   都是按角色索引计算的只读属性，每次使用都读到当前角色。
 * - 待播视频已由预览槽位或保留槽位承载时（切源首条 / 回访卡片 / 向前翻到下一张 / 翻回上一张 / 切回刚离开的来源），
 *   [promotePreviewToMain] / [promoteReserveToMain]（统一入口 [promoteAnyToMain]）直接做角色互换：
 *   同一路 ExoPlayer 连同已渲染首帧的 TextureView 直接成为主画面，不 setMediaSource、不 prepare、
 *   不重建视图、不重绑 Surface —— 切页 / 来回切源零重载、进度与音轨连续。
 * - 预览槽位升级时，旧主槽位静音暂停转为保留槽位，原保留槽位清空转为预览槽位；保留槽位升级时
 *   与主槽位对调（预览槽位不动）—— 推荐 ↔ 热门、上一条 ↔ 下一条都可往复互换。
 * - 恢复操作：目标槽位不存在 / 出错 / 处于 IDLE 时互换返回 false，界面回退到「主槽位 setMediaSource
 *   重新加载」路径，绝不重建任何 ExoPlayer 实例；低端机（tuning.previewSlots = 0）只使用主槽位。
 *
 * v0.28.0 来源常驻待命槽位（抖音式无感切源）：
 * - 中高端在 3 个互换槽位之外再持有 2 个固定「来源待命」槽位（[SLOT_COUNT] = 5），
 *   启动时分别解码推荐 / 关注 / 热门中另外两张来源卡片的当前视频到首帧并静音暂停；
 *   切换来源时 [promoteStandbyToMain] 直接把目标来源的待命槽位升为主播放，旧主槽位带着
 *   已解码画面与精确进度原样变成该来源的新待命槽位 —— 切源前视频就已渲染完成，无占位 / 无重载。
 * - 低端机 standbySlots = 0，不启用这两个槽位，沿用 v0.27 的预览 / 保留互换路径。
 */
class PlayerController(
    context: Context,
    private val settings: SettingsStore? = null,
    /**
     * 播放器 CDN 数据源用的 OkHttp Call.Factory（M-2）：与 API 客户端共享连接池，
     * playUrl 解析后的 CDN 预连接（DNS+TCP+TLS）可直接被播放器首次请求复用，省去建连开销。
     */
    private val callFactory: okhttp3.Call.Factory
) {
    private val appContext = context.applicationContext

    /**
     * 设备分级策略（构造时按内存等级计算一次；用 SettingsStore.preloadTierOverride 强制档位后需重启应用生效）。
     * 仅影响预载路数、抓帧分辨率、封面占位尺寸与模糊开关，不改变播放 / 手势 / 布局语义。
     */
    val tuning: PlaybackTuning = DeviceTuning.detect(appContext, settings?.preloadTierOverride ?: 0)

    /**
     * 主播放器与预加载播放器共用的磁盘媒体缓存（LRU 256MB）。
     * 按稳定 cacheKey 存（由调用方传入「bvid_cid_qn」），不随官方带时效签名的 URL 变化。
     */
    private val mediaCache: SimpleCache by lazy {
        SimpleCache(
            File(appContext.cacheDir, "media_cache"),
            LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES),
            StandaloneDatabaseProvider(appContext)
        )
    }

    /** 本次会话解析出的播放地址 → 稳定缓存 key（同一视频重新解析 URL 不同，但缓存 key 不变） */
    private val urlCacheKeys = ConcurrentHashMap<String, String>()

    /**
     * 登记 URL → 缓存 key 映射：签名 URL 每次重新解析都不同，长刷 / 反复切源会无限累积。
     * 超限整体清空即可——映射只影响磁盘缓存命中，清空后下次解析会重新登记，不影响播放正确性。
     */
    private fun registerCacheKeyUrl(url: String, key: String) {
        if (urlCacheKeys.size >= 512) urlCacheKeys.clear()
        urlCacheKeys[url] = key
    }

    /**
     * 预加载专用播放器池：固定长度 2 的数组，按设备分级只懒创建前 [PlaybackTuning.preloadSlots] 个槽位。
     * 低端机滑动时直接释放为 null，空闲后再懒创建；播放槽位始终只有下面 [slotPlayers] 这两个。
     */
    private val preloadPlayers = arrayOfNulls<ExoPlayer>(MAX_PRELOAD_SLOTS)
    private val preloadKeys = arrayOfNulls<String>(MAX_PRELOAD_SLOTS)

    /** 最近一次页面给出的预载请求：滑动 / 缓冲未达标时先挂起，满足门控后再真正启动。 */
    private var pendingPreloads: List<PreloadRequest> = emptyList()
    private var feedScrolling = false
    private var preloadStartJob: Job? = null
    /** 启动失败的预载 key：本轮请求内不反复重试，等页面切换产生新请求或下次进入空闲再试。 */
    private val failedPreloadKeys = mutableSetOf<String>()
    /** 门控等待日志去重：ticker 每 200ms 检查一次，只在原因变化且间隔足够时打印，避免刷屏。 */
    private var lastGateLog = ""
    private var lastGateLogAtMs = 0L

    /** 可观测计数：预载启动 / 取消（滑动取消、低水位停止、显式取消） / 低水位停止次数。 */
    var preloadStartCount: Int = 0
        private set
    var preloadCancelCount: Int = 0
        private set
    var lowBufferStopCount: Int = 0
        private set

    /** 切页 → 首帧的计时起点与当前加载标签（只用于日志观测，不影响播放逻辑）。 */
    private var loadStartedAtMs = 0L
    private var loadLabel = ""
    /**
     * 主槽位最近一次不可恢复错误（v0.33.1）：ExoPlayer 出错后立刻转 STATE_IDLE 并回调
     * onPlaybackStateChanged，旧实现 syncState() 会把 onPlayerError 刚写入的 Error 状态
     * 覆盖成 Idle —— 界面既看不到「播放失败」提示，也没有任何恢复路径（画面停在旧帧）。
     * 错误保持到下一次 beginLoad / 角色升级 / invalidateFirstFrame 才清除。
     */
    private var stickyMainError: androidx.media3.common.PlaybackException? = null
    /** 主播放器当前加载的视频流地址（供进度条长按帧预览后台取帧；本地示例为空） */
    var currentVideoUrl: String = ""
        private set
    /** 主播放器当前流的全部候选 CDN 地址（帧预览解码器按顺序尝试建立连接，v0.35.2） */
    var currentVideoUrls: List<String> = emptyList()
        private set
    /** 精细调帧单飞 seek 状态：在途期间暂存最新目标，播放器回到 READY 后再投下一发（v0.35.2） */
    private var scrubSeekInFlight = false
    private var scrubSeekPendingMs: Long? = null
    /** 主 Player 当前承载的稳定缓存 key：预载门控会跳过它，避免把正在播的视频再预载一遍。 */
    private var currentMainKey = ""
    /** 最近一次主播放 / 切档设置的倍速：角色互换后给新的主播放器恢复同一倍速 */
    private var currentSpeed = 1f

    /**
     * 静音状态（v0.34.0 默认静音；v0.35.0 加入设置「默认静音」）：启动时按
     * [SettingsStore.defaultMuted] 初始化（默认开启）；静音态下右侧显示磨砂玻璃静音按钮，
     * 点击按钮或在静音态按音量加减键解除静音（会话内状态，不覆盖设置）。
     */
    private val _muted = MutableStateFlow(settings?.defaultMuted ?: true)
    val muted: StateFlow<Boolean> = _muted.asStateFlow()

    /** 切换静音：只让当前主槽位在非静音时出声，其余槽位（预览 / 保留 / 待命 / 预载）恒静音。 */
    fun setMuted(muted: Boolean) {
        if (_muted.value == muted) return
        _muted.value = muted
        runCatching {
            for (i in 0 until SLOT_COUNT) {
                slotPlayers[i].volume = if (i == mainSlotIndex && !muted) 1f else 0f
            }
        }
        Log.d(TAG, "mute=$muted")
    }

    /** 静音态下按音量键：解除静音并返回是否发生了切换。 */
    fun unmuteIfMuted(): Boolean {
        if (!_muted.value) return false
        setMuted(false)
        return true
    }

    /**
     * 固定物理播放器槽位（中高端 5 个，低端只使用前 3 个）：承担「主播放 / 预览（下一张卡片）/
     * 保留（上一张主卡片）/ 两个来源待命（其它来源卡片当前视频）」，角色通过 [promoteAnyToMain] /
     * [promoteStandbyToMain] 互换。实例只在构造时创建一次，运行期绝不新建 / 重建 ExoPlayer；
     * `repeatMode=OFF` 时自动连播由 FeedScreen 在 Ended 时切到下一页，关闭时停在结束帧，不做单曲循环。
     */
    /** 每个槽位的角色化 LoadControl（主 / 辅助缓冲上限不同），角色互换只切换 mainRole 标记 */
    private val slotLoadControls: Array<SlotLoadControl> = Array(SLOT_COUNT) { SlotLoadControl(tuning) }

    /**
     * 固定物理播放器槽位（v0.30.1 / P0-5）：在后台线程一次性构造 5 个 ExoPlayer，
     * 但**不**调用 `Builder.setLooper`——applicationLooper 仍是主线程，所有 player API
     * 的线程亲缘性与 MediaSession 绑定完全不变；只把构造期（解码器列表 / 线程 / 缓存初始化）
     * 从 Koin 单例解析的主线程路径移走。首次访问若后台尚未完成会短暂等待，
     * 而 Application.onCreate 已提前后台预热，正常进入 Feed 时早已就绪。
     */
    private val slotPlayersInit = CompletableDeferred<Array<ExoPlayer>>()
    @Volatile
    private var slotSetupDone = false

    /** 主线程设置 repeatMode / volume / 监听器（幂等；ExoPlayer 的 applicationLooper 仍是主线程） */
    private fun applySlotSetup(players: Array<ExoPlayer>) {
        if (slotSetupDone) return
        slotSetupDone = true
        for (index in 0 until SLOT_COUNT) {
            players[index].apply {
                repeatMode = Player.REPEAT_MODE_OFF
                // P2-4 帧率匹配：120Hz 屏播 30fps 源时避免无缝切换失败带来的重复帧抖动
                setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
                // 主槽位按静音状态出声（默认静音），其余为静音待命；角色互换时同步切换 volume
                volume = if (index == 0 && !_muted.value) 1f else 0f
            }
            players[index].addListener(slotListeners[index])
        }
    }

    private val slotPlayers: Array<ExoPlayer>
        get() {
            val players = if (slotPlayersInit.isCompleted) slotPlayersInit.getCompleted()
            else runBlocking { slotPlayersInit.await() }
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
                applySlotSetup(players)
            } else {
                android.os.Handler(android.os.Looper.getMainLooper()).post { applySlotSetup(players) }
            }
            return players
        }

    /** 角色互换后刷新各槽位 LoadControl 角色标记：只有当前主槽位享受主缓冲上限 */
    private fun refreshSlotLoadRoles() {
        for (i in 0 until SLOT_COUNT) slotLoadControls[i].mainRole = i == mainSlotIndex
    }

    /** 角色 → 物理槽位索引：主播放 / 预览（下一张卡片）/ 保留（上一张主卡片） */
    private var mainSlotIndex = 0
    private var previewSlotIndex = 1
    private var reserveSlotIndex = 2
    private val _mainSlot = MutableStateFlow(0)
    /** 主播放槽位索引（0/1/2）：任何角色互换都会改变它；界面据此决定哪个槽位图层是主播放层 */
    val mainSlot: StateFlow<Int> = _mainSlot.asStateFlow()
    /** 不经过 State 的最新角色槽位（非 Composable 代码 / 图层计算直接读取） */
    val currentMainSlot: Int get() = mainSlotIndex
    val currentPreviewSlot: Int get() = previewSlotIndex
    val currentReserveSlot: Int get() = reserveSlotIndex

    /** 当前两个「来源待命」物理槽位：主 / 预览 / 保留之外的常驻槽位（中高端 2 个，低端 0 个） */
    fun standbySlots(): List<Int> = (0 until SLOT_COUNT).filter {
        it != mainSlotIndex && it != previewSlotIndex && it != reserveSlotIndex
    }

    /** 物理槽位总数（中高端 5，低端只使用前 3 个）：界面常驻图层据此渲染 */
    val slotCount: Int get() = SLOT_COUNT

    /** 指定物理槽位的播放器实例：界面常驻图层固定绑定各自槽位，角色互换只改图层身份与变换 */
    fun playerForSlot(slot: Int): ExoPlayer = slotPlayers[slot.coerceIn(0, SLOT_COUNT - 1)]

    /** 指定槽位承载的视频 id / 宽高比 / 已解码首帧标记（供界面把其它来源卡片作为真实视频图层呈现） */
    fun videoIdInSlot(slot: Int): String? = slotVideoIds.getOrNull(slot)
    fun slotAspect(slot: Int): Float =
        slotVideoSizes.getOrNull(slot)?.let { aspectOf(it) }.takeIf { it != null && it > 0f }
            ?: slotStreams.getOrNull(slot)?.aspectRatio ?: 0f
    fun slotPositionMs(slot: Int): Long =
        runCatching { slotPlayers[slot.coerceIn(0, SLOT_COUNT - 1)].currentPosition }.getOrDefault(0L)

    private val _slotFrames = MutableStateFlow(BooleanArray(SLOT_COUNT))
    val slotFrames = _slotFrames.asStateFlow()

    fun slotFrameReady(slot: Int): Boolean = slotFirstFrame.getOrElse(slot) { false }

    private fun publishSlotFrames() {
        _slotFrames.value = slotFirstFrame.copyOf()
    }

    /** 槽位元数据：每个物理槽位当前承载的视频 id / 缓存键 / 流地址 / 流信息 / 首帧 / 尺寸 */
    private val slotVideoIds = arrayOfNulls<String>(SLOT_COUNT)
    private val slotKeys = Array(SLOT_COUNT) { "" }
    private val slotUrls = Array(SLOT_COUNT) { "" }
    private val slotStreams = arrayOfNulls<PlayStreams>(SLOT_COUNT)
    private val slotFirstFrame = BooleanArray(SLOT_COUNT)
    private val slotPauseOnFirstFrame = BooleanArray(SLOT_COUNT) { true }
    private val slotVideoSizes: Array<VideoSize> = Array(SLOT_COUNT) { VideoSize.UNKNOWN }
    /** 各槽位 prepare 起点（仅用于预览首帧分段耗时日志） */
    private val slotLoadStartedAt = LongArray(SLOT_COUNT)

    /** 主播放器：当前承担正式播放的物理实例（角色互换后指向另一路，必须每次经本属性读取） */
    val player: ExoPlayer get() = slotPlayers[mainSlotIndex]

    /** 预览播放器：当前承担相邻卡片预播的物理实例（静音） */
    val previewPlayer: ExoPlayer get() = slotPlayers[previewSlotIndex]

    /** 当前预览槽位 / 保留槽位索引 */
    private val previewSlot: Int get() = previewSlotIndex
    private val reserveSlot: Int get() = reserveSlotIndex

    /** 主播放器当前承载的视频 id（未加载 / 本地示例为 null） */
    val mainVideoId: String? get() = slotVideoIds[mainSlotIndex]

    /** 主播放器当前承载的流信息（角色互换后界面据此更新清晰度等） */
    val mainStreams: PlayStreams? get() = slotStreams[mainSlotIndex]

    /** 当前视频播完后是否自动切到下一条，由设置页控制。 */
    var autoPlayNext: Boolean = true

    private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _progress = MutableStateFlow(PlaybackProgress())
    val progress: StateFlow<PlaybackProgress> = _progress.asStateFlow()

    /** 当前视频的解码尺寸，用于按真实宽高比排布画面（横屏占满宽度 / 竖屏尽量大且不拉伸）。 */
    private val _videoSize = MutableStateFlow(VideoSize.UNKNOWN)
    val videoSize: StateFlow<VideoSize> = _videoSize.asStateFlow()

    /**
     * 本次加载的视频宽高比（宽 / 高）；0f 表示新加载尚未回调 onVideoSizeChanged。
     * 与 [videoSize] 分离：videoSize 在切页时保留上一值作为布局兜底，不会回退 UNKNOWN 造成整页重排；
     * 界面只把 >0 的 [loadAspect] 当作「这是新视频的真实比例」来校准布局。
     */
    private val _loadAspect = MutableStateFlow(0f)
    val loadAspect: StateFlow<Float> = _loadAspect.asStateFlow()

    /** 预览槽位当前承载的视频 id（null 表示未加载）；界面据此判断预览画面属于哪一页 */
    val previewVideoId: String? get() = slotVideoIds[previewSlot]

    /** 预览槽位当前承载的稳定缓存键（界面用来避免对同一条视频重复发起预览加载） */
    val previewKey: String get() = slotKeys[previewSlot]

    /** 保留槽位（上一张主卡片）当前承载的视频 id / 缓存键：翻回 / 切回时可直接角色互换 */
    val reserveVideoId: String? get() = slotVideoIds[reserveSlot]
    val reserveKey: String get() = slotKeys[reserveSlot]

    private val _previewFirstFrame = MutableStateFlow(false)
    val previewFirstFrameRendered: StateFlow<Boolean> = _previewFirstFrame.asStateFlow()

    /** 预览槽位出错计数（v0.33.1）：每次预览槽位 onPlayerError +1，界面据此清缓存重新解析并重载 */
    private val _previewErrorTick = MutableStateFlow(0)
    val previewErrorTick: StateFlow<Int> = _previewErrorTick.asStateFlow()

    /** 预览槽位当前播放器是否处于错误态（URL 过期 / CDN 4xx 后不再能互换升级） */
    fun previewHasError(): Boolean = slotPlayers[previewSlotIndex].playerError != null

    /**
     * 本次加载是否已有可展示的画面。切条时先置 false，界面据此用封面占位盖在播放层之上；
     * 只有 [Player.Listener.onRenderedFirstFrame] 真正把首帧渲染到当前 Surface 后才置 true 撤下占位。
     * 不依赖 READY / PLAYING：预加载命中时可能先 READY 但新 TextureView 还没出画面。
     */
    private val _firstFrameRendered = MutableStateFlow(false)
    val firstFrameRendered: StateFlow<Boolean> = _firstFrameRendered.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickerJob: Job? = null

    /**
     * 每个槽位独立监听：只有「当前主槽位」的事件才驱动对外的播放状态 / 进度 / 首帧 / 尺寸，
     * 预览槽位只关心自己的首帧（用于暂停 / 界面显隐）与错误日志。
     */
    private inner class SlotListener(private val slot: Int) : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (slot != mainSlotIndex) {
                // 预览槽位分段耗时：prepare → READY 用来区分网络 / 解复用 与 解码渲染
                if (slot == previewSlotIndex && playbackState == Player.STATE_READY &&
                    slotLoadStartedAt[slot] > 0L
                ) {
                    Log.d(
                        TAG,
                        "preview READY key=${slotKeys[slot]} costMs=${SystemClock.uptimeMillis() - slotLoadStartedAt[slot]} " +
                            "pos=${slotPlayers[slot].currentPosition}"
                    )
                }
                return
            }
            syncState()
            syncProgress()
            if (playbackState == Player.STATE_READY) {
                // 精细调帧单飞 seek 完成：若拖动期间又产生了新目标，立刻续投下一发
                if (scrubSeekInFlight) {
                    scrubSeekInFlight = false
                    val pending = scrubSeekPendingMs
                    scrubSeekPendingMs = null
                    if (pending != null) seekForFineScrub(pending)
                }
                // 主播放器缓冲就绪后立刻尝试启动挂起的预载（仍需满足前方缓冲阈值）
                maybeStartPendingPreload()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (slot != mainSlotIndex) return
            syncState()
            syncProgress()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            slotVideoSizes[slot] = videoSize
            if (slot != mainSlotIndex) return
            _videoSize.value = videoSize
            _loadAspect.value = aspectOf(videoSize)
        }

        // 只有真正把首帧渲染到当前 Surface 之后才撤下占位，并记录「切页 → 首帧」耗时用于真机对比
        override fun onRenderedFirstFrame() {
            val first = !slotFirstFrame[slot]
            slotFirstFrame[slot] = true
            publishSlotFrames()
            if (slot == mainSlotIndex) {
                _firstFrameRendered.value = true
                if (first) {
                    val costMs = if (loadStartedAtMs > 0L) {
                        SystemClock.uptimeMillis() - loadStartedAtMs
                    } else {
                        -1L
                    }
                    Log.d(
                        TAG,
                        "firstFrame key=$loadLabel costMs=$costMs tier=${tuning.tier.label} " +
                            "players=${activePlayerCount()} preloadRunning=${preloadRunningCount()} " +
                            "preloadStarts=$preloadStartCount preloadCancels=$preloadCancelCount"
                    )
                    loadStartedAtMs = 0L
                }
            } else if (slot == previewSlotIndex) {
                _previewFirstFrame.value = true
                Log.d(TAG, "preview firstFrame key=${slotKeys[slot]} pos=${slotPlayers[slot].currentPosition}")
                // 屏外预览只预解码首帧：首帧渲染后暂停停在第 0 帧，滑过半页 / 切源时再恢复播放
                if (slotPauseOnFirstFrame[slot]) {
                    slotPauseOnFirstFrame[slot] = false
                    runCatching { slotPlayers[slot].pause() }
                }
            } else {
                // 来源待命槽位同样只解码首帧，随后静音暂停待命（切源时直接角色互换）
                Log.d(TAG, "standby firstFrame slot=$slot key=${slotKeys[slot]} pos=${slotPlayers[slot].currentPosition}")
                if (slotPauseOnFirstFrame[slot]) {
                    slotPauseOnFirstFrame[slot] = false
                    runCatching { slotPlayers[slot].pause() }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // v0.35.0：日志带完整 cause 链（旧日志只有 ExoPlaybackException 的通用文案「Source error」，
            // 真机排查才发现是 mcdn 节点 ECONNREFUSED / 403）；界面提示换成可读中文
            val detail = buildString {
                append(error.errorCodeName)
                var cause: Throwable? = error.cause
                var depth = 0
                while (cause != null && depth < 3) {
                    append(" <- ").append(cause.javaClass.simpleName)
                    cause.message?.let { append(": ").append(it.take(160)) }
                    cause = cause.cause
                    depth++
                }
            }
            if (slot == mainSlotIndex) {
                stickyMainError = error
                _state.value = PlaybackState.Error(playbackErrorMessage(error))
                Log.w(TAG, "playerError key=$loadLabel code=$detail")
            } else {
                Log.w(TAG, "preview playerError key=${slotKeys[slot]} code=$detail")
                // 通知界面：预览槽位出错（多为 URL 过期 / CDN 4xx）→ 清缓存重新解析后重载该槽位
                if (slot == previewSlotIndex) _previewErrorTick.value = _previewErrorTick.value + 1
            }
        }
    }

    private val slotListeners: Array<Player.Listener> = Array(SLOT_COUNT) { slot -> SlotListener(slot) }

    init {
        // 共享磁盘缓存 + 5 个槽位播放器一起在后台线程构造，避免首次进入 FeedScreen 的主线程长任务
        scope.launch(Dispatchers.IO) {
            val started = SystemClock.elapsedRealtime()
            runCatching { mediaCache }
            val players = Array(SLOT_COUNT) { index ->
                ExoPlayer.Builder(appContext)
                    .setLoadControl(slotLoadControls[index].apply { mainRole = index == 0 })
                    // 关闭平台诊断（MediaMetricsListener）：每次换源 / setMediaSource 都会在主线程跑一遍
                    // timeline 会话分析（实测可占数十 ms 主线程），对播放体验无收益
                    .setUsePlatformDiagnostics(false)
                    .build()
            }
            // 不在后台等待主线程：直接放行 getter，主线程属性设置由 getter 幂等补做，避免 runBlocking 死锁
            slotPlayersInit.complete(players)
            Log.d(
                TAG,
                "players built on ${Thread.currentThread().name} cost=${SystemClock.elapsedRealtime() - started}ms " +
                    "active=${activePlayerCount()} mainSlot=0 previewSlots=${tuning.previewSlots} slots=$SLOT_COUNT " +
                    "preload=0 limit=${tuning.maxActivePlayers} " +
                    "tier=${tuning.tier.label} memClass=${tuning.memoryClassMb}MB lowRam=${tuning.lowRamDevice} " +
                    "preloadSlots=${tuning.preloadSlots} coverH=${tuning.coverTargetHeightPx}px " +
                    "freezeDiv=${tuning.freezeFrameDivisor} codecs=${tuning.maxCodecInstances} " +
                    "refresh=${tuning.refreshHz}Hz surfaceView=${tuning.surfaceViewEnabled}"
            )
        }
        startTicker()
    }

    /** 当前有媒体源的 ExoPlayer 总数（全部槽位 + 未释放的预载实例）；应始终 ≤ [PlaybackTuning.maxActivePlayers]。 */
    fun activePlayerCount(): Int =
        slotVideoIds.count { it != null } + preloadPlayers.count { it != null }

    /** 当前正在加载 / 缓冲的预载路数（已 stop 的槽位不计）。 */
    fun preloadRunningCount(): Int = preloadKeys.count { it != null }

    /** 可观测汇总：一行日志即可对比改前改后（供 FeedScreen 切页 / 快照日志附带）。 */
    fun preloadStats(): String =
        "preloadStarts=$preloadStartCount preloadCancels=$preloadCancelCount lowBufferStops=$lowBufferStopCount"

    /** M1 内置示例资源（android.resource://）走原有路径。 */
    fun load(mediaItem: MediaItem, speed: Float = 1f) {
        cancelPreload()
        currentMainKey = ""
        loadLabel = "local"
        currentVideoUrl = ""
        currentVideoUrls = emptyList()
        currentSpeed = speed
        val slot = mainSlotIndex
        slotVideoIds[slot] = null
        slotKeys[slot] = ""
        slotUrls[slot] = ""
        slotStreams[slot] = null
        slotFirstFrame[slot] = false
        beginLoad(speed)
        player.setMediaItem(mediaItem)
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * M2 真实播放地址：DASH 时把视频流与音频流用 MergingMediaSource 合并；切档可续播。
     * title / author 写进 MediaMetadata，供 MediaSession 的系统通知与锁屏媒体卡片展示。
     *
     * @param cacheKey 稳定缓存键（bvid_cid_qn）。非空时走共享磁盘缓存：已预加载 / 看过的字节直接命中，
     *   主播放器无需重新走网络缓冲；为空时退回不带缓存的直连。
     * @param videoId 业务视频 id（写进主槽位元数据，供角色互换 / 界面判断当前主槽位承载的是哪条）
     */
    fun loadStreams(
        streams: PlayStreams,
        speed: Float = 1f,
        startPositionMs: Long = 0L,
        title: String = "",
        author: String = "",
        cacheKey: String = "",
        videoId: String = ""
    ) {
        // 主播放器即将接管该视频：只停掉同一缓存 key 的预载，避免并发读写；
        // 其余预载槽位继续写缓存，不浪费已经拉取的流量（低端机顺手释放已停槽位）
        if (cacheKey.isNotEmpty()) stopPreload(cacheKey)
        // 预览槽位若正承载同一缓存键（回退路径主层接管同一视频）：先停掉预览槽位，
        // 避免两路同时解码 / 读同一条缓存；预览画面由主层占位立即兜底
        if (cacheKey.isNotEmpty() && previewKey == cacheKey) stopPreview()
        // 保留槽位若正握着同一条（回退路径主层重新加载同一视频）：清掉它，避免两路同解码
        if (cacheKey.isNotEmpty() && reserveKey == cacheKey) clearSlot(reserveSlotIndex)
        val slot = mainSlotIndex
        slotVideoIds[slot] = videoId.takeIf { it.isNotEmpty() }
        slotStreams[slot] = streams
        slotKeys[slot] = cacheKey
        slotUrls[slot] = streams.videoUrl
        slotFirstFrame[slot] = false
        slotPauseOnFirstFrame[slot] = false
        currentMainKey = cacheKey
        // 旧页面遗留的挂起请求里可能还包含当前视频：主 Player 已接管，直接从待预载列表剔除，
        // 避免停稳后被空闲门控重新预载一遍正在播放的视频
        pendingPreloads = pendingPreloads.filterNot { it.cacheKey == cacheKey }
        loadLabel = cacheKey.ifEmpty { "no-cache" }
        currentVideoUrl = streams.videoUrl
        currentVideoUrls = streams.allVideoUrls
        currentSpeed = speed
        beginLoad(speed, startPositionMs)
        val source = if (cacheKey.isNotEmpty()) {
            buildMediaSource(streams, title, author, cacheKey)
        } else {
            val videoSource = progressiveSourceWithoutCache(streams.allVideoUrls, title, author)
            val audioUrls = streams.allAudioUrls
            if (audioUrls.isNotEmpty()) {
                MergingMediaSource(
                    videoSource,
                    progressiveSourceWithoutCache(audioUrls, title, author)
                )
            } else {
                videoSource
            }
        }
        player.setMediaSource(source)
        if (startPositionMs > 0L) player.seekTo(startPositionMs)
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * 登记后面若干条视频的预载请求（只记录意图，真正启动由 [maybeStartPendingPreload] 门控）。
     * 门控：未在滑动 / fling、主 Player 正在播放且前方缓冲达标、预载路数不超过设备分级上限。
     * 低端机最多启动 1 路；多余槽位与失败槽位会立即 release，主 Player 不受影响。
     */
    fun preloadVideos(requests: List<PreloadRequest>) {
        pendingPreloads = requests.filter { it.cacheKey.isNotEmpty() }
        // 请求集合变化后允许之前失败的 key 重新尝试（例如重新滑回该页）
        failedPreloadKeys.retainAll(pendingPreloads.map { it.cacheKey }.toSet())
        trimPreloadSlots()
        if (pendingPreloads.isEmpty()) {
            pausePreload(release = true, event = "noRequests")
            return
        }
        maybeStartPendingPreload()
    }

    /** 预加载单条视频（保留旧入口）。 */
    fun preload(streams: PlayStreams, cacheKey: String, title: String = "", author: String = "") {
        preloadVideos(listOf(PreloadRequest(streams, cacheKey, title, author)))
    }

    /**
     * 刷流拖动 / fling 状态变化（由 FeedScreen 的 scroll 状态驱动）：
     * - 开始滑动：立刻暂停预载；低端机同时释放预载 Player，使滑动中活跃预载路数为 0；
     * - 停稳：延迟 [PlaybackTuning.preloadIdleDelayMs] 再检查缓冲门控，避开落定动画与首帧渲染。
     */
    fun onFeedScrolling(scrolling: Boolean) {
        if (feedScrolling == scrolling) return
        feedScrolling = scrolling
        preloadStartJob?.cancel()
        if (scrolling) {
            lastGateLog = ""
            pausePreload(release = tuning.releasePreloadOnScroll, event = "scroll")
        } else {
            preloadStartJob = scope.launch {
                delay(tuning.preloadIdleDelayMs)
                maybeStartPendingPreload()
            }
        }
    }

    /** 主播放器接管某个缓存 key 时只停掉对应的预载槽位，已写入缓存的字节保留。 */
    fun stopPreload(cacheKey: String) {
        for (i in 0 until MAX_PRELOAD_SLOTS) {
            if (preloadKeys[i] == cacheKey) {
                preloadKeys[i] = null
                val p = preloadPlayers[i] ?: continue
                runCatching { p.stop() }
                // 低端机不再保留已停用的预载实例：释放解码器与线程，空闲后再按需重建
                if (tuning.releasePreloadOnScroll) releaseSlot(i, "mainTookOver")
                Log.d(
                    TAG,
                    "preload STOP slot=$i key=$cacheKey players=${activePlayerCount()} " +
                        "preloadRunning=${preloadRunningCount()}"
                )
            }
        }
    }

    /** 取消全部预载（关闭预载 / 非 Wi-Fi / 没有后续条目时调用）：停止并释放全部预载 Player，播放槽位不动。 */
    fun cancelPreload() {
        pendingPreloads = emptyList()
        preloadStartJob?.cancel()
        failedPreloadKeys.clear()
        lastGateLog = ""
        // 主 Player 切片 / 关闭预载时调用：只停预载路，播放槽位不受影响
        pausePreload(release = true, event = "cancel")
    }

    /** 停止全部预载；release=true 时连预载 Player 实例一起释放（播放槽位始终保留）。 */
    private fun pausePreload(release: Boolean, event: String) {
        var changed = false
        for (i in 0 until MAX_PRELOAD_SLOTS) {
            if (preloadKeys[i] != null) changed = true
            preloadKeys[i] = null
            val p = preloadPlayers[i] ?: continue
            runCatching { p.stop() }
            if (release) {
                runCatching { p.release() }
                preloadPlayers[i] = null
                changed = true
            }
        }
        if (changed) {
            preloadCancelCount++
            Log.d(
                TAG,
                "preload PAUSE event=$event release=$release players=${activePlayerCount()} " +
                    "preloadRunning=0 limit=${tuning.maxActivePlayers} tier=${tuning.tier.label} " +
                    "preloadStarts=$preloadStartCount preloadCancels=$preloadCancelCount"
            )
        }
    }

    /** 释放单个预载槽位（只影响预载路，绝不触碰播放槽位）。 */
    private fun releaseSlot(index: Int, event: String) {
        preloadKeys[index] = null
        val p = preloadPlayers[index] ?: return
        runCatching { p.stop() }
        runCatching { p.release() }
        preloadPlayers[index] = null
        Log.d(
            TAG,
            "preload RELEASE slot=$index event=$event players=${activePlayerCount()} " +
                "limit=${tuning.maxActivePlayers} tier=${tuning.tier.label}"
        )
    }

    /** 分级上限收紧或降级时释放多余槽位，保证活跃 ExoPlayer 数不超过设备上限。 */
    private fun trimPreloadSlots() {
        for (i in tuning.preloadSlots until MAX_PRELOAD_SLOTS) {
            if (preloadPlayers[i] != null || preloadKeys[i] != null) releaseSlot(i, "trim")
        }
    }

    private fun createPreloadPlayer(): ExoPlayer {
        // 预载路：不出声、无 Surface、只写共享磁盘缓存；LoadControl 按设备分级收紧
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(tuning.preloadMinBufferMs, tuning.preloadMaxBufferMs, 1_000, 1_000)
            .build()
        return ExoPlayer.Builder(appContext)
            .setLoadControl(loadControl)
            .setUsePlatformDiagnostics(false)
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_OFF
            }
    }

    /**
     * 预载门控 + 启动：
     * 1. 滑动 / fling 中直接返回；
     * 2. 主 Player 必须 READY 且正在播放，前方缓冲 ≥ 阈值（或已播完），否则挂起等待下一次检查；
     * 3. 只保留请求列表前 [PlaybackTuning.preloadSlots] 条，懒创建槽位并 prepare（playWhenReady=false 仅缓冲）。
     */
    private fun maybeStartPendingPreload() {
        if (feedScrolling) return
        trimPreloadSlots()
        // 过滤掉主槽位正在播放 / 预览槽位已承载的 key：预载只服务两者之外的后续视频，
        // 避免与预览 / 主播放并发读写同一缓存键
        val previewHeldKey = previewKey
        val requests = pendingPreloads.filterNot {
            it.cacheKey == currentMainKey || (previewHeldKey.isNotEmpty() && it.cacheKey == previewHeldKey)
        }
        if (requests.isEmpty() || tuning.preloadSlots <= 0) {
            if (preloadKeys.any { it != null } || preloadPlayers.any { it != null }) {
                pausePreload(release = true, event = "idleEmpty")
            }
            return
        }
        val state = player.playbackState
        val ready = state == Player.STATE_READY || state == Player.STATE_ENDED
        val bufferedAhead = (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)
        // 缓冲水位 < preloadStopAheadMs：立即停掉正在运行的预载，把带宽全部还给当前视频
        // 恢复操作：只 stop 预载槽位（release 与否按设备分级），播放槽位不动；水位回升后由本函数自动重启
        if (state != Player.STATE_ENDED && bufferedAhead < tuning.preloadStopAheadMs &&
            preloadKeys.any { it != null }
        ) {
            lowBufferStopCount++
            pausePreload(release = false, event = "lowBuffer")
            lastGateLog = ""
        }
        val enough = state == Player.STATE_ENDED || bufferedAhead >= tuning.preloadMinBufferedAheadMs
        if (!ready || !player.playWhenReady || !enough) {
            val gate = "state=$state play=${player.playWhenReady} enough=$enough"
            val now = SystemClock.uptimeMillis()
            if (gate != lastGateLog && now - lastGateLogAtMs >= 900L) {
                lastGateLog = gate
                lastGateLogAtMs = now
                Log.d(
                    TAG,
                    "preload WAIT reason=bufferGate $gate ahead=$bufferedAhead " +
                        "startAhead=${tuning.preloadMinBufferedAheadMs} stopAhead=${tuning.preloadStopAheadMs} " +
                        "tier=${tuning.tier.label}"
                )
            }
            return
        }
        lastGateLog = ""
        lastGateLogAtMs = 0L
        val wanted = requests.take(tuning.preloadSlots).map { it.cacheKey }.toSet()
        // 不在本次请求内（或超出分级上限）的旧预载停止，多余实例立即释放
        for (i in 0 until MAX_PRELOAD_SLOTS) {
            val key = preloadKeys[i] ?: continue
            if (i >= tuning.preloadSlots || key !in wanted) {
                preloadKeys[i] = null
                preloadPlayers[i]?.let { runCatching { it.stop() } }
                if (i >= tuning.preloadSlots) {
                    releaseSlot(i, "trim")
                } else {
                    Log.d(TAG, "preload STOP slot=$i key=$key (notWanted)")
                }
            }
        }
        requests.take(tuning.preloadSlots).forEach { request ->
            if (request.cacheKey in failedPreloadKeys) return@forEach
            if (preloadKeys.any { it == request.cacheKey }) return@forEach
            val slot = (0 until tuning.preloadSlots).firstOrNull { preloadKeys[it] == null }
                ?: return@forEach
            val p = preloadPlayers[slot] ?: run {
                val created = createPreloadPlayer()
                preloadPlayers[slot] = created
                Log.d(
                    TAG,
                    "preloadPlayer CREATE slot=$slot players=${activePlayerCount()} " +
                        "limit=${tuning.maxActivePlayers} tier=${tuning.tier.label}"
                )
                created
            }
            preloadKeys[slot] = request.cacheKey
            val start = SystemClock.uptimeMillis()
            runCatching {
                p.stop()
                p.setMediaSource(
                    buildMediaSource(request.streams, request.title, request.author, request.cacheKey)
                )
                p.prepare()
                p.playWhenReady = false
            }.onSuccess {
                preloadStartCount++
                Log.d(
                    TAG,
                    "preload START slot=$slot key=${request.cacheKey} " +
                        "costMs=${SystemClock.uptimeMillis() - start} players=${activePlayerCount()} " +
                        "preloadRunning=${preloadRunningCount()} " +
                        "preloadStarts=$preloadStartCount preloadCancels=$preloadCancelCount"
                )
            }.onFailure { e ->
                // 恢复操作：预载路异常 / 被系统回收只释放该预载槽位，留待下次空闲重建；主 Player 完全不动
                failedPreloadKeys.add(request.cacheKey)
                releaseSlot(slot, "startFailed")
                Log.w(TAG, "preload FAIL key=${request.cacheKey}: ${e.message}")
            }
        }
    }

    /**
     * 播放器专用 OkHttp 工厂：从共享客户端 newBuilder 派生（连接池 / Dispatcher 仍共享，
     * API 预连接可被直接复用），但缩短连接超时——某个 CDN 节点不可达时 4s 内就切到备用地址，
     * 而不是在 10s 连接超时上干等。
     */
    private val mediaCallFactory: okhttp3.Call.Factory by lazy {
        (callFactory as? okhttp3.OkHttpClient)?.newBuilder()
            ?.connectTimeout(4, java.util.concurrent.TimeUnit.SECONDS)
            ?.readTimeout(16, java.util.concurrent.TimeUnit.SECONDS)
            ?.build() ?: callFactory
    }

    private fun httpFactory(): OkHttpDataSource.Factory {
        // OkHttpDataSource 与 BiliApiClient 共用同一连接池：请求头（UA / Referer / Origin / Cookie）
        // 由客户端拦截器按域名注入，播放器侧无需再手动拼头。
        return OkHttpDataSource.Factory(mediaCallFactory)
    }

    /**
     * 走共享缓存 + 多候选 CDN 故障切换的 MediaSource：缓存 key 由 URL 映射到稳定 key，
     * 忽略缓存异常避免影响播放；上游 FailoverDataSource 在主地址 403 / 连接失败时自动换 backupUrl。
     */
    private fun buildMediaSource(
        streams: PlayStreams,
        title: String,
        author: String,
        cacheKey: String
    ): MediaSource {
        val videoSource = cachedProgressiveSource(
            urls = streams.allVideoUrls,
            title = title,
            author = author,
            cacheKey = "$cacheKey-v"
        )
        val audioUrls = streams.allAudioUrls
        return if (audioUrls.isNotEmpty()) {
            MergingMediaSource(
                videoSource,
                cachedProgressiveSource(audioUrls, title, author, "$cacheKey-a")
            )
        } else {
            videoSource
        }
    }

    private fun cachedProgressiveSource(
        urls: List<String>,
        title: String,
        author: String,
        cacheKey: String
    ): MediaSource {
        val uriList = urls.filter { it.isNotBlank() }.map(Uri::parse)
        // 同一路流的全部候选地址都映射到同一个稳定缓存 key（缓存命中不受实际落到哪个 CDN 影响）
        uriList.forEach { registerCacheKeyUrl(it.toString(), cacheKey) }
        val upstreamFactory = FailoverDataSourceFactory(
            uris = uriList,
            upstreamFactory = httpFactory()
        )
        val cacheFactory = CacheDataSource.Factory()
            .setCache(mediaCache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheKeyFactory { spec: DataSpec -> urlCacheKeys[spec.uri.toString()] ?: spec.uri.toString() }
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        return ProgressiveMediaSource.Factory(cacheFactory)
            .createMediaSource(mediaItem(uriList.first().toString(), title, author))
    }

    private fun progressiveSourceWithoutCache(
        urls: List<String>,
        title: String,
        author: String
    ): MediaSource {
        val uriList = urls.filter { it.isNotBlank() }.map(Uri::parse)
        val factory = ProgressiveMediaSource.Factory(
            FailoverDataSourceFactory(uriList, httpFactory())
        )
        return factory.createMediaSource(mediaItem(uriList.first().toString(), title, author))
    }

    private fun mediaItem(uri: String, title: String, author: String): MediaItem =
        MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(author)
                    .build()
            )
            .build()

    private fun beginLoad(speed: Float, startPositionMs: Long = 0L) {
        stickyMainError = null
        // 计时起点取「页面决定切页」那一刻（invalidateFirstFrame）；直接 load 时以这里为准
        if (loadStartedAtMs == 0L) loadStartedAtMs = SystemClock.uptimeMillis()
        _state.value = PlaybackState.Loading
        _progress.value = PlaybackProgress(positionMs = startPositionMs)
        // 不再把 _videoSize 重置为 UNKNOWN：切页瞬间界面沿用上一条视频的尺寸比例排版，
        // 直到新视频 onVideoSizeChanged 回调（_loadAspect > 0）才校准，避免整页先塌成 16:9 再跳回
        _loadAspect.value = 0f
        _firstFrameRendered.value = false
        slotFirstFrame[mainSlotIndex] = false
        publishSlotFrames()
        player.playbackParameters = PlaybackParameters(speed)
    }

    /**
     * 切页时角色互换不可用（目标预览尚未就绪 / 预览出错 / 回退主槽位重载）时，在解析新地址之前调用：
     * 立刻暂停并停止旧主槽位（静音 + 清空 Surface 旧画面，SlotVideoStage 关闭 keepContentOnPlayerReset），
     * 修复 v0.34.0 用户反馈的两个现象（v0.35.0）：
     * - 「视频滑走了声音还没停」：新视频解析 / 重试的 1–3s 里旧主槽位仍在播旧音频；
     * - 「上一个视频的画面残留」：主槽位 SurfaceView 仍保留旧画面，且宽高比与新页不同，
     *   旧画面会从新页占位框的上下黑边露出来。
     */
    fun prepareMainForReload() {
        runCatching {
            val p = player
            p.pause()
            p.stop()
        }
        stickyMainError = null
        _firstFrameRendered.value = false
        slotFirstFrame[mainSlotIndex] = false
        publishSlotFrames()
        // 清掉旧进度，避免新视频尚未起播 / 起播失败时进度条还显示上一条的「旧位置 / 新时长」
        _progress.value = PlaybackProgress()
        Log.d(TAG, "mainReload stopOld key=$loadLabel")
    }

    /** 把播放器错误码翻译成用户可读的中文提示（详细 cause 只进日志）。 */
    private fun playbackErrorMessage(error: PlaybackException): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "网络连接失败，请重试"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "片源地址失效，请重试"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "片源不存在"
        PlaybackException.ERROR_CODE_TIMEOUT -> "加载超时，请重试"
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> "读取片源失败，请重试"
        else -> "播放出错，请重试"
    }

    /**
     * 切到新视频时立即调用（解析播放地址之前）：撤下「首帧已就绪」标记并进入 Loading，
     * 让界面立刻用占位盖住上一条视频残留画面，同时开始记录「切页 → 首帧」耗时。
     */
    fun invalidateFirstFrame() {
        stickyMainError = null
        _firstFrameRendered.value = false
        slotFirstFrame[mainSlotIndex] = false
        publishSlotFrames()
        _state.value = PlaybackState.Loading
        loadStartedAtMs = SystemClock.uptimeMillis()
    }

    /** 播放地址解析失败：状态落到 Error，界面可展示失败提示并支持点击重试。 */
    fun reportLoadError(message: String) {
        _state.value = PlaybackState.Error(message)
    }

    fun togglePlay() {
        if (player.isPlaying) player.pause() else player.play()
    }

    fun setSpeed(speed: Float) {
        currentSpeed = speed
        player.playbackParameters = PlaybackParameters(speed)
    }

    fun seekTo(positionMs: Long) {
        // 普通 seek 覆盖精细调帧的在途状态：一切以这次明确目标为准
        scrubSeekInFlight = false
        scrubSeekPendingMs = null
        val duration = player.duration.coerceAtLeast(0L)
        val target = positionMs.coerceIn(0L, duration)
        player.seekTo(target)
        syncProgress()
    }

    /**
     * 精细调帧专用 seek（v0.35.2）：暂停态逐帧拖动时，每发一次 seek 播放器都会进入 BUFFERING
     * 解码到目标帧；若固定 70ms 连续 seekTo，前一次还没完成就被下一次打断，画面永远不刷新
     * （真机日志：连续 seek 期间 state 一直是 2/BUFFERING）。这里做「单飞 + 合并」：
     * 在途期间只记录最新目标，等播放器回到 READY（上一发完成、画面已出）再投下一发；
     * 拖动停下后最后一发一定会被投放，画面最终精确落在帧队列位置。
     */
    fun seekForFineScrub(positionMs: Long) {
        val duration = player.duration.coerceAtLeast(0L)
        val target = positionMs.coerceIn(0L, duration)
        if (scrubSeekInFlight) {
            scrubSeekPendingMs = target
            return
        }
        scrubSeekInFlight = true
        scrubSeekPendingMs = null
        player.seekTo(target)
        syncProgress()
    }

    /**
     * P2-1 进度条拖动加速：长按 / 精细拖动期间开启 Media3 1.11 的 scrubbing mode
     * （禁用音轨、放宽关键帧容差、提高 codec 运行频率），让逐帧 seek 跟手；松手关闭并精确 seek。
     */
    fun setScrubbingMode(enabled: Boolean) {
        runCatching {
            val p = player
            if (enabled) {
                p.setScrubbingModeParameters(
                    ScrubbingModeParameters.Builder()
                        .setDisabledTrackTypes(setOf(C.TRACK_TYPE_AUDIO))
                        // v0.35.2：容差从 5% 总时长改为 0——旧值会让画面就近落到几秒外的关键帧，
                        // 与帧队列当前时间对不上；精确 seek（配合尾帧补偿节流）画面才跟手落到当前帧
                        .setFractionalSeekTolerance(0.0, 0.0)
                        .setShouldIncreaseCodecOperatingRate(true)
                        .build()
                )
                p.setScrubbingModeEnabled(true)
            } else if (p.isScrubbingModeEnabled) {
                p.setScrubbingModeEnabled(false)
            }
        }
    }

    /**
     * 切源瞬间暂停当前主播放器：新卡片滑入期间不继续播放旧源声音（旧主槽位随后在角色互换时转为预览槽位）。
     * @param keepVideoId 若主播放器承载的正是该视频（切到的来源首条恰好就是当前视频）则保持播放状态不动
     */
    fun pauseMainForSwitch(keepVideoId: String? = null) {
        if (keepVideoId != null && slotVideoIds[mainSlotIndex] == keepVideoId) return
        runCatching {
            val p = player
            if (p.playWhenReady || p.isPlaying) p.pause()
        }
    }

    /**
     * 预播一条视频到当前预览槽位（静音，无媒体会话归属）：同一条已在预览则忽略。
     * 与主播放器共用 cacheKey / 磁盘缓存，切到该页时通过 [promotePreviewToMain] 直接升级为主播放器。
     */
    fun previewStreams(
        videoId: String,
        streams: PlayStreams,
        cacheKey: String,
        title: String = "",
        author: String = "",
        startPositionMs: Long = 0L
    ) {
        // 与主播放同一缓存键：不重复解码（主槽位已承载该视频），避免两路争缓存与解码器
        if (cacheKey.isNotEmpty() && cacheKey == currentMainKey) return
        // 目标视频已由保留槽位（上一张主卡片）或任意来源待命槽位承载：不重复加载，直接角色互换
        if (slotVideoIds[reserveSlotIndex] == videoId &&
            (cacheKey.isEmpty() || slotKeys[reserveSlotIndex] == cacheKey)
        ) return
        if (slotVideoIds.any { it == videoId }) return
        val slot = previewSlot
        val p = slotPlayers[slot]
        // 已承载同一视频且播放器健康才跳过；出错态（URL 过期 / CDN 4xx）允许用新解析的流原地重载
        if (slotVideoIds[slot] == videoId && slotKeys[slot] == cacheKey && p.mediaItemCount > 0 &&
            p.playerError == null
        ) return
        // 预览即将接管这条视频：先停掉同一条的预载，避免预载写入与预览读取并发争用同一缓存键
        if (cacheKey.isNotEmpty()) stopPreload(cacheKey)
        slotVideoIds[slot] = videoId
        slotKeys[slot] = cacheKey
        slotUrls[slot] = streams.videoUrl
        slotStreams[slot] = streams
        slotFirstFrame[slot] = false
        publishSlotFrames()
        slotPauseOnFirstFrame[slot] = true
        slotVideoSizes[slot] = VideoSize.UNKNOWN
        _previewFirstFrame.value = false
        val start = SystemClock.uptimeMillis()
        slotLoadStartedAt[slot] = start
        runCatching {
            p.stop()
            p.setMediaSource(buildMediaSource(streams, title, author, cacheKey))
            if (startPositionMs > 0L) p.seekTo(startPositionMs)
            p.prepare()
            p.playWhenReady = true
        }.onSuccess {
            Log.d(
                TAG,
                "preview LOAD video=$videoId key=$cacheKey startPos=$startPositionMs " +
                    "costMs=${SystemClock.uptimeMillis() - start} " +
                    "players=${activePlayerCount()} tier=${tuning.tier.label}"
            )
        }.onFailure {
            slotVideoIds[slot] = null
            slotKeys[slot] = ""
            slotUrls[slot] = ""
            slotStreams[slot] = null
            slotFirstFrame[slot] = false
            publishSlotFrames()
            _previewFirstFrame.value = false
        }
    }

    /** 手指拖过半页（即将进入该页）：预览层从首帧起播，画面先动起来，随后角色互换无缝接管 */
    fun resumePreview() {
        if (previewVideoId == null) return
        val slot = previewSlot
        slotPauseOnFirstFrame[slot] = false
        runCatching {
            if (!slotPlayers[slot].isPlaying) slotPlayers[slot].play()
        }
    }

    /** 预览层当前播放进度：主播放器回退接管同一视频时从这里续上，画面时间连续不跳 */
    fun previewPositionMs(): Long = runCatching { slotPlayers[previewSlot].currentPosition }.getOrDefault(0L)

    /**
     * 角色互换（v0.27.0 核心）：把当前预览槽位（下一张卡片）升级为主播放槽位。
     *
     * 同一路 ExoPlayer、同一个已经渲染出首帧的 TextureView 直接成为主画面：
     * 不 setMediaSource、不 prepare、不 seek、不重建视图、不重绑 Surface，进度 / 音轨无缝连续。
     * 旧主槽位静音暂停转为「保留槽位」（上一张主卡片，保留已解码画面与进度）；原保留槽位清空转为
     * 预览槽位待命。目标不存在 / IDLE / 出错时返回 false，由调用方回退到主槽位重新加载。
     *
     * @param play true：升级后立即起播；false：保持暂停（回访暂停态卡片）
     */
    fun promotePreviewToMain(play: Boolean = true): Boolean {
        val pvSlot = previewSlotIndex
        val pv = slotPlayers[pvSlot]
        val videoId = slotVideoIds[pvSlot] ?: return false
        if (pv.playbackState == Player.STATE_IDLE || pv.playerError != null) return false
        // 未就绪（还在 BUFFERING / 解码中）的槽位不允许升级为主画面：互换成功的前提是
        // 该槽位已经渲染出真实画面，否则互换后主画面是黑帧，比走占位更差
        if (pv.playbackState != Player.STATE_READY) return false
        val oldSlot = mainSlotIndex
        val old = slotPlayers[oldSlot]
        val oldReserve = reserveSlotIndex

        // 先切角色索引：旧主槽位随后的 pause 回调会被 SlotListener 忽略（已不属于主槽位）
        mainSlotIndex = pvSlot
        reserveSlotIndex = oldSlot
        previewSlotIndex = oldReserve

        // 旧主槽位 → 保留槽位：静音暂停、保留媒体源与已渲染画面（翻回 / 切回时直接再互换，进度连续）
        old.volume = 0f
        runCatching { old.pause() }
        // 原保留槽位 → 预览槽位：清空待命，随后由界面登记下一张卡片预播
        clearSlot(oldReserve)
        _previewFirstFrame.value = false

        applyPromotedMain(pvSlot, videoId, play, fromRole = "preview")
        return true
    }

    /**
     * 角色互换：把保留槽位（上一张主卡片 / 上一次离开的来源卡片）升级为主播放槽位，与主槽位对调，
     * 预览槽位（下一张卡片）保持不变。用于翻回上一张卡片、切回刚离开的来源：同样零重载、进度连续。
     */
    fun promoteReserveToMain(play: Boolean = true): Boolean {
        val rsSlot = reserveSlotIndex
        val rs = slotPlayers[rsSlot]
        val videoId = slotVideoIds[rsSlot] ?: return false
        if (rs.playbackState == Player.STATE_IDLE || rs.playerError != null) return false
        // 未就绪（BUFFERING / 解码中）不允许互换：互换后必须是已渲染的真实画面
        if (rs.playbackState != Player.STATE_READY) return false
        val oldSlot = mainSlotIndex
        val old = slotPlayers[oldSlot]

        mainSlotIndex = rsSlot
        reserveSlotIndex = oldSlot

        // 旧主槽位 → 保留槽位：静音暂停、保留媒体源与画面；保留槽位 → 主槽位
        old.volume = 0f
        runCatching { old.pause() }

        applyPromotedMain(rsSlot, videoId, play, fromRole = "reserve")
        return true
    }

    /**
     * 来源待命槽位：把相邻来源的当前 video 预解码到首帧并静音暂停（不占主播放、不抢音轨）。
     * 切到该来源时 [promoteStandbyToMain] 直接把这个已渲染 TextureView 升级为主画面，
     * 用户横拖 / 点击来源胶囊时看到的已经是「加载好的真实视频」，不使用封面或冻结帧占位。
     */
    fun loadStandby(
        slot: Int,
        videoId: String,
        streams: PlayStreams,
        cacheKey: String,
        title: String = "",
        author: String = "",
        startPositionMs: Long = 0L
    ) {
        if (tuning.standbySlots <= 0 || slot !in standbySlots()) return
        if (cacheKey.isNotEmpty() && cacheKey == currentMainKey) return
        if (slotVideoIds[slot] == videoId && slotKeys[slot] == cacheKey && slotPlayers[slot].mediaItemCount > 0) return
        if (slotVideoIds.any { it == videoId }) return
        if (cacheKey.isNotEmpty()) stopPreload(cacheKey)
        slotVideoIds[slot] = videoId
        slotKeys[slot] = cacheKey
        slotUrls[slot] = streams.videoUrl
        slotStreams[slot] = streams
        slotFirstFrame[slot] = false
        publishSlotFrames()
        slotPauseOnFirstFrame[slot] = true
        slotVideoSizes[slot] = VideoSize.UNKNOWN
        slotLoadStartedAt[slot] = SystemClock.uptimeMillis()
        runCatching {
            val p = slotPlayers[slot]
            p.stop()
            p.setMediaSource(buildMediaSource(streams, title, author, cacheKey))
            if (startPositionMs > 0L) p.seekTo(startPositionMs)
            p.prepare()
            p.playWhenReady = true
        }.onSuccess {
            Log.d(
                TAG,
                "standby LOAD slot=$slot video=$videoId key=$cacheKey startPos=$startPositionMs " +
                    "costMs=${SystemClock.uptimeMillis() - slotLoadStartedAt[slot]} " +
                    "players=${activePlayerCount()} tier=${tuning.tier.label}"
            )
        }.onFailure {
            clearSlot(slot)
            Log.w(TAG, "standby LOAD failed slot=$slot video=$videoId")
        }
    }

    /**
     * 角色互换：把承载目标来源卡片的待命槽位升为主播放，旧主槽位带着已解码画面与进度
     * 原样变成该来源的新待命槽位；预览 / 保留槽位索引不变。
     */
    fun promoteStandbyToMain(slot: Int, play: Boolean = true): Boolean {
        if (slot !in standbySlots()) return false
        val p = slotPlayers[slot]
        val videoId = slotVideoIds[slot] ?: return false
        if (p.playbackState == Player.STATE_IDLE || p.playerError != null) {
            Log.w(
                TAG,
                "standby promote REJECT slot=$slot video=$videoId state=${p.playbackState} " +
                    "err=${p.playerError?.errorCodeName} frames=${slotFirstFrame[slot]} " +
                    "main=$mainSlotIndex preview=$previewSlotIndex reserve=$reserveSlotIndex"
            )
            return false
        }
        // 未就绪（BUFFERING / 解码中）不允许互换：升级后的主画面必须已是真实视频帧
        if (p.playbackState != Player.STATE_READY) return false
        val oldSlot = mainSlotIndex
        val old = slotPlayers[oldSlot]
        mainSlotIndex = slot
        old.volume = 0f
        runCatching { old.pause() }
        applyPromotedMain(slot, videoId, play, fromRole = "standby")
        return true
    }

    /**
     * 待命槽位原地重载：该槽位仍登记着目标视频但播放器已不可用（CDN 签名 URL 过期 → IDLE / 出错）时，
     * 用新解析的流在**同一个槽位**上重新加载，而不是把预览槽位卷进来或整个回退主槽位重载。
     * 修复 v0.28.0 的切源慢路径：previewStreams 会因「任意槽位已持有该视频」直接跳过，
     * 导致死待命槽位既不能互换也挡住了预览接管，最终只能走主槽位全量重载（2-3s）。
     * @return 是否受理（槽位合法且原本登记的就是这个视频）
     */
    fun reloadStandby(
        slot: Int,
        videoId: String,
        streams: PlayStreams,
        cacheKey: String,
        title: String = "",
        author: String = "",
        startPositionMs: Long = 0L
    ): Boolean {
        if (tuning.standbySlots <= 0 || slot !in standbySlots()) return false
        if (slotVideoIds[slot] != videoId) return false
        val stale = slotPlayers[slot]
        Log.w(
            TAG,
            "standby RELOAD slot=$slot video=$videoId state=${stale.playbackState} " +
                "err=${stale.playerError?.errorCodeName} frames=${slotFirstFrame[slot]}"
        )
        clearSlot(slot)
        loadStandby(slot, videoId, streams, cacheKey, title, author, startPositionMs)
        return slotVideoIds[slot] == videoId
    }

    /** 切源时清掉旧来源的上下页预览 / 保留槽位，把解码资源留给三个来源卡片与新来源预览 */
    fun clearAuxiliarySlots() {
        clearSlot(previewSlotIndex)
        clearSlot(reserveSlotIndex)
        _previewFirstFrame.value = false
    }

    /**
     * 统一互换入口：按视频 id 在预览 / 保留 / 来源待命槽位里找到承载它的那一槽并升级为主播放槽位。
     * @return 找不到或该槽位不可用（IDLE / 出错）时返回 false，调用方回退主槽位重新加载
     */
    fun promoteAnyToMain(videoId: String, play: Boolean = true): Boolean = when (videoId) {
        slotVideoIds[previewSlotIndex] -> promotePreviewToMain(play)
        slotVideoIds[reserveSlotIndex] -> promoteReserveToMain(play)
        else -> standbySlots().firstOrNull { slotVideoIds[it] == videoId }?.let {
            promoteStandbyToMain(it, play)
        } ?: false
    }

    /** 目标视频是否已由预览 / 保留 / 来源待命槽位承载（可直接角色互换，零重载） */
    fun holdsVideo(videoId: String): Boolean =
        slotVideoIds[previewSlotIndex] == videoId || slotVideoIds[reserveSlotIndex] == videoId ||
            standbySlots().any { slotVideoIds[it] == videoId }

    /** 互换成功后把新主槽位的音量 / 倍速 / 对外状态一次性同步（首帧 / 尺寸 / 进度 / 缓存键 / 日志） */
    private fun applyPromotedMain(slot: Int, videoId: String, play: Boolean, fromRole: String) {
        val p = slotPlayers[slot]
        stickyMainError = null
        p.volume = if (_muted.value) 0f else 1f
        p.playbackParameters = PlaybackParameters(currentSpeed)
        slotPauseOnFirstFrame[slot] = false
        _mainSlot.value = mainSlotIndex
        refreshSlotLoadRoles()
        _firstFrameRendered.value = slotFirstFrame[slot]
        publishSlotFrames()
        _previewFirstFrame.value = false
        _videoSize.value = slotVideoSizes[slot]
        _loadAspect.value = aspectOf(slotVideoSizes[slot])
        currentMainKey = slotKeys[slot]
        currentVideoUrl = slotUrls[slot]
        currentVideoUrls = slotStreams[slot]?.allVideoUrls ?: listOfNotNull(slotUrls[slot].takeIf { it.isNotEmpty() })
        // 互换后该视频成为主播放：停掉同键预载并移出待预载列表（与 loadStreams 保持同一恢复语义）
        if (currentMainKey.isNotEmpty()) {
            stopPreload(currentMainKey)
            pendingPreloads = pendingPreloads.filterNot { it.cacheKey == currentMainKey }
        }
        loadLabel = slotKeys[slot].ifEmpty { "swap" }
        loadStartedAtMs = 0L
        runCatching { if (play) p.play() else p.pause() }
        syncState()
        syncProgress()
        Log.d(
            TAG,
            "swap promote video=$videoId key=${slotKeys[slot]} slot=$slot->main from=$fromRole play=$play " +
                "first=${slotFirstFrame[slot]} pos=${p.currentPosition} players=${activePlayerCount()} " +
                "tier=${tuning.tier.label}"
        )
    }

    /** 清空指定非主槽位（预览 / 保留）：停止、清空媒体并复位元数据 */
    private fun clearSlot(slot: Int) {
        val p = slotPlayers[slot]
        // stop() 已把播放器带回 IDLE 并释放当前 MediaSource / 解码器，
        // 无需再同步调用 clearMediaItems()（切源关键路径上多一次 binder 往返会拖慢首帧）
        runCatching { p.stop() }
        slotVideoIds[slot] = null
        slotKeys[slot] = ""
        slotUrls[slot] = ""
        slotStreams[slot] = null
        slotFirstFrame[slot] = false
        publishSlotFrames()
        slotPauseOnFirstFrame[slot] = true
        slotVideoSizes[slot] = VideoSize.UNKNOWN
        slotLoadStartedAt[slot] = 0L
    }

    /**
     * 后台预热一条视频的共享磁盘缓存（不建 ExoPlayer、不出声、不占播放槽位）：
     * 按与主 / 预览播放器完全相同的缓存键映射把开头若干字节写入 SimpleCache，
     * 切到该来源时预览播放器直接命中缓存起播，首帧不再等待网络。仅 IO 线程执行、失败静默。
     */
    fun warmCache(
        streams: PlayStreams,
        cacheKey: String,
        maxBytes: Long = 1_000_000L
    ) {
        if (cacheKey.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val cacheFactory = CacheDataSource.Factory()
                .setCache(mediaCache)
                .setUpstreamDataSourceFactory(httpFactory())
                .setCacheKeyFactory { spec: DataSpec -> urlCacheKeys[spec.uri.toString()] ?: spec.uri.toString() }
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            val targets = buildList {
                add(Triple(streams.videoUrl, "$cacheKey-v", maxBytes))
                streams.audioUrl?.takeIf { it.isNotEmpty() }?.let { url ->
                    add(Triple(url, "$cacheKey-a", 200_000L))
                }
            }
            for ((url, key, limit) in targets) {
                runCatching {
                    registerCacheKeyUrl(url, key)
                    val dataSource = cacheFactory.createDataSource()
                    val spec = DataSpec.Builder()
                        .setUri(android.net.Uri.parse(url))
                        .setPosition(0L)
                        .setLength(limit)
                        .build()
                    dataSource.open(spec)
                    try {
                        val buf = ByteArray(32 * 1024)
                        var total = 0L
                        while (total < limit) {
                            val read = dataSource.read(buf, 0, buf.size)
                            if (read == -1) break
                            total += read
                        }
                        Log.d(TAG, "warmCache key=$key bytes=$total")
                    } finally {
                        runCatching { dataSource.close() }
                    }
                }
            }
        }
    }

    /** 停止并清空当前预览槽位（列表末尾 / 进入小窗 / 离开刷流） */
    fun stopPreview() {
        val slot = previewSlot
        if (slotVideoIds[slot] == null && slotPlayers[slot].mediaItemCount == 0) {
            _previewFirstFrame.value = false
            return
        }
        clearSlot(slot)
        _previewFirstFrame.value = false
        Log.d(TAG, "preview STOP players=${activePlayerCount()}")
    }

    fun release() {
        tickerJob?.cancel()
        preloadStartJob?.cancel()
        pendingPreloads = emptyList()
        for (slot in 0 until SLOT_COUNT) {
            slotPlayers[slot].removeListener(slotListeners[slot])
            runCatching { slotPlayers[slot].release() }
        }
        for (i in 0 until MAX_PRELOAD_SLOTS) {
            runCatching { preloadPlayers[i]?.release() }
            preloadPlayers[i] = null
            preloadKeys[i] = null
        }
    }

    private fun startTicker() {
        tickerJob = scope.launch {
            while (true) {
                delay(200L)
                syncProgress()
                // 缓冲可能在 READY 之后才涨过阈值：空闲时低频检查一次门控，满足后自动启动挂起的预载
                if (!feedScrolling && pendingPreloads.isNotEmpty()) maybeStartPendingPreload()
            }
        }
    }

    private fun syncProgress() {
        _progress.value = PlaybackProgress(
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L,
            bufferedMs = player.bufferedPosition.takeIf { it != C.TIME_UNSET } ?: 0L
        )
    }

    private fun syncState() {
        // 出错后 ExoPlayer 转入 IDLE：保留 Error 状态直到下一次真正开始加载 / 角色升级，
        // 否则界面既没有失败提示也观察不到错误（v0.33.1 修复画面卡死无恢复）
        val sticky = stickyMainError
        if (sticky != null && player.playbackState == Player.STATE_IDLE) {
            _state.value = PlaybackState.Error(playbackErrorMessage(sticky))
            return
        }
        val next: PlaybackState = when (player.playbackState) {
            Player.STATE_IDLE -> PlaybackState.Idle
            Player.STATE_BUFFERING -> PlaybackState.Buffering
            Player.STATE_READY -> if (player.playWhenReady) PlaybackState.Playing else PlaybackState.Paused
            Player.STATE_ENDED -> PlaybackState.Ended
            else -> PlaybackState.Idle
        }
        _state.value = next
    }

    private fun aspectOf(videoSize: VideoSize): Float =
        if (videoSize.width > 0 && videoSize.height > 0) {
            (videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height).coerceIn(0.3f, 4f)
        } else {
            0f
        }

    private companion object {
        /** 播放器槽位数量：主 + 预览 + 保留 + 2 个来源待命槽位（角色可互换，实例固定不重建；低端只使用前 3 个）。 */
        const val SLOT_COUNT = 5

        /** 预载数组的物理上限（高端机 2 路）；实际允许路数由 [PlaybackTuning.preloadSlots] 决定。 */
        const val MAX_PRELOAD_SLOTS = 2

        /** 媒体缓存上限：保留最近若干条看过的视频片段（含预加载开头），同时不占用过多手机空间。 */
        const val MAX_CACHE_BYTES = 256L * 1024 * 1024

        const val TAG = "BiliFlowPlayback"
    }
}

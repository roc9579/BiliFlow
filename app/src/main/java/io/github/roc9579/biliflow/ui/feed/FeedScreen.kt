package io.github.roc9579.biliflow.ui.feed

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import io.github.roc9579.biliflow.util.AppLog as Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import io.github.roc9579.biliflow.data.FeedRepository
import io.github.roc9579.biliflow.data.FeedSource
import io.github.roc9579.biliflow.data.SettingsStore
import io.github.roc9579.biliflow.data.SampleFeedRepository
import io.github.roc9579.biliflow.data.remote.AccountProfile
import io.github.roc9579.biliflow.data.remote.AccountSession
import io.github.roc9579.biliflow.data.remote.BiliApiException
import io.github.roc9579.biliflow.data.remote.CredentialStore
import io.github.roc9579.biliflow.data.model.CustomFeedSpec
import io.github.roc9579.biliflow.data.model.DanmakuItem
import io.github.roc9579.biliflow.data.model.InteractionState
import io.github.roc9579.biliflow.data.model.PagePart
import io.github.roc9579.biliflow.data.model.PlayStreams
import io.github.roc9579.biliflow.data.model.QualityOption
import io.github.roc9579.biliflow.data.model.SeasonEpisode
import io.github.roc9579.biliflow.data.model.VideoItem
import io.github.roc9579.biliflow.player.PlaybackProgress
import io.github.roc9579.biliflow.player.PlaybackState
import io.github.roc9579.biliflow.player.PlayerController
import io.github.roc9579.biliflow.player.PreloadRequest
import io.github.roc9579.biliflow.player.SlotVideoStage
import io.github.roc9579.biliflow.player.VideoPlayer
import io.github.roc9579.biliflow.ui.components.AppIcons
import io.github.roc9579.biliflow.ui.components.FineSeekSensitivity
import io.github.roc9579.biliflow.ui.components.FrameThumbnailLoader
import io.github.roc9579.biliflow.ui.components.DanmakuLayer
import io.github.roc9579.biliflow.ui.components.LiquidGlassSurface
import io.github.roc9579.biliflow.ui.components.LocalGlassReduced
import io.github.roc9579.biliflow.ui.components.LoadingDots
import io.github.roc9579.biliflow.ui.components.VideoPlaceholder
import io.github.roc9579.biliflow.ui.components.VideoProgressBar
import io.github.roc9579.biliflow.ui.components.formatDurationMs
import io.github.roc9579.biliflow.ui.account.AccountSheet
import io.github.roc9579.biliflow.ui.library.LibraryScreen
import io.github.roc9579.biliflow.ui.account.AuthorSheet
import io.github.roc9579.biliflow.ui.drawer.DrawerSheet
import io.github.roc9579.biliflow.ui.search.SearchScreen
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens
import io.github.roc9579.biliflow.ui.theme.IosMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.koinInject
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 抖音式排版 + 液体玻璃控件 + 底部进度条：
 * 顶部胶囊来源栏、右侧竖排互动栏、左下作者与文案、底部细进度条；
 * 所有控件尺寸与间距按屏幕宽高比例计算。
 */
@Composable
fun FeedScreen(
    vm: FeedViewModel = viewModel(),
    accountSession: AccountSession = koinInject(),
    credentials: CredentialStore = koinInject(),
    pipMode: Boolean = false
) {
    // 唯一状态与播放器归属在 Activity 作用域 ViewModel；Composable 只读状态、只发事件
    val repository: FeedRepository = vm.repository
    val controller: PlayerController = vm.controller
    val settings: SettingsStore = vm.settings
    val gestureMachine = remember { GestureStateMachine() }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    fun onWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val caps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) } ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }
    // 显式播放状态机：UI 只读 ViewModel 的 PlayState，不再用组合布尔标志推断播放态
    val playState by vm.state.collectAsState()
    val rawPlaybackState by vm.rawState.collectAsState()
    /** 本次加载的新视频真实宽高比（0 = 尚未回调）；只用于校准布局，不直接驱动排版 */
    val loadAspect by controller.loadAspect.collectAsState()
    val firstFrameReady by controller.firstFrameRendered.collectAsState()
    /** 相邻页预览层（第二路静音播放器）是否已渲染出首帧 */
    val previewFirstFrame by controller.previewFirstFrameRendered.collectAsState()
    /** 当前主播放槽位：切源 / 前进翻页角色互换后变化，界面据此决定哪个槽位图层是主播放层 */
    val mainSlot by controller.mainSlot.collectAsState()
    /** 每个物理槽位是否已渲染首帧：来源待命槽位就绪后可直接作为真实视频图层随手指滑动入场 */
    val slotFrames by controller.slotFrames.collectAsState()

    var source by remember {
        mutableStateOf(
            runCatching { FeedSource.valueOf(settings.defaultSource) }
                .getOrDefault(FeedSource.RECOMMEND)
        )
    }
    val fallbackRepository = remember { SampleFeedRepository() }
    // 默认真实数据源；接口不可用 / 风控拦截时降级到离线示例，交互链路始终可用
    var activeRepository by remember { mutableStateOf<FeedRepository>(repository) }
    var feedItems by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { feedItems.size })
    // 切来源 / 恢复现场时先把「目标页」当作当前页：列表替换与滚动到位之间不会对中间页误触发播放加载
    var pendingPage by remember { mutableStateOf<Int?>(null) }
    // UX_SPEC §3「播放提前」：手指拖动 / 惯性滑动跨过半页即把播放目标切到下一页（未落定就起播）。
    // flingBehavior 已限定 PagerSnapDistance.atMost(1)——每次 fling 最多跨 1 页，跨过半页瞬间的
    // currentPage 就是落定目标，因此拖动与惯性阶段都在跨页瞬间推进 playbackPage：
    // 共享视频层的内容身份与视觉页同帧对齐，快速惯性滑动不再把上一条视频的画面骑在新页位置上（残帧）。
    // 帧预算（v0.30.0）：拖动状态 / 分页状态全部在 snapshotFlow 协程里观察，不在组合期读取
    // （combine collectIsDraggedAsState + LaunchedEffect key 会让根作用域在每次按下 / 过半页时重组）。
    var playbackPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(pagerState) {
        snapshotFlow {
            Triple(pagerState.isScrollInProgress, pagerState.settledPage, pagerState.currentPage)
        }.collect { (scrolling, settled, current) ->
            if (!scrolling) {
                playbackPage = settled
            } else if (current != playbackPage) {
                playbackPage = current
            }
        }
    }
    val currentPage = (pendingPage ?: playbackPage).coerceIn(0, (feedItems.size - 1).coerceAtLeast(0))
    val currentVideo = feedItems.getOrNull(currentPage)
    // 视觉页（「哪一页由共享视频层负责」）在分页内容 lambda 内计算（见 VerticalPager），
    // 避免在根作用域读取 pagerState.currentPage 导致跨过半页时整屏重组。
    var isLoading by remember { mutableStateOf(false) }
    /**
     * 冷启动首屏稳定加载态（v0.38.0）：首条视频首帧真正渲染前，用纯黑 + 加载动画覆盖
     * 占位封面与半成品文案，避免「刚打开先闪一下封面卡图、再切到视频」的闪屏；
     * 首帧就绪立即露出视频，最长兜底 5s 后自动放行（弱网 / 失败时仍能看到占位与提示）。
     */
    var coldStartHold by remember { mutableStateOf(true) }
    var loadedPage by remember { mutableStateOf(1) }
    var notice by remember { mutableStateOf<String?>(null) }
    // 登录态变化后重建当前流（关注流、点赞状态都依赖凭据）
    var accountVersion by remember { mutableStateOf(0) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showDrawer by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    /** 历史 / 稍后再看 / 收藏夹的有序视频卡片页；null 表示未打开 */
    var showLibrary by remember { mutableStateOf<CustomFeedSpec?>(null) }
    var showQuickActions by remember { mutableStateOf(false) }
    /** 功能面板「发弹幕」独立的输入弹层；视频详情半屏页已移除 */
    var showDanmakuInput by remember { mutableStateOf(false) }
    /** 左下详细简介是否展开（默认折叠，抖音式点击展开） */
    var captionExpanded by remember { mutableStateOf(false) }
    /** 每个视频的官方简介 / 发布时间 / 播放量，来自 view 接口 */
    val captionMeta = remember { mutableStateMapOf<String, VideoCaptionMeta>() }
    /** 每个视频的实时「xx 人正在看」文案，来自 /x/player/online/total */
    val onlineCounts = remember { mutableStateMapOf<String, String>() }
    /** 展开简介下方按需加载的官方相关推荐 */
    val relatedCache = remember { mutableStateMapOf<String, List<VideoItem>>() }
    /** 每个视频的话题标签（官方 tag 接口，简介页签打开时按需加载） */
    val videoTags = remember { mutableStateMapOf<String, List<String>>() }
    /** 长按点赞一键三连的蓄力进度（0..1） */
    var tripleCharge by remember { mutableFloatStateOf(0f) }
    var tripleCharging by remember { mutableStateOf(false) }
    var showAuthorSheet by remember { mutableStateOf<AuthorTarget?>(null) }
    /** 合并面板的评论页签是否展开（提前声明：切源手势需要读取它判断是否在面板打开态） */
    var showComments by remember { mutableStateOf(false) }
    // 来源 / 临时刷流切换：整页水平弹簧滑动；切换瞬间抓取当前视频帧作为旧页冻结底图，
    // 新页带内容从对应方向滑入覆盖并在其上方轻微视差，全程不露黑底、不闪清晰封面
    val feedEnter = remember { Animatable(0f) }
    var feedDir by remember { mutableIntStateOf(0) }
    // 推荐 / 关注 / 热门 三张来源卡片：横向 1:1 跟手拖动（0 表示未拖动）
    var sourceDragPx by remember { mutableFloatStateOf(0f) }
    var sourceDragTarget by remember { mutableStateOf<FeedSource?>(null) }
    var sourceDragDir by remember { mutableIntStateOf(0) }
    var sourceDragProgress by remember { mutableFloatStateOf(0f) }
    var sourceDragSwitching by remember { mutableStateOf(false) }
    /** 松手瞬间的水平速度（px/s）与轨道宽度：交接给切源弹簧作初速度，跟手不「先停再动」 */
    var sourceDragVelocity by remember { mutableFloatStateOf(0f) }
    var sourceDragWidthPx by remember { mutableFloatStateOf(0f) }
    /** 倍速胶囊是否展开（点击倍速按钮后向左弹出） */
    var showSpeedMenu by remember { mutableStateOf(false) }
    /** 长按进度条精细调节：长按触发后进入，松手保持，左右滑动调帧，点空白退出 */
    var fineActive by remember { mutableStateOf(false) }
    var fineFraction by remember { mutableFloatStateOf(0f) }

    /** 预览层负责的页索引（通常是 settledPage + 1）：主播放器接管当前页后才前移 */
    var previewPage by remember { mutableIntStateOf(1) }
    var feedSwitching by remember { mutableStateOf(false) }
    var showOutgoingBackdrop by remember { mutableStateOf(false) }
    var feedLoadedOnce by remember { mutableStateOf(false) }
    var outgoingVideo by remember { mutableStateOf<VideoItem?>(null) }
    /** 播放器槽位各自的画面 SurfaceView（M-3：视频槽位迁入原生舞台，槽位固定绑定，角色互换不换视图） */
    val slotSurfaces = remember { arrayOfNulls<View>(controller.slotCount) }
    /**
     * M-3 原生视频舞台：5 个固定槽位的 PlayerView（SurfaceView 直通合成）收进一个原生容器，
     * 轨道数学由下方帧循环同步到 View 属性（与旧 graphicsLayer 逐帧一致）；alpha 直接作用在
     * SurfaceView 上——RenderNode alpha 不传播到独立 HWC 层（v0.31.0 失败根因，探针已验证）。
     */
    val slotStage = remember {
        SlotVideoStage(context, controller.slotCount).apply {
            for (s in 0 until controller.slotCount) {
                setPlayer(s, controller.playerForSlot(s))
                slotSurfaces[s] = videoSurface(s)
            }
        }
    }
    /** PixelCopy 读回线程：SurfaceView 抓帧的回调固定落在后台 HandlerThread，不阻塞主线程 */
    val pixelCopyHandler = remember {
        val thread = HandlerThread("biliflow-pixelcopy", android.os.Process.THREAD_PRIORITY_BACKGROUND)
            .apply { start() }
        Pair(thread, Handler(thread.looper))
    }
    DisposableEffect(pixelCopyHandler) {
        onDispose { pixelCopyHandler.first.quitSafely() }
    }
    /** 切换瞬间冻结的旧视频帧（不依赖网络封面，避免重新加载造成黑帧） */
    var outgoingFrame by remember { mutableStateOf<ImageBitmap?>(null) }
    /** 来源切换期间新页使用虚化氛围占位（避免闪清晰大图）；竖向滑动切条则直接显示封面 / 冻结帧 */
    var sourceSwitchPlaceholder by remember { mutableStateOf(false) }
    /** 已加载刷流缓存：切换 Tab 先命中缓存；历史 / 稍后再看 / 收藏始终实时请求不入缓存 */
    val feedCache = remember { LinkedHashMap<FeedKey, List<VideoItem>>() }
    /** 正式来源卡片（推荐 / 关注 / 热门 各自一页）的 PageCardSnapshot：状态 + 小尺寸视觉快照，进程内常驻、不落盘 */
    val sourceCards = remember { mutableStateMapOf<FeedSource, PageCardSnapshot>() }
    /** 正式来源 → 当前承载该卡片真实画面的物理槽位（主槽位与待命槽位互换时同步更新） */
    val sourceSlotMap = remember { mutableMapOf<FeedSource, Int>() }
    /** 切源动画起点来源：待命槽位据此与当前来源做 1:1 反向轨道位移，落定后清空 */
    var transitionFromSource by remember { mutableStateOf<FeedSource?>(null) }
    /** 切回卡片时若离开前处于暂停态，本次加载完成后保持暂停，不擅自开始播放 */
    var pauseAfterCardRestore by remember { mutableStateOf(false) }
    /** 切源 MISS 回退任务：死待命槽位原地重载并互换的异步流程，主加载 effect 会等它完成再决定全量重载 */
    var sourceReloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    /** 待命槽位错峰加载锁：两个来源的预解码串行排队，避免冷启动解码风暴挤掉动画帧 */
    val standbyLoadGate = remember { kotlinx.coroutines.sync.Mutex() }
    /** 可观测：来源卡片快照命中 / 未命中次数（切源日志与首帧日志打印，便于改前改后对比） */
    var cardHitCount by remember { mutableIntStateOf(0) }
    var cardMissCount by remember { mutableIntStateOf(0) }
    /** 最近一次点击来源胶囊的时间戳：用于统计「切源 → 首帧」总耗时；0 表示没有进行中的切源 */
    var cardSwitchStartedAtMs by remember { mutableLongStateOf(0L) }
    /** 返回上层刷流时恢复的现场，命中后直接还原列表与滚动位置，不重新请求 */
    var restoringSnapshot by remember { mutableStateOf<FeedSnapshot?>(null) }
    var feedBackStack by remember { mutableStateOf<List<FeedSnapshot>>(emptyList()) }
    var lastAccountVersion by remember { mutableIntStateOf(accountVersion) }
    // M6：下一条播放地址预解析缓存、分 P 选集与当前分 P 序号
    var prefetchCache by remember { mutableStateOf(emptyMap<String, PlayStreams>()) }
    // 清晰度状态提前声明：切源角色互换时需要同步新来源主槽位的画质档位
    var qualityQn by remember { mutableStateOf(0) }
    var currentQn by remember { mutableStateOf(0) }
    var qualityOptions by remember { mutableStateOf(emptyList<QualityOption>()) }
    var pageParts by remember { mutableStateOf(emptyList<PagePart>()) }
    // M5 互动状态：登录态下从官方接口拉取，写操作后乐观更新，切视频时重置
    var interaction by remember { mutableStateOf(InteractionState()) }
    var coinedIds by remember { mutableStateOf(emptySet<String>()) }
    var favedIds by remember { mutableStateOf(emptySet<String>()) }
    // 分 P 选集：非 0 时用该 cid 重新解析同一 BV 的播放地址
    var partCid by remember { mutableStateOf(0L) }
    // M7 不感兴趣：本地跳过集合
    var dislikedIds by remember { mutableStateOf(emptySet<String>()) }
    /** 从搜索结果 / 作者页进入刷流时，加载完成后定位到被点击的那条视频。 */
    var pendingScrollVideoId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(feedItems, pendingScrollVideoId) {
        val target = pendingScrollVideoId ?: return@LaunchedEffect
        val index = feedItems.indexOfFirst { it.id == target }
        if (index >= 0) {
            pendingPage = index
            try {
                pagerState.scrollToPage(index)
            } finally {
                playbackPage = index
                pendingPage = null
            }
            pendingScrollVideoId = null
        }
    }
    /** 每个正式来源上次停留的页索引：推荐 / 关注 / 热门来回切时回到原视频而不是第一条 */
    val feedIndexMemory = remember { mutableMapOf<FeedKey, Int>() }
    /** 本次会话看过的视频的播放会话（地址 / 画质 / 精确进度）：滑回或切回来源时直接续播不重新加载 */
    val playbackMemory = remember { mutableMapOf<String, PlaybackMemory>() }
    /** 当前播放器已经加载（或正在加载）的视频 id：与页面条目不一致时一律先显示占位画面 */
    var playbackVideoId by remember { mutableStateOf<String?>(null) }
    /** 每个视频最近一次离开时的画面帧：返回该视频时作为占位帧，视觉上像从未离开 */
    val lastFrames = remember { mutableStateMapOf<String, ImageBitmap>() }
    /**
     * 首帧级占位：每条视频的第一帧真实画面（未访问过的来源首条由后台 MediaMetadataRetriever 预取，
     * 已访问的由播放首帧 / 切走冻结帧补齐）。切源、跟手切源、相邻页占位优先用它——
     * 构图与真实视频完全一致（同一宽高比、同一画面），不再用模糊的 16:9 封面裁切。
     */
    val firstFrames = remember { mutableStateMapOf<String, ImageBitmap>() }
    /**
     * 首帧抓取的单飞闸与失败备忘（v0.33.1）：每条视频抓首帧要起一个 MediaMetadataRetriever
     * （OP8 实测 setDataSource 0.3–2.6s、还会抢解码器/网络），连滑时旧实现每页并发抓两条 +
     * 进度条 warmUp 再起一条 → 十几个 MMR 同时跑，把旧机主线程拖进卡顿甚至 ANR。
     * 现在全局只允许一路在跑（抢不到就放弃、由封面占位兜底），失败过的视频本会话不再重试。
     */
    val firstFrameGate = remember { java.util.concurrent.Semaphore(1) }
    val firstFrameFailed = remember {
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    }
    /** 从历史 / 稍后再看 / 收藏夹卡片进入刷流时记录入口，返回时先回到卡片页而不是主页 */
    var libraryReturn by remember { mutableStateOf<CustomFeedSpec?>(null) }
    /** 个人内容卡片页退出后，等 push 收回动画结束再唤出侧边栏（避免底层视频流视差冲突） */
    var pendingDrawerAfterPush by remember { mutableStateOf(false) }
    /** 主播放器当前实际承载的视频键（id + 分 P）：返回同一视频时跳过重载与首帧重置 */
    var loadedPlaybackKey by remember { mutableStateOf("") }
    /** 主播放器瞬时错误自愈（v0.33.1）：重载触发计数与本次视频已重试次数 */
    var playbackRetryNonce by remember { mutableIntStateOf(0) }
    var playbackRetryCount by remember { mutableIntStateOf(0) }
    /** 大页面遮挡期间冻结当前视频真实画面，避免暂停时 TextureView 被遮挡后露出黑帧 */
    var overlayFreeze by remember { mutableStateOf(false) }
    /** 用户正在拖动翻页：期间冻结进度记忆，保证记住的进度与抓到的画面帧一致 */
    var isPagerDragging by remember { mutableStateOf(false) }
    /**
     * 页面排版使用的视频宽高比（宽 / 高）。切页时先取新视频「已知比例」（解析过的流宽高 / 历史记忆），
     * 未知则沿用上一页比例；新视频真实尺寸回调（[loadAspect]）到达后再校准。
     * 这样切页瞬间排版不会因为共享播放器尺寸未知而回退 16:9（画面变横条、文案整页上跳）。
     */
    var layoutAspect by remember { mutableFloatStateOf(0f) }
    /** 每条视频已知的真实宽高比（来自解析结果或 onVideoSizeChanged），供再次滑到 / 切回时一步到位排版 */
    val knownAspects = remember { mutableStateMapOf<String, Float>() }
    /** 临时刷流来源：搜索结果 / UP 主投稿 / 历史 / 稍后再看 / 收藏夹；null 表示三源正式流。 */
    var customFeed by remember { mutableStateOf<CustomFeedSpec?>(null) }
    /** 顶栏胶囊当前高亮的来源：仅在内容真正切换的那一帧更新，与整页推入同一条弹簧同起同止 */
    var pillSource by remember { mutableStateOf(source) }
    // 上一次的正式来源与是否处于临时刷流，用于计算切换方向（首次加载不播放退出动画）
    var lastSource by remember { mutableStateOf(source) }
    var lastWasCustom by remember { mutableStateOf(customFeed != null) }
    val profile by produceState<AccountProfile?>(initialValue = null, showDrawer, accountVersion) {
        if (showDrawer) value = try { accountSession.profile() } catch (e: Exception) { null }
    }
    val scope = rememberCoroutineScope()

    /**
     * 把封面按与 VideoPlaceholder 完全一致的降采样尺寸请求进 Coil 内存缓存，切页 / 切来源时即时可见。
     * 预取当前页前后若干张（[PlaybackTuning.prefetchCoverLimit] = 3），避免多张大 Bitmap 同时占内存。
     */
    fun prefetchCovers(videos: List<VideoItem>) {
        val loader = SingletonImageLoader.get(context)
        val tuning = controller.tuning
        val coverSize = Size(tuning.coverRequestWidthPx, tuning.coverTargetHeightPx)
        videos.take(tuning.prefetchCoverLimit).forEach { video ->
            val url = video.coverUrl.takeIf { it.isNotBlank() } ?: return@forEach
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(url)
                    .size(coverSize)
                    .build()
            )
        }
    }

    /**
     * 登记首帧级占位图（LRU 上限 [MAX_FIRST_FRAMES]）：每张是 1/4 屏位图（1440p 屏 ≈1.1MB），
     * 无上限会随刷流累积——反复切源 / 长刷后堆里几十上百 MB 位图，GC 越来越频繁，卡顿明显递增。
     * 淘汰时优先保留刚登记的一条，其余按进入顺序淘汰。
     */
    fun rememberFirstFrame(videoId: String, frame: ImageBitmap) {
        firstFrames.remove(videoId)
        firstFrames[videoId] = frame
        while (firstFrames.size > MAX_FIRST_FRAMES) {
            val evict = firstFrames.keys.firstOrNull { it != videoId }
                ?: firstFrames.keys.firstOrNull()
                ?: break
            firstFrames.remove(evict)
        }
    }

    /**
     * 后台抓取一条视频的首帧（1/3 屏宽小图）作为首帧级占位：先用已解析的 videoUrl 走
     * [android.media.MediaMetadataRetriever]（仅读首帧关键帧，不建解码器 / Player），
     * 失败或本地示例直接返回 null，由封面占位兜底。不阻塞主线程、不影响播放。
     */
    suspend fun grabFirstFrame(video: VideoItem, streams: PlayStreams?): ImageBitmap? {
        if (firstFrames.containsKey(video.id) || firstFrameFailed.contains(video.id)) return null
        val url = streams?.videoUrl?.takeIf { it.isNotEmpty() } ?: return null
        // 全局单飞：已有抓帧在跑就直接放弃（封面 / 冻结帧占位兜底），不堆积 MMR 线程
        if (!firstFrameGate.tryAcquire()) return null
        // 复用长按帧预览的取帧器：标准 Chrome UA + Referer、setDataSource 2.6s 超时保护，
        // 避免裸 MediaMetadataRetriever 在 CDN 上长时间卡住预取协程（曾导致切源预取被拖慢数秒）
        val loader = FrameThumbnailLoader(url)
        val bitmap = try {
            withTimeoutOrNull(2_600L) { loader.frameAt(0L, 180, exact = false) }
        } finally {
            // release 是原生销毁调用：放 IO 线程且不可取消，绝不占主线程（本协程由主线程 scope 发起）
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                runCatching { loader.release() }
            }
            firstFrameGate.release()
        }
        if (bitmap != null) {
            rememberFirstFrame(video.id, bitmap)
            Log.d(TAG_PERF, "firstFrameGrab video=${video.id} size=${bitmap.width}x${bitmap.height}")
        } else {
            if (firstFrameFailed.size < 64) firstFrameFailed.add(video.id)
            Log.d(TAG_PERF, "firstFrameGrab FAILED video=${video.id}")
        }
        return bitmap
    }

    /**
     * 抓取当前正在渲染的视频帧作为占位底图（冻结帧）。
     *
     * M-3：槽位画面为 SurfaceView，走 PixelCopy 后台读回（回调线程固定 [pixelCopyHandler]），
     * 主线程只做非阻塞发起；TextureView 分支保留（PiP 场景 / 未来回退用）。
     * - 读回与亮度检测全部放到 [Dispatchers.Default] 后台线程，主线程不再同步阻塞；
     * - 统一 1/4 下采样，绝不抓全分辨率；
     * - 抓帧耗时 / 分辨率 / 成败写入 logcat（tag `BiliFlowPlayback`），用于真机前后对比。
     * 恢复操作：SurfaceView 不可用、未就绪或抓帧异常只返回 null，由降采样封面占位兜底，
     * 不影响播放，也绝不重建 Player 或 PlayerView。
     */
    suspend fun captureCurrentFrame(): ImageBitmap? {
        val tuning = controller.tuning
        if (!tuning.captureFrames) return null
        val surface = slotSurfaces.getOrNull(controller.currentMainSlot) ?: return null
        val srcWidth = surface.width
        val srcHeight = surface.height
        if (srcWidth <= 0 || srcHeight <= 0) return null
        val start = android.os.SystemClock.uptimeMillis()
        val frameWidth = (srcWidth / tuning.freezeFrameDivisor).coerceAtLeast(1)
        val frameHeight = (srcHeight / tuning.freezeFrameDivisor).coerceAtLeast(1)
        // 150ms 超时保护：极端情况下读回阻塞就放弃本帧（返回 null 由降采样封面兜底），
        // 不拖慢切来源 / 抽屉等转场；后台线程上的读回自行结束，不会触碰主 Player。
        val frame = withTimeoutOrNull(150L) {
            withContext(Dispatchers.Default) {
                runCatching {
                    val bitmap = when (surface) {
                        is TextureView -> {
                            if (!surface.isAvailable) return@runCatching null
                            surface.getBitmap(frameWidth, frameHeight) ?: return@runCatching null
                        }
                        is SurfaceView -> {
                            val sv: SurfaceView = surface
                            val copyHandler: Handler = pixelCopyHandler.second
                            val dst = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
                            // PixelCopy.request(SurfaceView) 从主线程发起（非阻塞），回调落在后台 HandlerThread
                            val result = withContext(Dispatchers.Main) {
                                suspendCoroutine<Int> { cont ->
                                    val listener = PixelCopy.OnPixelCopyFinishedListener { code ->
                                        cont.resume(code)
                                    }
                                    try {
                                        PixelCopy.request(sv, dst, listener, copyHandler)
                                    } catch (_: Throwable) {
                                        cont.resume(PixelCopy.ERROR_UNKNOWN)
                                    }
                                }
                            }
                            if (result != PixelCopy.SUCCESS) {
                                dst.recycle()
                                return@runCatching null
                            }
                            dst
                        }
                        else -> return@runCatching null
                    }
                    // 视频层尚未就绪 / 刚切页时可能返回全黑位图：
                    // 抽样检测整体亮度，全黑就当作抓帧失败，改用已预取的降采样封面兜底，避免黑底
                    var luminance = 0L
                    var samples = 0
                    for (sy in 0 until 6) {
                        val y = (frameHeight - 1) * (sy * 2 + 1) / 12
                        for (sx in 0 until 6) {
                            val x = (frameWidth - 1) * (sx * 2 + 1) / 12
                            val pixel = bitmap.getPixel(x, y)
                            luminance += ((pixel shr 16) and 0xFF) + ((pixel shr 8) and 0xFF) + (pixel and 0xFF)
                            samples += 3
                        }
                    }
                    if (samples == 0 || luminance / samples < 12) {
                        bitmap.recycle()
                        null
                    } else {
                        bitmap.asImageBitmap()
                    }
                }.getOrNull()
            }
        }
        Log.d(
            TAG_PERF,
            "captureFrame ok=${frame != null} kind=${surface.javaClass.simpleName} " +
                "size=${frameWidth}x${frameHeight} costMs=${android.os.SystemClock.uptimeMillis() - start} " +
                "thread=Default"
        )
        return frame
    }

    /** 记录视频当前播放进度（原地更新，不触发重组）；超过 24 条时淘汰最早的其它视频。 */
    fun rememberVideoProgress(videoId: String, positionMs: Long, durationMs: Long) {
        val old = playbackMemory[videoId] ?: PlaybackMemory()
        playbackMemory[videoId] = old.copy(
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L)
        )
        if (playbackMemory.size > 24) {
            playbackMemory.keys.firstOrNull { it != videoId }?.let { playbackMemory.remove(it) }
        }
    }

    /**
     * 清掉某条视频的全部播放地址缓存（ViewModel 内存 / 磁盘、预取缓存、会话播放记忆里的 streams），
     * 让下一次加载重新解析新鲜签名 URL（v0.35.0）。旧版错误重试只清了 VM / 预取缓存，
     * 而主加载回退路径优先复用 playbackMemory.streams —— 重试拿到的仍是同一批失效 / 坏节点地址，
     * 5 次退避全部失败后停在「Source error」。
     */
    fun forgetPlayUrls(video: VideoItem) {
        vm.invalidatePlayUrl(video)
        prefetchCache = prefetchCache - video.id
        playbackMemory[video.id]?.let { mem ->
            if (mem.streams != null) playbackMemory[video.id] = mem.copy(streams = null)
        }
    }

    /** 记住某条视频最近一帧画面，作为再次滑回时的占位帧（上限 [PlaybackTuning.maxFreezeFrames] = 6 条）。 */
    fun storeLastFrame(videoId: String, frame: ImageBitmap?) {
        if (frame == null) return
        lastFrames.remove(videoId)
        lastFrames[videoId] = frame
        val maxFrames = controller.tuning.maxFreezeFrames
        while (lastFrames.size > maxFrames) lastFrames.remove(lastFrames.keys.first())
    }

    /** 离开当前视频前保存：精确进度 + 当前画面帧（后台线程下采样抓帧，不阻塞主线程）。 */
    suspend fun saveCurrentVideoSnapshot(video: VideoItem?) {
        if (video == null) return
        val player = controller.player
        rememberVideoProgress(video.id, player.currentPosition, player.duration.takeIf { it > 0L } ?: 0L)
        storeLastFrame(video.id, captureCurrentFrame())
    }

    /** 把分页滚到指定页，并在这期间把目标页视为当前页（见 pendingPage）。 */
    suspend fun scrollPagerTo(index: Int) {
        pendingPage = index
        try {
            pagerState.scrollToPage(index)
        } finally {
            playbackPage = index
            pendingPage = null
        }
    }

    /** 共享媒体缓存的稳定 key：同一视频 / 分 P / 清晰度的播放地址即使重新解析签名变化，也命中同一份缓存。 */
    fun streamCacheKey(video: VideoItem, streams: PlayStreams): String =
        "${video.bvid}_${video.cid}_${streams.currentQn}"

    fun currentFeedKey(): FeedKey = customFeed?.let { FeedKey.Custom(it) } ?: FeedKey.Source(source)

    fun cacheFeed(key: FeedKey, items: List<VideoItem>) {
        // 历史 / 稍后再看 / 收藏与官方账号实时同步，每次进入都重新请求，不写入本地缓存
        if (key is FeedKey.Custom && key.spec in setOf(
                CustomFeedSpec.History, CustomFeedSpec.WatchLater, CustomFeedSpec.Favorites
            )
        ) return
        feedCache.remove(key)
        feedCache[key] = items
        while (feedCache.size > 6) feedCache.remove(feedCache.keys.first())
    }

    suspend fun fetchPage(page: Int): List<VideoItem> {
        val list = (customFeed?.let { activeRepository.feedCustom(it, page) }
            ?: activeRepository.feed(source, page)).filter { it.id !in dislikedIds }
        if (page == 1) {
            cacheFeed(currentFeedKey(), list)
            prefetchCovers(list.take(3))
        }
        return list
    }

    suspend fun loadPage(page: Int, reset: Boolean) {
        if (!reset && isLoading) return
        isLoading = true
        try {
            val list = fetchPage(page)
            if (reset) {
                feedItems = list.distinctBy { it.id }
                scrollPagerTo(0)
            } else {
                val seen = feedItems.mapTo(HashSet()) { it.id }
                feedItems = feedItems + list.filter { it.id !in seen }
            }
            loadedPage = page
            if (reset) notice = null
        } catch (e: Exception) {
            val message = e.message ?: "内容加载失败"
            if (e is BiliApiException && e.code == -101) {
                // 需要登录的来源（关注流 / 个人内容）不降级到离线示例，直接引导登录
                notice = message
                showAccountSheet = true
                if (customFeed == null) source = FeedSource.RECOMMEND
                else customFeed = null
            } else if (reset && feedItems.isEmpty() && customFeed == null && source == FeedSource.RECOMMEND) {
                // 推荐流只用官方 App 首页推荐流（v0.38.0）：接口异常时不混入离线示例 / Web 推荐，
                // 保留空列表并提示稍后重试，避免看到与官方 App 推荐无关的内容
                notice = "推荐加载失败，请稍后重试：$message"
            } else if (reset && feedItems.isEmpty()) {
                activeRepository = fallbackRepository
                feedItems = fallbackRepository.feed(source, 1)
                notice = "接口不可用，已切换到离线示例：$message"
            } else {
                notice = message
            }
        } finally {
            isLoading = false
        }
    }

    /** 切换前保存当前刷流现场，供返回时原样恢复。 */
    fun pushFeedSnapshot() {
        val snap = FeedSnapshot(currentFeedKey(), feedItems, loadedPage, currentPage)
        feedBackStack = (feedBackStack + snap).takeLast(12)
    }

    /** 进入临时刷流（搜索 / 作者 / 历史 / 稍后再看 / 收藏 / 相关）：记录来源现场，返回时可回到原处。 */
    fun openCustomFeed(spec: CustomFeedSpec, scrollToVideoId: String? = null) {
        if (currentFeedKey() == FeedKey.Custom(spec)) return
        libraryReturn = null
        pendingScrollVideoId = scrollToVideoId
        pushFeedSnapshot()
        customFeed = spec
    }

    /**
     * 从历史 / 稍后再看 / 收藏夹卡片页点击某条视频：把整份有序列表直接带入刷流，
     * 定位到被点条目并返回该列表的已加载页数，供继续按官方顺序翻页；同时入栈保存原现场。
     */
    fun openLibraryStream(
        spec: CustomFeedSpec,
        items: List<VideoItem>,
        videoId: String,
        loadedPage: Int
    ) {
        val ordered = items.filter { it.id !in dislikedIds }
        val index = ordered.indexOfFirst { it.id == videoId }.coerceAtLeast(0)
        pushFeedSnapshot()
        restoringSnapshot = FeedSnapshot(FeedKey.Custom(spec), ordered, loadedPage, index)
        pendingScrollVideoId = null
        libraryReturn = spec
        customFeed = spec
        showLibrary = null
    }

    /** 从临时刷流返回：按栈逐层回到进入前的来源与滚动位置；从个人内容卡片页进入的则先回到该卡片页。 */
    fun popFeedSnapshot() {
        val returnToLibrary = libraryReturn
        libraryReturn = null
        val target = feedBackStack.lastOrNull()
        if (target == null) {
            customFeed = null
            if (returnToLibrary != null) showLibrary = returnToLibrary
            return
        }
        feedBackStack = feedBackStack.dropLast(1)
        restoringSnapshot = target
        customFeed = (target.key as? FeedKey.Custom)?.spec
        source = (target.key as? FeedKey.Source)?.source ?: source
        // 历史 / 稍后再看 / 收藏夹：返回时先回到入口卡片页（底层同步还原为主页现场，关闭卡片页即回主页）
        if (returnToLibrary != null) showLibrary = returnToLibrary
    }

    /**
     * 历史 / 稍后再看 / 收藏夹从侧边栏进入，返回时回到侧边栏菜单，
     * 与官方 B 站完全一致：抽屉先在卡片页下方展开，卡片页再按搜索页同款 push 弹簧向右收回，
     * 全程不先露出裸视频流；底层视频流保持原位、不重载、不黑屏。
     */
    fun closeLibraryToDrawer() {
        if (showLibrary == null) {
            pendingDrawerAfterPush = false
            showDrawer = true
            return
        }
        showDrawer = true
        pendingDrawerAfterPush = true
        showLibrary = null
    }

    fun selectSource(next: FeedSource) {
        if (customFeed == null && source == next) return
        // 点击胶囊即开始计时：「切源 → 首帧」总耗时（含快照贴回与弹簧转场）在首帧回调里统一打印
        if (customFeed == null && source != next) cardSwitchStartedAtMs = SystemClock.uptimeMillis()
        // 未登录点击关注流时直接引导登录，避免顶部胶囊先滑到关注再弹回推荐
        if (next == FeedSource.FOLLOWING && !activeRepository.isLoggedIn) {
            notice = "关注流需要登录后才能使用"
            showAccountSheet = true
            return
        }
        customFeed = null
        source = next
    }

    /** 运行时读取的最新值，避免 pointerInput 闭包过期 */
    val canSwipeSource by rememberUpdatedState(
        if (customFeed != null || feedSwitching || showDrawer || showSearch || showLibrary != null ||
            showComments || captionExpanded || showQuickActions || showAccountSheet || showAuthorSheet != null ||
            showSpeedMenu || fineActive
        ) false else true
    )
    val loggedInState by rememberUpdatedState(activeRepository.isLoggedIn)
    // 推荐 / 关注 / 热门 三张卡片：水平 1:1 跟手拖动（Initial 阶段观察，横向为主才消费；
    // 竖向滑动不消费交回 VerticalPager，点击/长按也不受影响）
    val sourceSwipeModifier = Modifier.pointerInput(source, activeRepository.isLoggedIn) {
        val widthPx = size.width.toFloat().coerceAtLeast(1f)
        awaitEachGesture {
            val velocityTracker = VelocityTracker()
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!canSwipeSource) return@awaitEachGesture
            var decided = 0
            var dir = 0
            var target: FeedSource? = null
            var startedAt = SystemClock.uptimeMillis()
            var lastDx = 0f
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                velocityTracker.addPosition(change.uptimeMillis, change.position)
                if (!change.pressed) {
                    if (decided == 1 && target != null) {
                        val progress = abs(lastDx) / widthPx
                        val elapsed = (SystemClock.uptimeMillis() - startedAt).coerceAtLeast(1L)
                        val speed = lastDx * 1000f / elapsed
                        val releaseVx = runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
                        if (progress > 0.22f || abs(speed) > 680f) {
                            // 松手过阈值：冻结当前位置，交给 selectSource → feedEnter 从当前进度与速度接续
                            sourceDragProgress = progress.coerceIn(0f, 1f)
                            sourceDragVelocity = releaseVx
                            sourceDragWidthPx = widthPx
                            sourceDragTarget = target
                            sourceDragDir = dir
                            sourceDragSwitching = true
                            selectSource(target)
                        } else {
                            // 未过阈值：回弹把松手速度交接给弹簧，方向连贯、不「先停住再弹回」
                            scope.launch {
                                val anim = Animatable(sourceDragPx)
                                anim.animateTo(0f, IosMotion.TabSpring, initialVelocity = releaseVx) { sourceDragPx = value }
                                sourceDragTarget = null
                            }
                        }
                    }
                    break
                }
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (decided == 0) {
                    if (abs(dx) > viewConfiguration.touchSlop || abs(dy) > viewConfiguration.touchSlop) {
                        // 竖向为主：不消费，交回 VerticalPager 翻页
                        if (abs(dy) > abs(dx)) break
                        val d = if (dx < 0f) 1 else -1
                        val next = FeedSource.entries.getOrNull(source.ordinal + d) ?: break
                        // 关注流需要登录：不允许横滑进入，交回（点击时再走登录引导）
                        if (next == FeedSource.FOLLOWING && !loggedInState) break
                        decided = 1
                        dir = d
                        target = next
                        startedAt = SystemClock.uptimeMillis()
                    }
                }
                if (decided == 1) {
                    change.consume()
                    lastDx = dx.coerceIn(-widthPx, widthPx)
                    sourceDragTarget = target
                    sourceDragDir = dir
                    sourceDragPx = lastDx
                }
            }
        }
    }

    LaunchedEffect(source, accountVersion, customFeed) {
        activeRepository = repository
        if (accountVersion != lastAccountVersion) {
            // 登录态变化后清空缓存，关注流 / 互动状态重新拉取
            feedCache.clear()
            lastAccountVersion = accountVersion
        }
        val key = currentFeedKey()
        val isCustom = customFeed != null
        // 切换前所在的正式来源键（lastSource / lastWasCustom 还未被覆盖），用于保存离开时的页索引与卡片现场
        val previousKey: FeedKey? = if (!lastWasCustom) FeedKey.Source(lastSource) else null
        val previousSource: FeedSource? = if (!lastWasCustom) lastSource else null
        // 切换方向：+1 新页从右侧滑入（更靠右的标签 / 进入临时刷流），-1 从左侧滑入，0 原地刷新
        val direction = when {
            !feedLoadedOnce -> 0
            isCustom && !lastWasCustom -> 1
            !isCustom && lastWasCustom -> -1
            !isCustom -> (source.ordinal - lastSource.ordinal).coerceIn(-1, 1)
            else -> 0
        }
        lastSource = source
        lastWasCustom = isCustom
        // 返回上层刷流：直接还原列表与位置，不重载、不黑屏
        val restore = restoringSnapshot
        restoringSnapshot = null
        if (restore != null) {
            showOutgoingBackdrop = false
            outgoingVideo = null
            outgoingFrame = null
            pillSource = source
            feedItems = restore.items
            loadedPage = restore.loadedPage
            scrollPagerTo(restore.scrollIndex.coerceIn(0, (restore.items.size - 1).coerceAtLeast(0)))
            feedEnter.snapTo(0f)
            feedSwitching = false
            return@LaunchedEffect
        }
        if (!feedLoadedOnce) {
            loadPage(1, reset = true)
            feedLoadedOnce = true
            // 空闲时后台预取另外两个来源的首屏、首条播放地址与首帧级占位：
            // 每个来源独立协程并行预取（一个源慢 / 失败不拖累另一个），失败自动重试一次；
            // 首次点其它标签也能立刻起动画、立刻出首帧，不再等网络解析
            scope.launch {
                FeedSource.entries
                    .filter { other ->
                        other != source && !(other == FeedSource.FOLLOWING && !activeRepository.isLoggedIn)
                    }
                    .forEach { other ->
                        launch {
                            val key = FeedKey.Source(other)
                            repeat(2) { attempt ->
                                val cachedList = feedCache[key]
                                val cachedFirstId = cachedList?.firstOrNull()?.id
                                if (cachedFirstId != null && prefetchCache.containsKey(cachedFirstId)) return@repeat
                                try {
                                    val list = cachedList ?: activeRepository.feed(other, 1)
                                        .filter { it.id !in dislikedIds }
                                        .also { if (it.isNotEmpty()) cacheFeed(key, it) }
                                    if (list.isNotEmpty()) {
                                        prefetchCovers(list.take(3))
                                        list.firstOrNull()?.takeIf { it.localResId == null && it.bvid.isNotEmpty() }?.let { first ->
                                            vm.playUrl(first, 0L, settings.defaultQuality)?.let { streams ->
                                                prefetchCache = prefetchCache + (first.id to streams)
                                                streams.aspectRatio.takeIf { it > 0f }?.let { knownAspects[first.id] = it }
                                                // 后台预热首条开头字节到共享磁盘缓存（不占播放器）：
                                                // 切到该来源时预览播放器直接命中缓存起播，首帧不再等网络；
                                                // 同时抓首帧级占位：切源 / 横拖时卡片直接显示真实画面
                                                val cacheKey = streamCacheKey(first, streams)
                                                controller.warmCache(
                                                    streams = streams,
                                                    cacheKey = cacheKey,
                                                    maxBytes = 1_000_000L
                                                )
                                                val grabbedFrame = grabFirstFrame(first, streams) ?: firstFrames[first.id]
                                                // 常驻待命槽位：把另外两张来源卡片的当前视频预解码到首帧并静音暂停，
                                                // 切到该来源时直接将已渲染 TextureView 升为主播放，无占位 / 无重载。
                                                // 错峰：等主播放首帧渲染完成后再串行加载（间隔 500ms），
                                                // 避免冷启动「主播放 + 2 待命 + 预载」同时抢解码器把动画挤掉帧
                                                withTimeoutOrNull(8_000L) {
                                                    controller.firstFrameRendered.first { it }
                                                }
                                                standbyLoadGate.lock()
                                                try {
                                                    val standby = controller.standbySlots()
                                                        .firstOrNull { controller.videoIdInSlot(it) == null }
                                                    if (standby != null) {
                                                        sourceSlotMap[other] = standby
                                                        controller.loadStandby(
                                                            slot = standby,
                                                            videoId = first.id,
                                                            streams = streams,
                                                            cacheKey = cacheKey,
                                                            title = first.title,
                                                            author = "@${first.author}",
                                                            startPositionMs = settings.savedProgress(first.bvid)
                                                                .takeIf { it > 5_000L && (first.durationSec <= 0 || it < first.durationSec * 900L) }
                                                                ?: 0L
                                                        )
                                                        delay(500L)
                                                    }
                                                } finally {
                                                    standbyLoadGate.unlock()
                                                }
                                                sourceCards.putIfAbsent(
                                                    other,
                                                    PageCardSnapshot(
                                                        source = other,
                                                        items = list,
                                                        loadedPage = 1,
                                                        index = 0,
                                                        bvid = first.id,
                                                        positionMs = 0L,
                                                        qn = 0,
                                                        wasPlaying = true,
                                                        frame = grabbedFrame
                                                    )
                                                )
                                                Log.d(TAG_PERF, "prefetch source=${other.label} first=${first.id}")
                                            }
                                        }
                                    }
                                } catch (_: Exception) {
                                    // 预取失败稍后重试；仍失败则正常切换时再请求
                                }
                                if (attempt == 0 && !prefetchCache.containsKey(feedCache[key]?.firstOrNull()?.id.orEmpty())) {
                                    delay(900L)
                                }
                            }
                        }
                    }
            }
            return@LaunchedEffect
        }
        if (direction == 0) {
            // 同页刷新（如登录态变化）：保留当前画面，有缓存才替换
            pillSource = source
            feedCache[key]?.let { cached ->
                feedItems = cached
                scrollPagerTo(0)
                loadedPage = 1
            } ?: loadPage(1, reset = true)
            return@LaunchedEffect
        }
        feedSwitching = true
        try {
            // 当前真正正在看的视频（而非列表第一条），作为旧页底图信息；进度 / 播放态先快照下来
            val prevVideo = feedItems.getOrNull(currentPage)
            val prevPosition = controller.player.currentPosition
            val prevDuration = controller.player.duration.takeIf { it > 0L } ?: 0L
            val prevWasPlaying = controller.player.playWhenReady
            feedDir = direction
            // 抓旧页画面帧（后台线程 ≤1/4 下采样读回，≤120ms 超时）与切源并行：不阻塞预览视频起播，
            // 抓帧结果只用于底图 / 快照 / 首帧级占位，晚到时无缝替换
            val frameDeferred = scope.async { captureCurrentFrame() }
            // 离开正式来源卡片：先把当前卡片封成 PageCardSnapshot 存内存（列表 / 页码 / 停留视频 /
            // 精确进度 / 画质 / 播放态 + 已知画面帧），抓帧完成后再补上最新帧
            if (previousSource != null) {
                prevVideo?.let { prev -> rememberVideoProgress(prev.id, prevPosition, prevDuration) }
                sourceCards[previousSource] = PageCardSnapshot(
                    source = previousSource,
                    items = feedItems,
                    loadedPage = loadedPage,
                    index = currentPage,
                    bvid = prevVideo?.bvid.orEmpty(),
                    positionMs = prevPosition,
                    qn = playbackMemory[prevVideo?.id]?.currentQn ?: 0,
                    wasPlaying = prevWasPlaying,
                    frame = prevVideo?.let { lastFrames[it.id] ?: firstFrames[it.id] }
                )
            }
            // 切回已访问过的卡片：直接用离开时的 PageCardSnapshot 恢复（列表 / 页码 / 停留视频 / 视觉快照），
            // 不重新请求首屏、不重新解析已缓存 playUrl、不抓新大帧、不重建 Player；
            // 快照缺失（首次进入 / 进程回收）才走缓存或首屏请求，且占位只用小尺寸封面
            val card = if (!isCustom && previousSource != null) sourceCards[source] else null
            if (card != null) cardHitCount++ else cardMissCount++
            Log.d(
                TAG_PERF,
                "cardSwitch source=${source.label} hit=${card != null} frame=${card?.frame != null} " +
                    "index=${card?.index ?: -1} bvid=${card?.bvid.orEmpty()} " +
                    "hits=$cardHitCount misses=$cardMissCount players=${controller.activePlayerCount()}"
            )
            val list = card?.items ?: feedCache[key] ?: try {
                fetchPage(1)
            } catch (e: Exception) {
                val message = e.message ?: "内容加载失败"
                notice = message
                if (e is BiliApiException && e.code == -101) {
                    showAccountSheet = true
                    if (customFeed == null) source = FeedSource.RECOMMEND else customFeed = null
                }
                null
            }
            if (list != null) {
                // 卡片现场优先（含已加载的多页），首次进入才回落到缓存 / 第一条
                val scrollTarget = pendingScrollVideoId
                    ?.let { id -> list.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
                val targetIndex = scrollTarget
                    ?: (card?.index ?: (if (key is FeedKey.Source) feedIndexMemory[key] else null))
                        ?.coerceIn(0, (list.size - 1).coerceAtLeast(0))
                    ?: 0
                val targetVideo = list.getOrNull(targetIndex)
                // ===== 抖音式无感切源：先把目标来源已解码的待命槽位升为主播放，再启动页面滑入 =====
                // 三张来源卡片的当前视频在启动时就分别由固定槽位预解码到首帧并静音暂停，
                // 离开某来源时旧主槽位又带着真实进度原样变成该来源的待命槽位：
                // 因此点胶囊 / 横拖松手的那一刻，目标视频首帧已渲染完成，直接角色互换（不
                // setMediaSource / 不 prepare / 不重建 TextureView），配合缓存中的文案与右侧栏快照，
                // 滑入全程无占位、无重载、无「卡一下才出画面」。
                val mem = if (targetVideo != null) playbackMemory[targetVideo.id] else null
                val resumeMs = if (targetVideo == null) {
                    0L
                } else {
                    val rawPos = if (card != null) {
                        mem?.positionMs?.takeIf { it > 0L } ?: card.positionMs
                    } else {
                        settings.savedProgress(targetVideo.bvid)
                    }
                    val durationMs = mem?.durationMs?.takeIf { it > 0L }
                        ?: (targetVideo.durationSec * 1000L)
                    rawPos.takeIf { it > 0L && (durationMs <= 0L || it < durationMs - 1_500L) } ?: 0L
                }
                if (targetVideo != null && targetVideo.localResId == null && targetVideo.bvid.isNotEmpty()) {
                    val oldMainSlot = controller.currentMainSlot
                    val keepPaused = pauseAfterCardRestore
                    val promoted = controller.promoteAnyToMain(targetVideo.id, play = !keepPaused)
                    if (promoted) {
                        val newMainSlot = controller.currentMainSlot
                        sourceSlotMap[source] = newMainSlot
                        if (previousSource != null) sourceSlotMap[previousSource] = oldMainSlot
                        // 先登记新的播放身份，避免列表替换后主加载 effect 再做一次 invalidateFirstFrame
                        loadedPlaybackKey = "${targetVideo.id}_0"
                        playbackVideoId = targetVideo.id
                        if (keepPaused) pauseAfterCardRestore = false
                        val swapped = controller.mainStreams ?: prefetchCache[targetVideo.id] ?: mem?.streams
                        if (swapped != null) {
                            qualityOptions = swapped.qualities
                            currentQn = swapped.currentQn
                            swapped.aspectRatio.takeIf { it > 0f }?.let { aspect ->
                                knownAspects[targetVideo.id] = aspect
                                layoutAspect = aspect
                            }
                            playbackMemory[targetVideo.id] = PlaybackMemory(
                                streams = swapped,
                                positionMs = controller.player.currentPosition,
                                qualityQn = qualityQn,
                                currentQn = swapped.currentQn
                            )
                        }
                        // 旧来源的上下页预览 / 保留槽位已无需保留，让出解码器给新来源相邻页预播
                        controller.clearAuxiliarySlots()
                        if (!controller.firstFrameRendered.value) {
                            withTimeoutOrNull(260L) { controller.firstFrameRendered.first { it } }
                        }
                        Log.d(
                            TAG_PERF,
                            "sourcePromote source=${source.label} video=${targetVideo.id} " +
                                "slot=$oldMainSlot->$newMainSlot first=${controller.firstFrameRendered.value} " +
                                "pos=${controller.player.currentPosition} players=${controller.activePlayerCount()}"
                        )
                    } else {
                        Log.d(
                            TAG_PERF,
                            "sourcePromote MISS source=${source.label} video=${targetVideo.id} " +
                                "main=${controller.videoIdInSlot(controller.currentMainSlot)} " +
                                "preview=${controller.previewVideoId} reserve=${controller.reserveVideoId} " +
                                "standby=${controller.standbySlots().map { controller.videoIdInSlot(it) }} " +
                                "frames=$slotFrames players=${controller.activePlayerCount()}"
                        )
                        controller.pauseMainForSwitch(keepVideoId = targetVideo.id)
                        // 回退路径：目标尚未就绪（待命槽位 URL 过期被拒 / 冷启动 / 首次进入该来源）。
                        // v0.29 修复 2-3s 慢路径：previewStreams 会因「槽位已持有该视频」跳过死待命槽位，
                        // 导致整个切换掉进主槽位全量重载。现在解析新流后先尝试在原待命槽位原地重载，
                        // READY + 首帧一出立即互换——主画面全程保持不动；失败才交给预览槽位接管。
                        sourceReloadJob?.cancel()
                        sourceReloadJob = scope.launch {
                            val streams = prefetchCache[targetVideo.id] ?: mem?.streams ?: runCatching {
                                vm.playUrl(targetVideo, 0L, settings.defaultQuality)
                            }.getOrNull()
                            if (streams != null) {
                                prefetchCache = (prefetchCache + (targetVideo.id to streams))
                                    .toList().takeLast(16).toMap()
                                streams.aspectRatio.takeIf { it > 0f }?.let { knownAspects[targetVideo.id] = it }
                                val deadStandby = controller.standbySlots()
                                    .firstOrNull { controller.videoIdInSlot(it) == targetVideo.id }
                                if (deadStandby != null) {
                                    controller.reloadStandby(
                                        slot = deadStandby,
                                        videoId = targetVideo.id,
                                        streams = streams,
                                        cacheKey = streamCacheKey(targetVideo, streams),
                                        title = targetVideo.title,
                                        author = "@${targetVideo.author}",
                                        startPositionMs = resumeMs
                                    )
                                    // 等该槽位就绪出首帧（最多 4s），就绪即互换，不经历主槽位重载
                                    val ready = withTimeoutOrNull(4_000L) {
                                        controller.slotFrames.first { it[deadStandby] }
                                    } != null
                                    if (ready && controller.promoteStandbyToMain(deadStandby, play = !keepPaused)) {
                                        sourceSlotMap[source] = controller.currentMainSlot
                                        loadedPlaybackKey = "${targetVideo.id}_0"
                                        playbackVideoId = targetVideo.id
                                        qualityOptions = streams.qualities
                                        currentQn = streams.currentQn
                                        streams.aspectRatio.takeIf { it > 0f }?.let { aspect ->
                                            knownAspects[targetVideo.id] = aspect
                                            layoutAspect = aspect
                                        }
                                        playbackMemory[targetVideo.id] = PlaybackMemory(
                                            streams = streams,
                                            positionMs = controller.player.currentPosition,
                                            qualityQn = qualityQn,
                                            currentQn = streams.currentQn
                                        )
                                        controller.clearAuxiliarySlots()
                                        Log.d(
                                            TAG_PERF,
                                            "sourceReload promote source=${source.label} video=${targetVideo.id} " +
                                                "slot=$deadStandby pos=${controller.player.currentPosition} " +
                                                "players=${controller.activePlayerCount()}"
                                        )
                                        return@launch
                                    }
                                }
                                // 槽位重载不可用：交给预览槽位预解码，主加载 effect 随后从预览接管
                                if (!controller.holdsVideo(targetVideo.id)) {
                                    controller.previewStreams(
                                        videoId = targetVideo.id,
                                        streams = streams,
                                        cacheKey = streamCacheKey(targetVideo, streams),
                                        title = targetVideo.title,
                                        author = "@${targetVideo.author}",
                                        startPositionMs = resumeMs
                                    )
                                }
                            }
                            // 解析失败由主层正式加载流程重试
                        }
                    }
                }
                // 旧页画面帧全程异步回填（不阻塞切源动画与角色互换）：底图先用已知的最近真实帧，
                // 抓帧完成后补进冻结帧库并更新卡片快照；旧来源进度先记下
                if (previousSource != null && prevVideo != null) {
                    rememberVideoProgress(prevVideo.id, prevPosition, prevDuration)
                    scope.launch {
                        val freshFrame = runCatching { frameDeferred.await() }.getOrNull() ?: return@launch
                        storeLastFrame(prevVideo.id, freshFrame)
                        // 旧页还在退场 / 垫底期间：把底图换成刚抓到的真实最后一帧（更贴近切走瞬间画面）
                        if (showOutgoingBackdrop && outgoingVideo?.id == prevVideo.id) {
                            outgoingFrame = freshFrame
                        }
                        sourceCards[previousSource]?.takeIf { it.bvid == prevVideo.bvid }?.let {
                            sourceCards[previousSource] = it.copy(frame = freshFrame)
                        }
                    }
                }
                // 保存旧来源停留页
                previousKey?.let { feedIndexMemory[it] = currentPage }
                outgoingVideo = prevVideo
                outgoingFrame = prevVideo?.let { lastFrames[it.id] ?: firstFrames[it.id] }
                showOutgoingBackdrop = outgoingFrame != null || prevVideo != null
                // 回到卡片不播虚化占位：视频层直接用卡片离开瞬间的画面帧接管，首帧就绪后无缝接上
                sourceSwitchPlaceholder = card == null
                // 横向跟手拖动松手后接续：新页从「当前拖动进度」继续滑入，不回到 1 重新开始
                val startedByDrag = sourceDragSwitching
                val dragVx = if (startedByDrag) sourceDragVelocity else 0f
                val dragWidth = sourceDragWidthPx
                val dragSeed = if (startedByDrag) sourceDragProgress else 0f
                transitionFromSource = previousSource
                feedEnter.snapTo(1f - dragSeed)
                if (startedByDrag) {
                    sourceDragSwitching = false
                    sourceDragTarget = null
                    sourceDragDir = 0
                    sourceDragProgress = 0f
                    sourceDragVelocity = 0f
                    sourceDragPx = 0f
                }
                // 把离开时的画面帧登记到目标视频：切回瞬间显示「离开时那一帧」，
                // 播放器按记住的播放地址 / 进度接管同一视频，首帧渲染完成前画面不跳变
                if (card?.frame != null && targetVideo != null) storeLastFrame(targetVideo.id, card.frame)
                pauseAfterCardRestore = card?.wasPlaying == false
                // 提前把新页当前及后一条的封面放进内存缓存，滑入瞬间占位就有图
                prefetchCovers(listOfNotNull(targetVideo, list.getOrNull(targetIndex + 1)))
                // 关键顺序：抓帧已完成 → 新页移入并替换列表（同一帧生效，画面连续）→ 弹簧推入。
                // 旧页退场后立刻显示的是刚抓到的真实视频帧 / 首帧级画面 / 预览槽位已就绪的真实画面，不黑闪。
                feedItems = list
                loadedPage = card?.loadedPage ?: 1
                // 预览槽位已接管目标页（目标即当前视频时由 previewCoversPage 透明透出预览层）
                previewPage = targetIndex
                scrollPagerTo(targetIndex)
                pendingScrollVideoId = null
                notice = null
                // 胶囊与内容在同一帧开始运动，避免「胶囊先到、内容后到」的割裂感
                pillSource = source
                // 即将播放的那条（不是列表第一条）若还没解析过地址则异步预解析，不阻塞整页滑入动画
                val first = targetVideo
                if (first != null && first.localResId == null && first.bvid.isNotEmpty() &&
                    !prefetchCache.containsKey(first.id)
                ) {
                    scope.launch {
                        try {
                            vm.playUrl(first, 0L, settings.defaultQuality)?.let { streams ->
                                prefetchCache = prefetchCache + (first.id to streams)
                            }
                        } catch (_: Exception) {
                            // 预解析失败由页面正式加载流程重试
                        }
                    }
                }
                // 使用与顶部胶囊同一条物理弹簧曲线推入，可随时被再次切换打断；
                // 松手速度交接给弹簧（enter 为 0..1 进度，位移 = feedDir * enter * width）
                val enterVelocity = if (startedByDrag && dragWidth > 0f && feedDir != 0) {
                    dragVx / (feedDir * dragWidth)
                } else {
                    0f
                }
                feedEnter.animateTo(0f, IosMotion.TabSpring, initialVelocity = enterVelocity)
            } else {
                frameDeferred.cancel()
                showOutgoingBackdrop = false
                outgoingVideo = null
                outgoingFrame = null
            }
        } finally {
            if (feedEnter.value > 0.001f) feedEnter.snapTo(0f)
            transitionFromSource = null
            // 旧页冻结底图不在这里撤下：等新页首帧真正渲染完成后再清（见下方效果），
            // 避免新页换列表 / 定位的那一帧整页被移到屏外时露出纯黑底
            feedSwitching = false
        }
    }
    // 接近当前流末尾时按官方顺序续拉下一页，不做排序 / 加权 / 自研推荐
    LaunchedEffect(currentPage, feedItems.size) {
        if (feedItems.isNotEmpty() && currentPage >= feedItems.size - 3 && !isLoading) {
            loadPage(loadedPage + 1, reset = false)
        }
    }

    /** 进入长按帧预览前是否在播放：退出预览时按需恢复 */
    var fineWasPlaying by remember { mutableStateOf(false) }
    /** 静音态（默认静音）：音频行右侧显示静音图标，点击或按音量加减键解除 */
    val muted by controller.muted.collectAsState()
    var playbackSpeed by remember {
        mutableFloatStateOf(if (settings.rememberSpeed) settings.lastSpeed else 1f)
    }
    var speedBeforeLongPress by remember { mutableFloatStateOf(1f) }
    var speedLocked by remember { mutableStateOf(false) }
    // 本次长按是否处于「解除锁定、恢复 1 倍速」模式（供 onLongPressEnd 判定）
    var restoreOnLongPress by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var gestureHint by remember { mutableStateOf<String?>(null) }
    var likedIds by remember { mutableStateOf(emptySet<String>()) }
    // 本次会话内手动点过赞 / 取消赞的视频：避免稍后返回的 view 统计覆盖本地乐观计数
    var locallyToggledLikes by remember { mutableStateOf(emptySet<String>()) }
    /** 合并面板当前页签：双击 / 评论按钮打开评论页签，点标题 / 简介 / 展开 / 选集打开简介页签 */
    var sheetTab by remember { mutableStateOf(VideoSheetTab.Intro) }
    // 面板纵向拖拽位移（px）：由 VideoSheet 实时回传，让视频随面板下拉一起下移，跟手不脱节
    var sheetDragPx by remember { mutableFloatStateOf(0f) }
    // 长按下滑锁定的实时进度 0..1，驱动右下角速度按钮的圆环动画
    var lockProgress by remember { mutableFloatStateOf(0f) }
    // 清晰度档位已在上方声明（切源角色互换同步使用）；0 表示自动，档位列表只来自 playurl 的 support_formats
    var showQualityPicker by remember { mutableStateOf(false) }
    /** 长按触发精细调节：不改变当前进度，暂停在当前位置，弹出帧画面队列 */
    fun enterFineSeek(anchorFraction: Float) {
        if (!fineActive) {
            fineWasPlaying = controller.player.playWhenReady || controller.player.isPlaying
            controller.player.pause()
            // v0.35.2：精细暂停取帧不用 scrubbing mode（禁用音轨 / 容差路径会让暂停 seek 一直停在
            // BUFFERING 不刷新画面）；改用暂停态精确 seek，画面实时跟随帧队列
            controller.setScrubbingMode(false)
        }
        fineActive = true
        fineFraction = anchorFraction.coerceIn(0f, 1f)
    }

    /**
     * 精细调节拖动：实时更新预览位置并驱动主体画面跟到当前进度。
     * v0.35.2：seek 交给控制器做「单飞 + 合并」——上一次暂停态 seek 完成（READY、画面已刷新）
     * 才投下一发，过程中的新目标只覆盖 pending，拖动停下的最后一帧一定被投放；
     * 不再用固定 70ms 定时打断（旧实现连续 seek 让播放器一直处于 BUFFERING，画面完全不刷新）。
     */
    fun dragFineSeek(fraction: Float) {
        if (!fineActive) return
        fineFraction = fraction.coerceIn(0f, 1f)
        val duration = controller.progress.value.durationMs
        if (duration > 0L) controller.seekForFineScrub((fineFraction * duration).toLong())
    }

    /** 精细调节松手：落到当前帧，保持精细模式与帧队列（等待后续左右滑动或点空白退出） */
    fun releaseFineSeek(fraction: Float) {
        if (!fineActive) return
        fineFraction = fraction.coerceIn(0f, 1f)
        val duration = controller.progress.value.durationMs
        if (duration > 0L) controller.seekTo((fineFraction * duration).toLong())
    }

    /** 点按空白区域：收起帧队列，应用当前帧并恢复原播放状态 */
    fun dismissFineSeek() {
        if (!fineActive) return
        val duration = controller.progress.value.durationMs
        if (duration > 0L) controller.seekTo((fineFraction * duration).toLong())
        fineActive = false
        controller.setScrubbingMode(false)
        if (fineWasPlaying) controller.player.play()
        fineWasPlaying = false
    }

    // 切到另一条视频时强制退出精细调节并收起倍速胶囊，避免残留状态作用在新视频上
    LaunchedEffect(currentVideo?.id) {
        showSpeedMenu = false
        if (fineActive) {
            fineActive = false
            controller.setScrubbingMode(false)
            fineWasPlaying = false
        }
    }

    /** 唤出合并面板的简介页签：与评论区互斥，并收起画质档位弹层（原视频详情面板入口） */
    fun openDetailSheet() {
        sheetTab = VideoSheetTab.Intro
        showComments = false
        showQualityPicker = false
        showSpeedMenu = false
        captionExpanded = true
    }
    /** 双击画面中央 / 评论按钮唤出合并面板的评论页签：与简介页签、画质档位互斥，不暂停视频 */
    fun openComments() {
        sheetTab = VideoSheetTab.Comments
        captionExpanded = false
        showQualityPicker = false
        showSpeedMenu = false
        showComments = true
    }
    // 画质面板锚点：记录根容器与画质入口的实际位置，面板才能贴着入口正上方弹出
    var rootRect by remember { mutableStateOf(Rect.Zero) }
    var qualityAnchor by remember { mutableStateOf(Rect.Zero) }
    var speedAnchor by remember { mutableStateOf(Rect.Zero) }
    /**
     * 音频行（BGM / 原声）中线在「页面容器内」的 y（px）：静音玻璃按钮据此与音频行横向对齐。
     * 用页内相对坐标（而非根坐标）记录，翻页滚动时该值不变，不会像根坐标那样记到滚动中途的位置。
     */
    var audioRowCenterY by remember { mutableFloatStateOf(0f) }
    /** 进度条轨道末端在根坐标系中的 x（px）：静音玻璃按钮圆心横向锚定在轨道末端 */
    var trackEndX by remember { mutableFloatStateOf(0f) }
    // 弹幕：只读公开列表 + 本地开关（偏好持久化）
    var danmakuEnabled by remember { mutableStateOf(settings.danmakuEnabled) }
    var danmakuItems by remember { mutableStateOf(emptyList<DanmakuItem>()) }
    // 自动连播：当前视频结束后自动切到下一条，可在设置页关闭
    var autoPlayNext by remember { mutableStateOf(settings.autoPlayNext) }
    // 当前视频的背景音乐（来自官方 tag 接口的 bgm 标签），无则为 null
    var currentBgm by remember { mutableStateOf<String?>(null) }
    // 合并面板（简介 / 评论双页签）共用一条展开进度：0 正常全屏播放，1 视频上挤、交互控件淡出、面板展开。
    // 进度只取决于面板是否可见，切换页签不会改变目标值，视频区域因此保持不动，只刷新面板内容。
    val sheetFractionState = animateFloatAsState(
        targetValue = if (showComments || captionExpanded) 1f else 0f,
        animationSpec = IosMotion.SheetSpring,
        label = "sheetVideoShrink"
    )
    // iOS 式页面层级视差：与全屏页推入共用同一条弹簧曲线，保证同起同止、可中断重定向
    val pushFractionState = animateFloatAsState(
        targetValue = if (showSearch || showLibrary != null) 1f else 0f,
        animationSpec = IosMotion.PageSpring,
        label = "pushParallax"
    )
    val drawerFractionState = animateFloatAsState(
        targetValue = if (showDrawer) 1f else 0f,
        animationSpec = IosMotion.PageSpring,
        label = "drawerParallax"
    )
    // 个人内容卡片页返回抽屉期间：底层刷流视差按抽屉姿态保持，卡片页在其上方滑出；
    // 卡片页收回落定后清除交接标记（不再延迟弹抽屉，避免先露裸视频流）
    LaunchedEffect(pendingDrawerAfterPush) {
        if (!pendingDrawerAfterPush) return@LaunchedEffect
        while (pendingDrawerAfterPush && pushFractionState.value > 0.001f &&
            showLibrary == null && !showSearch && !pipMode
        ) {
            delay(16L)
        }
        pendingDrawerAfterPush = false
    }
    // 性能约束（v0.30.0）：主视频层不再挂整屏 AGSL 折射 RenderEffect——整屏运行时着色器
    // 在 1440p 屏上每帧对整块画面做 SDF + 三次采样，且转场开始/结束时挂载与摘除会重建离屏层。
    // 玻璃控件改为静态半透明材质（LiquidGlassSurface 已去掉投影），帧预算全部还给视频与动画。

    // 任何遮挡视频的大页面（抽屉 / 设置 / 关于 / 搜索 / 账号 / 发弹幕 / 作者页）
    // 打开时立即暂停播放并在页面打开期间持续保持暂停；返回后由用户主动点击播放（不自动续播）
    // 长按中间弹出的「更多」功能面板是半屏轻操作，视频继续播放，不纳入暂停条件
    val obscuresVideo = showDrawer || showSearch || showLibrary != null || showAccountSheet ||
        showDanmakuInput || showAuthorSheet != null
    // 只在进入遮挡态的那一刻抓帧（不能随播放状态重复抓，否则可能抓到已变黑的 Surface）
    LaunchedEffect(obscuresVideo) {
        if (obscuresVideo) {
            val frame = captureCurrentFrame()
            val video = currentVideo
            if (video != null && frame != null) storeLastFrame(video.id, frame)
            overlayFreeze = true
        }
    }
    LaunchedEffect(obscuresVideo, playState) {
        if (obscuresVideo) {
            val player = controller.player
            if (player.isPlaying || player.playWhenReady) player.pause()
        } else if (overlayFreeze && playState is PlayState.Playing) {
            // 用户主动恢复播放、新帧开始渲染后再平滑撤下冻结帧
            kotlinx.coroutines.delay(120L)
            overlayFreeze = false
        }
    }
    // 冻结帧淡入淡出进度：只在图层属性阶段读取（overlayFreezeAlphaState.value），组合期不订阅
    val overlayFreezeAlphaState = animateFloatAsState(
        targetValue = if (overlayFreeze) 1f else 0f,
        animationSpec = tween(220),
        label = "overlayFreeze"
    )

    LaunchedEffect(autoPlayNext) { controller.autoPlayNext = autoPlayNext }

    // 登录过期检测：已登录时先延迟 3s 校验一次，之后每分钟校验 nav；
    // 网络异常不误判过期，只有明确 isLogin=false 才清除失效凭据并引导重新登录。
    LaunchedEffect(accountVersion, activeRepository.isLoggedIn) {
        if (!activeRepository.isLoggedIn) return@LaunchedEffect
        var first = true
        while (true) {
            kotlinx.coroutines.delay(if (first) 3_000L else 60_000L)
            first = false
            val valid = try { activeRepository.checkLogin() } catch (_: Exception) { true }
            if (!valid) {
                notice = "登录已过期，请重新登录"
                accountSession.logout()
                accountVersion++
                showAccountSheet = true
                break
            }
        }
    }
    // 主播放器瞬时错误自愈（v0.33.1）：弱网 / 抢滑时 ERROR_CODE_IO_NETWORK_CONNECTION_FAILED 等
    // 会把主槽位留在 STATE_ERROR——旧实现只把状态写成 Error 不再恢复（画面停在旧帧、进度 00:00 不动，
    // 或只剩错误文案）。自动清掉该视频的 playUrl 缓存 + 主槽位重载，最多 5 次退避重试；起播成功后清零。
    LaunchedEffect(rawPlaybackState, currentVideo?.id) {
        when (val s = rawPlaybackState) {
            is PlaybackState.Error -> {
                val video = currentVideo ?: return@LaunchedEffect
                if (playbackRetryCount >= 5) return@LaunchedEffect
                val attempt = playbackRetryCount
                playbackRetryCount = attempt + 1
                Log.w(TAG_PERF, "autoRetry attempt=${attempt + 1} video=${video.id} cause=${s.message}")
                kotlinx.coroutines.delay(350L + attempt * 600L)
                forgetPlayUrls(video)
                loadedPlaybackKey = ""
                controller.invalidateFirstFrame()
                playbackRetryNonce++
            }
            PlaybackState.Playing, PlaybackState.Ready -> {
                if (playbackRetryCount != 0) playbackRetryCount = 0
            }
            else -> Unit
        }
    }
    // 网络恢复自愈（v0.33.1）：断网超过自动重试窗口（5 次约 20s）后，只要系统重新拿到默认网络，
    // 且主播放器仍停在错误态，就清零计数立即重新解析 + 加载
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                scope.launch {
                    val s = rawPlaybackState
                    val video = currentVideo ?: return@launch
                    if (s is PlaybackState.Error) {
                        Log.w(TAG_PERF, "networkRestored retry video=${video.id}")
                        playbackRetryCount = 0
                        forgetPlayUrls(video)
                        loadedPlaybackKey = ""
                        controller.invalidateFirstFrame()
                        playbackRetryNonce++
                    }
                }
            }
        }
        val registered = runCatching { cm?.registerDefaultNetworkCallback(callback) }.isSuccess
        onDispose { if (registered) runCatching { cm?.unregisterNetworkCallback(callback) } }
    }
    // 自动连播（v0.35.0 修复「卡在半页」）：只订阅控制器状态流，由这一支常驻协程直接驱动滚动。
    // 旧实现把 currentPage / feedItems.size / partCid 放进 LaunchedEffect 的 key：自动连播动画跨过半页时
    // currentPage 先变化 → effect 被重启、正在跑的 animateScrollToPage 被取消，Pager 永久停在半页
    // （现象：上一页文案控件卡在屏幕顶部 + 新页视频在下方、进度显示旧位置 / 00:00）。
    // 现在运行期读取的都是 State 当前值（delegated state 在协程里读取即最新值），滚动动画不会再被重启打断。
    LaunchedEffect(pagerState, pipMode) {
        // 直接收集 StateFlow：snapshotFlow 只跟踪 Compose State，读 StateFlow.value 不会产生后续发射
        controller.state.collect { state ->
                if (state !is PlaybackState.Ended || pipMode || !autoPlayNext) return@collect
                // 分 P 优先：同一 BV 播完当前 P 后自动切下一 P，而不是滑到下一条视频
                val page = pagerState.settledPage
                val parts = pageParts
                val currentPart = partCid
                val partIndex = if (currentPart > 0L) parts.indexOfFirst { it.cid == currentPart } else 0
                if (parts.size > 1 && partIndex in 0 until parts.size - 1) {
                    val next = parts[partIndex + 1]
                    partCid = next.cid
                    notice = "自动播放 P${next.page} · ${next.part}"
                    return@collect
                }
                if (page + 1 >= feedItems.size && !isLoading) loadPage(loadedPage + 1, reset = false)
                if (page + 1 < feedItems.size) pagerState.animateScrollToPage(page + 1)
            }
    }

    // 推荐流 / 关注流等条目的 stat 不含 reply，用 view 统计接口与评论接口给出的总数回填计数
    fun updateVideoCounts(videoId: String, commentCount: Int? = null, likeCount: Int? = null) {
        val index = feedItems.indexOfFirst { it.id == videoId }
        if (index < 0) return
        val old = feedItems[index]
        val next = old.copy(
            commentCount = commentCount ?: old.commentCount,
            likeCount = likeCount ?: old.likeCount
        )
        if (next != old) {
            feedItems = feedItems.toMutableList().also { it[index] = next }
        }
    }

    /**
     * 用 view 详情回填作者资料：App 推荐卡片不带 UP 主头像（需单独补查），
     * 补查失败时用详情里的 owner 兜底，保证右侧头像玻璃按钮始终能显示真实头像。
     */
    fun updateVideoAuthor(videoId: String, author: String, authorMid: Long, avatar: String) {
        val index = feedItems.indexOfFirst { it.id == videoId }
        if (index < 0) return
        val old = feedItems[index]
        val next = old.copy(
            author = author.takeIf { it.isNotBlank() } ?: old.author,
            authorMid = authorMid.takeIf { it > 0L } ?: old.authorMid,
            authorAvatar = avatar.takeIf { it.isNotBlank() } ?: old.authorAvatar
        )
        if (next != old) {
            feedItems = feedItems.toMutableList().also { it[index] = next }
        }
    }

    // 切到当前视频后用官方 view 接口一次补全：详细简介 / 发布时间 / 播放量 / 分 P / 点赞与评论计数，
    // 让文案区与右侧栏在打开任何附加页面之前就拿到真实数据
    LaunchedEffect(currentVideo?.id, activeRepository) {
        val video = currentVideo ?: return@LaunchedEffect
        val detail = try {
            activeRepository.videoDetail(video)
        } catch (e: Exception) {
            null
        } ?: return@LaunchedEffect
        captionMeta[video.id] = VideoCaptionMeta(
            desc = detail.desc,
            pubdate = detail.pubdate,
            viewCount = detail.stat.view,
            danmakuCount = detail.stat.danmaku,
            coinCount = detail.stat.coin,
            favoriteCount = detail.stat.favorite,
            shareCount = detail.stat.share,
            copyright = detail.copyright,
            seasonId = detail.seasonId,
            seasonTitle = detail.seasonTitle,
            seasonEpisodes = detail.seasonEpisodes
        )
        if (detail.pages.isNotEmpty()) pageParts = detail.pages
        updateVideoAuthor(video.id, detail.ownerName, detail.ownerMid, detail.ownerFace)
        updateVideoCounts(
            videoId = video.id,
            commentCount = detail.stat.reply,
            likeCount = if (video.id in locallyToggledLikes) null else detail.stat.like.takeIf { it > 0 }
        )
    }

    // 实时「xx 人正在看」：与官方 Web 播放器一致，按 30 秒时间窗刷新
    LaunchedEffect(currentVideo?.id, partCid, activeRepository) {
        val base = currentVideo ?: return@LaunchedEffect
        val video = if (partCid > 0L) base.copy(cid = partCid) else base
        while (isActive) {
            try {
                activeRepository.onlineCount(video)?.let { onlineCounts[base.id] = it }
            } catch (_: Exception) { }
            delay(30_000L)
        }
    }

    // 简介页签（captionExpanded）打开后才按需加载话题标签与官方相关推荐，整合在简介下方
    LaunchedEffect(captionExpanded, currentVideo?.id, activeRepository) {
        val video = currentVideo ?: return@LaunchedEffect
        if (!captionExpanded || video.bvid.isEmpty()) return@LaunchedEffect
        if (!videoTags.containsKey(video.id)) {
            val tags = try { activeRepository.videoTags(video) } catch (e: Exception) { emptyList() }
            videoTags[video.id] = tags
        }
        if (!relatedCache.containsKey(video.id)) {
            val list = try { activeRepository.related(video) } catch (e: Exception) { emptyList() }
            if (list.isNotEmpty()) relatedCache[video.id] = list
        }
    }

    // 切换视频时恢复原始画面缩放、清除手势提示、折叠简介并回到自动清晰度
    LaunchedEffect(currentVideo?.id) {
        zoom = 1f
        gestureHint = null
        qualityQn = 0
        currentQn = 0
        qualityOptions = emptyList()
        showQualityPicker = false
        captionExpanded = false
        sheetTab = VideoSheetTab.Intro
        tripleCharging = false
        tripleCharge = 0f
        danmakuItems = emptyList()
        partCid = 0L
        pageParts = emptyList()
    }

    // 切到新视频或切换分 P：只向 ViewModel 发事件；playUrl 解析 / 缓存与
    // setMediaSource 全在 ViewModel 内完成，切页绝不重建 Player 或 PlayerView。
    // 不把 source 作为 key，避免切标签但列表尚未替换时误触发重新加载。
    LaunchedEffect(currentVideo?.id, partCid, activeRepository, playbackRetryNonce) {
        val base = currentVideo ?: return@LaunchedEffect
        val video = if (partCid > 0L) base.copy(cid = partCid) else base
        // 切页瞬间先把已知比例（解析结果 / 历史记忆）应用到排版，页面一步到位，不等播放器回调
        val earlyAspect = knownAspects[base.id]
            ?: prefetchCache[video.id]?.aspectRatio
            ?: playbackMemory[base.id]?.streams?.aspectRatio
            ?: 0f
        if (earlyAspect > 0f) {
            layoutAspect = earlyAspect
            knownAspects[base.id] = earlyAspect
        }
        val playbackKey = "${base.id}_$partCid"
        // 返回上层（如个人内容卡片 → 抽屉）时若主播放器仍在承载同一条视频，
        // 绝不重复 setMediaItem / invalidateFirstFrame，否则会造成不必要的重载黑屏
        if (loadedPlaybackKey == playbackKey && controller.firstFrameRendered.value) {
            playbackVideoId = base.id
            return@LaunchedEffect
        }
        // v0.35.0：新页加载流程一开始就暂停旧主槽位（不等解析完地址 / 等预览首帧），
        // 避免「视频滑走了旧声音还在响」——随后角色互换成功会直接播放新主槽位，
        // 回退重载路径则由 prepareMainForReload() 停止并清空旧画面
        controller.pauseMainForSwitch(keepVideoId = base.id)
        // ===== 角色互换（v0.27.0 抖音级零重载接管）=====
        // 待播视频已经由预览槽位承载（切源首次进入 / 回访卡片 / 向前翻到下一张卡片）时：
        // 等它出首帧后直接把预览播放器升级为主播放器——同一路 ExoPlayer 与已渲染首帧的 TextureView
        // 直接成为主画面，不 setMediaSource、不 prepare、不重建视图，切源 / 切页没有重载等待。
        if (partCid == 0L && base.localResId == null && base.bvid.isNotEmpty()) {
            // 切源首次进入且目标尚在异步解析：最多等 600ms 直到预览 / 保留槽位登记目标视频
            if (!controller.holdsVideo(base.id) && cardSwitchStartedAtMs > 0L) {
                val deadline = SystemClock.uptimeMillis() + 600L
                while (SystemClock.uptimeMillis() < deadline && !controller.holdsVideo(base.id)) {
                    delay(20L)
                }
            }
            // 若由预览槽位承接且尚未出首帧：等它出首帧后再互换（保留槽位此前是主卡片，首帧早已渲染，无需等待）
            if (controller.previewVideoId == base.id && !controller.previewFirstFrameRendered.value) {
                withTimeoutOrNull(1_200L) { controller.previewFirstFrameRendered.first { it } }
            }
            val keepPaused = pauseAfterCardRestore
            // 统一互换：目标在预览槽位（下一张卡片 / 切源首条）或在保留槽位（上一张卡片 / 刚离开的来源卡片）
            // 都直接升级为主槽位，不重新 setMediaSource / prepare / 重建视图
            if (controller.promoteAnyToMain(base.id, play = !keepPaused)) {
                loadedPlaybackKey = playbackKey
                playbackVideoId = base.id
                if (keepPaused) pauseAfterCardRestore = false
                val swapped = controller.mainStreams ?: prefetchCache[video.id]
                    ?: playbackMemory[video.id]?.streams
                if (swapped != null) {
                    qualityOptions = swapped.qualities
                    currentQn = swapped.currentQn
                    swapped.aspectRatio.takeIf { it > 0f }?.let { aspect ->
                        knownAspects[base.id] = aspect
                        layoutAspect = aspect
                    }
                    playbackMemory[base.id] = PlaybackMemory(
                        streams = swapped,
                        positionMs = controller.player.currentPosition,
                        qualityQn = qualityQn,
                        currentQn = swapped.currentQn
                    )
                }
                Log.d(
                    TAG_PERF,
                    "swapPromote video=${base.id} key=$playbackKey first=${controller.firstFrameRendered.value} " +
                        "pos=${controller.player.currentPosition} slot=${controller.currentMainSlot} " +
                        "players=${controller.activePlayerCount()}"
                )
                return@LaunchedEffect
            }
            // 目标槽位可能正在原地重载（待命槽位 URL 过期 → sourceReloadJob 重载中）：
            // 等重载任务完成互换后再决定，绝不与它抢跑全量重载
            val reloadJob = sourceReloadJob
            if (reloadJob != null && reloadJob.isActive) {
                withTimeoutOrNull(4_500L) { reloadJob.join() }
                if (loadedPlaybackKey == playbackKey) return@LaunchedEffect
            }
        }
        // 回退主槽位重载（目标未就绪 / 预览出错 / 重试）：先停掉旧主槽位并清空旧画面，
        // 避免新地址解析期间的旧音频继续播放、旧视频画面从新页画幅外露出
        controller.prepareMainForReload()
        // 先撤下首帧标记再改 playbackVideoId：避免「新视频 id + 旧 firstFrameReady=true」的瞬时组合提前撤掉占位
        controller.invalidateFirstFrame()
        loadedPlaybackKey = playbackKey
        playbackVideoId = base.id
        video.localResId?.let { resId ->
            controller.load(
                MediaItem.fromUri("android.resource://${context.packageName}/$resId"),
                speed = playbackSpeed
            )
            return@LaunchedEffect
        }
        // 回退路径：预览槽位无法接管（预览出错 / 异步解析超时）时，
        // 由主槽位按原有方式重新加载；若预览槽位仍承载同一条，主层从预览当前进度续上
        val fromPreview = partCid == 0L && controller.previewVideoId == base.id
        if (fromPreview && !controller.previewFirstFrameRendered.value) {
            withTimeoutOrNull(1_200L) { controller.previewFirstFrameRendered.first { it } }
        }
        // 本次会话内看过的视频：直接复用上次的播放地址 / 画质与精确进度（预览接管时不走记忆分支）
        val memory = if (partCid == 0L && !fromPreview) {
            playbackMemory[video.id]?.let { mem ->
                // 会话记忆里的签名地址过期：丢弃 streams 走重新解析（保留进度 / 画质记忆）
                if (mem.streams?.isExpired() == true) {
                    playbackMemory[video.id] = mem.copy(streams = null)
                    null
                } else {
                    mem
                }
            }
        } else null
        val remembered = memory?.streams
        if (remembered != null && memory != null) {
            qualityOptions = remembered.qualities
            currentQn = memory.currentQn.takeIf { it > 0 } ?: remembered.currentQn
            qualityQn = memory.qualityQn
            val durationMs = memory.durationMs.takeIf { it > 0L } ?: video.durationSec * 1000L
            val resumeMs = memory.positionMs.takeIf { pos ->
                pos > 0L && (durationMs <= 0L || pos < durationMs - 1_500L)
            } ?: 0L
            vm.onPageChanged(
                video = base,
                partCid = partCid,
                speed = playbackSpeed,
                qn = qualityQn,
                startPositionMs = resumeMs,
                remembered = remembered,
                title = video.title,
                author = "@${video.author}",
                cacheKeyPrefix = "${base.bvid}_${video.cid}"
            )
            if (pauseAfterCardRestore) {
                pauseAfterCardRestore = false
                controller.player.pause()
            }
            return@LaunchedEffect
        }
        // 命中预加载 / ViewModel playUrl 缓存直接起播；失败只换 mediaItem 重试一次
        var result: PlayLoadResult? = null
        repeat(2) { attempt ->
            if (result != null) return@repeat
            result = vm.onPageChanged(
                video = base,
                partCid = partCid,
                speed = playbackSpeed,
                qn = settings.defaultQuality,
                startPositionMs = if (partCid > 0L) {
                    0L
                } else if (fromPreview) {
                    controller.previewPositionMs()
                } else {
                    settings.savedProgress(base.bvid)
                        .takeIf { it > 5_000L && (base.durationSec <= 0 || it < base.durationSec * 900L) }
                        ?: 0L
                },
                remembered = prefetchCache[video.id]?.takeIf { !it.isExpired() },
                title = video.title,
                author = "@${video.author}",
                cacheKeyPrefix = "${base.bvid}_${video.cid}"
            )
            if (result == null && attempt == 0) {
                // 缓存 / 记忆里的地址都不可用（过期 / 解析失败）：整组失效，重试重新解析
                forgetPlayUrls(video)
                kotlinx.coroutines.delay(1_200L)
            }
        }
        val loaded = result
        if (loaded != null) {
            qualityOptions = loaded.streams.qualities
            currentQn = loaded.streams.currentQn
            // 解析结果自带显示宽高：立刻校准排版比例并记住，回滑 / 切回时不再等播放器
            loaded.streams.aspectRatio.takeIf { it > 0f }?.let { aspect ->
                knownAspects[base.id] = aspect
                layoutAspect = aspect
            }
            if (partCid == 0L) {
                playbackMemory[base.id] = PlaybackMemory(
                    streams = loaded.streams,
                    positionMs = controller.player.currentPosition,
                    qualityQn = qualityQn,
                    currentQn = loaded.streams.currentQn
                )
            }
        } else {
            notice = "无法获取该视频的播放地址"
            // 走控制器错误态：界面显示可点击重试的失败提示，并触发上面的自动重试（最多 5 次退避）
            controller.reportLoadError("无法获取该视频的播放地址")
        }
        // 切回卡片时若离开前是暂停态：加载接管后立即保持暂停
        if (pauseAfterCardRestore) {
            pauseAfterCardRestore = false
            controller.player.pause()
        }
    }

    // 相邻页预览槽位：常驻静音预播「下一张卡片」。上下滑时下一页就是真实视频画面（抖音式双缓冲），
    // 跨过半页 / 切源时直接把预览槽位升级为主播放槽位（角色互换，零重载）；
    // 与主播放器共用磁盘缓存，不重复加载主槽位已承载的那一条。
    val previewVideo = feedItems.getOrNull(previewPage)
    // 预览槽位出错自愈（v0.33.1）：previewErrorTick 每次预览槽位 onPlayerError +1 →
    // 清掉该视频 playUrl 缓存重新解析并重载该槽位（避免拿失效 URL 一等就是 1.2s 再走主槽位兜底）
    val previewErrorTick by controller.previewErrorTick.collectAsState()
    var previewRetryCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(previewVideo?.id) { previewRetryCount = 0 }
    LaunchedEffect(previewPage, previewVideo?.id, feedItems.size, pipMode, mainSlot, currentVideo?.id, previewErrorTick) {
        val pv = previewVideo
        if (pv == null || pipMode || pv.localResId != null || pv.bvid.isEmpty()) {
            controller.stopPreview()
            return@LaunchedEffect
        }
        // 该视频正由主槽位承载（角色互换后预览页尚未前移 / 切源目标即当前视频）：不重复加载，
        // 等 previewPage 前移后由本 effect 再预播下一张卡片
        if (pv.id == currentVideo?.id) return@LaunchedEffect
        // 预览槽位是出错态（URL 过期 / CDN 4xx）：清缓存重新解析（最多 2 次，防止死循环刷请求）
        if (controller.previewVideoId == pv.id && controller.previewHasError() && previewRetryCount < 2) {
            previewRetryCount++
            forgetPlayUrls(pv)
        }
        val streams = prefetchCache[pv.id] ?: try {
            vm.playUrl(pv, 0L, settings.defaultQuality)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (streams == null) {
            controller.stopPreview()
            return@LaunchedEffect
        }
        if (!prefetchCache.containsKey(pv.id)) {
            prefetchCache = (prefetchCache + (pv.id to streams)).toList().takeLast(16).toMap()
        }
        streams.aspectRatio.takeIf { it > 0f }?.let { knownAspects[pv.id] = it }
        val cacheKey = streamCacheKey(pv, streams)
        // 预览槽位已承载同一条（含缓存键一致）且播放器健康：不重复 stop / prepare
        if (controller.previewVideoId == pv.id && controller.previewKey == cacheKey &&
            !controller.previewHasError()
        ) return@LaunchedEffect
        controller.previewStreams(
            videoId = pv.id,
            streams = streams,
            cacheKey = cacheKey,
            title = pv.title,
            author = "@${pv.author}"
        )
    }

    // 预览层接管与起播（v0.30.0 改为 snapshotFlow 驱动，不在组合期读 pagerState.currentPage /
    // settledPage —— LaunchedEffect 的 key 读取同样会在过半页 / 落定时让根作用域重组）：
    // - 手指拖过半页（currentPage 已切到预览页）且预览槽位已承载该视频：预览层从首帧起播，画面跟手动起来；
    // - 落定页被主播放器接管（mainPageReady）后，预览页前移到下一页，继续为再下一条预解码首帧。
    val mainPageReady = firstFrameReady && controller.firstFrameRendered.value &&
        playbackVideoId == currentVideo?.id
    // 冷启动首帧就绪后撤下稳定加载层；弱网 / 失败最长 5s 后放行到占位与错误提示
    LaunchedEffect(mainPageReady) {
        if (mainPageReady) coldStartHold = false
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(5_000L)
        coldStartHold = false
    }
    LaunchedEffect(pagerState) {
        // 所有字段都在 snapshotFlow 内用同一快照读取（不再经 rememberUpdatedState——那会在落定瞬间
        // 读到上一页的 mainReady=true，把 previewPage 提前推进到下一页、抢走刚换上的目标槽位，
        // 导致本应 1–3ms 的角色互换退化成主槽位 400ms+ 重载）。
        snapshotFlow {
            val current = pagerState.currentPage
            val settled = pagerState.settledPage
            val items = feedItems
            val pageNow = (pendingPage ?: playbackPage).coerceIn(0, (items.size - 1).coerceAtLeast(0))
            val videoIdNow = items.getOrNull(pageNow)?.id
            val mainReadyNow = firstFrameReady && controller.firstFrameRendered.value &&
                playbackVideoId == videoIdNow
            PreviewPagerSnapshot(
                current = current,
                settled = settled,
                mainReady = mainReadyNow,
                switching = feedSwitching,
                previewId = items.getOrNull(previewPage)?.id,
                previewPage = previewPage
            )
        }.collect { s ->
            val pvId = s.previewId
            if (pvId != null && s.current != s.settled && controller.previewVideoId == pvId) {
                controller.resumePreview()
            }
            if (!s.switching) {
                val next = s.settled + 1
                if (s.previewPage != next && !(s.previewPage == s.settled && !s.mainReady)) {
                    previewPage = next
                }
            }
        }
    }

    /** 手动切档：重新请求同一 qn 的公开播放地址，并从当前进度续播，不跳回开头。 */
    fun switchQuality(qn: Int) {
        val base = currentVideo ?: return
        val video = if (partCid > 0L) base.copy(cid = partCid) else base
        showQualityPicker = false
        qualityQn = qn
        loadedPlaybackKey = "${base.id}_$partCid"
        prefetchCache = prefetchCache - video.id
        scope.launch {
            val loaded = vm.onPageChanged(
                video = base,
                partCid = partCid,
                speed = playbackSpeed,
                qn = qn,
                startPositionMs = controller.progress.value.positionMs,
                title = video.title,
                author = "@${video.author}",
                cacheKeyPrefix = "${base.bvid}_${video.cid}"
            )
            if (loaded != null) {
                qualityOptions = loaded.streams.qualities
                currentQn = loaded.streams.currentQn
                // 同步播放会话记忆：再次滑回该视频时保持手动选择的清晰度与进度
                if (partCid == 0L) {
                    playbackMemory[base.id] = (playbackMemory[base.id] ?: PlaybackMemory()).copy(
                        streams = loaded.streams,
                        qualityQn = qn,
                        currentQn = loaded.streams.currentQn,
                        positionMs = controller.progress.value.positionMs
                    )
                }
            } else {
                notice = "无法获取该清晰度的播放地址"
            }
        }
    }

    // 登录态下读取官方互动状态（点赞 / 投币 / 收藏），切视频或登录变化时刷新
    LaunchedEffect(currentVideo?.id, accountVersion, activeRepository.isLoggedIn) {
        val video = currentVideo ?: return@LaunchedEffect
        interaction = try {
            activeRepository.interactionState(video)
        } catch (e: Exception) {
            InteractionState()
        }
        likedIds = if (interaction.liked) likedIds + video.id else likedIds - video.id
        coinedIds = if (interaction.coined) coinedIds + video.id else coinedIds - video.id
        favedIds = if (interaction.faved) favedIds + video.id else favedIds - video.id
    }

    /** 统一互动入口：未登录引导登录，失败展示官方错误信息，成功给轻提示。 */
    fun performInteraction(success: String, block: suspend () -> Boolean) {
        if (!activeRepository.isLoggedIn) {
            notice = "该操作需要登录后才能使用"
            showAccountSheet = true
            return
        }
        scope.launch {
            try {
                if (block()) notice = success
            } catch (e: Exception) {
                notice = e.message ?: "操作失败"
            }
        }
    }

    /** 点赞 / 取消点赞：右侧栏与「更多」面板共用同一套乐观更新逻辑（计数来自服务端 stat）。 */
    fun toggleLike() {
        val video = currentVideo ?: return
        val nextLiked = !likedIds.contains(video.id)
        likedIds = if (nextLiked) likedIds + video.id else likedIds - video.id
        interaction = interaction.copy(liked = nextLiked)
        if (!activeRepository.isLoggedIn) {
            notice = "该操作需要登录后才能使用"
            showAccountSheet = true
            likedIds = if (nextLiked) likedIds - video.id else likedIds + video.id
            interaction = interaction.copy(liked = !nextLiked)
            return
        }
        val prevLikeCount = video.likeCount
        locallyToggledLikes = locallyToggledLikes + video.id
        updateVideoCounts(video.id, likeCount = (prevLikeCount + if (nextLiked) 1 else -1).coerceAtLeast(0))
        scope.launch {
            try {
                activeRepository.like(video, nextLiked)
                notice = if (nextLiked) "已点赞" else "已取消点赞"
            } catch (e: Exception) {
                likedIds = if (nextLiked) likedIds - video.id else likedIds + video.id
                interaction = interaction.copy(liked = !nextLiked)
                locallyToggledLikes = locallyToggledLikes - video.id
                // 回滚乐观更新：恢复点赞前的计数
                updateVideoCounts(video.id, likeCount = prevLikeCount)
                notice = e.message ?: "点赞失败"
            }
        }
    }

    /** 不喜欢：本地过滤掉当前视频并提示，同时向官方推荐反馈负样本（「这个内容」），让后续推荐减少类似内容。 */
    fun markNotInterested() {
        val video = currentVideo ?: return
        dislikedIds = dislikedIds + video.id
        feedItems = feedItems.filter { it.id != video.id }
        notice = "已标记为不喜欢"
        scope.launch {
            val reported = try { activeRepository.dislike(video, reasonId = 1) } catch (_: Exception) { false }
            if (reported) notice = "已反馈「不感兴趣」，将减少类似内容推荐"
        }
    }

    /** 投币 1 枚（「更多」面板与简介页签共用，登录 / 错误提示统一走 performInteraction）。 */
    fun coinCurrent() {
        val video = currentVideo ?: return
        performInteraction("已投币 1 枚") {
            activeRepository.coin(video, 1).also {
                coinedIds = coinedIds + video.id
                interaction = interaction.copy(coined = true)
            }
        }
    }

    /** 收藏 / 取消收藏到默认收藏夹（「更多」面板与简介页签共用）。 */
    fun toggleFavoriteCurrent() {
        val video = currentVideo ?: return
        val next = !favedIds.contains(video.id)
        performInteraction(if (next) "已收藏到默认收藏夹" else "已取消收藏") {
            activeRepository.favorite(video, next).also {
                favedIds = if (next) favedIds + video.id else favedIds - video.id
                interaction = interaction.copy(faved = next)
            }
        }
    }

    /** 分享：复制官方视频链接到剪贴板并上报分享计数（「更多」面板与简介页签共用）。 */
    fun shareCurrent() {
        val video = currentVideo ?: return
        val link = "https://www.bilibili.com/video/${video.bvid}"
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("视频链接", link))
        scope.launch { activeRepository.share(video) }
        notice = "已复制视频链接"
    }

    // ViewModel 事件副作用：双击中央打开评论区，不暂停、不误触单击；与详情面板互斥
    val latestOpenComments = rememberUpdatedState { videoId: String ->
        if (currentVideo?.id == videoId) openComments()
    }
    LaunchedEffect(Unit) {
        vm.effects.collect { effect ->
            when (effect) {
                is FeedUiEffect.OpenComments -> latestOpenComments.value(effect.videoId)
            }
        }
    }

    /** 长按点赞触发的官方一键三连（点赞 + 投 2 币 + 收藏），复用现有登录与错误提示入口。 */
    fun performTriple() {
        val video = currentVideo ?: return
        performInteraction("已一键三连") {
            activeRepository.tripleAction(video).also {
                likedIds = likedIds + video.id
                coinedIds = coinedIds + video.id
                favedIds = favedIds + video.id
                interaction = InteractionState(true, true, 2, true)
                locallyToggledLikes = locallyToggledLikes + video.id
                updateVideoCounts(video.id, likeCount = (video.likeCount + 1).coerceAtLeast(0))
            }
        }
    }

    /** 长按点赞蓄力动画：点赞 / 投币 / 收藏依次点亮，走满即提交一键三连 */
    fun startTripleCharge() {
        if (tripleCharging) return
        if (!activeRepository.isLoggedIn) {
            notice = "该操作需要登录后才能使用"
            showAccountSheet = true
            return
        }
        tripleCharging = true
        scope.launch {
            val charge = Animatable(0f)
            charge.animateTo(1f, animationSpec = tween(700)) { tripleCharge = value }
            tripleCharging = false
            tripleCharge = 0f
            performTriple()
        }
    }

    // 预加载：提前解析后面两条视频的地址，写入媒体预载池（统一 1 路）。
    // 真正启动由 PlayerController 门控：滑动 / fling 中暂停，主播放器缓冲达标且空闲后才开始；
    // 同时提前把后面几条的降采样封面加载进内存，切页时封面占位即时可见
    LaunchedEffect(currentPage, feedItems, settings.revision, activeRepository) {
        if (!settings.preloadEnabled) {
            controller.cancelPreload()
            return@LaunchedEffect
        }
        if (settings.wifiOnlyPreload && !onWifi()) {
            controller.cancelPreload()
            return@LaunchedEffect
        }
        // 预览槽位已用第二路播放器实时解码「下一页」并写入同一磁盘缓存，
        // 预载池只需预载后面第 2 条，避免两路重复解码同一视频
        val nextItems = listOfNotNull(
            feedItems.getOrNull(currentPage + 2)
        ).filter { it.localResId == null && it.bvid.isNotEmpty() && it.id != currentVideo?.id }
        if (nextItems.isEmpty()) {
            controller.cancelPreload()
            return@LaunchedEffect
        }
        // 步骤6：ViewModel 预取下一页 playUrl（命中缓存不重复请求），再写入媒体预加载池
        val prefetched = vm.prefetchPlayUrls(nextItems, settings.defaultQuality)
        val requests = nextItems.mapNotNull { next ->
            val streams = prefetchCache[next.id] ?: prefetched[next.id] ?: return@mapNotNull null
            if (!prefetchCache.containsKey(next.id)) {
                prefetchCache = (prefetchCache + (next.id to streams))
                    .toList().takeLast(8).toMap()
            }
            PreloadRequest(
                streams = streams,
                cacheKey = streamCacheKey(next, streams),
                title = next.title,
                author = "@${next.author}"
            )
        }
        // 登记预载请求（只记录意图）：由 PlayerController 按预载上限与缓冲门控决定实际启动路数
        controller.preloadVideos(requests)

        // P1-6 首帧占位全覆盖：page+1、page+2 后台抓 360px 级首帧（全局单飞、2.6s 超时），
        // 让竖滑落定瞬间即使预览槽位尚未出帧也有真实首帧图，不再退回深色渐变空窗；
        // 连续滑动中（isScrollInProgress）不发起：抓帧让位给滚动与起播（v0.33.1 旧机 ANR 治理）
        if (controller.tuning.captureFrames && !pagerState.isScrollInProgress) {
            val nextTwo = listOfNotNull(
                feedItems.getOrNull(currentPage + 1),
                feedItems.getOrNull(currentPage + 2)
            )
            for (video in nextTwo) {
                val streams = prefetchCache[video.id] ?: prefetched[video.id] ?: continue
                launch { grabFirstFrame(video, streams) }
            }
        }
    }

    // 预取当前页前后几条视频的降采样封面到 Coil 内存缓存（按 prefetchCoverLimit 截断）：
    // 滑动时相邻页直接显示已就绪的封面 / 冻结帧，不等待网络、不露黑底
    LaunchedEffect(currentPage, feedItems) {
        prefetchCovers(
            listOfNotNull(
                feedItems.getOrNull(currentPage),
                feedItems.getOrNull(currentPage + 1),
                feedItems.getOrNull(currentPage + 2),
                feedItems.getOrNull(currentPage - 1)
            )
        )
    }

    // 新视频真实尺寸回调（onVideoSizeChanged）后校准排版比例并记住；
    // loadAspect 为 0 表示「本次加载还没有尺寸」，此时保持切页沿用的比例不跳变
    LaunchedEffect(loadAspect) {
        if (loadAspect > 0f) {
            layoutAspect = loadAspect
            playbackVideoId?.let { knownAspects[it] = loadAspect }
        }
    }

    // 来源切换后的虚化占位在当前页首帧真正渲染完成后撤下；竖向滑动的下一页始终用清晰封面 / 冻结帧
    LaunchedEffect(firstFrameReady, playbackVideoId, currentVideo?.id) {
        // 同时读取 StateFlow 源值：避免 collected 值与 playbackVideoId 更新不同步时误判「首帧已出」提前撤占位
        if (firstFrameReady && controller.firstFrameRendered.value && playbackVideoId == currentVideo?.id) {
            sourceSwitchPlaceholder = false
            Log.d(TAG_PERF, "placeholderWithdraw video=${currentVideo?.id}")
            // 首帧级占位库：当前视频还没有首帧图时，抓一张当前画面存起来（供回看 / 切源 / 横拖卡片复用）
            val current = currentVideo
            if (current != null && !firstFrames.containsKey(current.id)) {
                scope.launch {
                    val frame = captureCurrentFrame()
                    if (frame != null && !firstFrames.containsKey(current.id)) {
                        rememberFirstFrame(current.id, frame)
                    }
                }
            }
            // 切源总耗时：点击胶囊 → 切回卡片贴快照 / 新来源加载 → 首帧渲染完成
            if (cardSwitchStartedAtMs > 0L) {
                val totalMs = SystemClock.uptimeMillis() - cardSwitchStartedAtMs
                cardSwitchStartedAtMs = 0L
                Log.d(
                    TAG_PERF,
                    "cardSwitch firstFrame source=${source.label} totalMs=$totalMs " +
                        "hits=$cardHitCount misses=$cardMissCount players=${controller.activePlayerCount()} " +
                        controller.preloadStats()
                )
            }
        }
    }

    // 旧页冻结底图一直垫在新页下面，直到新页真正有画面（主层首帧或预览层接管）才撤下；
    // 新页无画面时共享层透明，旧画面留在原位，切源全程不黑屏；最长 3s 兜底
    val newPageHasPicture = mainPageReady ||
        (previewVideo?.id == currentVideo?.id && previewFirstFrame &&
            controller.previewVideoId == currentVideo?.id)
    LaunchedEffect(feedSwitching, currentVideo?.id, newPageHasPicture) {
        if (!feedSwitching && showOutgoingBackdrop && newPageHasPicture) {
            kotlinx.coroutines.delay(120L)
            showOutgoingBackdrop = false
            outgoingVideo = null
            outgoingFrame = null
        }
    }
    LaunchedEffect(feedSwitching, currentVideo?.id) {
        if (!feedSwitching && showOutgoingBackdrop) {
            kotlinx.coroutines.delay(3_000L)
            if (showOutgoingBackdrop) {
                showOutgoingBackdrop = false
                outgoingVideo = null
                outgoingFrame = null
            }
        }
    }

    // 实时记录当前视频的精确进度到播放会话记忆（原地更新，不触发重组），
    // 滑走 / 切来源后回来可续播到离开时的位置
    LaunchedEffect(currentVideo?.id, partCid) {
        val video = currentVideo ?: return@LaunchedEffect
        if (partCid != 0L) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(250L)
            if (currentVideo?.id == video.id && partCid == 0L && !isPagerDragging) {
                val player = controller.player
                rememberVideoProgress(
                    video.id,
                    player.currentPosition,
                    player.duration.takeIf { it > 0L } ?: 0L
                )
            }
        }
    }

    // 用户开始拖动翻页 / 自动连播离开的瞬间：保存当前视频进度与画面帧，滑回时以同一帧无感续播
    val latestVideo by rememberUpdatedState(currentVideo)
    val latestPartCid by rememberUpdatedState(partCid)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.collect { scrolling ->
            isPagerDragging = scrolling
            // 滑动 / fling 期间暂停预载，
            // 停稳且主播放器缓冲达标后才重新启动预载（门控在 PlayerController 内）
            controller.onFeedScrolling(scrolling)
            // 切源残留的旧页冻结底图只跟随横向轨道（translationX=sourceDragPx），不跟随竖向轨道：
            // 开始竖向滑动时立即撤下，避免新页画面未就绪期间底图停在屏幕中央形成残帧
            if (scrolling && !feedSwitching && showOutgoingBackdrop) {
                showOutgoingBackdrop = false
                outgoingVideo = null
                outgoingFrame = null
            }
            // 抓帧放到独立协程：collect 立即继续接收滚动状态，不被后台读回阻塞
            if (scrolling && latestPartCid == 0L) {
                val snapshotVideo = latestVideo
                scope.launch { saveCurrentVideoSnapshot(snapshotVideo) }
            }
        }
    }

    fun watchPositionSec(): Long = (controller.player.currentPosition / 1000L).coerceAtLeast(0L)
    fun watchDurationSec(video: VideoItem): Long =
        if (video.durationSec > 0) video.durationSec.toLong()
        else (controller.player.duration / 1000L).coerceAtLeast(0L)

    // 观看进度：每 10s 保存本地续播位置，并向官方历史接口上报进度；
    // 切条 / 离开当前视频时补报一次，保证「历史记录」与官方历史保持同步（不再维护本地观看记录列表）
    LaunchedEffect(currentVideo?.id) {
        val video = currentVideo ?: return@LaunchedEffect
        try {
            while (true) {
                kotlinx.coroutines.delay(10_000L)
                val positionMs = controller.player.currentPosition
                if (positionMs <= 0L) continue
                if (video.bvid.isNotEmpty()) settings.saveProgress(video.bvid, positionMs)
                try {
                    activeRepository.reportHistory(
                        video, positionMs / 1000L, watchDurationSec(video)
                    )
                } catch (_: Exception) { }
            }
        } finally {
            val positionMs = controller.player.currentPosition
            if (positionMs > 0L) {
                if (video.bvid.isNotEmpty()) settings.saveProgress(video.bvid, positionMs)
                val dur = watchDurationSec(video)
                withContext(NonCancellable) {
                    try {
                        activeRepository.reportHistory(video, positionMs / 1000L, dur)
                    } catch (_: Exception) { }
                }
            }
        }
    }

    // 暂停 / 播完时立即同步一次官方历史进度，避免未满 10s 就切走导致历史记录不同步
    LaunchedEffect(playState, currentVideo?.id) {
        val video = currentVideo ?: return@LaunchedEffect
        if (playState is PlayState.Paused) {
            val positionMs = controller.player.currentPosition
            if (positionMs > 0L) {
                if (video.bvid.isNotEmpty()) settings.saveProgress(video.bvid, positionMs)
                try {
                    activeRepository.reportHistory(
                        video, positionMs / 1000L, watchDurationSec(video)
                    )
                } catch (_: Exception) { }
            }
        }
    }

    // ---------- 观看行为心跳 ----------
    // App 登录态（持有 access_key）：官方原生 /x/report/heartbeat/mobile（START 全零 / END 累计）
    //   + 起播 VV /x/report/click/android2（加密二进制）+ App 原生历史 /x/v2/history/report；
    // 仅 Web 登录态：保留 H5 心跳 /x/report/web/heartbeat（首帧 / 每 15s / 暂停 / 续播 / 退出）。
    suspend fun reportHeartbeat(
        repo: FeedRepository,
        video: VideoItem,
        snap: WatchHeartbeatTracker.Snapshot,
        durationSec: Long
    ) {
        try {
            repo.reportWatchHeartbeat(
                video = video,
                playType = snap.playType,
                playedSec = snap.playedSec,
                realtimeSec = snap.realtimeSec,
                startTsSec = snap.startTsSec,
                videoDurationSec = durationSec,
                lastProgressSec = snap.lastProgressSec,
                maxProgressSec = snap.maxProgressSec,
                session = snap.sessionId
            )
        } catch (_: Exception) { }
    }
    suspend fun reportAppHeartbeat(
        repo: FeedRepository,
        video: VideoItem,
        snap: AppPlaybackTracker.Snapshot,
        durationSec: Long,
        quality: Int
    ) {
        try {
            repo.reportAppWatchHeartbeat(
                video = video,
                isStart = snap.isStart,
                playedTimeSec = snap.playedTimeSec,
                actualPlayedTimeSec = snap.actualPlayedTimeSec,
                pausedTimeSec = snap.pausedTimeSec,
                totalTimeSec = snap.totalTimeSec,
                startTsSec = snap.startTsSec,
                lastProgressSec = snap.lastProgressSec,
                maxProgressSec = snap.maxProgressSec,
                videoDurationSec = durationSec,
                session = snap.sessionId,
                quality = quality
            )
        } catch (_: Exception) { }
    }
    // 每个视频独立一份会话状态：切换视频后旧 effect 的 finally 仍持有旧 tracker，互不干扰
    val watchTracker = remember(currentVideo?.id) {
        WatchHeartbeatTracker(videoId = currentVideo?.id.orEmpty())
    }
    val appTracker = remember(currentVideo?.id) {
        AppPlaybackTracker(videoId = currentVideo?.id.orEmpty())
    }
    val latestPlayStateForHeartbeat by rememberUpdatedState(playState)
    val latestRepoForHeartbeat by rememberUpdatedState(activeRepository)
    val latestQualityForHeartbeat by rememberUpdatedState(currentQn)
    val latestSpeedForHeartbeat by rememberUpdatedState(playbackSpeed)
    // 15s 采样（只更新统计，不额外发请求）+ 切走时退出上报
    LaunchedEffect(currentVideo?.id) {
        val video = currentVideo ?: return@LaunchedEffect
        val tracker = watchTracker
        val nativeTracker = appTracker
        val repo = latestRepoForHeartbeat
        try {
            while (true) {
                delay(15_000L)
                if (latestPlayStateForHeartbeat is PlayState.Playing) {
                    tracker.onTick(watchPositionSec())?.let { snap ->
                        reportHeartbeat(repo, video, snap, watchDurationSec(video))
                    }
                    nativeTracker.onTick(
                        watchPositionSec(),
                        System.currentTimeMillis(),
                        latestSpeedForHeartbeat
                    )
                }
            }
        } finally {
            val nowMs = System.currentTimeMillis()
            tracker.onExit(watchPositionSec())?.let { snap ->
                withContext(NonCancellable) {
                    reportHeartbeat(repo, video, snap, watchDurationSec(video))
                }
            }
            nativeTracker.onExit(watchPositionSec(), nowMs, latestSpeedForHeartbeat)?.let { snap ->
                withContext(NonCancellable) {
                    reportAppHeartbeat(
                        repo, video, snap, watchDurationSec(video), latestQualityForHeartbeat
                    )
                }
            }
        }
    }
    // 首帧 / 暂停 / 续播：playState 变化即时上报
    LaunchedEffect(playState, currentVideo?.id) {
        val video = currentVideo ?: return@LaunchedEffect
        val repo = activeRepository
        val durationSec = watchDurationSec(video)
        val quality = currentQn
        val nowMs = System.currentTimeMillis()
        when (playState) {
            is PlayState.Playing -> {
                val webSnap = watchTracker.onPlaying(watchPositionSec(), nowMs / 1000L)
                if (!appTracker.started) {
                    val appSnap = appTracker.onFirstPlay(watchPositionSec(), nowMs, playbackSpeed)
                    if (appSnap != null) {
                        scope.launch {
                            // 起播 VV（官方客户端在首帧起播时上报一次）
                            try { repo.reportAppVvClick(video, quality, appSnap.sessionId) } catch (_: Exception) { }
                            reportAppHeartbeat(repo, video, appSnap, durationSec, quality)
                        }
                    }
                } else {
                    // 暂停后恢复：只恢复计时，不重复 VV / START
                    appTracker.onResume(nowMs, playbackSpeed)
                }
                if (webSnap != null) {
                    scope.launch { reportHeartbeat(repo, video, webSnap, durationSec) }
                }
            }
            is PlayState.Paused -> {
                val webSnap = watchTracker.onPaused(watchPositionSec())
                if (webSnap != null) {
                    scope.launch { reportHeartbeat(repo, video, webSnap, durationSec) }
                }
                appTracker.onPause(watchPositionSec(), nowMs, playbackSpeed)?.let { appSnap ->
                    scope.launch { reportAppHeartbeat(repo, video, appSnap, durationSec, quality) }
                }
            }
            else -> Unit
        }
    }

    LaunchedEffect(playbackSpeed) {
        controller.setSpeed(playbackSpeed)
        appTracker.onSpeedChange(System.currentTimeMillis(), playbackSpeed)
        if (settings.rememberSpeed) settings.lastSpeed = playbackSpeed
    }

    // 定时关闭：到点后暂停播放并给出提示，不影响视频流本身
    LaunchedEffect(settings.sleepTimerMinutes) {
        val minutes = settings.sleepTimerMinutes
        if (minutes <= 0) return@LaunchedEffect
        kotlinx.coroutines.delay(minutes * 60_000L)
        controller.player.pause()
        notice = "定时关闭已到点，播放已暂停"
    }

    // 只读公开弹幕列表：按当前视频加载，接口异常时静默降级为空（不影响刷流）
    LaunchedEffect(currentVideo?.id, activeRepository, partCid) {
        val base = currentVideo ?: return@LaunchedEffect
        val video = if (partCid > 0L) base.copy(cid = partCid) else base
        danmakuItems = try {
            activeRepository.danmaku(video)
        } catch (e: Exception) {
            emptyList()
        }
    }

    // 当前视频的背景音乐：按视频 / 分 P 从官方 tag 接口获取，切换视频时先清空避免串台
    LaunchedEffect(currentVideo?.id, activeRepository, partCid) {
        currentBgm = null
        val base = currentVideo ?: return@LaunchedEffect
        val video = if (partCid > 0L) base.copy(cid = partCid) else base
        currentBgm = try {
            activeRepository.videoBgm(video)
        } catch (e: Exception) {
            null
        }
    }

    // 进入小窗时收起全部覆盖层（抽屉 / 搜索 / 评论 / 弹层等），小窗里只保留视频画面
    LaunchedEffect(pipMode) {
        if (pipMode) {
            showDrawer = false
            showSearch = false
            showLibrary = null
            showComments = false
            showQualityPicker = false
            showSpeedMenu = false
            showQuickActions = false
            showDanmakuInput = false
            captionExpanded = false
            showAuthorSheet = null
            showAccountSheet = false
            if (fineActive) dismissFineSeek()
        }
    }

    // 系统返回 / 侧滑返回：按层级逐页关闭当前覆盖层，只有回到主刷流页才退出应用
    BackHandler(
        enabled = !pipMode && (
            fineActive || showSpeedMenu || showQualityPicker || showComments || captionExpanded || showSearch ||
                showLibrary != null || showDrawer || customFeed != null
            )
    ) {
        when {
            fineActive -> dismissFineSeek()
            showSpeedMenu -> showSpeedMenu = false
            showQualityPicker -> showQualityPicker = false
            showComments -> showComments = false
            captionExpanded -> captionExpanded = false
            showSearch -> showSearch = false
            showLibrary != null -> closeLibraryToDrawer()
            showDrawer -> showDrawer = false
            customFeed != null -> popFeedSnapshot()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // 抖音式 letterbox：视频区域外一律纯黑，不再用封面 / 首帧填充全屏
            .background(Color.Black)
            // 记录根容器坐标，画质入口的 boundsInRoot 需换算成容器内的相对偏移
            .onGloballyPositioned {
                val rect = it.boundsInRoot()
                if (rootRect != rect) rootRect = rect
            }
    ) {
        val w = maxWidth
        val h = maxHeight
        // 全屏唯一横向基准：顶栏、右侧栏、左下文案与底部进度条共用。
        // 「左上角按钮左缘 / 文案左缘 / 进度条左顶点」与「右上角按钮右缘 /
        // 右侧栏按钮右缘 / 进度条时间右缘」因此分别落在同一条竖直基线上。
        val sidePadding = w * 0.038f
        // 统一控件基准：左上、右上与右侧四个圆形按钮取原两档直径的中间值
        // ((1 + 0.78) / 2 = 0.89)，比顶栏原尺寸略大、比右侧栏原尺寸略小；
        // 所有控件共用同一套尺寸 / 图标 / 字号 / 间距，圆心落在同一条竖直基线上。
        val rawControlSize: Dp = (w * 0.125f).coerceIn(46.dp, 62.dp)
        val controlSize: Dp = rawControlSize * 0.89f
        val iconSize = controlSize * 0.48f
        val controlGap = (w * 0.024f).coerceIn(6.dp, 12.dp)
        // 底部内容（左下文案 / 右侧栏）统一底边距：删掉手势提示行后一起下移，
        // 补齐胶囊行与进度条之间原先留出的空档，两者仍处在同一水平基准
        val contentBottom = h * 0.078f
        val controlTextSize = (w.value * 0.034f).coerceIn(12f, 16f).sp
        val captionTextStyle = MaterialTheme.typography.bodyMedium.copy(
            fontSize = (w.value * 0.036f).coerceIn(13f, 17f).sp,
            color = BiliFlowTokens.TextPrimary,
            shadow = Shadow(Color.Black.copy(alpha = 0.65f), blurRadius = 4f)
        )
        val authorStyle = captionTextStyle.copy(
            fontSize = (w.value * 0.042f).coerceIn(15f, 19f).sp,
            fontWeight = FontWeight.Bold
        )
        val countStyle = MaterialTheme.typography.labelMedium.copy(
            fontSize = controlTextSize * 0.82f,
            color = BiliFlowTokens.TextPrimary,
            fontWeight = FontWeight.Medium
        )
        val density = LocalDensity.current

        // 面板 / 推入 / 抽屉弹簧进度只在 graphicsLayer / draw 阶段读取（见下方 .value），
        // 组合期不读取，动画期间根作用域不再逐帧重组。


        // 与全屏页推入共用同一条弹簧曲线，保证页面位移与底层视差同起同止、可中断重定向

        // 当前视频按真实宽高比在屏幕内的 fit 尺寸：横屏占满宽度居中，竖屏尽量大且不拉伸。
        // 比例来自 layoutAspect（切页时先取已知比例 / 沿用上一页，真实尺寸回调后校准），
        // 不再直接读共享播放器的 videoSize：它会在切页瞬间归零，导致整页回退 16:9 重排。
        val videoAspect = layoutAspect.takeIf { it > 0f } ?: (16f / 9f)
        val fitWidth = minOf(w, h * videoAspect)
        val fitHeight = fitWidth / videoAspect
        // 评论区展开排版：面板顶边与视频底边贴合；较高视频由评论面板覆盖视频下方一部分
        val commentLayout = remember(w, h, videoAspect) {
            computeCommentLayout(w.value, h.value, videoAspect)
        }

        // 播放页手势层：纯 Kotlin 状态机消歧，双击打开评论区 / 快进快退绝不误触发单击暂停；
        // 长按左右 1/3 倍速（下滑锁定），中间 1/3 长按呼出功能面板；
        // 按 Apple HIG 给手势结果配轻触感：双击 / 长按成功时各给一次轻微震动反馈
        val gestureModifier = Modifier.playerGestures(
            machine = gestureMachine,
            onAction = { action ->
                when (action) {
                    GestureAction.OpenComments, GestureAction.SeekBack, GestureAction.SeekForward ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    else -> Unit
                }
                vm.onGestureAction(action, currentVideo)
            },
            onLongPressStart = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (speedLocked) {
                    // 已锁定倍速：再次长按不再翻倍，直接解除锁定并恢复 1 倍速
                    restoreOnLongPress = true
                    speedLocked = false
                    speedBeforeLongPress = 1f
                    playbackSpeed = 1f
                } else {
                    restoreOnLongPress = false
                    val current = controller.player.playbackParameters.speed
                    speedBeforeLongPress = current
                    playbackSpeed = (current * 2f).coerceAtMost(4f)
                }
            },
            onLongPressEnd = { locked ->
                if (locked) {
                    // 恢复模式下下滑则重新锁定到 2 倍速，而非停留在 1 倍速
                    if (restoreOnLongPress) playbackSpeed = 2f
                    speedLocked = true
                } else {
                    playbackSpeed = speedBeforeLongPress
                }
                restoreOnLongPress = false
            },
            onLockProgress = { lockProgress = it },
            onZoom = { value ->
                zoom = value
                gestureHint = if (value > 1.01f) "画面 ${"%.1f".format(value)}x" else null
            },
            currentZoom = { zoom },
            lockThresholdPx = with(density) { (h * 0.055f).toPx() },
            // 中间 1/3 长按弹出抖音式功能面板（复制 BV / 链接 / 分享等），不触发倍速
            onLongPressCenter = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                showQuickActions = true
            }
        )

        // 底层刷流统一放进可变换容器：全屏页推入 / 抽屉打开时做 iOS 式缩放、视差与压暗；
        // 不再动态切换圆角裁切，避免为整层视频额外创建离屏图层导致转场掉帧
        Box(
            modifier = Modifier
                .fillMaxSize()
                // 动画进度一律在 graphicsLayer / draw 阶段读取（xxxFractionState.value），
                // 组合期不读取 → 面板 / 抽屉 / 推入弹簧动画期间根作用域零重组
                .graphicsLayer {
                    val pushFraction = pushFractionState.value
                    val drawerFraction = drawerFractionState.value
                    // 抽屉与个人内容页交接时以抽屉姿态为准，push 视差权重随抽屉展开衰减到 0，
                    // 避免 -0.30w 与 +0.06w 同时反向拉扯底层视频流露出黑色空隙
                    val pushWeight = pushFraction * (1f - drawerFraction)
                    val scale = 1f - 0.055f * drawerFraction - 0.035f * pushWeight
                    scaleX = scale
                    scaleY = scale
                    translationX = size.width * (0.06f * drawerFraction - 0.30f * pushWeight)
                }
                .then(sourceSwipeModifier)
        ) {
        // 切换来源时的旧页冻结底图：直接绘制切换瞬间抓到的真实视频帧（与旧页最后一帧一致）。
        // 采用与上下滑一致的「整页轨道」语义：新页（含共享视频层）从目标侧 1:1 推入，
        // 旧帧以同样速度向反侧 1:1 滑出，两页紧贴、不缩放、不压暗、不反向视差。
        if (showOutgoingBackdrop && (outgoingFrame != null || outgoingVideo != null)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .graphicsLayer {
                        // 旧页画面留在原位不动，新页从目标侧整页滑入覆盖：
                        // 新页首帧未就绪时保持透明，透出旧页画面，切源全程不黑屏
                        translationX = sourceDragPx
                    }
            ) {
                val frame = outgoingFrame
                if (frame != null) {
                    // 与共享视频层同一构图：按旧视频比例放进居中 fit 框，避免裁切 / 位置跳变
                    val oldAspect = (outgoingVideo?.id?.let { knownAspects[it] } ?: layoutAspect)
                        .takeIf { it > 0f } ?: (16f / 9f)
                    val oldFitWidth = minOf(w, h * oldAspect)
                    val oldFitHeight = oldFitWidth / oldAspect
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(width = oldFitWidth, height = oldFitHeight)
                    ) {
                        Image(
                            bitmap = frame,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                } else {
                    // 兜底（抓帧失败，如 PiP 或极早期）：用降采样封面
                    VideoPlaceholder(
                        video = outgoingVideo,
                        modifier = Modifier.fillMaxSize(),
                        soft = true,
                        tuning = controller.tuning
                    )
                }
            }
        }

        // 来源待命卡片的横向轨道位置：与当前页 / 退场页 1:1 紧贴，横拖与胶囊切换共用同一条轨道
        fun sourceLayerOffsetX(cardSource: FeedSource, widthPx: Float): Float {
            val from = transitionFromSource
            val enter = feedEnter.value
            if (from != null && from != source && enter > 0.001f) {
                return when (cardSource) {
                    source -> feedDir * enter * widthPx
                    from -> -feedDir * (1f - enter) * widthPx
                    else -> -feedDir * widthPx
                }
            }
            return (cardSource.ordinal - source.ordinal) * widthPx + sourceDragPx
        }

        // 步骤2 + 步骤6：固定物理槽位各自绑定一个常驻 PlayerView（切页 / 切源不重建视图、不重绑 Surface）。
        // 统一 5 个槽位 = 主播放 + 预览 + 保留 + 2 个来源待命；来源待命槽位常驻渲染其它两张
        // 来源卡片的真实视频首帧，横拖 / 切源时随轨道 1:1 滑入，不再用静态封面或冻结帧凑数。
        if (!pipMode) {
            // M-3 落地：视频画面由原生舞台承载（SurfaceView 直通合成，在 Compose 内容之下），
            // 轨道数学由帧循环同步到 View 属性；本层只保留占位 / 冻结帧等 Compose 覆盖物。
            AndroidView(factory = { slotStage }, modifier = Modifier.fillMaxSize())
            LaunchedEffect(slotStage) {
                while (isActive) {
                    withFrameNanos {
                        // 与旧 graphicsLayer 完全一致的轨道数学，逐帧同步到原生 View（值不变时零写入）。
                        // 注意：所有 Compose 状态都在本帧回调内读取，不在组合期读取（帧预算约束）。
                        val mainSlotNow = mainSlot
                        val previewSlotIndex = controller.currentPreviewSlot
                        val reserveSlotIndex = controller.currentReserveSlot
                        val offsetFraction = pagerState.currentPageOffsetFraction
                        val enter = feedEnter.value
                        val transitionActive = feedSwitching || enter > 0.001f ||
                            sourceDragTarget != null || abs(sourceDragPx) > 0.5f
                        val sheetFraction = sheetFractionState.value
                        val mainReadyForLayer = firstFrameReady && controller.firstFrameRendered.value &&
                            playbackVideoId == currentVideo?.id
                        val mainLayerHasFrame = mainReadyForLayer ||
                            currentVideo?.let { lastFrames[it.id] ?: firstFrames[it.id] } != null ||
                            (previewVideo?.id == currentVideo?.id && previewFirstFrame &&
                                controller.previewVideoId == currentVideo?.id)
                        val previewLayerReady = previewVideo != null && previewFirstFrame &&
                            controller.previewVideoId == previewVideo?.id
                        val frameH = slotStage.height.coerceAtLeast(1).toFloat()
                        for (slot in 0 until controller.slotCount) {
                            val isMainRole = slot == mainSlotNow
                            val isPreviewRole = !isMainRole && slot == previewSlotIndex
                            val isReserveRole = !isMainRole && slot == reserveSlotIndex
                            val isStandbyRole = !isMainRole && !isPreviewRole && !isReserveRole
                            val standbySource = if (isStandbyRole && customFeed == null) {
                                sourceSlotMap.entries.firstOrNull { it.value == slot }?.key
                            } else null
                            val standbyFirstFrame = slotFrames.getOrElse(slot) { false }
                            val slotReady = when {
                                isMainRole -> mainReadyForLayer
                                isPreviewRole -> previewLayerReady
                                isStandbyRole -> standbyFirstFrame && standbySource != null
                                else -> false
                            }
                            val tx = when {
                                isStandbyRole && standbySource != null ->
                                    sourceLayerOffsetX(standbySource, slotStage.width.toFloat())
                                else -> feedDir * enter * slotStage.width + sourceDragPx
                            }
                            val ty = when {
                                isMainRole -> -offsetFraction * frameH
                                isPreviewRole ->
                                    (previewPage - currentPage - offsetFraction) * frameH
                                else -> 0f
                            }
                            val visible = when {
                                isMainRole -> true
                                isPreviewRole && slotReady -> true
                                isStandbyRole && slotReady && transitionActive -> true
                                else -> false
                            }
                            val sheetLift = if (isMainRole && (sheetFraction > 0.001f || sheetDragPx > 0f)) {
                                (frameH * commentLayout.videoLiftFraction * sheetFraction + sheetDragPx)
                                    .coerceAtMost(0f)
                            } else 0f
                            slotStage.applyTransform(
                                slot = slot,
                                translationX = tx,
                                translationY = ty,
                                visible = visible,
                                backingOpaque = !isMainRole || mainLayerHasFrame,
                                scale = if (isMainRole) zoom else 1f,
                                sheetLift = sheetLift
                            )
                        }
                    }
                }
            }
            // 新页是否已有可展示画面（主槽位首帧就绪 / 有冻结帧或首帧级占位 / 预览槽位已接管）
            val mainReadyForLayer = firstFrameReady && controller.firstFrameRendered.value &&
                playbackVideoId == currentVideo?.id
            val previewLayerReady = previewVideo != null && previewFirstFrame &&
                controller.previewVideoId == previewVideo?.id
            // 角色换算（读取 mainSlot 状态后重新计算）：主播放 / 预览（下一张卡片）/ 保留（上一张主卡片）/ 来源待命
            val previewSlotIndex = controller.currentPreviewSlot
            val reserveSlotIndex = controller.currentReserveSlot
            val standbySourceBySlot = sourceSlotMap.entries.associate { it.value to it.key }
            for (slot in 0 until controller.slotCount) {
                key(slot) {
                    val isMainRole = slot == mainSlot
                    val isPreviewRole = !isMainRole && slot == previewSlotIndex
                    // 保留槽位（上一张卡片）保持静音暂停待命：图层始终隐藏，翻回 / 切回时直接角色互换
                    val isReserveRole = !isMainRole && slot == reserveSlotIndex
                    val isStandbyRole = !isMainRole && !isPreviewRole && !isReserveRole
                    val standbySource = standbySourceBySlot[slot]?.takeIf { isStandbyRole && customFeed == null }
                    val standbyFirstFrame = slotFrames.getOrElse(slot) { false }
                    val slotAspect = when {
                        isMainRole -> videoAspect
                        isPreviewRole -> (previewVideo?.let { knownAspects[it.id] } ?: layoutAspect)
                            .takeIf { it > 0f } ?: (16f / 9f)
                        isStandbyRole -> (controller.slotAspect(slot).takeIf { it > 0f }
                            ?: standbySource?.let { sourceCards[it]?.let { snap -> knownAspects[snap.bvid] } }
                            ?: layoutAspect).takeIf { it > 0f } ?: (16f / 9f)
                        else -> layoutAspect.takeIf { it > 0f } ?: (16f / 9f)
                    }
                    val slotFitW = minOf(w, h * slotAspect)
                    val slotFitH = slotFitW / slotAspect
                    val slotReady = when {
                        isMainRole -> mainReadyForLayer
                        isPreviewRole -> previewLayerReady
                        isStandbyRole -> standbyFirstFrame && standbySource != null
                        else -> false
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            // graphicsLayer 必须在 background 之前：非主角色未就绪时 alpha=0 连黑底一起隐藏，
                            // 否则黑底画在图层外始终实心，会把另一路画面整屏盖黑
                            .graphicsLayer {
                                // 横向切源跟手位移 + 切源推入位移：顶栏固定不动，内容区整体平移
                                translationX = when {
                                    isStandbyRole && standbySource != null ->
                                        sourceLayerOffsetX(standbySource, size.width)
                                    else -> feedDir * feedEnter.value * size.width + sourceDragPx
                                }
                                // 主角色：-currentPageOffsetFraction * h（与 Pager 当前页轨道位置一致，滑到哪画面到哪）；
                                // 预览角色：(previewPage - currentPage - offset) * h（相邻页在轨道上的自然位置）；
                                // 待命 / 保留角色：隐藏或横向待命，不参与竖向位移
                                translationY = when {
                                    isMainRole -> -pagerState.currentPageOffsetFraction * size.height
                                    isPreviewRole ->
                                        (previewPage - currentPage - pagerState.currentPageOffsetFraction) *
                                            size.height
                                    else -> 0f
                                }
                                // 主角色恒为不透明（未就绪时由占位 / 旧页底图兜底）；预览角色首帧就绪前透明；
                                // 待命角色仅过渡期间可见；保留角色恒隐藏。
                                // transitionActive 必须在 layer lambda 内计算：动画期间每帧只更新图层属性，
                                // 不触发重组（composition 里读 feedEnter.value 会把动画变成逐帧重组风暴）
                                alpha = run {
                                    val transitionActive = feedSwitching || feedEnter.value > 0.001f ||
                                        sourceDragTarget != null || kotlin.math.abs(sourceDragPx) > 0.5f
                                    when {
                                        isMainRole -> 1f
                                        isPreviewRole && slotReady -> 1f
                                        isStandbyRole && slotReady && transitionActive -> 1f
                                        else -> 0f
                                    }
                                }
                            }
                            // 黑底已随 M-3 迁入原生舞台（SlotVideoStage backing）：本层只画占位 / 冻结帧等覆盖物
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    // 面板展开上挤 / 下拉跟手：进度与位移均在图层属性阶段读取，不触发重组
                                    val sheetFraction = sheetFractionState.value
                                    if (isMainRole && (sheetFraction > 0.001f || sheetDragPx > 0f)) {
                                        translationY =
                                            (size.height * commentLayout.videoLiftFraction * sheetFraction + sheetDragPx)
                                                .coerceAtMost(0f)
                                    }
                                }
                        ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(width = slotFitW, height = slotFitH)
                        ) {
                            // 视频画面已由原生舞台（slotStage）承载；此处只剩主角色未就绪时的占位与冻结帧
                            if (isMainRole && !mainReadyForLayer) {
                                    val resumeFrame = currentVideo?.let { lastFrames[it.id] ?: firstFrames[it.id] }
                                    if (resumeFrame != null) {
                                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                                            Image(
                                                bitmap = resumeFrame,
                                                contentDescription = null,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    } else {
                                        VideoPlaceholder(
                                            video = currentVideo,
                                            modifier = Modifier.fillMaxSize(),
                                            soft = sourceSwitchPlaceholder,
                                            tuning = controller.tuning
                                        )
                                    }
                                }
                                // 大页面遮挡期间冻结真实画面帧，抽屉 / 个人内容页退场时不露黑底；
                                // 淡入淡出只在图层属性阶段读进度，避免组合期逐帧重组
                                if (isMainRole) {
                                    val freezeFrame = currentVideo?.let { lastFrames[it.id] }
                                    if (freezeFrame != null) {
                                        Image(
                                            bitmap = freezeFrame,
                                            contentDescription = null,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer { alpha = overlayFreezeAlphaState.value }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 页面上下压暗渐变（保证顶栏与左下文案可读）：brush 全部一致，remember 复用避免每页每次重组重建
        val pageScrimBrush = remember {
            Brush.verticalGradient(
                0f to Color.Black.copy(alpha = 0.42f),
                0.18f to Color.Transparent,
                0.74f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.52f)
            )
        }

        // 1. 分页层只承载透明手势区、相邻页封面、弹幕与交互 UI，绝不放 PlayerView
        VerticalPager(
            state = pagerState,
            // 预组合前后相邻页：滑到下一半时那一页的封面 / 冻结帧早已加载好，跟手即见画面
            beyondViewportPageCount = 1,
            // 抖音式吸附手感：每次 fling 最多翻过 1 页、落定弹簧收紧（response≈0.256s, damping 0.9），
            // 松手即咬合、不拖泥带水；参数集中在 IosMotion.PagerSnapSpring，改前改后可直接对比录屏
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                pagerSnapDistance = PagerSnapDistance.atMost(1),
                snapAnimationSpec = IosMotion.PagerSnapSpring,
                snapPositionalThreshold = 0.5f
            ),
            modifier = Modifier
                .fillMaxSize()
                // 推荐 / 关注 / 热门切换：新页带内容从目标方向整页推入覆盖旧页，不淡出、不缩放
                .graphicsLayer {
                    translationX = feedDir * feedEnter.value * size.width + sourceDragPx
                    alpha = 1f
                }
        ) { page ->
            // 每页用自己的视频数据渲染 UI，随 VerticalPager 整页滑走；
            // 只有顶栏与系统级覆盖层留在屏幕层不动（抖音式切页观感）。
            val currentVideo = feedItems.getOrNull(page)
            val isCurrentPage = page == currentPage
            // 视觉页：与共享视频层负责的页一致（跨过半页即切到新页），当前页透明透出共享视频层，
            // 其余页用冻结帧 / 封面占位；落定前后同一页的身份不变，画面不跳。
            // 在页面 lambda 内读取 pagerState.currentPage：只有可见页作用域随过半页更新，不波及根作用域。
            val visualPage = (pendingPage ?: pagerState.currentPage)
                .coerceIn(0, (feedItems.size - 1).coerceAtLeast(0))
            val isVisualPage = page == visualPage
            // 预览层已接管该页画面（预览页 + 预览首帧就绪）时，页内同样透明不画占位，透出下层预览视频
            val previewCoversPage = page == previewPage && previewVideo?.id != null &&
                previewFirstFrame && controller.previewVideoId == previewVideo?.id
            val hidesContent = isVisualPage || previewCoversPage
            // 页面容器在根坐标系中的顶边：用于把子元素根坐标换算成页内相对坐标（翻页滚动时不变）
            var pageTopRootY by remember { mutableFloatStateOf(0f) }
            CompositionLocalProvider(LocalGlassReduced provides !isVisualPage) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { pageTopRootY = it.boundsInRoot().top }
                    // 当前视觉页透明以透出下方共享 PlayerView；预览页透明以透出预览层；其余页黑底 + 占位
                    .background(if (hidesContent && !pipMode) Color.Transparent else Color.Black)
                    .background(pageScrimBrush)
            ) {
                if (isVisualPage && !pipMode) {
                    // 弹幕区固定在「视频画面顶边之上」的黑边里，4 行完整高度始终不被压扁；
                    // 评论区 / 详情面板展开时随共享视频画面一起上挤并淡出
                    val laneHeight = (w * 0.062f).coerceIn(22.dp, 28.dp)
                    val zoneGap = 6.dp
                    val zoneHeight = laneHeight * 4
                    val idealCenterOffset = fitHeight * 0.5f + zoneGap + zoneHeight * 0.5f
                    val maxCenterOffset = h * 0.5f - h * 0.16f - zoneHeight * 0.5f
                    val centerOffset = minOf(idealCenterOffset, maxCenterOffset)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val sheetFraction = sheetFractionState.value
                                if (sheetFraction > 0.001f) {
                                    translationY = size.height * commentLayout.videoLiftFraction * sheetFraction
                                }
                            }
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .offset(y = -centerOffset)
                                .fillMaxWidth()
                                .height(zoneHeight)
                        ) {
                            DanmakuLayer(
                                items = danmakuItems,
                                positionMs = { controller.player.currentPosition },
                                enabled = danmakuEnabled,
                                lanes = settings.danmakuLines,
                                opacity = settings.danmakuOpacity,
                                blockLevel = settings.danmakuBlockLevel,
                                blockWords = remember(settings.revision) { settings.blockWords() },
                                playing = rawPlaybackState == PlaybackState.Playing,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = (1f - sheetFractionState.value).coerceIn(0f, 1f) }
                            )
                        }
                    }
                } else if (previewCoversPage && !pipMode) {
                    // 预览层已提供该页的实时画面：页内只保留 UI（下方文案 / 右侧栏），不画占位
                } else if (!pipMode) {
                    // 相邻页（手指拖动过程中滑入 / 滑出的那一页）：与共享视频层保持同一构图，
                    // 按该页视频宽高比放进居中 fit 框（冻结帧优先、已预取的清晰封面兜底），
                    // 跨过半页共享层接管该页时画面位置与裁切完全一致，不会跳变
                    val pageAspect = (currentVideo?.id?.let { knownAspects[it] } ?: layoutAspect)
                        .takeIf { it > 0f } ?: (16f / 9f)
                    val pageFitWidth = minOf(w, h * pageAspect)
                    val pageFitHeight = pageFitWidth / pageAspect
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(width = pageFitWidth, height = pageFitHeight)
                        ) {
                            val frame = currentVideo?.let { lastFrames[it.id] ?: firstFrames[it.id] }
                            if (frame != null) {
                                Image(
                                    bitmap = frame,
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                VideoPlaceholder(
                                    video = currentVideo,
                                    modifier = Modifier.fillMaxSize(),
                                    soft = false,
                                    tuning = controller.tuning
                                )
                            }
                        }
                    }
                }

                // 手势层置于本页 UI 之下：UI 控件声明在其后，命中时消费点击不误触暂停
                Box(modifier = Modifier.fillMaxSize().then(gestureModifier))

                // 4b. 清晰度档位面板：档位完全来自 playurl 的 support_formats，
                //     只有本次响应实际下发视频流的档位可点，切档后从当前进度续播。
                //     面板贴着画质入口「正上方」弹出，压住文案不做避让；玻璃改为不透明实底，
                //     并提到最上层（左下文案声明在其后，默认会盖住面板），避免文字互相重叠。
                if (isVisualPage && showQualityPicker && qualityAnchor != Rect.Zero && rootRect != Rect.Zero) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(1f)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { showQualityPicker = false }
                    )
                    val anchorLeft = with(density) { (qualityAnchor.left - rootRect.left).toDp() }
                    val anchorTop = with(density) { (qualityAnchor.top - rootRect.top).toDp() }
                    // 外层 Box 底边固定在「入口顶边 - 6dp」，内容高度自适应向上生长，
                    // 因此无需预先测量面板高度即可稳定贴在入口正上方。
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .zIndex(1f)
                            .padding(start = anchorLeft, bottom = h - anchorTop + 6.dp)
                    ) {
                        LiquidGlassSurface(
                            shape = RoundedCornerShape(BiliFlowTokens.CornerMedium),
                            opaque = true,
                            contentPadding = 6.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(w * 0.36f)
                                    .clip(RoundedCornerShape(BiliFlowTokens.CornerMedium * 0.7f))
                                    .background(BiliFlowTokens.Background.copy(alpha = 0.97f))
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "清晰度",
                                    color = BiliFlowTokens.TextMuted,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(start = 8.dp, bottom = 2.dp)
                                )
                                if (qualityOptions.isEmpty()) {
                                    Text(
                                        text = "当前视频暂无可选档位",
                                        color = BiliFlowTokens.TextPrimary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
                                    )
                                }
                                qualityOptions.forEach { option ->
                                    val selected = option.available && option.qn == currentQn
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(BiliFlowTokens.Capsule))
                                            .then(
                                                if (option.available) {
                                                    Modifier.clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null
                                                    ) { switchQuality(option.qn) }
                                                } else Modifier
                                            )
                                            .background(
                                                if (selected) BiliFlowTokens.BiliPink.copy(alpha = 0.30f)
                                                else Color.Transparent
                                            )
                                            .padding(horizontal = 8.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = if (option.available) option.label else "${option.shortLabel} · 需登录",
                                            color = when {
                                                !option.available -> BiliFlowTokens.TextMuted
                                                selected -> BiliFlowTokens.BiliPink
                                                else -> BiliFlowTokens.TextPrimary
                                            },
                                            // 不可用档位带上「需登录」后缀，略收字号保持单行，
                                            // 避免面板被换行撑高、多遮挡一块画面
                                            fontSize = if (option.available) 12.sp else 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (currentVideo != null) {
                    val liked = likedIds.contains(currentVideo.id)
                    // 四个按钮统一「圆形玻璃 + 计数占位」的组结构，组间等距；
                    // 计数占位把点赞/评论底下的数字也算进间距基准，四个圆心因此严格等距
                    // 组间距取上一版（约 10dp）与当前版（约 21dp）之间的中间值，约 16dp
                    val actionGap = (h * 0.020f).coerceIn(12.dp, 20.dp)
                    val countGap = controlGap * 0.5f
                    val countSlotHeight = (h * 0.020f).coerceIn(14.dp, 20.dp)
                    // 右侧栏整体下移：最底部倍速按钮圆心与左下「弹幕 / 画质」胶囊中心同水平基线。
                    // 真机 1080×2400 实测原差约 71px ≈ h * 0.031（末组计数占位造成的抬高量）。
                    val railShift = h * 0.031f
                    val railBackdropBlurPx = with(density) { 20.dp.toPx() }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            // 层级高于展开简介的深色承托底，保证三连蓄力浮层不被遮住
                            .zIndex(1f)
                            .graphicsLayer {
                                alpha = 1f - sheetFractionState.value
                                // v0.35.4：精细调帧浮层激活时右侧栏同样虚化，避免透过半透明面板看到清晰计数
                                renderEffect = if (fineActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    BlurEffect(railBackdropBlurPx, railBackdropBlurPx, TileMode.Clamp)
                                } else {
                                    null
                                }
                            }
                            .navigationBarsPadding()
                            .padding(end = sidePadding, bottom = contentBottom - railShift)
                            // 列宽固定为统一按钮直径：四个圆心与右上角搜索按钮圆心、
                            // 右边缘与进度条时间右缘都落在同一条竖直基线上
                            .width(controlSize),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(actionGap)
                    ) {
                        // 头像（计数位留空，保持组高一致）
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                LiquidGlassSurface(
                                    shape = CircleShape,
                                    // 打开作者半屏页，同时消费点击避免穿透到手势层误触发暂停
                                    onClick = {
                                        showAuthorSheet = AuthorTarget(
                                            mid = currentVideo?.authorMid ?: 0L,
                                            name = currentVideo?.author.orEmpty(),
                                            avatar = currentVideo?.authorAvatar.orEmpty()
                                        )
                                    },
                                    modifier = Modifier.size(controlSize)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    // 头像加载中 / 失败 / 离线示例无头像时露出作者首字兜底
                                    Text(
                                        text = currentVideo?.author?.take(1) ?: "B",
                                        color = BiliFlowTokens.TextPrimary,
                                        fontSize = (controlSize.value * 0.42f).sp,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                    val avatar = currentVideo?.authorAvatar.orEmpty()
                                    if (avatar.isNotBlank()) {
                                        AsyncImage(
                                            model = avatar,
                                            contentDescription = "作者头像",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(controlSize * 0.86f)
                                                .clip(CircleShape)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(countGap))
                            Spacer(Modifier.height(countSlotHeight))
                        }
                        // 点赞（B 站官方大拇指）：单击点赞 / 取消，长按约 0.7s 蓄力一键三连
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(modifier = Modifier.size(controlSize), contentAlignment = Alignment.Center) {
                                LiquidGlassSurface(
                                    shape = CircleShape,
                                    onClick = { toggleLike() },
                                    onLongPress = { startTripleCharge() },
                                    highlighted = liked || tripleCharging,
                                    modifier = Modifier.size(controlSize)
                                ) {
                                    Icon(
                                        imageVector = if (liked || tripleCharge >= 0.12f) AppIcons.ThumbUpFilled else AppIcons.ThumbUpOutline,
                                        contentDescription = "点赞，长按一键三连",
                                        tint = if (liked || tripleCharging) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary,
                                        modifier = Modifier.size(iconSize)
                                    )
                                }
                                if (tripleCharging) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        drawArc(
                                            color = BiliFlowTokens.BiliPink,
                                            startAngle = -90f,
                                            sweepAngle = 360f * tripleCharge.coerceIn(0f, 1f),
                                            useCenter = false,
                                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                                        )
                                    }
                                    // 三连蓄力浮层：点赞 / 投币 / 收藏依次点亮
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopCenter)
                                            .offset(x = -controlSize * 1.05f, y = -controlSize * 0.62f)
                                            .requiredWidth(92.dp)
                                            .clip(RoundedCornerShape(24.dp))
                                            .background(BiliFlowTokens.Surface.copy(alpha = 0.92f))
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        listOf(
                                            AppIcons.ThumbUpFilled to 0.12f,
                                            AppIcons.Coin to 0.42f,
                                            AppIcons.StarFilled to 0.72f
                                        ).forEach { (icon, threshold) ->
                                            Icon(
                                                imageVector = icon,
                                                contentDescription = null,
                                                tint = if (tripleCharge >= threshold) BiliFlowTokens.BiliPink else BiliFlowTokens.TextMuted,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(countGap))
                            Box(modifier = Modifier.height(countSlotHeight), contentAlignment = Alignment.Center) {
                                // 计数直接取服务端 stat（view 接口已补全并在点赞 / 取消时乐观更新），不再叠加 liked 偏移
                                Text(
                                    text = formatCount(currentVideo.likeCount),
                                    style = countStyle
                                )
                            }
                        }
                        // 评论
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            LiquidGlassSurface(
                                shape = CircleShape,
                                onClick = { openComments() },
                                modifier = Modifier.size(controlSize)
                            ) {
                                Icon(
                                    imageVector = AppIcons.Comment,
                                    contentDescription = "评论",
                                    tint = BiliFlowTokens.TextPrimary,
                                    modifier = Modifier.size(iconSize)
                                )
                            }
                            Spacer(Modifier.height(countGap))
                            Box(modifier = Modifier.height(countSlotHeight), contentAlignment = Alignment.Center) {
                                Text(
                                    text = formatCount(
                                        currentVideo.commentCount
                                    ),
                                    style = countStyle
                                )
                            }
                        }
                        // 倍速：圆形玻璃 + 长按下滑时内缘圆环动画（走满一圈即锁定就绪）；
                        // 单击向左弹出玻璃胶囊展示全部倍速档位（可横向滚动），选中后缩回
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val ringInset = (w * 0.010f).coerceIn(3.dp, 5.dp)
                            val ringStroke = (w * 0.008f).coerceIn(2.dp, 4.dp)
                            val animatedRing by animateFloatAsState(
                                targetValue = lockProgress,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "lock ring"
                            )
                            // 圆环画在玻璃内缘而非外扩，避免这一组撑宽列、破坏圆心对齐
                            Box(
                                modifier = Modifier.size(controlSize),
                                contentAlignment = Alignment.Center
                            ) {
                                LiquidGlassSurface(
                                    shape = CircleShape,
                                    onClick = { showSpeedMenu = !showSpeedMenu },
                                    highlighted = playbackSpeed != 1f || speedLocked || showSpeedMenu,
                                    // 记录倍速按钮实际位置，胶囊贴其左侧并垂直居中
                                    onBounds = { if (isCurrentPage && speedAnchor != it) speedAnchor = it },
                                    modifier = Modifier.size(controlSize)
                                ) {
                                    Text(
                                        text = "${formatSpeed(playbackSpeed)}x",
                                        color = if (playbackSpeed == 1f) BiliFlowTokens.TextPrimary else BiliFlowTokens.BiliPink,
                                        fontSize = controlTextSize,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                if (lockProgress > 0f) {
                                    Canvas(modifier = Modifier.fillMaxSize().padding(ringInset)) {
                                        drawArc(
                                            color = if (lockProgress >= 1f) Color.White else BiliFlowTokens.BiliPink,
                                            startAngle = -90f,
                                            sweepAngle = 360f * animatedRing.coerceIn(0f, 1f),
                                            useCenter = false,
                                            style = Stroke(width = ringStroke.toPx(), cap = StrokeCap.Round)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(countGap))
                            Spacer(Modifier.height(countSlotHeight))
                        }
                    }

                    if (currentVideo != null && showSpeedMenu && speedAnchor != Rect.Zero && rootRect != Rect.Zero) {
                        // 点击外部空白收起倍速胶囊（低于胶囊层级，避免拦截选项点击）
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(1.4f)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { showSpeedMenu = false }
                        )
                        // 以倍速按钮实际 bounds 定位：胶囊右缘贴按钮左侧 gap，垂直与按钮圆心对齐
                        val anchorLeftDp = with(density) { (speedAnchor.left - rootRect.left).toDp() }
                        val anchorCenterYDp = with(density) { (speedAnchor.center.y - rootRect.top).toDp() }
                        val capsuleHeight = 40.dp
                        val capsuleMaxWidth = (anchorLeftDp - controlGap - sidePadding)
                            .coerceAtLeast(160.dp)
                        LiquidGlassSurface(
                            shape = RoundedCornerShape(BiliFlowTokens.Capsule),
                            opaque = true,
                            contentPadding = 4.dp,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .zIndex(2f)
                                .padding(
                                    end = (w - anchorLeftDp + controlGap).coerceAtLeast(0.dp),
                                    bottom = (h - anchorCenterYDp - capsuleHeight / 2).coerceAtLeast(0.dp)
                                )
                                .widthIn(max = capsuleMaxWidth)
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(capsuleHeight - 8.dp)
                                    .horizontalScroll(rememberScrollState()),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                SpeedOptions.forEach { speed ->
                                    val selected = kotlin.math.abs(speed - playbackSpeed) < 0.01f
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(BiliFlowTokens.Capsule))
                                            .background(
                                                if (selected) BiliFlowTokens.BiliPink.copy(alpha = 0.30f)
                                                else Color.Transparent
                                            )
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                speedLocked = false
                                                restoreOnLongPress = false
                                                playbackSpeed = speed
                                                showSpeedMenu = false
                                            }
                                            .padding(horizontal = 13.dp, vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${formatSpeed(speed)}x",
                                            color = if (selected) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6. 左下作者与文案（抖音式直接压在画面上；点标题 / 简介唤出底部视频详情面板）
                    val fineBackdropBlurPx = with(density) { 20.dp.toPx() }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .graphicsLayer {
                                alpha = 1f - sheetFractionState.value
                                // v0.35.4：精细调帧浮层激活时，底层文案做真实背景模糊（API 31+），
                                // 上方深色半透明帧队列面板透出柔化后的内容，形成毛玻璃叠层效果
                                renderEffect = if (fineActive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    BlurEffect(fineBackdropBlurPx, fineBackdropBlurPx, TileMode.Clamp)
                                } else {
                                    null
                                }
                            }
                            .navigationBarsPadding()
                            .padding(
                                start = sidePadding,
                                bottom = contentBottom,
                                end = sidePadding + controlSize + controlGap
                            )
                    ) {
                        Text(text = "@${currentVideo.author}", style = authorStyle)
                        Spacer(Modifier.height(h * 0.006f))
                        val meta = captionMeta[currentVideo.id]
                        // B 站有大量视频把简介填成 "-" / "。" 等纯占位符，这类视为无简介
                        val desc = meta?.desc.orEmpty().trim()
                            .takeIf { raw -> raw.any { ch -> ch.isLetterOrDigit() } }.orEmpty()
                        val onlineText = onlineCounts[currentVideo.id]
                        val pubdateText = meta?.pubdate?.takeIf { it > 0L }?.let { formatPublishDate(it) }
                        val infoStyle = countStyle.copy(fontSize = 11.sp)
                        Text(
                            text = currentVideo.title,
                            style = captionTextStyle,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { openDetailSheet() }
                        )
                        // 官方视频信息行：发布时间（精确到分钟）· 人头图标 + 多少人正在看（每 30 秒刷新）
                        if (pubdateText != null || onlineText != null) {
                            Spacer(Modifier.height(h * 0.004f))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (pubdateText != null) {
                                    Text(
                                        text = pubdateText,
                                        // Apple 光学字号：辅助信息不低于 11sp，保证小屏可读性
                                        style = infoStyle,
                                        maxLines = 1
                                    )
                                }
                                if (pubdateText != null && onlineText != null) {
                                    Text(text = " · ", style = infoStyle, maxLines = 1)
                                }
                                if (onlineText != null) {
                                    PersonCountIcon(
                                        tint = countStyle.color,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "${onlineText}人正在看",
                                        style = infoStyle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        // 详细简介默认折叠 2 行；点「展开」/ 简介 / 标题唤出底部视频详情面板
                        if (desc.isNotEmpty()) {
                            Spacer(Modifier.height(h * 0.003f))
                            Text(
                                text = desc,
                                style = countStyle.copy(fontSize = 11.sp, lineHeight = 16.sp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { openDetailSheet() }
                            )
                            Text(
                                text = "展开",
                                color = BiliFlowTokens.BiliPink,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { openDetailSheet() }
                            )
                        }
                        Spacer(Modifier.height(h * 0.005f))
                        Row(
                            modifier = Modifier.onGloballyPositioned { coords ->
                                // 换算成页内相对坐标：翻页滚动时整页一起位移，该值保持不变，
                                // 当前页落定后的最后一帧一定会写入正确值（旧实现用根坐标 + 拖拽门控会记录到中途位置）
                                if (isCurrentPage) {
                                    val localCenterY = coords.boundsInRoot().center.y - pageTopRootY
                                    if (abs(localCenterY - audioRowCenterY) > 0.5f) {
                                        audioRowCenterY = localCenterY
                                    }
                                }
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = null,
                                tint = BiliFlowTokens.TextPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text(
                                // 音频信息按当前视频从官方 tag 接口获取；无 BGM 时回退为视频原声
                                text = currentBgm?.let { "BGM · $it" }
                                    ?: currentVideo.author.takeIf { it.isNotBlank() }?.let { "原声 · @$it" }
                                    ?: "原声",
                                style = countStyle.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 3f)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        // 手势提示文案已移除，留白由下方胶囊行与进度条上移补齐
                        Spacer(Modifier.height(h * 0.008f))
                        // 弹幕开关与画质调节独立成行：两个等高同款胶囊，间距沿用统一基准
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(controlGap)
                        ) {
                            LiquidGlassSurface(
                                shape = RoundedCornerShape(BiliFlowTokens.Capsule),
                                onClick = {
                                    danmakuEnabled = !danmakuEnabled
                                    settings.danmakuEnabled = danmakuEnabled
                                },
                                highlighted = danmakuEnabled
                            ) {
                                Text(
                                    text = if (danmakuEnabled) "弹幕 开" else "弹幕 关",
                                    color = if (danmakuEnabled) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                            // 画质调节入口：点一下弹出档位面板（顶栏右侧已还原为搜索按钮）
                            LiquidGlassSurface(
                                shape = RoundedCornerShape(BiliFlowTokens.Capsule),
                                onClick = {
                                    showSpeedMenu = false
                                    showQualityPicker = !showQualityPicker
                                },
                                highlighted = showQualityPicker,
                                // 记录入口实际位置，供面板贴在其正上方
                                onBounds = { if (isCurrentPage && qualityAnchor != it) qualityAnchor = it }
                            ) {
                                Text(
                                    text = "画质 ${
                                        qualityOptions.find { it.qn == currentQn && it.available }?.shortLabel ?: "自动"
                                    }",
                                    color = if (showQualityPicker) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                            // 多 P 视频显示选集入口，点击展开文案区里的选集列表；播完当前 P 自动接下一 P
                            if (pageParts.size > 1) {
                                val partIndex = (if (partCid > 0L) pageParts.indexOfFirst { it.cid == partCid } else 0)
                                    .coerceAtLeast(0) + 1
                                LiquidGlassSurface(
                                    shape = RoundedCornerShape(BiliFlowTokens.Capsule),
                                    onClick = { openDetailSheet() },
                                    highlighted = partCid > 0L || captionExpanded
                                ) {
                                    Text(
                                        text = "选集 $partIndex/${pageParts.size}",
                                        color = if (partCid > 0L || captionExpanded) BiliFlowTokens.BiliPink else BiliFlowTokens.TextPrimary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                    }

                }

                if (isCurrentPage && !fineActive) {
                    // 7. 播放状态提示（仅当前页，随页一起滑动）：暂停时中央改为圆形透明玻璃 + 三角播放按钮（可点击恢复）
                    // 精细调节期间暂停由长按触发，不显示中央播放按钮，避免遮挡帧预览画面
                    when (playState) {
                        PlayState.Paused -> {
                            // 圆形玻璃收小、三角图标放大，让图标与底圆的比例更协调
                            val playButtonSize = (w * 0.14f).coerceIn(48.dp, 62.dp)
                            LiquidGlassSurface(
                                shape = CircleShape,
                                onClick = { controller.togglePlay() },
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .graphicsLayer { alpha = 1f - sheetFractionState.value }
                                    .size(playButtonSize)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "播放",
                                    tint = BiliFlowTokens.TextPrimary,
                                    modifier = Modifier.size(playButtonSize * 0.60f)
                                )
                            }
                        }
                        PlayState.Loading -> {
                            LiquidGlassSurface(
                                shape = RoundedCornerShape(BiliFlowTokens.CornerMedium),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .graphicsLayer { alpha = 1f - sheetFractionState.value }
                            ) {
                                // 动态三点加载动画取代静态「缓冲中」文字
                                LoadingDots(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 13.dp)
                                )
                            }
                        }
                        is PlayState.Error -> Text(
                            text = "播放失败：${(playState as PlayState.Error).msg}（点击重试）",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .graphicsLayer { alpha = 1f - sheetFractionState.value }
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { switchQuality(qualityQn) }
                        )
                        else -> Unit
                    }
                }

                // 10. 底部 B 站风格进度条（时间 / 缓冲 / 点击与拖动跳转）
                // 进度提供器只在绘制 / 手势阶段读取 controller.progress.value，不订阅 StateFlow；
                // 播放中由进度条内部帧回调逐帧重绘，外层页面不再因进度 5Hz 重组。
                val progressProvider: () -> PlaybackProgress = remember { { controller.progress.value } }
                VideoProgressBar(
                    progressProvider = if (isVisualPage) progressProvider else null,
                    onSeek = { controller.seekTo(it) },
                    boosted = isVisualPage && playbackSpeed != 1f,
                    playing = isVisualPage && rawPlaybackState == PlaybackState.Playing,
                    // 长按精准调节：后台用当前视频流解帧做缩略图条与大图预览
                    videoUrls = if (isVisualPage) controller.currentVideoUrls else emptyList(),
                    // v0.34.0：长按不跳转、保持当前进度；松手后帧队列保持，可继续左右滑动调帧，点空白退出
                    fineActive = isVisualPage && fineActive,
                    fineFraction = fineFraction,
                    onFineActivate = { anchor -> if (isVisualPage) enterFineSeek(anchor) },
                    onFineDrag = { fraction -> if (isVisualPage) dragFineSeek(fraction) },
                    onFineRelease = { fraction -> if (isVisualPage) releaseFineSeek(fraction) },
                    onScrubbingChange = { active ->
                        if (isVisualPage && !fineActive) controller.setScrubbingMode(active)
                    },
                    // 与顶栏、右侧栏、文案共用同一横向基准：左顶点与文案左缘、
                    // 时间右缘与右侧按钮圆右缘分别对齐
                    horizontalPadding = sidePadding,
                    onTrackEnd = { x ->
                        // 只在当前页记录轨道末端；滚页中 x 不变，稳定后写一次即可
                        if (isVisualPage && abs(x - trackEndX) > 0.5f) trackEndX = x
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        // 精细模式下帧队列面板置顶（高于右侧栏 1f / 浮层 2f；全屏手势层仍为 3f）
                        .zIndex(if (fineActive) 2.7f else 0f)
                        .graphicsLayer { alpha = 1f - sheetFractionState.value }
                        .navigationBarsPadding()
                        // 与屏幕最下方留出一段区域（抖音式），避开系统手势区
                        .padding(bottom = h * 0.030f)
                )

                // 默认静音按钮（v0.35.0；v0.35.1 位置修正）：不透明磨砂玻璃圆形按钮，圆心固定在
                // 「音频行中线」与「进度条轨道末端」的交点（横向对齐音频栏、竖向对齐进度条末端），
                // zIndex 置顶并用不透明玻璃盖住重叠区域（避免错层重叠看不清），点击解除静音后消失。
                if (isCurrentPage && muted && !fineActive && !showSpeedMenu &&
                    audioRowCenterY > 0f && rootRect != Rect.Zero && trackEndX > 0f
                ) {
                    // v0.35.3：直径取上一版（w*0.118 ≈ 46dp）与 2/3 版（≈ 31dp）的中间值（5/6，约 39dp）
                    val muteSize = (w * 0.118f * (5f / 6f)).coerceIn(34.dp, 50.dp)
                    val muteCenterX = trackEndX - rootRect.left
                    val muteCenterY = audioRowCenterY
                    LiquidGlassSurface(
                        shape = CircleShape,
                        opaque = true,
                        onClick = { controller.setMuted(false) },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .zIndex(2.6f)
                            .graphicsLayer { alpha = 1f - sheetFractionState.value }
                            .offset {
                                val half = muteSize.toPx() / 2f
                                IntOffset(
                                    (muteCenterX - half).roundToInt(),
                                    (muteCenterY - half).roundToInt()
                                )
                            }
                            .size(muteSize)
                    ) {
                        Icon(
                            imageVector = AppIcons.SpeakerMuted,
                            contentDescription = "取消静音",
                            tint = BiliFlowTokens.BiliPink,
                            modifier = Modifier.size(muteSize * 0.52f)
                        )
                    }
                }

                // 长按帧级精细调节激活后：全屏透明层接管左右滑动调帧与点空白退出；
                // 松手后仍保留该层，直到点按空白区域才收起帧队列并恢复原播放状态
                if (isVisualPage && fineActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(3f)
                            .pointerInput(Unit) {
                                val touchSlop = viewConfiguration.touchSlop
                                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                awaitEachGesture {
                                    val down = awaitFirstDown()
                                    var dragging = false
                                    var lastX = down.position.x
                                    var finished = false
                                    // v0.35.5：拖动速度（px/s，EMA 平滑）驱动灵敏度自适应
                                    var dragVelocity = 0f
                                    var lastMoveAt = down.uptimeMillis
                                    while (!finished) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                        if (change == null) { finished = true; continue }
                                        val x = change.position.x
                                        val dx = x - lastX
                                        // 停顿超过 140ms 重新起算速度，避免旧速度残留导致「慢滑却跳很多」
                                        val dtMs = (change.uptimeMillis - lastMoveAt).coerceAtLeast(1L)
                                        val instV = dx / (dtMs / 1000f)
                                        dragVelocity = if (dtMs > 140L) instV else dragVelocity + (instV - dragVelocity) * 0.35f
                                        lastMoveAt = change.uptimeMillis
                                        if (!dragging && abs(x - down.position.x) > touchSlop) {
                                            dragging = true
                                        }
                                        if (dragging) {
                                            if (dx != 0f) {
                                                // 手感与帧队列一致：向左滑前进、向右滑回退；
                                                // 时间域换算（整屏宽 ≈ 2s 基准）且随力度动态缩放
                                                val dur = controller.progress.value.durationMs
                                                if (dur > 0L) {
                                                    val delta = FineSeekSensitivity.fractionDelta(
                                                        dx, widthPx, dur, abs(dragVelocity)
                                                    )
                                                    dragFineSeek((fineFraction - delta).coerceIn(0f, 1f))
                                                }
                                            }
                                            change.consume()
                                        }
                                        lastX = x
                                        if (change.changedToUp() || !change.pressed) {
                                            // 点按空白（未拖动）：收起帧队列并恢复原播放状态
                                            if (!dragging) dismissFineSeek()
                                            finished = true
                                        }
                                    }
                                }
                            }
                    )
                }
            }
            }
        }

        // 三张来源卡片横向跟手拖动 / 胶囊切换：相邻来源的待命槽位已把真实视频解码到首帧，
        // 这里叠加与原页面一致的文案与右侧栏（从 PageCardSnapshot 还原），于是滑入的是
        // 「视频 + 文案 + 右侧栏都已加载好的整页」，落定后与真实交互页 1:1 无缝衔接。
        // 来源卡片覆层只在「横拖 / 切源过渡」期间需要：平时它们位于屏外 ±1 屏，但仍会被每次根作用域
        // 重组整体组合（每张卡 ~15 个玻璃控件 + 文案 + 进度条），拖慢竖滑与切源。用 derivedStateOf
        // 仅在过渡开始 / 结束时翻转布尔值，过渡之外完全不参与组合。
        val sourceCardTransitionActive by remember {
            derivedStateOf {
                feedSwitching || transitionFromSource != null || sourceDragTarget != null ||
                    kotlin.math.abs(sourceDragPx) > 0.5f || feedEnter.value > 0.001f
            }
        }
        if (customFeed == null && controller.tuning.standbySlots > 0 && sourceCardTransitionActive) {
            for (cardSource in FeedSource.entries) {
                if (cardSource == source) continue
                if (cardSource != transitionFromSource && abs(cardSource.ordinal - source.ordinal) != 1) continue
                val snap = sourceCards[cardSource] ?: continue
                val cardSlot = sourceSlotMap[cardSource]
                val liveReady = cardSlot != null && slotFrames.getOrElse(cardSlot) { false }
                val targetIndex = snap.index.coerceIn(0, (snap.items.size - 1).coerceAtLeast(0))
                val item = snap.items.getOrNull(targetIndex)
                val cardFrame = item?.let { firstFrames[it.id] ?: lastFrames[it.id] } ?: snap.frame
                if (!liveReady && cardFrame == null && item?.coverUrl.isNullOrBlank()) continue
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationX = sourceLayerOffsetX(cardSource, size.width) }
                ) {
                    // 待命槽位尚未出首帧（冷启动极早期）时先用首帧级画面 / 封面兜底，不留黑缝
                    if (!liveReady) {
                        Box(Modifier.fillMaxSize().background(Color.Black))
                        val cardAspect = (item?.id?.let { knownAspects[it] } ?: layoutAspect)
                            .takeIf { it > 0f } ?: (16f / 9f)
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(width = minOf(w, h * cardAspect), height = minOf(w, h * cardAspect) / cardAspect)
                        ) {
                            if (cardFrame != null) {
                                Image(
                                    bitmap = cardFrame,
                                    contentDescription = null,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                AsyncImage(
                                    model = item?.coverUrl.orEmpty(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                    // 与页面一致的顶部 / 底部压暗渐变，保证顶栏与文案可读
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.42f),
                                0.18f to Color.Transparent,
                                0.74f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.52f)
                            )
                        )
                    )
                    if (item != null) {
                        SourceCardOverlay(
                            video = item,
                            favoriteCount = captionMeta[item.id]?.favoriteCount ?: 0,
                            positionMs = if (cardSlot == controller.currentMainSlot) controller.player.currentPosition
                            else snap.positionMs,
                            sidePadding = sidePadding,
                            controlSize = controlSize,
                            controlGap = controlGap,
                            iconSize = iconSize,
                            contentBottom = contentBottom,
                            controlTextSize = controlTextSize,
                            authorStyle = authorStyle,
                            captionTextStyle = captionTextStyle,
                            countStyle = countStyle,
                            h = h
                        )
                    }
                }
            }
        }

        // 空列表（如账号历史 / 稍后再看为空）时给出明确提示，避免整屏纯黑无反馈
        if (feedItems.isEmpty() && !isLoading) {
            Text(
                text = if (customFeed != null) "${customFeed!!.label}：暂无内容" else "暂时没有可刷的内容",
                color = BiliFlowTokens.TextMuted,
                fontSize = 13.sp,
                modifier = Modifier.align(Alignment.Center)
            )
        }
        if (feedItems.isEmpty() && isLoading && !feedSwitching) {
            LoadingDots(modifier = Modifier.align(Alignment.Center), dotSize = 8.dp)
        }
        // 冷启动稳定加载层：盖住占位封面与半成品信息，首帧就绪直接露出视频（顶栏仍在其上）
        if (coldStartHold && !pipMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                LoadingDots(dotSize = 8.dp)
            }
        }

        // 4. 顶部 Bar（左菜单 / 中来源切换 / 右搜索）：三个元素等高、垂直居中，
        //    图标 / 玻璃 / 文字共用统一基准，落在同一水平基线上
        val optionHeight = controlSize
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = 1f - sheetFractionState.value }
                .statusBarsPadding()
                .padding(horizontal = sidePadding, vertical = h * 0.012f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(controlGap)
        ) {
            LiquidGlassSurface(
                shape = CircleShape,
                onClick = { if (customFeed != null) popFeedSnapshot() else showDrawer = true },
                modifier = Modifier.size(controlSize)
            ) {
                Icon(
                    imageVector = if (customFeed != null) Icons.AutoMirrored.Filled.ArrowBack else AppIcons.Menu,
                    contentDescription = if (customFeed != null) "返回" else "菜单",
                    tint = BiliFlowTokens.TextPrimary,
                    modifier = Modifier.size(iconSize)
                )
            }
            if (customFeed != null) {
                Box(
                    modifier = Modifier.weight(1f).height(optionHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = customFeed!!.label,
                        color = BiliFlowTokens.TextPrimary,
                        fontSize = controlTextSize,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else Box(
                modifier = Modifier.weight(1f).height(optionHeight),
                contentAlignment = Alignment.Center
            ) {
                // 抖音式来源标签：等宽标签 + 收窄的中性玻璃胶囊，只做单一水平位移的弹簧滑动。
                // 选中态不改字重（全部 Bold，仅文字颜色过渡），标签宽度恒定，
                // 避免因选中后字体变粗导致标签重新测量、胶囊目标位置滞后而错位或抖动。
                val tabs = FeedSource.entries
                val selectedIndex = tabs.indexOf(pillSource).coerceIn(0, tabs.size - 1)
                // 胶囊只比文字略宽，选项间距收紧，整体在顶栏中间居中
                val tabsMaxWidth = w - sidePadding * 2f - controlSize * 2f - controlGap * 2f
                val tabWidth = (tabsMaxWidth / tabs.size * 0.72f).coerceIn(56.dp, 72.dp)
                val tabGap = 8.dp
                val tabStride = tabWidth + tabGap
                val tabStridePx = with(density) { tabStride.toPx() }
                val pillLeft = remember { Animatable(selectedIndex * tabStridePx) }
                var pillPlaced by remember { mutableStateOf(false) }
                LaunchedEffect(selectedIndex, tabStridePx) {
                    val target = selectedIndex * tabStridePx
                    if (!pillPlaced) {
                        // 首次布局 / 从临时刷流切回时直接就位，不播放滑入动画
                        pillLeft.snapTo(target)
                        pillPlaced = true
                    } else {
                        pillLeft.animateTo(target, IosMotion.TabSpring)
                    }
                }
                Box(
                    modifier = Modifier
                        .width(tabWidth * tabs.size + tabGap * (tabs.size - 1))
                        .height(optionHeight)
                ) {
                    LiquidGlassSurface(
                        shape = RoundedCornerShape(BiliFlowTokens.Capsule),
                        // 与其他圆形按钮使用同一套透亮玻璃，不用高亮实白底，避免胶囊发白
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .offset { IntOffset(pillLeft.value.roundToInt(), 0) }
                            .width(tabWidth)
                            .height(optionHeight)
                    ) { }
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(tabGap),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEach { option ->
                            val selected = option == pillSource
                            val textColor by animateColorAsState(
                                targetValue = if (selected) BiliFlowTokens.TextPrimary
                                else BiliFlowTokens.TextMuted,
                                animationSpec = tween(200, easing = IosMotion.Standard),
                                label = "tabTextColor"
                            )
                            Box(
                                modifier = Modifier
                                    .width(tabWidth)
                                    .height(optionHeight)
                                    .clip(RoundedCornerShape(BiliFlowTokens.Capsule))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        selectSource(option)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = option.label,
                                    color = textColor,
                                    fontSize = controlTextSize,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
            // 右上角还原为搜索按钮：与其它圆形玻璃同尺寸同图标基准，
            // 右边缘与下方右侧栏圆形按钮右边缘处在同一竖直基线。
            // 空点击仅消费事件（沿用中心图标弹跳），避免穿透手势层误暂停；搜索功能不在本期范围。
            LiquidGlassSurface(
                shape = CircleShape,
                onClick = { showSearch = true },
                modifier = Modifier.size(controlSize)
            ) {
                Icon(
                    imageVector = AppIcons.Search,
                    contentDescription = "搜索",
                    tint = BiliFlowTokens.TextPrimary,
                    modifier = Modifier.size(iconSize)
                )
            }
        }


        // 9. 手势状态提示（临时倍速 / 锁定 / 画面缩放）
        gestureHint?.let { hint ->
            LiquidGlassSurface(
                shape = RoundedCornerShape(BiliFlowTokens.CornerMedium),
                contentPadding = 8.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = h * 0.12f)
            ) {
                Text(
                    text = hint,
                    color = BiliFlowTokens.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // 全屏页推入时底层刷流轻微压暗，形成 iOS 式前后层级
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val pushFraction = pushFractionState.value
                    val drawerFraction = drawerFractionState.value
                    val pushWeight = pushFraction * (1f - drawerFraction)
                    drawRect(Color.Black.copy(alpha = 0.22f * pushWeight + 0.16f * drawerFraction))
                }
        )
        } // end 底层刷流（可缩放 / 视差容器）

        // 切换板块时不再常驻居中加载动画：只在切到新页面后、该页视频真正处于
        // Loading / Buffering 或首帧未就绪时，由该页自己的 VideoPlaceholder 与 LoadingDots 呈现

        // 8. 数据源状态提示（降级 / 登录 / 风控拦截），数秒后自动消失，点击可立即关闭
        LaunchedEffect(notice) {
            if (notice != null) {
                kotlinx.coroutines.delay(5000)
                notice = null
            }
        }

        // 可见性门控 + 延迟卸载（v0.30.0 帧预算）：
        // 此前 VideoSheet / LibraryScreen / DrawerSheet 无条件参与每次根作用域重组——切页时 currentVideo
        // 与回调参数变化会让整段重型面板组合体（几十个 lambda、上百个 remember / Effect）被重新执行，
        // 是过半页 / 落定帧出现 100–200ms 主线程长任务（Slow UI thread）的主要来源。
        // 改为「不可见时不入组合」；关闭后保留 450ms 让滑出弹簧播完再移出组合。
        val sheetVisibleNow = showComments || captionExpanded
        var sheetMounted by remember { mutableStateOf(false) }
        LaunchedEffect(sheetVisibleNow) {
            if (sheetVisibleNow) {
                sheetMounted = true
            } else {
                kotlinx.coroutines.delay(450L)
                sheetMounted = false
            }
        }
        val libraryVisibleNow = showLibrary != null
        var libraryMounted by remember { mutableStateOf(false) }
        var lastLibrarySpec by remember { mutableStateOf<CustomFeedSpec>(CustomFeedSpec.History) }
        LaunchedEffect(libraryVisibleNow) {
            if (libraryVisibleNow) {
                showLibrary?.let { lastLibrarySpec = it }
                libraryMounted = true
            } else {
                kotlinx.coroutines.delay(450L)
                libraryMounted = false
            }
        }
        var drawerMounted by remember { mutableStateOf(false) }
        LaunchedEffect(showDrawer) {
            if (showDrawer) {
                drawerMounted = true
            } else {
                kotlinx.coroutines.delay(450L)
                drawerMounted = false
            }
        }

        // 合并面板：简介页签（原视频详情）+ 评论页签（原评论区），弹出入口各自打开对应页签，
        // 仍与画质面板互斥、共用同一套视频上挤弹簧、下拉关闭物理与暖粉近黑配色
        if (currentVideo != null && (sheetVisibleNow || sheetMounted)) {
            val sheetVideo = currentVideo
            val meta = captionMeta[sheetVideo.id]
            val seasonId = meta?.seasonId ?: 0L
            val seasonTitle = meta?.seasonTitle.orEmpty()
            VideoSheet(
                video = sheetVideo,
                repository = activeRepository,
                ownMid = credentials.mid(),
                visible = sheetVisibleNow,
                tab = sheetTab,
                onTabChange = { next ->
                    sheetTab = next
                    if (next == VideoSheetTab.Comments) {
                        captionExpanded = false
                        showComments = true
                    } else {
                        showComments = false
                        captionExpanded = true
                    }
                },
                heightFraction = commentLayout.sheetHeightFraction,
                intro = VideoIntroData(
                    desc = meta?.desc.orEmpty().trim()
                        .takeIf { raw -> raw.any { ch -> ch.isLetterOrDigit() } }.orEmpty(),
                    pubdate = meta?.pubdate ?: 0L,
                    viewCount = meta?.viewCount ?: 0,
                    danmakuCount = meta?.danmakuCount ?: 0,
                    onlineText = onlineCounts[sheetVideo.id],
                    copyright = meta?.copyright ?: 0,
                    tags = videoTags[sheetVideo.id].orEmpty(),
                    likeCount = sheetVideo.likeCount,
                    coinCount = meta?.coinCount ?: 0,
                    favoriteCount = meta?.favoriteCount ?: 0,
                    shareCount = meta?.shareCount ?: 0,
                    liked = likedIds.contains(sheetVideo.id),
                    coined = coinedIds.contains(sheetVideo.id),
                    faved = favedIds.contains(sheetVideo.id),
                    disliked = dislikedIds.contains(sheetVideo.id),
                    parts = pageParts,
                    activeCid = partCid,
                    seasonId = seasonId,
                    seasonTitle = seasonTitle,
                    seasonEpisodes = meta?.seasonEpisodes.orEmpty(),
                    related = relatedCache[sheetVideo.id].orEmpty()
                ),
                onDragOffsetChange = { sheetDragPx = it },
                onDismiss = {
                    showComments = false
                    captionExpanded = false
                },
                onNotice = { notice = it },
                onCountLoaded = { updateVideoCounts(sheetVideo.id, commentCount = it) },
                onOpenLogin = { showAccountSheet = true },
                onLike = { toggleLike() },
                onDislike = {
                    markNotInterested()
                    showComments = false
                    captionExpanded = false
                },
                onCoin = { coinCurrent() },
                onFavorite = { toggleFavoriteCurrent() },
                onShare = { shareCurrent() },
                onOpenAuthor = {
                    showAuthorSheet = AuthorTarget(
                        mid = sheetVideo.authorMid,
                        name = sheetVideo.author,
                        avatar = sheetVideo.authorAvatar
                    )
                },
                onSelectPart = { part ->
                    partCid = part.cid
                    showComments = false
                    captionExpanded = false
                    notice = "已切换到 P${part.page} · ${part.part}"
                },
                onOpenSeasonEpisode = { episode ->
                    if (episode.bvid == sheetVideo.bvid) {
                        val part = pageParts.firstOrNull { episode.cid > 0L && it.cid == episode.cid }
                        if (part != null) {
                            partCid = part.cid
                            notice = "已切换到 P${part.page} · ${part.part}"
                        } else {
                            notice = "已在当前视频"
                        }
                    } else if (seasonId > 0L) {
                        // 合集单集属于同 UP 主的其他视频：按官方合集顺序进入临时刷流并定位到该集
                        openCustomFeed(
                            CustomFeedSpec.Season(
                                seasonId = seasonId,
                                mid = sheetVideo.authorMid,
                                title = seasonTitle,
                                authorName = sheetVideo.author,
                                authorAvatar = sheetVideo.authorAvatar
                            ),
                            episode.bvid
                        )
                    } else {
                        notice = "无法打开合集单集"
                    }
                    showComments = false
                    captionExpanded = false
                },
                onOpenRelated = { item ->
                    openCustomFeed(
                        CustomFeedSpec.Related(sheetVideo.bvid, sheetVideo.title.take(12)),
                        item.id
                    )
                    showComments = false
                    captionExpanded = false
                }
            )
        }

        // 11. 账号面板（扫码 / Cookie 导入 / 凭据管理），由顶栏左侧菜单入口唤起
        if (showAccountSheet) {
            AccountSheet(
                onDismiss = { showAccountSheet = false },
                // 沿用抽屉已读取的资料；已登录时不再重复请求 nav，也不会闪出扫码登录页
                initialProfile = profile,
                onAuthChanged = { message ->
                    notice = message
                    accountVersion++
                }
            )
        }

        // 10a. 长按中间 1/3 弹出的抖音式「更多」网格面板：仅保留与右侧栏 / 文案区不重复的 9 项
        if (showQuickActions && currentVideo != null) {
            QuickActionPanel(
                title = currentVideo.title,
                bvid = currentVideo.bvid,
                loggedIn = activeRepository.isLoggedIn,
                interaction = interaction,
                onDismiss = { showQuickActions = false },
                onNotice = { notice = it },
                onCoin = { coinCurrent() },
                onFavorite = { toggleFavoriteCurrent() },
                onWatchLater = {
                    performInteraction("已加入稍后再看") { activeRepository.addWatchLater(currentVideo) }
                },
                onShare = { shareCurrent() },
                onSendDanmaku = { showDanmakuInput = true },
                onNotInterested = { markNotInterested() },
                onRefreshFeed = {
                    scope.launch {
                        activeRepository.refreshFeed()
                        feedCache.remove(currentFeedKey())
                        loadPage(1, reset = true)
                        notice = "已换一批内容"
                    }
                }
            )
        }

        // 10a-2. 功能面板「发弹幕」独立输入弹层：不用再打开视频详情页打断刷流
        if (showDanmakuInput && currentVideo != null) {
            val video = currentVideo
            SendDanmakuSheet(
                title = video.title,
                loggedIn = activeRepository.isLoggedIn,
                currentPositionMs = controller.player.currentPosition,
                onDismiss = { showDanmakuInput = false },
                onNotice = { notice = it },
                onSend = { text, progressMs -> activeRepository.sendDanmaku(video, text, progressMs) },
                onOpenLogin = { showAccountSheet = true }
            )
        }

        // 10b. 作者半屏页：资料 / 关注 / TA 的视频，点击投稿进作者刷流
        showAuthorSheet?.let { target ->
            AuthorSheet(
                mid = target.mid,
                fallbackName = target.name,
                fallbackAvatar = target.avatar,
                repository = activeRepository,
                onDismiss = { showAuthorSheet = null },
                onOpenAuthorFeed = { spec, videoId ->
                    openCustomFeed(spec, videoId)
                    showSearch = false
                },
                onNotice = { notice = it }
            )
        }

        // 11a. 全屏搜索页：热搜 / 历史 / 联想 / 分类结果，点结果直接进刷流
        // iOS 式推入：整页从右侧滑入，底层刷流同步向左视差并缩小压暗；返回时反向收回
        AnimatedVisibility(
            visible = showSearch,
            enter = IosMotion.pushEnter(),
            exit = IosMotion.pushExit(),
            modifier = Modifier.fillMaxSize().zIndex(2f)
        ) {
            SearchScreen(
                repository = activeRepository,
                settings = settings,
                onDismiss = { showSearch = false },
                onOpenSearchFeed = { spec, videoId ->
                    openCustomFeed(spec, videoId)
                    showSearch = false
                },
                // 从搜索结果点作者：保留搜索页在底层，关闭作者面板后回到原搜索结果
                onOpenAuthor = { mid, name ->
                    showAuthorSheet = AuthorTarget(mid, name)
                }
            )
        }

        // 11a-2. 历史 / 稍后再看 / 收藏夹：官方实时同步的有序视频卡片页，
        // 点击卡片再把有序列表带入沉浸式刷流并定位到该条
        if (libraryVisibleNow || libraryMounted) {
            LibraryScreen(
                visible = libraryVisibleNow,
                spec = showLibrary ?: lastLibrarySpec,
                repository = activeRepository,
                // 从侧边栏进入：返回时回到侧边栏菜单（与设置 / 关于一致）
                onDismiss = { closeLibraryToDrawer() },
                onOpenVideo = { items, videoId, libPage ->
                    showLibrary?.let { openLibraryStream(it, items, videoId, libPage) }
                }
            )
        }

        // 11b. 左侧抽屉：左上菜单唤出，账号卡 / 个人内容入口 / 设置 / 关于
        if (showDrawer || drawerMounted) {
            DrawerSheet(
                visible = showDrawer,
                profile = profile,
                loggedIn = activeRepository.isLoggedIn,
                settings = settings,
                onDismiss = { showDrawer = false },
                onOpenAccount = {
                    showDrawer = false
                    showAccountSheet = true
                },
                onSelectCustomFeed = { spec ->
                    if (spec in setOf(CustomFeedSpec.History, CustomFeedSpec.WatchLater, CustomFeedSpec.Favorites)) {
                        // 个人内容先进入官方实时同步的有序卡片页，点击某条再进视频流
                        showLibrary = spec
                    } else {
                        openCustomFeed(spec)
                    }
                },
                onSettingsChanged = {
                    autoPlayNext = settings.autoPlayNext
                    danmakuEnabled = settings.danmakuEnabled
                },
                // 设置里切换「默认静音」立即生效（开启即静音、关闭即出声）；下次启动按该偏好初始化
                onDefaultMutedChanged = { controller.setMuted(it) }
            )
        }

        // 8. 数据源状态提示（降级 / 登录 / 风控拦截），浮在所有页面之上，数秒后自动消失
        notice?.let { message ->
            LiquidGlassSurface(
                shape = RoundedCornerShape(BiliFlowTokens.CornerMedium),
                contentPadding = 8.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .zIndex(5f)
                    .statusBarsPadding()
                    // 评论面板打开时提示条上移到面板上方的视频区域，避免遮住评论标题
                    .padding(top = if (showComments || captionExpanded) h * 0.025f else h * 0.16f)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { notice = null }
            ) {
                Text(
                    text = message,
                    color = BiliFlowTokens.TextPrimary,
                    fontSize = 12.sp
                )
            }
        }

        // 12. 画中画：小窗只保留视频画面，遮住全部交互 UI（提到所有覆盖层之上）；播放与状态不中断
        if (pipMode) {
            Box(modifier = Modifier.fillMaxSize().zIndex(10f).background(Color.Black)) {
                VideoPlayer(player = controller.player, modifier = Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { }
                )
            }
        }
    }
}

/** 作者半屏页的目标 UP 主。 */
private data class AuthorTarget(val mid: Long, val name: String, val avatar: String = "")

/** 刷流导航键：正式来源 Tab 或临时刷流（搜索 / 作者 / 历史 / 稍后再看 / 收藏夹 / 相关）。 */
private sealed interface FeedKey {
    data class Source(val source: FeedSource) : FeedKey
    data class Custom(val spec: CustomFeedSpec) : FeedKey
}

/** 返回上层刷流时恢复的现场，保证「从哪里来就回哪里去」。 */
private data class FeedSnapshot(
    val key: FeedKey,
    val items: List<VideoItem>,
    val loadedPage: Int,
    val scrollIndex: Int
)

/**
 * 来源待命卡片的视觉 UI（左下文案 + 右侧互动栏 + 底部进度条）：
 * 与真实刷流页共用同一套字号 / 间距 / 玻璃控件，横拖与切源过渡期间直接覆盖在
 * 已解码首帧的待命槽位之上，落定换成真实交互页时位置 1:1 对齐、无重排与弹字。
 */
@Composable
private fun BoxScope.SourceCardOverlay(
    video: VideoItem,
    favoriteCount: Int,
    positionMs: Long,
    sidePadding: Dp,
    controlSize: Dp,
    controlGap: Dp,
    iconSize: Dp,
    contentBottom: Dp,
    controlTextSize: androidx.compose.ui.unit.TextUnit,
    authorStyle: androidx.compose.ui.text.TextStyle,
    captionTextStyle: androidx.compose.ui.text.TextStyle,
    countStyle: androidx.compose.ui.text.TextStyle,
    h: Dp
) {
    val actionGap = (h * 0.020f).coerceIn(12.dp, 20.dp)
    val countGap = controlGap * 0.5f
    val countSlotHeight = (h * 0.020f).coerceIn(14.dp, 20.dp)
    val railShift = h * 0.031f
    val durationMs = video.durationSec * 1000L
    val progressFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    // 右侧栏
    Column(
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .navigationBarsPadding()
            .padding(end = sidePadding, bottom = contentBottom - railShift)
            .width(controlSize),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(actionGap)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            LiquidGlassSurface(shape = CircleShape, modifier = Modifier.size(controlSize)) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = video.author.take(1).ifEmpty { "B" },
                        color = BiliFlowTokens.TextPrimary,
                        fontSize = (controlSize.value * 0.42f).sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (video.authorAvatar.isNotBlank()) {
                        AsyncImage(
                            model = video.authorAvatar,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(controlSize * 0.86f).clip(CircleShape)
                        )
                    }
                }
            }
            Spacer(Modifier.height(countGap))
            Spacer(Modifier.height(countSlotHeight))
        }
        listOf(
            AppIcons.ThumbUpOutline to formatCount(video.likeCount),
            AppIcons.Comment to formatCount(video.commentCount),
            AppIcons.StarOutline to formatCount(favoriteCount),
            null to "1x"
        ).forEach { (icon, count) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                LiquidGlassSurface(shape = CircleShape, modifier = Modifier.size(controlSize)) {
                    Box(contentAlignment = Alignment.Center) {
                        if (icon != null) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = BiliFlowTokens.TextPrimary,
                                modifier = Modifier.size(iconSize)
                            )
                        } else {
                            Text(
                                text = "1x",
                                color = BiliFlowTokens.TextPrimary,
                                fontSize = controlTextSize,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                Spacer(Modifier.height(countGap))
                if (icon != null) {
                    Box(Modifier.height(countSlotHeight), contentAlignment = Alignment.Center) {
                        Text(text = count, style = countStyle)
                    }
                } else {
                    Spacer(Modifier.height(countSlotHeight))
                }
            }
        }
    }
    // 左下作者 / 标题 / 胶囊行
    Column(
        modifier = Modifier
            .align(Alignment.BottomStart)
            .navigationBarsPadding()
            .padding(
                start = sidePadding,
                bottom = contentBottom,
                end = sidePadding + controlSize + controlGap
            )
    ) {
        Text(text = "@${video.author}", style = authorStyle)
        Spacer(Modifier.height(h * 0.006f))
        Text(text = video.title, style = captionTextStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(h * 0.005f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = null,
                tint = BiliFlowTokens.TextPrimary,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "原声 · @${video.author}",
                style = countStyle.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 3f)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(h * 0.008f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(controlGap)) {
            LiquidGlassSurface(shape = RoundedCornerShape(BiliFlowTokens.Capsule), highlighted = true) {
                Text(
                    text = "弹幕 开",
                    color = BiliFlowTokens.BiliPink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
            LiquidGlassSurface(shape = RoundedCornerShape(BiliFlowTokens.Capsule)) {
                Text(
                    text = "画质 720P",
                    color = BiliFlowTokens.TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
    }
    // 底部进度条（缩放由调用方的横向轨道决定，这里只画静态进度）
    val formattedPos = formatDurationMs(positionMs)
    val formattedDur = formatDurationMs(durationMs)
    Row(
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(start = sidePadding, end = sidePadding, bottom = h * 0.030f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.28f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = progressFraction }
                    .background(BiliFlowTokens.BiliPink)
            )
        }
        Text(text = "$formattedPos / $formattedDur", style = countStyle)
    }
}

/**
 * 一张来源卡片的 PageCardSnapshot（进程内常驻，退出 App 即丢，不落盘）：
 * 状态（列表含已加载多页、页码、停留页、bvid、精确进度、画质、播放态）+ 视觉快照（≤1/4 下采样小帧）。
 * 卡片只保存状态与快照，不持有 Player / PlayerView。
 *
 * 恢复操作：快照缺失（首次进入该来源 / 进程被回收）时回退「小尺寸封面占位 + 缓存 playUrl 续播」，
 * 绝不使用全尺寸大图占位，也绝不重建主 Player / PlayerView；跨会话续播仍走 watch_progress，不合并到本快照。
 */
private data class PageCardSnapshot(
    val source: FeedSource,
    val items: List<VideoItem>,
    val loadedPage: Int,
    val index: Int,
    val bvid: String = "",
    val positionMs: Long = 0L,
    val qn: Int = 0,
    val wasPlaying: Boolean = true,
    val frame: ImageBitmap? = null
)

/** 本次会话内某条视频的播放现场：再次滑回 / 切回来源时直接复用地址、画质与精确进度，不重新加载。 */
private data class PlaybackMemory(
    val streams: PlayStreams? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val qualityQn: Int = 0,
    val currentQn: Int = 0
)

/** 与 PlayerController / FeedViewModel 共用的播放观测日志 tag，便于真机前后对比。 */
/** 首帧级占位图缓存上限：12 张 1/4 屏位图 ≈ 13MB（1440p），够覆盖回看 / 切源 / 相邻页占位又不无限累积。 */
private const val MAX_FIRST_FRAMES = 12

private const val TAG_PERF = "BiliFlowPlayback"

/** 倍速档位文字：去掉尾部的 0 与小数点（1f → "1"，0.75f → "0.75"，1.25f → "1.25"）。 */
private fun formatSpeed(speed: Float): String =
    "%.2f".format(speed).trimEnd('0').trimEnd('.').ifEmpty { "1" }



/** 抖音式倍速档位（v0.35.0 补齐 0.5x 与 4x 两端）。 */
internal val SpeedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f)

internal fun formatCount(count: Int): String = when {
    count >= 10000 -> "%.1f万".format(count / 10000.0)
    else -> count.toString()
}

/** 当前视频的官方文案元信息（简介 / 发布时间 / 统计 / 版权 / 合集）。 */
private data class VideoCaptionMeta(
    val desc: String = "",
    val pubdate: Long = 0L,
    val viewCount: Int = 0,
    val danmakuCount: Int = 0,
    val coinCount: Int = 0,
    val favoriteCount: Int = 0,
    val shareCount: Int = 0,
    val copyright: Int = 0,
    val seasonId: Long = 0L,
    val seasonTitle: String = "",
    val seasonEpisodes: List<SeasonEpisode> = emptyList()
)

/** 官方风格发布时间（精确到分钟）：同年显示 MM-dd HH:mm，跨年显示 yyyy-MM-dd HH:mm。 */
internal fun formatPublishDate(epochSec: Long): String {
    val date = java.util.Date(epochSec * 1000L)
    val now = java.util.Calendar.getInstance()
    val cal = java.util.Calendar.getInstance().apply { time = date }
    val pattern = if (cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR))
        "MM-dd HH:mm" else "yyyy-MM-dd HH:mm"
    return java.text.SimpleDateFormat(pattern, java.util.Locale.CHINA).format(date)
}

/** 预览层起播 / 前移所需的快照（在 snapshotFlow 中读取，避免组合期订阅 Pager 状态）。 */
private data class PreviewPagerSnapshot(
    val current: Int,
    val settled: Int,
    val mainReady: Boolean,
    val switching: Boolean,
    val previewId: String?,
    val previewPage: Int
)

package io.github.roc9579.biliflow.ui.feed

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import io.github.roc9579.biliflow.data.FeedRepository
import io.github.roc9579.biliflow.data.model.AuthorProfile
import io.github.roc9579.biliflow.data.model.CommentItem
import io.github.roc9579.biliflow.data.model.PagePart
import io.github.roc9579.biliflow.data.model.SeasonEpisode
import io.github.roc9579.biliflow.data.model.VideoItem
import io.github.roc9579.biliflow.ui.components.AppIcons
import io.github.roc9579.biliflow.ui.components.VideoCardRow
import io.github.roc9579.biliflow.ui.theme.BiliFlowTokens
import io.github.roc9579.biliflow.ui.theme.IosMotion
import io.github.roc9579.biliflow.ui.theme.IosSheetShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Emojis = listOf(
    "😀", "😂", "😍", "🥰", "😭", "😡", "👍", "❤️", "🔥", "🎉",
    "🤔", "😅", "🥺", "👏", "🙏", "[doge]", "[笑哭]", "[打call]"
)

/** 合并面板的两个页签：简介（原视频详情）与评论。弹出入口各自打开对应页签，面板本体只有一个。 */
enum class VideoSheetTab(val label: String) {
    Intro("简介"),
    Comments("评论")
}

/** 简介页展示数据：由刷流页按当前视频聚合，面板只负责渲染与交互回调，不直接发网络请求。 */
data class VideoIntroData(
    val desc: String = "",
    val pubdate: Long = 0L,
    val viewCount: Int = 0,
    val danmakuCount: Int = 0,
    val onlineText: String? = null,
    /** 官方 view 接口 copyright：1 自制（未经作者授权禁止转载），2 转载，0 未知。 */
    val copyright: Int = 0,
    val tags: List<String> = emptyList(),
    val likeCount: Int = 0,
    val coinCount: Int = 0,
    val favoriteCount: Int = 0,
    val shareCount: Int = 0,
    val liked: Boolean = false,
    val coined: Boolean = false,
    val faved: Boolean = false,
    val disliked: Boolean = false,
    val parts: List<PagePart> = emptyList(),
    val activeCid: Long = 0L,
    val seasonId: Long = 0L,
    val seasonTitle: String = "",
    val seasonEpisodes: List<SeasonEpisode> = emptyList(),
    val related: List<VideoItem> = emptyList()
)

/** 评论区面板高度比例范围：默认贴合视频底边，高视频时保留最小高度并由面板覆盖画面下方。 */
internal const val CommentSheetMinHeightFraction = 0.52f
internal const val CommentSheetMaxHeightFraction = 0.70f

/** 评论区展开后的排版结果：面板占屏高比例 + 视频中心相对屏幕中心的位移比例（负值向上）。 */
internal data class CommentLayout(
    val sheetHeightFraction: Float,
    val videoLiftFraction: Float
)

/**
 * 抖音式评论展开排版：
 * - 面板顶边尽量与视频底边贴合（视频底边 = 面板顶边）；
 * - 高视频（如竖屏）放不进上方区域时不再把视频缩得很小，而是让视频保持原尺寸上移，
 *   由不透明评论面板覆盖视频下方一部分；
 * - 面板高度限制在 [minSheetFraction, maxSheetFraction] 之间，横屏视频不会把评论压得过矮。
 */
internal fun computeCommentLayout(
    screenWidth: Float,
    screenHeight: Float,
    videoAspect: Float,
    topInsetFraction: Float = 0.05f,
    minSheetFraction: Float = CommentSheetMinHeightFraction,
    maxSheetFraction: Float = CommentSheetMaxHeightFraction
): CommentLayout {
    if (screenWidth <= 0f || screenHeight <= 0f) return CommentLayout(minSheetFraction, 0f)
    val aspect = videoAspect.coerceIn(0.3f, 4f)
    val fitWidth = minOf(screenWidth, screenHeight * aspect)
    val fitHeight = fitWidth / aspect
    val topInset = screenHeight * topInsetFraction
    val sheetHeight = (screenHeight - topInset - fitHeight)
        .coerceIn(screenHeight * minSheetFraction, screenHeight * maxSheetFraction)
    val sheetTop = screenHeight - sheetHeight
    // 视频放得下时底边贴着面板顶边；放不下时顶边停在安全区内，下方由评论区覆盖
    val videoTop = if (fitHeight <= sheetTop - topInset) sheetTop - fitHeight else topInset
    val lift = videoTop + fitHeight * 0.5f - screenHeight * 0.5f
    return CommentLayout(
        sheetHeightFraction = sheetHeight / screenHeight,
        videoLiftFraction = lift / screenHeight
    )
}

/** 抖音式评论区配色：暖粉调近黑底、柔白正文、粉灰辅助信息，强调色统一为浅粉。 */
private val CommentBackground = Color(0xFF18131B)
private val CommentText = Color(0xFFF8F3F7)
private val CommentMuted = Color(0xFFAD9DA9)
private val CommentDivider = Color.White.copy(alpha = 0.07f)

/**
 * 合并后的视频信息 / 评论底部面板（原视频详情面板 + 评论面板合一）：
 * - 顶部居中「简介 | 评论」双页签（15sp，选中态用玻璃胶囊区分、无下划线，贴近顶部横杠），右侧关闭；评论排序胶囊另起一行放在页签下方；
 * - 面板采用 Liquid Glass 玻璃质感：半透暖粉深色渐变底 + 顶部高光描边；简介内容直接铺在玻璃底上，只用留白与细分隔线分区，不再嵌套玻璃卡片；
 * - 面板支持向下拖拽（视频随面板一起下移）与向右横滑关闭，均带跟手位移、动量投射与弹簧回弹；
 * - 简介页签按 B 站视频详情编排，并以浅底圆角卡片分区：作者 / 标题 / 统计（发布时间精确到分钟、人头图标 + 在看人数、BV 号与转载声明）
 *   → 简介正文 + 小号紧凑标签 → 点赞 / 不喜欢 / 投币 / 收藏 / 分享 → 合集 / 选集 → 相关推荐；
 * - 评论页签保留原评论逻辑：主楼 / 楼中楼 / 排序 / 无限下拉 / 底部输入条（回复、表情、发送）；
 * - 弹出逻辑与配色逻辑不变：仍由 [computeCommentLayout] 决定面板高度并让视频上挤，
 *   顶部手柄与列表下拉同样走橡胶边界 + 动量投射 + 弹簧回弹，关闭走加速抛出；
 *   配色继续沿用暖粉近黑底 [CommentBackground] / 柔白 [CommentText] / 粉灰 [CommentMuted] / 浅粉强调色。
 * 恢复操作：切换页签不清空评论数据、不重建面板；从评论页签切回简介页签只收起键盘与输入焦点，
 * 返回键 / 遮罩点击 / 下拉关闭统一走 [onDismiss]。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun VideoSheet(
    video: VideoItem,
    repository: FeedRepository,
    ownMid: Long = 0L,
    visible: Boolean,
    tab: VideoSheetTab,
    onTabChange: (VideoSheetTab) -> Unit,
    heightFraction: Float = CommentSheetMinHeightFraction,
    intro: VideoIntroData = VideoIntroData(),
    onDismiss: () -> Unit,
    onNotice: (String) -> Unit,
    onCountLoaded: (Int) -> Unit,
    onOpenLogin: () -> Unit,
    onLike: () -> Unit = {},
    onDislike: () -> Unit = {},
    onCoin: () -> Unit = {},
    onFavorite: () -> Unit = {},
    onShare: () -> Unit = {},
    onOpenAuthor: () -> Unit = {},
    onSelectPart: (PagePart) -> Unit = {},
    onOpenSeasonEpisode: (SeasonEpisode) -> Unit = {},
    onOpenRelated: (VideoItem) -> Unit = {},
    onDragOffsetChange: (Float) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current

    var sort by remember(video.id) { mutableStateOf("2") }
    var loadedSort by remember(video.id) { mutableStateOf("") }
    var page by remember(video.id) { mutableIntStateOf(1) }
    var comments by remember(video.id) { mutableStateOf(emptyList<CommentItem>()) }
    var totalCount by remember(video.id) { mutableStateOf<Int?>(null) }
    var hasMore by remember(video.id) { mutableStateOf(false) }
    var loading by remember(video.id) { mutableStateOf(true) }
    var loadingMore by remember(video.id) { mutableStateOf(false) }
    var error by remember(video.id) { mutableStateOf<String?>(null) }
    var moreError by remember(video.id) { mutableStateOf<String?>(null) }
    var reloadKey by remember(video.id) { mutableIntStateOf(0) }

    // 楼中楼：展开后的完整回复列表 / 是否还有下一页 / 当前页 / 正在加载的 rootId
    var expandedReplies by remember(video.id) { mutableStateOf(emptyMap<String, List<CommentItem>>()) }
    var replyHasMore by remember(video.id) { mutableStateOf(emptyMap<String, Boolean>()) }
    var replyPages by remember(video.id) { mutableStateOf(emptyMap<String, Int>()) }
    var replyLoadingFor by remember(video.id) { mutableStateOf<String?>(null) }

    var replyTarget by remember(video.id) { mutableStateOf<CommentItem?>(null) }
    var replyRootId by remember(video.id) { mutableStateOf<String?>(null) }
    var draft by remember(video.id) { mutableStateOf("") }
    var showEmoji by remember(video.id) { mutableStateOf(false) }
    var sending by remember(video.id) { mutableStateOf(false) }

    val dragOffset = remember { Animatable(0f) }
    // 未经压缩的原始拖拽量：只在拖拽回调里读写，不参与重组；用于让橡胶边界严格按原始越界量衰减
    val dragRaw = remember { mutableFloatStateOf(0f) }
    val dragThresholdPx = with(LocalDensity.current) { 96.dp.toPx() }
    val sheetHeightPx = with(LocalDensity.current) {
        (LocalConfiguration.current.screenHeightDp * heightFraction).dp.toPx().coerceAtLeast(1f)
    }
    // 横向右滑关闭：面板跟手右移，松手按位移 / 速度投射决定抛出关闭或弹簧回弹
    val dragX = remember { Animatable(0f) }
    val dragXRaw = remember { mutableFloatStateOf(0f) }
    val sheetWidthPx = with(LocalDensity.current) {
        LocalConfiguration.current.screenWidthDp.dp.toPx().coerceAtLeast(1f)
    }

    // 把面板纵向位移实时回传给刷流页，让视频随面板下拉一起下移（更跟手）
    LaunchedEffect(dragOffset) {
        snapshotFlow { dragOffset.value }.collect { onDragOffsetChange(it) }
    }

    fun dismissSheet() {
        focusManager.clearFocus()
        keyboard?.hide()
        onDismiss()
    }

    // 页签语义：visible 控制整个面板（含上滑 / 下拉 / 遮罩）；commentsVisible 只控制评论数据加载与输入条，
    // introVisible 只控制简介页签的作者资料按需加载。切换页签不会清空已加载的评论或作者资料。
    val commentsVisible = visible && tab == VideoSheetTab.Comments
    val introVisible = visible && tab == VideoSheetTab.Intro

    // 简介页作者资料：按 mid 缓存在面板内，仅在简介页签打开时请求一次；失败保持空态不阻塞排版
    val authorProfiles = remember { mutableStateMapOf<Long, AuthorProfile>() }
    LaunchedEffect(video.authorMid, introVisible) {
        val mid = video.authorMid
        if (introVisible && mid > 0L && mid !in authorProfiles) {
            val profile = try { repository.authorProfile(mid) } catch (_: Exception) { null }
            if (profile != null) authorProfiles[mid] = profile
        }
    }
    val authorProfile = authorProfiles[video.authorMid]
    var following by remember(video.authorMid, authorProfile?.following) {
        mutableStateOf(authorProfile?.following == true)
    }
    var followBusy by remember { mutableStateOf(false) }

    // 关注 / 取消关注：未登录先引导登录；写操作失败提示官方错误并保持原状态
    fun toggleFollow() {
        val mid = video.authorMid
        if (mid <= 0L || followBusy) return
        if (!repository.isLoggedIn) {
            onNotice("关注需要登录后才能使用")
            onOpenLogin()
            return
        }
        val next = !following
        followBusy = true
        scope.launch {
            try {
                repository.follow(mid, next)
                following = next
                onNotice(if (next) "已关注 @${authorProfile?.name ?: video.author}" else "已取消关注")
            } catch (e: Exception) {
                onNotice(e.message ?: "关注失败")
            } finally {
                followBusy = false
            }
        }
    }

    // 手柄拖拽：向下 1:1 跟手，向上越界走橡胶阻力；松手后按动量投射决定关闭或弹簧回弹
    val dragState = rememberDraggableState { delta ->
        scope.launch {
            val raw = (dragRaw.floatValue + delta).coerceAtMost(sheetHeightPx)
            dragRaw.floatValue = raw
            val next = if (raw >= 0f) raw else -IosMotion.rubberBand(-raw, sheetHeightPx)
            dragOffset.snapTo(next)
        }
    }

    // 每次结算递增：松手兜底逻辑据此判断本次手势是否已由嵌套滚动 / 手柄拖拽结算过
    var settleSeq by remember { mutableIntStateOf(0) }

    fun settleSheetDrag(velocity: Float) {
        settleSeq++
        dragRaw.floatValue = 0f
        scope.launch {
            if (IosMotion.shouldDismiss(dragOffset.value, velocity, dragThresholdPx)) {
                // 惯性落点越过阈值：顺势把面板抛出屏幕再关闭（onDismiss 会让刷流页恢复视频与控制层）
                dragOffset.animateTo(
                    targetValue = sheetHeightPx,
                    animationSpec = tween(180, easing = IosMotion.Accelerate)
                )
                dismissSheet()
            } else {
                // 原地回弹：把松手速度交接给弹簧，从当前位置与速度继续
                dragOffset.animateTo(
                    targetValue = 0f,
                    animationSpec = IosMotion.SheetSpring,
                    initialVelocity = velocity
                )
            }
        }
    }

    val horizontalDragState = rememberDraggableState { delta ->
        scope.launch {
            val raw = dragXRaw.floatValue + delta
            dragXRaw.floatValue = raw
            val next = if (raw >= 0f) raw.coerceAtMost(sheetWidthPx) else -IosMotion.rubberBand(-raw, sheetWidthPx)
            dragX.snapTo(next)
        }
    }

    fun settleHorizontalDrag(velocity: Float) {
        dragXRaw.floatValue = 0f
        scope.launch {
            if (IosMotion.shouldDismiss(dragX.value, velocity, dragThresholdPx)) {
                dragX.animateTo(
                    targetValue = sheetWidthPx,
                    animationSpec = tween(180, easing = IosMotion.Accelerate)
                )
                dismissSheet()
            } else {
                dragX.animateTo(
                    targetValue = 0f,
                    animationSpec = IosMotion.SheetSpring,
                    initialVelocity = velocity
                )
            }
        }
    }

    fun reportCount(nextTotal: Int) {
        totalCount = nextTotal
        onCountLoaded(nextTotal)
    }

    /**
     * 列表滚到第一条（顶部）后继续下拉：把剩余的手指拖动量交给面板整体位移，
     * 松手后按动量投射关闭或回弹。只响应用户手指输入（UserInput），
     * 惯性 fling 的剩余滚动量不驱动面板——否则快速下滑滚到顶部时，
     * 动量会把面板直接平移到屏幕外（面板消失、onDismiss 未触发、视频停留在评论态）。
     * 只有面板确实被手指拖下（dragRaw > 0）时甩动才会触发关闭结算。
     */
    val sheetNestedScroll = remember(sheetHeightPx, dragThresholdPx, visible) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!visible || source != NestedScrollSource.UserInput) return Offset.Zero
                val raw = dragRaw.floatValue
                if (available.y < 0f && raw > 0f) {
                    val next = (raw + available.y).coerceAtLeast(0f)
                    dragRaw.floatValue = next
                    scope.launch { dragOffset.snapTo(next) }
                    return Offset(0f, next - raw)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!visible || source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y > 0f) {
                    val next = (dragRaw.floatValue + available.y).coerceAtMost(sheetHeightPx)
                    dragRaw.floatValue = next
                    scope.launch { dragOffset.snapTo(next) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!visible) return Velocity.Zero
                // 仅当面板已被手指拖下时才结算；单纯在列表顶部向下甩动不关闭面板
                if (dragRaw.floatValue > 0f) {
                    settleSheetDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                // 兜底：惯性结束后面板仍有未结算位移时按剩余速度回弹或关闭
                if (visible && dragRaw.floatValue > 0f) {
                    settleSheetDrag(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    // 松手兜底：手指拖动面板后以零速度松手时，列表未产生 fling，onPreFling 不会被调用；
    // 这里检测抬手后若短时间内部件没有结算且面板仍有位移，就主动结算（回弹或关闭）
    val sheetReleaseWatcher = Modifier.pointerInput(visible) {
        if (!visible) return@pointerInput
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var pressed = true
            while (pressed) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                pressed = event.changes.any { it.pressed }
            }
            val before = settleSeq
            val pendingRaw = dragRaw.floatValue
            if (pendingRaw > 0f) {
                scope.launch {
                    delay(70)
                    if (settleSeq == before && dragRaw.floatValue > 0f) settleSheetDrag(0f)
                }
            }
        }
    }

    fun requireLogin(): Boolean {
        if (repository.isLoggedIn) return true
        onNotice("登录后才能使用该功能")
        onOpenLogin()
        return false
    }

    fun copyComment(comment: CommentItem) {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        clipboard.setText(AnnotatedString(comment.content))
        onNotice("已复制评论内容")
    }

    // 切到评论页签（或每次打开面板）刷新第一页；切换排序时清空旧列表
    LaunchedEffect(video.id, sort, commentsVisible, reloadKey) {
        if (!commentsVisible) return@LaunchedEffect
        if (loadedSort != sort) {
            loadedSort = sort
            comments = emptyList()
            totalCount = null
            page = 1
            hasMore = false
            expandedReplies = emptyMap()
            replyHasMore = emptyMap()
            replyPages = emptyMap()
            moreError = null
            error = null
        }
        loading = true
        error = null
        moreError = null
        try {
            val first = repository.comments(video, 1, sort)
            comments = first.comments
            hasMore = first.hasMore
            page = 1
            reportCount(first.totalCount ?: first.comments.size)
        } catch (e: Exception) {
            val message = e.message ?: "评论加载失败"
            if (comments.isEmpty()) error = message else moreError = message
        } finally {
            loading = false
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            // 重新打开前复位上次拖拽位移，避免面板从屏幕外出现
            dragRaw.floatValue = 0f
            dragXRaw.floatValue = 0f
            if (dragOffset.value != 0f) dragOffset.snapTo(0f)
            if (dragX.value != 0f) dragX.snapTo(0f)
        } else {
            showEmoji = false
            replyTarget = null
            replyRootId = null
            focusManager.clearFocus()
            keyboard?.hide()
            // 等退出动画播完再把拖拽位移归零，避免关闭瞬间面板闪回原位
            delay(320)
            dragRaw.floatValue = 0f
            dragOffset.snapTo(0f)
            dragXRaw.floatValue = 0f
            dragX.snapTo(0f)
        }
    }

    // 从评论页签切到简介页签：只收起键盘与输入焦点，评论数据与滚动位置保留，切回评论页签直接续用
    LaunchedEffect(tab) {
        if (tab != VideoSheetTab.Comments) {
            showEmoji = false
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }

    fun loadMore() {
        if (loading || loadingMore || !hasMore) return
        val nextPage = page + 1
        scope.launch {
            loadingMore = true
            moreError = null
            try {
                val next = repository.comments(video, nextPage, sort)
                comments = (comments + next.comments).distinctBy { it.id }
                page = nextPage
                hasMore = next.hasMore
                next.totalCount?.let { reportCount(it) }
            } catch (e: Exception) {
                moreError = e.message ?: "加载更多评论失败"
            } finally {
                loadingMore = false
            }
        }
    }

    // 列表滑到接近底部自动加载下一页（抖音式无限下拉）
    val shouldLoadMore by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            info.totalItemsCount > 0 && last >= info.totalItemsCount - 2
        }
    }
    LaunchedEffect(shouldLoadMore, hasMore, loadingMore, commentsVisible) {
        if (commentsVisible && shouldLoadMore && hasMore && !loadingMore) loadMore()
    }

    fun updateCommentEverywhere(id: String, transform: (CommentItem) -> CommentItem) {
        comments = comments.map { c ->
            if (c.id == id) transform(c)
            else c.copy(replies = c.replies.map { r -> if (r.id == id) transform(r) else r })
        }
        expandedReplies = expandedReplies.mapValues { (_, list) ->
            list.map { r -> if (r.id == id) transform(r) else r }
        }
    }

    fun toggleLike(comment: CommentItem) {
        if (!requireLogin()) return
        val nextLiked = !comment.liked
        val prevComments = comments
        val prevExpanded = expandedReplies
        updateCommentEverywhere(comment.id) {
            it.copy(
                liked = nextLiked,
                likeCount = (it.likeCount + if (nextLiked) 1 else -1).coerceAtLeast(0)
            )
        }
        scope.launch {
            try {
                // 官方接口约定：action = 1 点赞、0 取消点赞
                repository.commentAction(video, comment.id, if (nextLiked) 1 else 0)
            } catch (e: Exception) {
                comments = prevComments
                expandedReplies = prevExpanded
                onNotice(e.message ?: "点赞失败")
            }
        }
    }

    fun deleteComment(target: CommentItem, rootId: String?) {
        if (!requireLogin()) return
        val prevComments = comments
        val prevExpanded = expandedReplies
        val prevTotal = totalCount
        if (rootId == null) {
            comments = comments.filter { it.id != target.id }
            val nextTotal = ((totalCount ?: comments.size + 1) - 1).coerceAtLeast(0)
            reportCount(nextTotal)
        } else {
            comments = comments.map { c ->
                when {
                    c.id == target.id -> null
                    c.replies.any { it.id == target.id } ->
                        c.copy(
                            replies = c.replies.filter { it.id != target.id },
                            replyCount = (c.replyCount - 1).coerceAtLeast(0)
                        )
                    c.id == rootId -> c.copy(replyCount = (c.replyCount - 1).coerceAtLeast(0))
                    else -> c
                }
            }.filterNotNull()
            expandedReplies = expandedReplies.mapValues { (_, list) -> list.filter { it.id != target.id } }
            // 楼中楼同样计入视频评论总数，删除后同步回传
            val nextTotal = ((totalCount ?: (comments.size + 1)) - 1).coerceAtLeast(0)
            reportCount(nextTotal)
        }
        scope.launch {
            try {
                repository.deleteComment(video, target.id)
                onNotice("评论已删除")
            } catch (e: Exception) {
                comments = prevComments
                expandedReplies = prevExpanded
                reportCount(prevTotal ?: comments.size)
                onNotice(e.message ?: "删除失败")
            }
        }
    }

    fun loadReplies(root: CommentItem, pageToLoad: Int) {
        if (replyLoadingFor != null) return
        replyLoadingFor = root.id
        scope.launch {
            try {
                val res = repository.commentReplies(video, root.id, pageToLoad)
                val prev = expandedReplies[root.id].orEmpty()
                val merged = if (pageToLoad == 1) res.comments else (prev + res.comments).distinctBy { it.id }
                expandedReplies = expandedReplies + (root.id to merged)
                replyHasMore = replyHasMore + (root.id to res.hasMore)
                replyPages = replyPages + (root.id to pageToLoad)
            } catch (e: Exception) {
                if (pageToLoad == 1 && root.replies.isNotEmpty()) {
                    expandedReplies = expandedReplies + (root.id to root.replies)
                    replyHasMore = replyHasMore + (root.id to false)
                }
                onNotice(e.message ?: "回复加载失败")
            } finally {
                replyLoadingFor = null
            }
        }
    }

    fun toggleReplies(root: CommentItem) {
        if (expandedReplies.containsKey(root.id)) {
            expandedReplies = expandedReplies - root.id
            replyHasMore = replyHasMore - root.id
            replyPages = replyPages - root.id
        } else {
            loadReplies(root, 1)
        }
    }

    fun startReply(target: CommentItem, rootId: String) {
        if (!requireLogin()) return
        replyTarget = target
        replyRootId = rootId
        scope.launch {
            delay(60)
            focusRequester.requestFocus()
        }
    }

    fun clearReply() {
        replyTarget = null
        replyRootId = null
    }

    fun submitComment() {
        val text = draft.trim().take(200)
        if (text.isEmpty() || sending) return
        if (!requireLogin()) return
        val target = replyTarget
        val rootId = replyRootId
        val parentId = target?.id
        sending = true
        draft = ""
        showEmoji = false
        clearReply()
        focusManager.clearFocus()
        keyboard?.hide()
        scope.launch {
            try {
                val added = repository.addComment(video, text, rootId, parentId)
                val inserted = (added ?: CommentItem("local-${System.currentTimeMillis()}", "我", text)).copy(
                    author = "我",
                    timeText = "刚刚",
                    rootId = rootId.orEmpty()
                )
                if (rootId != null) {
                    val rootComment = comments.firstOrNull { it.id == rootId }
                    val current = expandedReplies[rootId] ?: rootComment?.replies.orEmpty()
                    expandedReplies = expandedReplies + (rootId to (current + inserted))
                    replyHasMore = replyHasMore + (rootId to false)
                    comments = comments.map {
                        if (it.id == rootId) it.copy(replyCount = it.replyCount + 1) else it
                    }
                    reportCount((totalCount ?: comments.size) + 1)
                } else {
                    comments = listOf(inserted) + comments
                    val nextTotal = (totalCount ?: comments.size - 1) + 1
                    reportCount(nextTotal)
                    listState.animateScrollToItem(0)
                }
            } catch (e: Exception) {
                draft = text
                replyTarget = target
                replyRootId = rootId
                onNotice(e.message ?: "评论发表失败")
            } finally {
                sending = false
            }
        }
    }

    val headerCount = totalCount ?: comments.size

    Box(modifier = Modifier.fillMaxSize().zIndex(2.5f)) {
        // 遮罩
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(220))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val progress = if (sheetHeightPx > 0f) {
                            (dragOffset.value / sheetHeightPx).coerceIn(0f, 1f)
                        } else 0f
                        // 遮罩随下拉距离实时变淡（在绘制阶段读取状态，不触发重组）；整体更轻以保留上方视频画面
                        drawRect(Color.Black.copy(alpha = 0.30f * (1f - progress)))
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { dismissSheet() }
            )
        }

        // 面板
        AnimatedVisibility(
            visible = visible,
            enter = IosMotion.sheetEnter(),
            exit = IosMotion.sheetExit(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(heightFraction)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationY = dragOffset.value
                        translationX = dragX.value
                    }
                    .draggable(
                        state = horizontalDragState,
                        orientation = Orientation.Horizontal,
                        onDragStarted = {
                            dragXRaw.floatValue = dragX.value
                            scope.launch { dragX.stop() }
                        },
                        onDragStopped = { velocity -> settleHorizontalDrag(velocity) }
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(IosSheetShape)
                        // Liquid Glass 面板：半透暖粉深色渐变 + 顶部镜面高光描边，下拉时可透出下方视频
                        .background(
                            Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color(0xFF3A2B3E).copy(alpha = 0.90f),
                                    0.28f to Color(0xFF241A29).copy(alpha = 0.92f),
                                    1.0f to Color(0xFF140F18).copy(alpha = 0.95f)
                                )
                            )
                        )
                        .border(
                            width = 0.8.dp,
                            brush = Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.30f),
                                    Color.White.copy(alpha = 0.06f),
                                    Color.Transparent
                                )
                            ),
                            shape = IosSheetShape
                        )
                        // 列表滚动与面板下拉联动：滚到第一条后继续下拉即可拖动并关闭面板
                        .nestedScroll(sheetNestedScroll)
                        // 抬手兜底：零速度松手等未触发 fling 的情况也能及时回弹 / 关闭
                        .then(sheetReleaseWatcher)
                ) {
                    // 下拉手柄（可拖动关闭）
                    val handleDragModifier = Modifier.draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        onDragStarted = {
                            dragRaw.floatValue = dragOffset.value
                            scope.launch { dragOffset.stop() }
                        },
                        onDragStopped = { velocity -> settleSheetDrag(velocity) }
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .then(handleDragModifier),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 34.dp, height = 4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.34f))
                        )
                    }

                    // 顶部栏：居中「简介 | 评论」双页签 / 右侧关闭（整栏支持下拉关闭）；评论排序胶囊另起一行放在页签下方
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                            .then(handleDragModifier)
                            .padding(horizontal = 12.dp)
                    ) {
                        // 居中双页签：选中态用玻璃胶囊（半透渐变 + 高光边 + 浅粉染色）区分，无下划线；未选中粉灰
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            VideoSheetTab.entries.forEach { item ->
                                val selected = tab == item
                                val labelColor by animateColorAsState(
                                    targetValue = if (selected) CommentText else CommentMuted,
                                    animationSpec = tween(240),
                                    label = "sheetTabColor"
                                )
                                val pillShape = RoundedCornerShape(14.dp)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(pillShape)
                                        .then(
                                            if (selected) {
                                                Modifier
                                                    .background(
                                                        Brush.verticalGradient(
                                                            listOf(
                                                                BiliFlowTokens.BiliPink.copy(alpha = 0.30f),
                                                                Color.White.copy(alpha = 0.10f)
                                                            )
                                                        )
                                                    )
                                                    .border(
                                                        width = 0.8.dp,
                                                        brush = Brush.verticalGradient(
                                                            listOf(
                                                                Color.White.copy(alpha = 0.40f),
                                                                BiliFlowTokens.BiliPink.copy(alpha = 0.30f)
                                                            )
                                                        ),
                                                        shape = pillShape
                                                    )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { if (!selected) onTabChange(item) }
                                        .padding(horizontal = 14.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = item.label,
                                        color = labelColor,
                                        fontSize = 15.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                    if (item == VideoSheetTab.Comments && headerCount > 0) {
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = formatCommentCount(headerCount),
                                            color = if (selected) CommentText.copy(alpha = 0.72f) else CommentMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { dismissSheet() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "关闭面板",
                                tint = CommentMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // 页签栏下方细分隔线（沿用 7% 白分隔线）
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CommentDivider))

                    // 页签内容：简介（B 站详情编排）或评论列表
                    if (tab == VideoSheetTab.Intro) {
                        VideoIntroContent(
                            video = video,
                            intro = intro,
                            authorProfile = authorProfile,
                            following = following,
                            followBusy = followBusy,
                            onOpenAuthor = onOpenAuthor,
                            onFollow = { toggleFollow() },
                            onLike = onLike,
                            onDislike = onDislike,
                            onCoin = onCoin,
                            onFavorite = onFavorite,
                            onShare = onShare,
                            onSelectPart = onSelectPart,
                            onOpenSeasonEpisode = onOpenSeasonEpisode,
                            onOpenRelated = onOpenRelated,
                            onCollapse = { dismissSheet() },
                            modifier = Modifier.weight(1f).fillMaxWidth()
                        )
                    } else {
                    // 评论排序胶囊：位于「简介 | 评论」页签下方独立一行，不挤占页签栏
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.05f))
                                    )
                                )
                                .border(
                                    width = 0.6.dp,
                                    color = Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .padding(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf("2" to "最热", "0" to "最新").forEach { (key, label) ->
                                val selected = sort == key
                                Text(
                                    text = label,
                                    color = if (selected) CommentText else CommentMuted,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            if (sort != key) {
                                                sort = key
                                                scope.launch { listState.scrollToItem(0) }
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                    // 评论列表 / 加载 / 错误 / 空态
                    when {
                        loading && comments.isEmpty() -> Box(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(
                                    color = BiliFlowTokens.BiliPink,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text("评论加载中…", color = CommentMuted, fontSize = 12.sp)
                            }
                        }

                        error != null && comments.isEmpty() -> Column(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = error ?: "评论加载失败",
                                color = CommentMuted,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(14.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Color.White.copy(alpha = 0.09f))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {
                                        error = null
                                        reloadKey++
                                    }
                                    .padding(horizontal = 18.dp, vertical = 8.dp)
                            ) {
                                Text("重新加载", color = CommentText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }

                        comments.isEmpty() -> Column(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text("还没有评论", color = CommentText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Text("来发第一条评论吧", color = CommentMuted, fontSize = 12.sp)
                        }

                        else -> LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp)
                        ) {
                            items(comments, key = { it.id }) { comment ->
                                val isOwn = (ownMid > 0L && comment.mid == ownMid) || comment.author == "我"
                                val isUp = video.authorMid > 0L && comment.mid == video.authorMid
                                val expanded = expandedReplies[comment.id]
                                val preview = comment.replies
                                val totalReplies = maxOf(comment.replyCount, preview.size, expanded?.size ?: 0)
                                Column {
                                    CommentRow(
                                        comment = comment,
                                        isOwn = isOwn,
                                        isUp = isUp,
                                        onClick = {
                                            if (totalReplies > 0) toggleReplies(comment)
                                        },
                                        onLike = { toggleLike(comment) },
                                        onReply = { startReply(comment, comment.id) },
                                        onDelete = { deleteComment(comment, null) },
                                        onLongPress = { copyComment(comment) }
                                    )

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 62.dp, end = 16.dp)
                                            .animateContentSize(tween(260))
                                    ) {
                                        if (expanded == null) {
                                            preview.take(2).forEach { reply ->
                                                ReplyRow(
                                                    reply = reply,
                                                    isOwn = (ownMid > 0L && reply.mid == ownMid) || reply.author == "我",
                                                    isUp = video.authorMid > 0L && reply.mid == video.authorMid,
                                                    onLike = { toggleLike(reply) },
                                                    onReply = { startReply(reply, comment.id) },
                                                    onDelete = { deleteComment(reply, comment.id) },
                                                    onLongPress = { copyComment(reply) }
                                                )
                                            }
                                            if (totalReplies > 0) {
                                                Row(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .clickable(
                                                            interactionSource = remember { MutableInteractionSource() },
                                                            indication = null
                                                        ) { toggleReplies(comment) }
                                                        .padding(vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = if (replyLoadingFor == comment.id) "加载回复中…"
                                                        else "展开 $totalReplies 条回复",
                                                        color = CommentMuted,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                    Spacer(Modifier.width(2.dp))
                                                    Icon(
                                                        imageVector = Icons.Filled.KeyboardArrowDown,
                                                        contentDescription = null,
                                                        tint = CommentMuted,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                        } else {
                                            expanded.forEach { reply ->
                                                ReplyRow(
                                                    reply = reply,
                                                    isOwn = (ownMid > 0L && reply.mid == ownMid) || reply.author == "我",
                                                    isUp = video.authorMid > 0L && reply.mid == video.authorMid,
                                                    onLike = { toggleLike(reply) },
                                                    onReply = { startReply(reply, comment.id) },
                                                    onDelete = { deleteComment(reply, comment.id) },
                                                    onLongPress = { copyComment(reply) }
                                                )
                                            }
                                            if (expanded.isEmpty()) {
                                                Text(
                                                    "暂无回复",
                                                    color = CommentMuted,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.padding(vertical = 6.dp)
                                                )
                                            }
                                            if (replyHasMore[comment.id] == true) {
                                                Text(
                                                    text = if (replyLoadingFor == comment.id) "加载中…" else "展开更多回复",
                                                    color = CommentMuted,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier
                                                        .clickable(
                                                            interactionSource = remember { MutableInteractionSource() },
                                                            indication = null
                                                        ) {
                                                            loadReplies(comment, (replyPages[comment.id] ?: 1) + 1)
                                                        }
                                                        .padding(vertical = 8.dp)
                                                )
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null
                                                    ) {
                                                        expandedReplies = expandedReplies - comment.id
                                                        replyHasMore = replyHasMore - comment.id
                                                        replyPages = replyPages - comment.id
                                                    }
                                                    .padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "收起",
                                                    color = CommentMuted,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Spacer(Modifier.width(2.dp))
                                                Icon(
                                                    imageVector = Icons.Filled.KeyboardArrowUp,
                                                    contentDescription = null,
                                                    tint = CommentMuted,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    when {
                                        loadingMore -> CircularProgressIndicator(
                                            color = BiliFlowTokens.BiliPink,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        moreError != null -> Text(
                                            "加载失败，点击重试",
                                            color = CommentMuted,
                                            fontSize = 11.sp,
                                            modifier = Modifier.clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) {
                                                moreError = null
                                                loadMore()
                                            }
                                        )
                                        hasMore -> Text("上拉加载更多", color = CommentMuted, fontSize = 11.sp)
                                        else -> Text(
                                            "— 没有更多评论了 —",
                                            color = CommentMuted.copy(alpha = 0.7f),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                    } // end 评论页签内容

                    // 底部输入区只在评论页签显示：简介页签不需要输入条，列表可完整占满面板高度
                    if (tab == VideoSheetTab.Comments) {
                    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(CommentDivider))

                    // 底部输入区
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CommentBackground)
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        AnimatedVisibility(
                            visible = replyTarget != null,
                            enter = expandVertically(tween(180)) + fadeIn(tween(180)),
                            exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 10.dp, top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "回复 @${replyTarget?.author.orEmpty()}",
                                    color = CommentMuted,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { clearReply() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "取消回复",
                                        tint = CommentMuted,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = showEmoji,
                            enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                            exit = shrinkVertically(tween(160)) + fadeOut(tween(120))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Emojis.forEach { emoji ->
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null
                                            ) { draft = (draft + emoji).take(200) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(emoji, fontSize = 19.sp)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            BasicTextField(
                                value = draft,
                                onValueChange = { draft = it.take(200) },
                                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                                textStyle = TextStyle(color = CommentText, fontSize = 14.sp, lineHeight = 20.sp),
                                cursorBrush = SolidColor(BiliFlowTokens.BiliPink),
                                maxLines = 3,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { submitComment() }),
                                decorationBox = { innerTextField ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 42.dp)
                                            .clip(RoundedCornerShape(21.dp))
                                            .background(Color.White.copy(alpha = 0.09f))
                                            .padding(horizontal = 14.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            if (draft.isEmpty()) {
                                                Text(
                                                    text = if (replyTarget != null) "回复 @${replyTarget?.author.orEmpty()}…"
                                                    else "留下你的精彩评论吧",
                                                    color = CommentMuted,
                                                    fontSize = 14.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            innerTextField()
                                        }
                                    }
                                }
                            )
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { showEmoji = !showEmoji },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("😊", fontSize = 20.sp)
                            }
                            AnimatedVisibility(
                                visible = draft.isNotBlank(),
                                enter = fadeIn(tween(140)),
                                exit = fadeOut(tween(120))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(start = 4.dp)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(19.dp))
                                        .background(
                                            if (!sending) BiliFlowTokens.BiliPink
                                            else BiliFlowTokens.BiliPink.copy(alpha = 0.55f)
                                        )
                                        .clickable(
                                            enabled = !sending,
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { submitComment() }
                                        .padding(horizontal = 15.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (sending) "发送中" else "发送",
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                    } // end 评论页签底部输入区
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CommentRow(
    comment: CommentItem,
    isOwn: Boolean,
    isUp: Boolean,
    onClick: () -> Unit,
    onLike: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit,
    onLongPress: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongPress
            )
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        CommentAvatar(name = comment.author, url = comment.authorAvatar, size = 36.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = comment.author,
                    color = CommentMuted,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isUp) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(BiliFlowTokens.BiliPink.copy(alpha = 0.18f))
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            "UP",
                            color = BiliFlowTokens.BiliPink,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = comment.content,
                color = CommentText,
                fontSize = 15.sp,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (comment.timeText.isNotBlank()) {
                    Text(comment.timeText, color = CommentMuted.copy(alpha = 0.86f), fontSize = 11.sp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = "回复",
                    color = CommentMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onReply() }
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                )
                if (isOwn) {
                    Text(
                        text = "删除",
                        color = CommentMuted,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onDelete() }
                            .padding(vertical = 4.dp, horizontal = 4.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        LikeButton(liked = comment.liked, count = comment.likeCount, onClick = onLike)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReplyRow(
    reply: CommentItem,
    isOwn: Boolean,
    isUp: Boolean,
    onLike: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit,
    onLongPress: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = onLongPress
            )
            .padding(vertical = 4.dp)
    ) {
        CommentAvatar(name = reply.author, url = reply.authorAvatar, size = 22.dp)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = reply.author,
                    color = CommentMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isUp) {
                    Spacer(Modifier.width(5.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(BiliFlowTokens.BiliPink.copy(alpha = 0.18f))
                            .padding(horizontal = 3.dp, vertical = 1.dp)
                    ) {
                        Text(
                            "UP",
                            color = BiliFlowTokens.BiliPink,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Spacer(Modifier.height(1.dp))
            Text(
                text = reply.content,
                color = CommentText.copy(alpha = 0.94f),
                fontSize = 13.5.sp,
                lineHeight = 17.sp
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (reply.timeText.isNotBlank()) {
                    Text(reply.timeText, color = CommentMuted.copy(alpha = 0.82f), fontSize = 10.5.sp)
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = "回复",
                    color = CommentMuted,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onReply() }
                        .padding(vertical = 3.dp, horizontal = 3.dp)
                )
                if (isOwn) {
                    Text(
                        text = "删除",
                        color = CommentMuted,
                        fontSize = 10.5.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onDelete() }
                            .padding(vertical = 3.dp, horizontal = 3.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        LikeButton(liked = reply.liked, count = reply.likeCount, onClick = onLike, compact = true)
    }
}

@Composable
private fun LikeButton(
    liked: Boolean,
    count: Int,
    onClick: () -> Unit,
    compact: Boolean = false
) {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(liked) {
        if (liked) {
            scale.snapTo(0.86f)
            scale.animateTo(1.32f, tween(110))
            scale.animateTo(1f, IosMotion.LikeSpring)
        } else {
            scale.animateTo(1f, tween(120))
        }
    }
    val hitSize = if (compact) 34.dp else 40.dp
    val iconSize = if (compact) 19.dp else 24.dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(hitSize)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onClick() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (liked) AppIcons.HeartFilled else AppIcons.HeartOutline,
                contentDescription = if (liked) "取消点赞" else "点赞",
                tint = if (liked) BiliFlowTokens.BiliPink else CommentMuted,
                modifier = Modifier
                    .size(iconSize)
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
            )
        }
        Text(
            text = if (count > 0) formatCommentCount(count) else "赞",
            color = if (liked) BiliFlowTokens.BiliPink else CommentMuted,
            fontSize = if (compact) 10.sp else 11.sp
        )
    }
}

@Composable
private fun CommentAvatar(name: String, url: String, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f)),
        contentAlignment = Alignment.Center
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                text = name.take(1).ifEmpty { "评" },
                color = CommentMuted,
                fontSize = (size.value * 0.42f).sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun formatCommentCount(count: Int): String = when {
    count >= 10000 -> "%.1f万".format(count / 10000.0)
    else -> count.toString()
}

// ============================ 简介页签（原视频详情面板内容） ============================

/**
 * 简介页签：按 B 站视频详情编排（参考图顺序）——
 * 作者信息与关注 → 标题（右侧收起箭头）→ 播放 / 弹幕 / 发布时间 / 在看人数 + BV 号与转载声明
 * → 简介正文 → 话题标签 → 点赞 / 不喜欢 / 投币 / 收藏 / 分享 → 合集 / 选集 → 相关推荐。
 * 配色沿用评论面板的暖粉近黑底 / 柔白 / 粉灰 / 浅粉强调，不引入新色值；
 * 所有互动只回调刷流页既有逻辑，面板本身不直接发互动请求（作者资料与关注除外）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoIntroContent(
    video: VideoItem,
    intro: VideoIntroData,
    authorProfile: AuthorProfile?,
    following: Boolean,
    followBusy: Boolean,
    onOpenAuthor: () -> Unit,
    onFollow: () -> Unit,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onCoin: () -> Unit,
    onFavorite: () -> Unit,
    onShare: () -> Unit,
    onSelectPart: (PagePart) -> Unit,
    onOpenSeasonEpisode: (SeasonEpisode) -> Unit,
    onOpenRelated: (VideoItem) -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.navigationBarsPadding(),
        contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp)
    ) {
        // 分区一：作者 / 标题 / 统计信息（同一张浅底圆角卡片）
        item(key = "intro_header") {
            IntroCard {
                IntroAuthorRow(
                    video = video,
                    profile = authorProfile,
                    following = following,
                    followBusy = followBusy,
                    onOpenAuthor = onOpenAuthor,
                    onFollow = onFollow
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 2.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = video.title,
                        color = CommentText,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 24.sp,
                        modifier = Modifier.weight(1f)
                    )
                    // 右上角收起箭头：与关闭按钮一致走 dismissSheet，不改变面板弹出逻辑
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onCollapse() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowUp,
                            contentDescription = "收起简介",
                            tint = CommentMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                IntroMetaBlock(video = video, intro = intro)
            }
        }
        // 分区二：简介正文 + 话题标签
        if (intro.desc.isNotEmpty() || intro.tags.isNotEmpty()) {
            item(key = "intro_desc") {
                IntroCard {
                    HorizontalDivider(color = CommentDivider, modifier = Modifier.padding(horizontal = 16.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp)
                    ) {
                        if (intro.desc.isNotEmpty()) {
                            Text(
                                text = intro.desc,
                                color = CommentText,
                                fontSize = 14.sp,
                                lineHeight = 21.sp
                            )
                        }
                        if (intro.desc.isNotEmpty() && intro.tags.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                        }
                        if (intro.tags.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                intro.tags.take(12).forEach { tag ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color.White.copy(alpha = 0.08f))
                                            .padding(horizontal = 9.dp, vertical = 4.dp)
                                    ) {
                                        Text(text = tag, color = CommentMuted, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // 分区三：功能按钮行（点赞 / 不喜欢 / 投币 / 收藏 / 分享，激活态用浅粉强调色）
        item(key = "intro_actions") {
            IntroCard {
                HorizontalDivider(color = CommentDivider, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IntroActionItem(
                        icon = if (intro.liked) AppIcons.ThumbUpFilled else AppIcons.ThumbUpOutline,
                        label = if (intro.likeCount > 0) formatCount(intro.likeCount) else "点赞",
                        active = intro.liked,
                        onClick = onLike,
                        modifier = Modifier.weight(1f)
                    )
                    IntroActionItem(
                        icon = AppIcons.ThumbDownOutline,
                        label = "不喜欢",
                        active = intro.disliked,
                        onClick = onDislike,
                        modifier = Modifier.weight(1f)
                    )
                    IntroActionItem(
                        icon = AppIcons.Coin,
                        label = if (intro.coinCount > 0) formatCount(intro.coinCount) else "投币",
                        active = intro.coined,
                        onClick = onCoin,
                        modifier = Modifier.weight(1f)
                    )
                    IntroActionItem(
                        icon = if (intro.faved) AppIcons.StarFilled else AppIcons.StarOutline,
                        label = if (intro.favoriteCount > 0) formatCount(intro.favoriteCount) else "收藏",
                        active = intro.faved,
                        onClick = onFavorite,
                        modifier = Modifier.weight(1f)
                    )
                    IntroActionItem(
                        icon = Icons.Filled.Share,
                        label = if (intro.shareCount > 0) formatCount(intro.shareCount) else "分享",
                        active = false,
                        onClick = onShare,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        // 分区四：合集 / 选集
        val hasSeason = intro.seasonTitle.isNotEmpty() && intro.seasonEpisodes.isNotEmpty()
        val hasParts = intro.parts.size > 1
        if (hasSeason || hasParts) {
            item(key = "intro_collection") {
                IntroCard {
                    HorizontalDivider(color = CommentDivider, modifier = Modifier.padding(horizontal = 16.dp))
                    IntroCollectionBlock(
                        video = video,
                        intro = intro,
                        hasSeason = hasSeason,
                        onSelectPart = onSelectPart,
                        onOpenSeasonEpisode = onOpenSeasonEpisode
                    )
                }
            }
        }
        // 分区五：相关推荐（标题前浅粉小竖条作分区标识）
        if (intro.related.isNotEmpty()) {
            item(key = "intro_related_header") {
                HorizontalDivider(color = CommentDivider, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 3.dp, height = 12.dp)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(BiliFlowTokens.BiliPink)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "相关推荐",
                        color = CommentText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            items(intro.related.take(20), key = { it.id }) { item ->
                VideoCardRow(item) { onOpenRelated(item) }
            }
        }
    }
}

/** 简介页分区容器：直接铺在面板玻璃底上，只用留白与细分隔线分区，不再套独立玻璃框。 */
@Composable
private fun IntroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        content = content
    )
}

/** 视频统计信息区：播放 / 弹幕 / 发布时间（精确到分钟）/ 人头图标 + 在看人数，下行 BV 号与转载声明。 */
@Composable
private fun IntroMetaBlock(video: VideoItem, intro: VideoIntroData) {
    Column(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp)) {
        // 第一行：播放 / 弹幕 / 发布时间 / 实时在看（窄屏自动换行）
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IntroMetaItem(
                icon = { IntroSmallIcon(Icons.Filled.PlayArrow) },
                text = formatCount(intro.viewCount)
            )
            IntroMetaItem(
                icon = { DanmakuCountIcon() },
                text = formatCount(intro.danmakuCount)
            )
            if (intro.pubdate > 0L) {
                Text(
                    text = formatPublishDate(intro.pubdate),
                    color = CommentMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
            intro.onlineText?.let { online ->
                IntroMetaItem(
                    icon = { PersonCountIcon() },
                    text = "${online}人正在看"
                )
            }
        }
        // 第二行：BV 号 + 转载声明（自制视频才显示「未经作者授权禁止转载」）
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = video.bvid,
                color = CommentMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (intro.copyright == 1) {
                Spacer(Modifier.width(10.dp))
                ProhibitIcon()
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "未经作者授权禁止转载",
                    color = CommentMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 作者信息行：头像 / 昵称 / 粉丝与视频数 / 关注胶囊；点击整行进入作者半屏页。 */
@Composable
private fun IntroAuthorRow(
    video: VideoItem,
    profile: AuthorProfile?,
    following: Boolean,
    followBusy: Boolean,
    onOpenAuthor: () -> Unit,
    onFollow: () -> Unit
) {
    val name = profile?.name?.takeIf { it.isNotBlank() } ?: video.author.ifBlank { "UP 主" }
    val avatar = profile?.face?.takeIf { it.isNotBlank() } ?: video.authorAvatar
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onOpenAuthor() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            if (avatar.isNotBlank()) {
                AsyncImage(
                    model = avatar,
                    contentDescription = "作者头像",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = name.take(1),
                    color = CommentMuted,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name,
                color = CommentText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val stats = buildList {
                if (profile != null) {
                    add(formatFans(profile.fans))
                    add("${profile.videoCount}视频")
                } else if (video.author.isNotBlank()) {
                    add("UP 主")
                }
            }
            if (stats.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stats.joinToString("  "),
                    color = CommentMuted,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // 关注胶囊：未关注浅粉实底白字，已关注 10% 白底粉灰字；内层点击消费事件不冒泡到作者行
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(15.dp))
                .background(if (following) Color.White.copy(alpha = 0.10f) else BiliFlowTokens.BiliPink)
                .clickable(
                    enabled = !followBusy,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { onFollow() }
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (following) "已关注" else "+ 关注",
                color = if (following) CommentMuted else Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** 视频信息行中的单个「图标 + 文案」项。 */
@Composable
private fun IntroMetaItem(icon: @Composable () -> Unit, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(3.dp))
        Text(text = text, color = CommentMuted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun IntroSmallIcon(icon: ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = CommentMuted,
        modifier = Modifier.size(13.dp)
    )
}

/** 在看人数小图标：圆头 + 圆肩上身，轮廓清晰可辨（11–13dp 尺寸下仍完整）。 */
@Composable
internal fun PersonCountIcon(
    tint: Color = CommentMuted,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.size(13.dp)) {
        val w = size.width
        val h = size.height
        // 头部
        drawCircle(
            color = tint,
            radius = w * 0.20f,
            center = Offset(w * 0.5f, h * 0.28f)
        )
        // 肩膀（上半椭圆）
        drawArc(
            color = tint,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = true,
            topLeft = Offset(w * 0.12f, h * 0.56f),
            size = Size(w * 0.76f, h * 0.46f)
        )
    }
}

/** 弹幕计数小图标：圆角矩形外框 + 两条短横线，对应参考图的弹幕标识。 */
@Composable
private fun DanmakuCountIcon() {
    Canvas(modifier = Modifier.size(13.dp)) {
        val stroke = 1.2.dp.toPx()
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = CommentMuted,
            topLeft = Offset(w * 0.06f, h * 0.14f),
            size = Size(w * 0.88f, h * 0.72f),
            cornerRadius = CornerRadius(2.dp.toPx()),
            style = Stroke(width = stroke)
        )
        drawLine(
            color = CommentMuted,
            start = Offset(w * 0.26f, h * 0.42f),
            end = Offset(w * 0.74f, h * 0.42f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = CommentMuted,
            start = Offset(w * 0.26f, h * 0.62f),
            end = Offset(w * 0.60f, h * 0.62f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

/** 禁止转载小图标：圆环 + 斜杠。 */
@Composable
private fun ProhibitIcon() {
    Canvas(modifier = Modifier.size(12.dp)) {
        val stroke = 1.2.dp.toPx()
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.42f
        drawCircle(color = CommentMuted, radius = radius, center = center, style = Stroke(width = stroke))
        val d = radius * 0.7f
        drawLine(
            color = CommentMuted,
            start = Offset(center.x - d, center.y - d),
            end = Offset(center.x + d, center.y + d),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

/** 功能按钮：图标在上、计数 / 文案在下，激活态整体浅粉。 */
@Composable
private fun IntroActionItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint = if (active) BiliFlowTokens.BiliPink else CommentMuted
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClick() }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(23.dp)
        )
        Spacer(Modifier.height(5.dp))
        Text(text = label, color = tint, fontSize = 11.sp, maxLines = 1)
    }
}

/** 合集 / 选集区域：标题行「合集 · 名称 当前/总数 箭头」+ 展开后的单集列表。 */
@Composable
private fun IntroCollectionBlock(
    video: VideoItem,
    intro: VideoIntroData,
    hasSeason: Boolean,
    onSelectPart: (PagePart) -> Unit,
    onOpenSeasonEpisode: (SeasonEpisode) -> Unit
) {
    var expanded by remember(video.id) { mutableStateOf(false) }
    val effectiveCid = if (intro.activeCid > 0L) intro.activeCid else video.cid
    val total = if (hasSeason) intro.seasonEpisodes.size else intro.parts.size
    val currentIndex = if (hasSeason) {
        val matched = intro.seasonEpisodes.indexOfFirst { ep ->
            ep.bvid == video.bvid && (ep.cid == 0L || effectiveCid <= 0L || ep.cid == effectiveCid)
        }.let { if (it >= 0) it else intro.seasonEpisodes.indexOfFirst { it.bvid == video.bvid } }
        matched.coerceAtLeast(0) + 1
    } else {
        (if (intro.activeCid > 0L) intro.parts.indexOfFirst { it.cid == intro.activeCid } else 0)
            .coerceAtLeast(0) + 1
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 0.dp, vertical = 4.dp)) {
        // 分区标识：与「相关推荐」一致的浅粉竖条 + 分区名
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 3.dp, height = 12.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(BiliFlowTokens.BiliPink)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (hasSeason) "合集" else "选集",
                color = CommentText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { expanded = !expanded }
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (hasSeason) intro.seasonTitle.ifBlank { "合集" } else "共 ${intro.parts.size} P",
                color = CommentText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(text = "$currentIndex/$total", color = CommentMuted, fontSize = 12.sp)
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "收起合集" else "展开合集",
                tint = CommentMuted,
                modifier = Modifier.size(18.dp)
            )
        }
        if (expanded) {
            Spacer(Modifier.height(2.dp))
            if (hasSeason) {
                intro.seasonEpisodes.take(60).forEachIndexed { index, episode ->
                    val active = episode.bvid == video.bvid &&
                        (episode.cid == 0L || effectiveCid <= 0L || episode.cid == effectiveCid)
                    IntroCollectionRow(
                        indexLabel = "${index + 1}",
                        title = episode.title.ifBlank { "第 ${index + 1} 集" },
                        active = active,
                        onClick = { onOpenSeasonEpisode(episode) }
                    )
                }
            } else {
                intro.parts.take(60).forEach { part ->
                    val active = (if (intro.activeCid > 0L) intro.activeCid else intro.parts.first().cid) == part.cid
                    IntroCollectionRow(
                        indexLabel = "P${part.page}",
                        title = part.part.ifBlank { "第 ${part.page} 集" },
                        active = active,
                        onClick = { onSelectPart(part) }
                    )
                }
            }
        }
    }
}

@Composable
private fun IntroCollectionRow(
    indexLabel: String,
    title: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) BiliFlowTokens.BiliPink.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onClick() }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = indexLabel,
            color = if (active) BiliFlowTokens.BiliPink else CommentMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(34.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = title,
            color = CommentText,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

/** 粉丝数文案：≥1 亿 / ≥1 万按一位小数，其余取整。 */
private fun formatFans(count: Long): String = when {
    count >= 100_000_000L -> "%.1f亿粉丝".format(count / 100_000_000.0)
    count >= 10_000L -> "%.1f万粉丝".format(count / 10_000.0)
    else -> "${count}粉丝"
}

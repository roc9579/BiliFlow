package io.github.roc9579.biliflow.data

import io.github.roc9579.biliflow.data.model.AuthorProfile
import io.github.roc9579.biliflow.data.model.CommentItem
import io.github.roc9579.biliflow.data.model.CommentPage
import io.github.roc9579.biliflow.data.model.CustomFeedSpec
import io.github.roc9579.biliflow.data.model.DanmakuItem
import io.github.roc9579.biliflow.data.model.HotSearchItem
import io.github.roc9579.biliflow.data.model.InteractionState
import io.github.roc9579.biliflow.data.model.PagePart
import io.github.roc9579.biliflow.data.model.PlayStreams
import io.github.roc9579.biliflow.data.model.SearchResult
import io.github.roc9579.biliflow.data.model.VideoDetail
import io.github.roc9579.biliflow.data.model.VideoItem
import io.github.roc9579.biliflow.data.model.VideoStat

/**
 * 可插拔数据源抽象：把「内容从哪来、如何鉴权」与「怎么刷」隔离。
 *
 * M2 起改为挂起 + 分页：UI 只消费分页结果，示例源与真实源可无缝互换；
 * 互动、评论与播放地址解析同层抽象，避免把接口细节散落到 Compose 里。
 * 扩展方法提供默认实现，离线示例源无需实现账号与搜索相关能力。
 */
interface FeedRepository {
    suspend fun feed(source: FeedSource, page: Int, pageSize: Int = 20): List<VideoItem>

    /** 临时来源（搜索结果 / UP 主投稿 / 历史 / 稍后再看 / 收藏夹），按官方返回顺序消费。 */
    suspend fun feedCustom(spec: CustomFeedSpec, page: Int, pageSize: Int = 20): List<VideoItem> = emptyList()

    /** 当前账号的全部收藏夹分组（包含默认收藏夹与自建收藏夹）。 */
    suspend fun favFolders(): List<io.github.roc9579.biliflow.data.model.FavFolder> = emptyList()

    /** 指定收藏夹分组内的视频，按官方返回顺序分页。 */
    suspend fun favFolderVideos(folderId: Long, page: Int, pageSize: Int = 20): List<VideoItem> = emptyList()

    suspend fun comments(video: VideoItem, page: Int = 1, sort: String = "2"): CommentPage = CommentPage(emptyList())

    /** 楼中楼回复列表。 */
    suspend fun commentReplies(video: VideoItem, rootId: String, page: Int = 1): CommentPage = CommentPage(emptyList())

    /** 评论点赞 / 取消点赞：action = 1 点赞、0 取消点赞（官方 /x/v2/reply/action 参数约定）。 */
    suspend fun commentAction(video: VideoItem, rpid: String, action: Int): Boolean = false

    /** 删除自己的评论。 */
    suspend fun deleteComment(video: VideoItem, rpid: String): Boolean = false

    suspend fun like(video: VideoItem, liked: Boolean): Boolean
    suspend fun addComment(
        video: VideoItem,
        text: String,
        rootId: String? = null,
        parentId: String? = null
    ): CommentItem?
    /** qn = 0 表示自动（由平台本次下发的档位决定）；指定 qn 时只取平台实际提供的同级流。 */
    suspend fun resolvePlayback(video: VideoItem, qn: Int = 0): PlayStreams?
    /** 只读公开弹幕列表；示例源可返回本地占位，便于离线验证渲染引擎。 */
    suspend fun danmaku(video: VideoItem): List<DanmakuItem>

    suspend fun hotSearch(): List<HotSearchItem> = emptyList()
    suspend fun searchSuggest(term: String): List<String> = emptyList()
    suspend fun search(
        keyword: String,
        tab: String = "video",
        order: String = "totalrank",
        duration: Int = 0,
        partition: String = "",
        page: Int = 1
    ): SearchResult = SearchResult()

    suspend fun authorProfile(mid: Long): AuthorProfile? = null

    /** 关注 / 取消关注（需登录，写操作）。 */
    suspend fun follow(mid: Long, follow: Boolean): Boolean = false

    /** 用 nav 校验登录态是否仍有效（过期检测）。 */
    suspend fun checkLogin(): Boolean = isLoggedIn

    // ---------- M5 互动与详情 ----------
    /** 视频详情（简介 / 统计 / 分 P / 发布时间 / 分区）。 */
    suspend fun videoDetail(video: VideoItem): VideoDetail? = null

    /**
     * 视频公开统计（播放 / 弹幕 / 评论 / 点赞等，来自 /x/web-interface/view，免登录）。
     * 推荐 / 关注流条目的 stat 不含评论数，刷流页用它补全并实时刷新评论数与点赞数。
     */
    suspend fun videoStat(video: VideoItem): VideoStat? = null

    /** 视频背景音乐名称（来自官方 tag 接口的 bgm 标签）；无 BGM 或接口失败时为 null。 */
    suspend fun videoBgm(video: VideoItem): String? = null

    /** 视频话题标签（官方 tag 接口，排除 bgm 条目）；失败或离线返回空列表。 */
    suspend fun videoTags(video: VideoItem): List<String> = emptyList()

    /** 实时在线人数文案（如「9.4万+」「239」），来自官方 /x/player/online/total；失败为 null。 */
    suspend fun onlineCount(video: VideoItem): String? = null

    /** 当前账号对视频的点赞 / 投币 / 收藏状态；未登录时全部为 false。 */
    suspend fun interactionState(video: VideoItem): InteractionState = InteractionState()

    /** 投币：multiply 为 1 或 2；alsoLike 对应官方「同时点赞」。 */
    suspend fun coin(video: VideoItem, multiply: Int = 1, alsoLike: Boolean = false): Boolean = false

    /** 收藏 / 取消收藏到默认收藏夹。 */
    suspend fun favorite(video: VideoItem, add: Boolean): Boolean = false

    /** 一键三连（点赞 + 投 2 币 + 收藏），复用三个公开写接口，不做私有协议。 */
    suspend fun tripleAction(video: VideoItem): Boolean = false

    suspend fun addWatchLater(video: VideoItem): Boolean = false

    /** 上报分享，使官方分享计数 +1（配合系统分享面板调用）。 */
    suspend fun share(video: VideoItem): Boolean = false

    /** 发送弹幕：progressMs 为出现时间，mode 1 滚动 / 4 底部 / 5 顶部。 */
    suspend fun sendDanmaku(
        video: VideoItem,
        text: String,
        progressMs: Long,
        mode: Int = 1,
        color: Int = 16777215,
        fontSize: Int = 25
    ): Boolean = false

    /** 相关推荐（官方返回顺序）。 */
    suspend fun related(video: VideoItem): List<VideoItem> = emptyList()

    /** 分 P / 合集列表。 */
    suspend fun pageList(video: VideoItem): List<PagePart> = emptyList()

    /**
     * 上报观看进度（用于官方历史与续播）；失败静默忽略，不影响播放。
     * 持有 App access_key 时走官方 App 原生表单（剩最后 5 秒按看完上报 progress=-1），
     * 仅 Web Cookie 时保留 Web csrf 表单。
     */
    suspend fun reportHistory(
        video: VideoItem,
        progressSec: Long,
        durationSec: Long = video.durationSec.toLong(),
        startTsSec: Long = 0L
    ): Boolean = false

    /**
     * 「不感兴趣」：向官方推荐反馈提交负样本（reasonId：1=这个内容，4=不想看此 UP 主），
     * 让官方推荐减少相似内容。未登录或上报失败返回 false（本地过滤仍生效，不影响刷流）。
     */
    suspend fun dislike(video: VideoItem, reasonId: Int = 1): Boolean = false

    /**
     * 观看行为心跳（官方 H5/Web 播放器同款 /x/report/web/heartbeat）：
     * 上报真实播放时长与进度，作为官方推荐画像的观看信号。
     * playType：1=首帧开始，0=定时（15s），2=暂停，3=续播，4=退出；失败静默返回 false。
     */
    suspend fun reportWatchHeartbeat(
        video: VideoItem,
        playType: Int,
        playedSec: Long,
        realtimeSec: Long,
        startTsSec: Long,
        videoDurationSec: Long,
        lastProgressSec: Long,
        maxProgressSec: Long,
        session: String,
        quality: Int = 0,
        fromSpmid: String = "tm.recommend.0.0",
        spmid: String = "main.videodetail.0.0"
    ): Boolean = false

    /**
     * 官方 App 原生起播 VV 点击（`POST /x/report/click/android2`，参数签名后 AES 加密为二进制）。
     * 仅持有 App access_key 时上报；未登录 / 无 App 令牌静默返回 false。
     */
    suspend fun reportAppVvClick(video: VideoItem, quality: Int, session: String): Boolean = false

    /**
     * 官方 App 原生播放心跳（`POST /x/report/heartbeat/mobile`）：
     * START 所有累计字段清零；END 带会话累计 played_time / paused_time / actual_played_time（倍速加权）/
     * total_time / max_play_progress_time / start_ts。仅持有 App access_key 时上报。
     */
    suspend fun reportAppWatchHeartbeat(
        video: VideoItem,
        isStart: Boolean,
        playedTimeSec: Long,
        actualPlayedTimeSec: Long,
        pausedTimeSec: Long,
        totalTimeSec: Long,
        startTsSec: Long,
        lastProgressSec: Long,
        maxProgressSec: Long,
        videoDurationSec: Long,
        session: String,
        quality: Int = 0
    ): Boolean = false

    /** 「换一批」：把官方推荐流的翻页起点前移，下一页按官方顺序消费新一批内容。 */
    suspend fun refreshFeed(): Boolean = false

    val isLoggedIn: Boolean
}

package io.github.roc9579.biliflow.data

import io.github.roc9579.biliflow.data.model.AuthorProfile
import io.github.roc9579.biliflow.data.model.BvId
import io.github.roc9579.biliflow.data.model.CommentItem
import io.github.roc9579.biliflow.data.model.CommentPage
import io.github.roc9579.biliflow.data.model.CustomFeedSpec
import io.github.roc9579.biliflow.data.model.DanmakuItem
import io.github.roc9579.biliflow.data.model.HotSearchItem
import io.github.roc9579.biliflow.data.model.InteractionState
import io.github.roc9579.biliflow.data.model.PagePart
import io.github.roc9579.biliflow.data.model.SeasonEpisode
import io.github.roc9579.biliflow.data.model.PlayStreams
import io.github.roc9579.biliflow.data.model.VideoDetail
import io.github.roc9579.biliflow.data.model.VideoStat
import io.github.roc9579.biliflow.data.model.QualityOption
import io.github.roc9579.biliflow.data.model.SearchAuthor
import io.github.roc9579.biliflow.data.model.SearchResult
import io.github.roc9579.biliflow.data.model.VideoItem
import io.github.roc9579.biliflow.data.remote.AppApiSigner
import io.github.roc9579.biliflow.data.remote.AppTokenManager
import io.github.roc9579.biliflow.data.remote.AppVvReport
import io.github.roc9579.biliflow.data.remote.BiliApiClient
import io.github.roc9579.biliflow.data.remote.BiliApiException
import io.github.roc9579.biliflow.data.remote.BiliEndpoints
import io.github.roc9579.biliflow.data.remote.BuvidProvider
import io.github.roc9579.biliflow.data.remote.CredentialStore
import io.github.roc9579.biliflow.data.remote.DanmakuXmlParser
import io.github.roc9579.biliflow.data.remote.WbiSigner
import io.github.roc9579.biliflow.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 真实数据源：消费官方分发顺序的内容，不自建推荐算法。
 *
 * 能力边界：
 * - 推荐流优先走官方 App 首页推荐（/x/v2/feed/index，App 签名 + 本机 buvid），失败自动回退 Web 推荐；
 * - 免登录：热门流、推荐流、只读评论、低清播放地址；
 * - 需登录：点赞、发表评论、关注流、推荐负反馈、观看心跳（写操作必须用户主动授权或在正常播放时上报）；
 * - 不做：grpc 私有协议、设备指纹伪造、风控绕过、付费/会员清晰度、下载与去广告。
 */
class BiliFeedRepository(
    private val api: BiliApiClient,
    private val signer: WbiSigner,
    private val buvid: BuvidProvider,
    private val credentials: CredentialStore,
    private val appTokens: AppTokenManager
) : FeedRepository {

    override val isLoggedIn: Boolean get() = credentials.isLoggedIn

    override suspend fun feed(source: FeedSource, page: Int, pageSize: Int): List<VideoItem> {
        buvid.ensure()
        return when (source) {
            FeedSource.TRENDING -> popular(page, pageSize)
            FeedSource.RECOMMEND -> recommend(page, pageSize)
            FeedSource.FOLLOWING -> following(page, pageSize)
        }
    }

    private suspend fun popular(page: Int, pageSize: Int): List<VideoItem> {
        val json = api.get(
            BiliEndpoints.POPULAR,
            mapOf("pn" to page.toString(), "ps" to pageSize.toString())
        )
        return parseList(json.optJSONObject("data")?.optJSONArray("list"))
    }

    /**
     * 推荐流（v0.38.0）：只使用官方 App 首页「推荐」面板的推荐流（`/x/v2/feed/index`）。
     * - 携带账号 access_key 时返回按账号兴趣个性化的推荐（与官方 App 首页推荐面板同源）；
     *   access_key 临近过期会先经 refresh_token 自动续期，接口提示令牌失效时强制续期后重试一次；
     * - 未登录时返回官方 App 游客推荐（同样是官方 App 首页推荐流，不做 Web 混合）；
     * - 不再回退 Web 推荐流，避免两套推荐模型混用导致内容与官方 App 不一致；
     * - 仅过滤广告卡与不可播放卡片（卡片过滤在 [toAppFeedVideoItem] 内）。
     */
    private suspend fun recommend(page: Int, pageSize: Int): List<VideoItem> {
        if (page <= 1) appFeedCursor = null
        // 续期是 best-effort：临近过期时换新 token；失败不阻塞（仍可能用旧 token / 游客 token 请求）
        appTokens.ensureAccessKey()
        val first = try {
            appRecommend(pageSize)
        } catch (e: BiliApiException) {
            // 令牌被服务端判定失效（-101 / -400 等）：强制续期一次后重试本页
            if (credentials.isLoggedIn && appTokens.forceRefresh()) {
                if (page <= 1) appFeedCursor = null
                appRecommend(pageSize)
            } else {
                throw e
            }
        }
        if (first.isEmpty() && page <= 1) {
            // 首页首批为空（token 失效 / 游标异常）：强制续期一次并重置游标重试
            if (credentials.isLoggedIn && appTokens.forceRefresh()) {
                appFeedCursor = null
                val retried = appRecommend(pageSize)
                if (retried.isNotEmpty()) return retried
            }
        }
        if (first.isEmpty()) {
            throw BiliApiException(-1, "推荐加载失败，请稍后重试")
        }
        return first
    }

    // ---------- 官方 App 首页推荐（v0.36.0） ----------

    /** App 推荐游标（服务端锚点）：null 表示新一轮首请求（idx=0、pull=true、flush=0）。 */
    private var appFeedCursor: String? = null

    /** UP 主头像内存缓存（mid → face）：App 卡片不带头像，补查一次后长期复用。 */
    private val appAvatarCache = ConcurrentHashMap<Long, String>()

    /** 正在后台补查头像的 UP 主（防止同一 mid 重复请求）。 */
    private val appAvatarFetching: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    /** 头像后台预热作用域：仓库为进程级单例，协程随进程存活。 */
    private val appAvatarScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * App 首页推荐（HD 客户端 profile，v0.37.0）：每批 10 条，按官方返回的 idx 游标翻页；
     * 循环补足到一页数量。参数集、请求头与官方 HD 客户端（android_hd / build 2001100）对齐；
     * 携带 HD 扫码登录下发的 access_key 时才返回账号个性化内容。
     * 过滤横幅 / 直播 / 番剧等非 av 卡片，只把普通视频卡片转成刷流条目。
     */
    private suspend fun appRecommend(pageSize: Int): List<VideoItem> {
        buvid.ensure()
        val accessKey = appTokens.ensureAccessKey()
        val mid = credentials.mid()
        val result = ArrayList<VideoItem>(pageSize)
        var attempts = 0
        var pageMeta = ""
        val batchStats = StringBuilder()
        // 官方 App 每次上拉 / 下拉只取一批（约 18–20 条视频）：正常取满一批即返回，不再串行等第二批，
        // 首屏更快；仅当一批过滤广告后不足 MIN_PAGE_ITEMS 时才补拉一批。
        while (result.size < MIN_PAGE_ITEMS && attempts < APP_FEED_MAX_REQUESTS) {
            attempts += 1
            val fresh = appFeedCursor == null
            val params = buildMap {
                put("build", APP_BUILD)
                put("mobi_app", "android_hd")
                put("platform", "android")
                put("c_locale", "zh_CN")
                put("s_locale", "zh_CN")
                put("splash_id", "")
                put("channel", "master")
                put("column", "2")
                put("device", "pad")
                put("device_name", "android_hd")
                put("device_type", "0")
                put("disable_rcmd", "0")
                put("flush", if (fresh) "0" else "8")
                put("idx", appFeedCursor ?: "0")
                put("pull", if (fresh) "true" else "false")
                put("fnval", "976")
                put("fnver", "0")
                put("force_host", "2")
                put("fourk", "1")
                put("guidance", "0")
                put("https_url_req", "1")
                put("network", "wifi")
                put("player_net", "1")
                put("qn", "32")
                put("recsys_mode", "0")
                put("voice_balance", "0")
                put("statistics", AppApiSigner.APP_STATISTICS)
                if (!accessKey.isNullOrEmpty()) put("access_key", accessKey)
            }
            val extraHeaders = buildMap {
                put("x-bili-aurora-zone", "sh001")
                put("x-bili-aurora-eid", if (mid > 0L) auroraEid(mid.toString()) else "")
                put("session_id", appSessionId)
                val trace = randomHex(24)
                put("x-bili-trace-id", "${trace.substring(0, 16)}:${trace.substring(16, 24)}:0:0")
                if (mid > 0L) put("x-bili-mid", mid.toString())
            }
            val startedAt = android.os.SystemClock.elapsedRealtime()
            val json = api.getAppSigned(BiliEndpoints.APP_FEED_INDEX, params, extraHeaders)
            val costMs = android.os.SystemClock.elapsedRealtime() - startedAt
            val data = json.optJSONObject("data")
            val items = data?.optJSONArray("items") ?: break
            if (pageMeta.isEmpty()) {
                val banner = data.optJSONArray("banner_item")?.length() ?: 0
                pageMeta = "banner=$banner respMid=${data.optLong("mid")} " +
                    "keys=${data.keys().asSequence().joinToString(",")}"
            }
            if (items.length() == 0) {
                appFeedCursor = null
                break
            }
            // 官方 App 9.19 以当前列表首张卡的 idx 作为下一页请求锚点（过滤前提取，避免过滤导致游标丢失）
            var anchor: String? = null
            var rawVideos = 0
            for (i in 0 until items.length()) {
                val obj = items.optJSONObject(i) ?: continue
                if (anchor == null) {
                    obj.optString("idx").takeIf { it.isNotEmpty() }?.let { anchor = it }
                }
                if (obj.optString("goto") == "av") rawVideos += 1
                obj.toAppFeedVideoItem()?.let { result.add(it) }
            }
            batchStats.append(" [raw=${items.length()} av=$rawVideos cost=${costMs}ms]")
            appFeedCursor = anchor
            if (anchor == null) break
        }
        val page = fillAppAvatars(result.distinctBy { it.id })
        if (page.isNotEmpty()) {
            AppLog.d(
                TAG,
                "app feed page n=${page.size} accessKey=${!accessKey.isNullOrEmpty()} " +
                    "personalized=${credentials.hasValidAccessKey()} batches=$attempts$batchStats $pageMeta"
            )
        }
        return page
    }

    /** 每进程固定一个 App 会话 ID；trace-id 每请求随机生成（与官方客户端会话头的格式一致）。 */
    private val appSessionId: String = randomHex(32)

    private fun randomHex(length: Int): String {
        val bytes = ByteArray((length + 1) / 2)
        java.security.SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }.take(length)
    }

    /**
     * HD 客户端账号标识头 x-bili-aurora-eid：mid 字符串逐字符与固定掩码异或后 Base64（无填充），
     * 仅作为当前登录账号的客户端标识（与社区开源的 HD 客户端实现一致），不含设备指纹。
     */
    private fun auroraEid(mid: String): String {
        val mask = "ad1va46a7lza"
        val bytes = ByteArray(mid.length)
        for (i in mid.indices) {
            bytes[i] = (mid[i].code xor mask[i % mask.length].code).toByte()
        }
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP).replace("=", "")
    }

    /**
     * App 首页推荐卡片自身不携带 UP 主头像（args 只有 up_id / up_name / aid 等）：
     * - 解析时先读内存缓存：已补查过的 UP 主直接带真实头像，翻页 / 回滑 / 切源卡片即刻可用；
     * - 未命中的 UP 主在后台并发补查官方 card 接口写入缓存（≤6 并发），**不阻塞当前页返回**，
     *   首帧不被额外网络请求拖慢；当前视频的头像同时由播放页 view 详情（owner.face）回填。
     */
    private fun fillAppAvatars(items: List<VideoItem>): List<VideoItem> {
        val missing = ArrayList<Long>()
        val withCachedAvatar = items.map { v ->
            val mid = v.authorMid
            if (v.authorAvatar.isBlank() && mid > 0L) {
                val face = appAvatarCache[mid]
                if (face.isNullOrBlank()) {
                    missing += mid
                    v
                } else {
                    v.copy(authorAvatar = face)
                }
            } else {
                v
            }
        }
        val pending = missing.distinct().filter { appAvatarFetching.add(it) }
        if (pending.isNotEmpty()) {
            val startedAt = android.os.SystemClock.elapsedRealtime()
            appAvatarScope.launch {
                try {
                    val gate = Semaphore(6)
                    val fetched = pending.map { mid ->
                        async {
                            var failReason: String? = null
                            val face = runCatching {
                                gate.withPermit {
                                    api.get(
                                        BiliEndpoints.CARD,
                                        mapOf("mid" to mid.toString(), "photo" to "false")
                                    ).optJSONObject("data")?.optJSONObject("card")?.optString("face").orEmpty().https()
                                }
                            }.onFailure { failReason = it.javaClass.simpleName + ":" + it.message }.getOrDefault("")
                            if (face.isBlank()) AppLog.w(TAG, "avatar miss mid=$mid reason=$failReason")
                            mid to face
                        }
                    }.awaitAll()
                    fetched.forEach { (mid, face) -> if (face.isNotBlank()) appAvatarCache[mid] = face }
                    AppLog.d(
                        TAG,
                        "app feed avatars prefetched=${fetched.count { it.second.isNotBlank() }}/${pending.size} " +
                            "costMs=${android.os.SystemClock.elapsedRealtime() - startedAt}"
                    )
                } catch (e: Exception) {
                    AppLog.w(TAG, "app feed avatar prefetch failed: ${e.message}")
                } finally {
                    appAvatarFetching.removeAll(pending.toSet())
                }
            }
        }
        return withCachedAvatar
    }

    /** App 推荐卡片 → 刷流条目：只取卡片字段，缺失的计数保持 0（进入播放页后由 view 接口补齐）。 */
    private fun JSONObject.toAppFeedVideoItem(): VideoItem? {
        if (optString("goto") != "av") return null
        // 只过滤广告 / 不可播放卡片（与官方 App 首页推荐流一致，其余普通视频卡全部保留）：
        // card_goto=ad_* / 带 ad_info 的广告卡；can_play!=1 的不可播放卡
        val cardGoto = optString("card_goto")
        if (cardGoto.startsWith("ad_") || cardGoto == "ad") return null
        if (optJSONObject("ad_info") != null) return null
        if (optInt("can_play", 1) != 1) return null
        val player = optJSONObject("player_args")
        val args = optJSONObject("args")
        val aid = optLong("param").takeIf { it > 0L }
            ?: player?.optLong("aid")?.takeIf { it > 0L }
            ?: args?.optLong("aid")?.takeIf { it > 0L }
            ?: return null
        val bvid = BvId.fromAid(aid)
        if (bvid.isEmpty()) return null
        val author = args?.optString("up_name").orEmpty()
            .ifEmpty { optJSONObject("desc_button")?.optString("text").orEmpty() }
            .ifEmpty { "UP 主" }
        val upId = args?.optLong("up_id") ?: 0L
        val duration = player?.optInt("duration")?.takeIf { it > 0 }
            ?: parseDurationText(optString("cover_right_text"))
        return VideoItem(
            id = bvid,
            bvid = bvid,
            aid = aid,
            cid = player?.optLong("cid") ?: 0L,
            title = optString("title"),
            author = author,
            authorMid = upId,
            authorAvatar = args?.optString("up_face").orEmpty()
                .ifEmpty { args?.optString("face").orEmpty() }
                .ifEmpty { appAvatarCache[upId].orEmpty() }
                .https(),
            coverUrl = optString("cover").ifEmpty { optString("pic") }.https(),
            durationSec = duration,
            trackId = optString("track_id")
        )
    }

    // 关注动态按官方 offset 顺序翻页，不排序、不加权、不自建推荐
    private var followingOffset: String? = null
    private var followingHasMore = true

    private suspend fun following(page: Int, @Suppress("UNUSED_PARAMETER") pageSize: Int): List<VideoItem> {
        if (!credentials.isLoggedIn) {
            throw BiliApiException(-101, "关注流需要登录后才能使用")
        }
        if (page <= 1) {
            followingOffset = null
            followingHasMore = true
        }
        if (!followingHasMore) return emptyList()
        val params = buildMap {
            put("timezone_offset", "-480")
            put("type", "video")
            followingOffset?.let { put("offset", it) }
        }
        val json = api.get(BiliEndpoints.DYNAMIC_FEED_ALL, params)
        val data = json.optJSONObject("data") ?: return emptyList()
        followingOffset = data.optString("offset").takeIf { it.isNotEmpty() } ?: followingOffset
        followingHasMore = data.optBoolean("has_more", false)
        val items = data.optJSONArray("items") ?: return emptyList()
        return (0 until items.length())
            .mapNotNull { index -> items.optJSONObject(index)?.toDynamicVideoItem() }
            .distinctBy { it.id }
    }

    /** 把「视频型动态」解析成刷流条目；只取官方返回字段，缺失的计数不臆造。 */
    private fun JSONObject.toDynamicVideoItem(): VideoItem? {
        val modules = optJSONObject("modules") ?: return null
        val major = modules.optJSONObject("module_dynamic")?.optJSONObject("major") ?: return null
        val archive = major.optJSONObject("archive") ?: return null
        val bvid = archive.optString("bvid")
        if (bvid.isEmpty()) return null
        val author = modules.optJSONObject("module_author")
        val stat = archive.optJSONObject("stat")
        val moduleStat = modules.optJSONObject("module_stat")
        return VideoItem(
            id = bvid,
            bvid = bvid,
            aid = archive.optLong("aid"),
            cid = archive.optLong("cid"),
            title = archive.optString("title").ifEmpty { archive.optString("desc") },
            author = author?.optString("name").orEmpty().ifEmpty { "UP 主" },
            authorAvatar = author?.optString("face").orEmpty().https(),
            authorMid = author?.optLong("mid") ?: 0L,
            coverUrl = archive.optString("cover").https(),
            likeCount = moduleStat?.optJSONObject("like")?.optInt("count") ?: 0,
            commentCount = moduleStat?.optJSONObject("comment")?.optInt("count")
                ?: stat?.optInt("reply")
                ?: 0,
            durationSec = parseDurationText(archive.optString("duration_text"))
        )
    }

    private fun parseDurationText(text: String): Int {
        val parts = text.split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }
    }

    private fun parseList(array: JSONArray?): List<VideoItem> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.toVideoItem()
        }.distinctBy { it.id }
    }

    private fun JSONObject.toVideoItem(): VideoItem? {
        val bvid = optString("bvid")
        if (bvid.isEmpty()) return null
        val owner = optJSONObject("owner")
        val stat = optJSONObject("stat")
        val aid = optLong("id").takeIf { it > 0L } ?: optLong("aid")
        return VideoItem(
            id = bvid,
            bvid = bvid,
            aid = aid,
            cid = optLong("cid"),
            title = optString("title"),
            author = owner?.optString("name").orEmpty().ifEmpty { "UP 主" },
            authorAvatar = owner?.optString("face").orEmpty().https(),
            authorMid = owner?.optLong("mid") ?: 0L,
            coverUrl = optString("pic").https(),
            likeCount = stat?.optInt("like") ?: 0,
            commentCount = stat?.optInt("reply") ?: 0,
            durationSec = optInt("duration"),
            trackId = optString("track_id")
        )
    }

    override suspend fun resolvePlayback(video: VideoItem, qn: Int): PlayStreams? {
        if (video.bvid.isEmpty()) return null
        buvid.ensure()
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        if (cid <= 0L) return null
        // qn = 0 为自动：以 720P 请求，最终只取平台本次实际下发的档位
        val requestedQn = if (qn > 0) qn else 64
        val params = mapOf(
            "bvid" to video.bvid,
            "cid" to cid.toString(),
            "qn" to requestedQn.toString(),
            "fnval" to "16",
            "fnver" to "0",
            "fourk" to "0"
        )
        val json = api.getSigned(BiliEndpoints.PLAYURL, signer.signQuery(params))
        val data = json.optJSONObject("data") ?: return null
        val dash = data.optJSONObject("dash")
        val videos = dash?.optJSONArray("video")
        // 只把「本次响应真的给了流」的档位标为可播放，不臆造会员 / 付费清晰度
        val availableIds = videos?.let { array ->
            (0 until array.length())
                .mapNotNull { array.optJSONObject(it)?.optInt("id", 0) }
                .filter { it > 0 }.toSet()
        }.orEmpty()
        val options = parseQualities(data)
            .map { it.copy(available = it.qn in availableIds) }
            .ifEmpty { availableIds.sortedDescending().map { defaultQuality(it) } }
        val targetQn = pickQuality(requestedQn, availableIds)
        // 取该 qn 下最兼容的一条流（优先 AVC / 低带宽），同时带出它的显示宽高：
        // 上层在 setMediaSource 之前即可按真实比例排版，切页瞬间不会因尺寸未知回退 16:9
        val best = videos?.objectForQuality(targetQn)
        // 候选地址：baseUrl + backupUrl 全部保留并按可靠性排序（非 mcdn 在前），播放器侧自动故障切换
        val videoUrls = best?.streamUrls().orEmpty()
        val audioUrls = dash?.optJSONArray("audio")?.lowestBandwidthUrls().orEmpty()
        if (videoUrls.isNotEmpty()) {
            return PlayStreams(
                videoUrl = videoUrls.first(),
                audioUrl = audioUrls.firstOrNull(),
                currentQn = targetQn,
                qualities = options,
                videoWidth = best?.optInt("width") ?: 0,
                videoHeight = best?.optInt("height") ?: 0,
                videoUrls = videoUrls,
                audioUrls = audioUrls
            )
        }
        // 部分低清资源仍返回 durl 单文件（自带音频）；同样带上 backup_url 候选
        val durl = data.optJSONArray("durl")
        val durlUrls = durl?.optJSONObject(0)?.streamUrls().orEmpty()
        return durlUrls.firstOrNull()?.let {
            PlayStreams(
                videoUrl = it,
                currentQn = data.optInt("quality", targetQn),
                qualities = options,
                videoUrls = durlUrls
            )
        }
    }

    /** 档位来自 playurl 的 support_formats（官方返回的 quality / 描述），不自建清晰度表。 */
    private fun parseQualities(data: JSONObject): List<QualityOption> {
        val formats = data.optJSONArray("support_formats") ?: return emptyList()
        return (0 until formats.length()).mapNotNull { index ->
            val format = formats.optJSONObject(index) ?: return@mapNotNull null
            val qn = format.optInt("quality", 0)
            if (qn <= 0) return@mapNotNull null
            val label = format.optString("new_description")
                .ifEmpty { format.optString("display_desc") }
                .ifEmpty { defaultQualityName(qn) }
            val short = format.optString("display_desc").ifEmpty { defaultQualityName(qn) }
            QualityOption(qn, label, short)
        }
    }

    private fun defaultQuality(qn: Int) = QualityOption(qn, defaultQualityName(qn))

    private fun defaultQualityName(qn: Int): String = when (qn) {
        16 -> "流畅 360P"
        32 -> "清晰 480P"
        64 -> "高清 720P"
        74 -> "高清 720P60"
        80 -> "高清 1080P"
        112 -> "1080P 高码率"
        116 -> "超清 4K"
        else -> "${qn}P"
    }

    /** 自动 / 手动切档都只在本次下发的 id 集合里选，绝不请求超出平台允许的流。 */
    private fun pickQuality(requested: Int, ids: Set<Int>): Int = when {
        ids.isEmpty() -> requested
        requested in ids -> requested
        else -> ids.filter { it <= requested }.maxOrNull() ?: ids.minOrNull() ?: requested
    }

    /** 只读弹幕列表：Web 播放器正常访问的公开接口，免登录可用，不涉及任何写操作。 */
    override suspend fun danmaku(video: VideoItem): List<DanmakuItem> {
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        if (cid <= 0L) return emptyList()
        val bytes = api.getBytes(BiliEndpoints.DM_LIST, mapOf("oid" to cid.toString()))
        return DanmakuXmlParser.parse(DanmakuXmlParser.decode(bytes))
    }

    override suspend fun comments(video: VideoItem, page: Int, sort: String): CommentPage {
        val aid = if (video.aid > 0L) video.aid else view(video.bvid)?.optLong("aid") ?: 0L
        if (aid <= 0L) return CommentPage(emptyList())
        val json = api.get(
            BiliEndpoints.REPLY,
            mapOf(
                "type" to "1",
                "oid" to aid.toString(),
                "pn" to page.toString(),
                "ps" to "20",
                "sort" to sort
            )
        )
        return parseCommentPage(json.optJSONObject("data"))
    }

    override suspend fun commentReplies(video: VideoItem, rootId: String, page: Int): CommentPage {
        // 楼中楼需走独立的 /x/v2/reply/reply；用 /x/v2/reply 带 root 参数只会返回主楼列表
        val aid = if (video.aid > 0L) video.aid else view(video.bvid)?.optLong("aid") ?: 0L
        if (aid <= 0L) return CommentPage(emptyList())
        val json = api.get(
            BiliEndpoints.REPLY_REPLY,
            mapOf(
                "type" to "1",
                "oid" to aid.toString(),
                "root" to rootId,
                "pn" to page.toString(),
                "ps" to "20"
            )
        )
        return parseCommentPage(json.optJSONObject("data"))
    }

    override suspend fun commentAction(video: VideoItem, rpid: String, action: Int): Boolean {
        requireLogin()
        val aid = if (video.aid > 0L) video.aid else view(video.bvid)?.optLong("aid") ?: 0L
        if (aid <= 0L) return false
        api.postForm(
            BiliEndpoints.REPLY_ACTION,
            mapOf(
                "type" to "1",
                "oid" to aid.toString(),
                "rpid" to rpid,
                "action" to action.toString(),
                "csrf" to credentials.csrf()
            )
        )
        return true
    }

    override suspend fun deleteComment(video: VideoItem, rpid: String): Boolean {
        requireLogin()
        val aid = if (video.aid > 0L) video.aid else view(video.bvid)?.optLong("aid") ?: 0L
        if (aid <= 0L) return false
        api.postForm(
            BiliEndpoints.REPLY_DEL,
            mapOf(
                "type" to "1",
                "oid" to aid.toString(),
                "rpid" to rpid,
                "csrf" to credentials.csrf()
            )
        )
        return true
    }

    private fun parseCommentPage(data: JSONObject?): CommentPage {
        if (data == null) return CommentPage(emptyList())
        val replies = data.optJSONArray("replies")
        val comments = if (replies == null) emptyList() else
            (0 until replies.length()).mapNotNull { index ->
                replies.optJSONObject(index)?.toCommentItem()
            }
        val pageObj = data.optJSONObject("page")
        val total = pageObj?.optInt("count")?.takeIf { it > 0 }
        val num = pageObj?.optInt("num", 1)?.coerceAtLeast(1) ?: 1
        val size = pageObj?.optInt("size", 20)?.takeIf { it > 0 } ?: 20
        // 真实响应常只给 num / size / count，没有 pages 字段；按 num * size < count 判断更稳
        val hasMore = comments.isNotEmpty() && total != null && num * size < total
        return CommentPage(comments, total, hasMore = hasMore)
    }

    private fun JSONObject.toCommentItem(rootFallback: String? = null): CommentItem? {
        val message = optJSONObject("content")?.optString("message").orEmpty()
        if (message.isEmpty()) return null
        val member = optJSONObject("member")
        val rpid = optString("rpid")
        // 主楼会内嵌最多 3 条楼中楼预览（字段名 replies，不是 reply）
        val previewArray = optJSONArray("replies")
        val preview = if (previewArray == null) emptyList() else
            (0 until minOf(previewArray.length(), 3)).mapNotNull { index ->
                previewArray.optJSONObject(index)?.toCommentItem(rootFallback = rpid)
            }
        val replyCount = optInt("rcount", 0).coerceAtLeast(preview.size)
        return CommentItem(
            id = rpid,
            author = member?.optString("uname").orEmpty().ifEmpty { "用户" },
            content = message,
            timeText = relativeTime(optLong("ctime")),
            likeCount = optInt("like", 0),
            authorAvatar = member?.optString("avatar").orEmpty().https(),
            mid = member?.optLong("mid") ?: 0L,
            liked = optInt("is_liked", 0) == 1,
            replies = preview,
            rootId = optString("root").takeUnless { it.isEmpty() || it == "0" } ?: rootFallback.orEmpty(),
            replyCount = replyCount
        )
    }

    private fun relativeTime(ctimeSec: Long): String {
        if (ctimeSec <= 0L) return ""
        val diff = System.currentTimeMillis() / 1000L - ctimeSec
        return when {
            diff < 60 -> "刚刚"
            diff < 3600 -> "${diff / 60}分钟前"
            diff < 86400 -> "${diff / 3600}小时前"
            diff < 86400 * 30 -> "${diff / 86400}天前"
            else -> java.text.SimpleDateFormat("MM-dd", java.util.Locale.CHINA).format(java.util.Date(ctimeSec * 1000L))
        }
    }

    override suspend fun like(video: VideoItem, liked: Boolean): Boolean {
        requireLogin()
        api.postForm(
            BiliEndpoints.ARCHIVE_LIKE,
            mapOf(
                "bvid" to video.bvid,
                "like" to if (liked) "1" else "2",
                "csrf" to credentials.csrf()
            )
        )
        return true
    }

    override suspend fun addComment(
        video: VideoItem,
        text: String,
        rootId: String?,
        parentId: String?
    ): CommentItem {
        requireLogin()
        val aid = if (video.aid > 0L) video.aid else view(video.bvid)?.optLong("aid") ?: 0L
        if (aid <= 0L) throw BiliApiException(-400, "无法定位该视频的评论区")
        val json = api.postForm(
            BiliEndpoints.REPLY_ADD,
            buildMap {
                put("type", "1")
                put("oid", aid.toString())
                put("message", text)
                put("csrf", credentials.csrf())
                rootId?.takeIf { it.isNotEmpty() }?.let { put("root", it) }
                parentId?.takeIf { it.isNotEmpty() }?.let { put("parent", it) }
            }
        )
        val rpid = json.optJSONObject("data")?.optJSONObject("reply_info")?.optString("rpid").orEmpty()
        return CommentItem(rpid.ifEmpty { "local-${System.currentTimeMillis()}" }, "我", text)
    }

    private suspend fun view(bvid: String): JSONObject? =
        api.get(BiliEndpoints.VIEW, mapOf("bvid" to bvid)).optJSONObject("data")

    private fun requireLogin() {
        if (!credentials.isLoggedIn) {
            throw BiliApiException(-101, "该操作需要登录后才能使用")
        }
    }

    // ---------- 搜索：热搜 / 联想 / 分类结果 ----------

    override suspend fun hotSearch(): List<HotSearchItem> {
        val array = api.get(BiliEndpoints.SEARCH_HOT, mapOf("limit" to "10"))
            .optJSONObject("data")?.optJSONObject("trending")?.optJSONArray("list") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val keyword = obj.optString("keyword").ifEmpty { obj.optString("show_name") }
            keyword.takeIf { it.isNotEmpty() }?.let {
                HotSearchItem(it, obj.optString("show_name").ifEmpty { it }, obj.optInt("heat_score", 0))
            }
        }
    }

    override suspend fun searchSuggest(term: String): List<String> {
        if (term.isBlank()) return emptyList()
        val array = api.get(
            BiliEndpoints.SEARCH_SUGGEST,
            mapOf(
                "term" to term,
                "main_ver" to "v3",
                "search_type" to "all",
                "user_id" to "0",
                "bonus_num" to "10"
            ),
            base = BiliEndpoints.SEARCH_SUGGEST_HOST
        ).optJSONObject("result")?.optJSONArray("tag") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.optString("value")?.takeIf { it.isNotEmpty() }
        }
    }

    override suspend fun search(
        keyword: String,
        tab: String,
        order: String,
        duration: Int,
        partition: String,
        page: Int
    ): SearchResult {
        require(keyword.isNotBlank())
        buvid.ensure()
        val params = buildMap {
            put("search_type", tab)
            put("keyword", keyword)
            put("page", page.toString())
            put("page_size", "20")
            if (tab == "video") {
                put("order", order)
                if (duration > 0) put("duration", duration.toString())
                if (partition.isNotEmpty()) put("tids", partition)
            }
        }
        val json = api.getSigned(BiliEndpoints.SEARCH_TYPE, signer.signQuery(params))
        val data = json.optJSONObject("data") ?: return SearchResult()
        val result = data.optJSONArray("result") ?: return SearchResult()
        val total = data.optJSONObject("pageinfo")?.optInt("total")?.takeIf { it > 0 }
        if (tab == "bili_user") {
            return SearchResult(
                authors = (0 until result.length()).mapNotNull { i ->
                    result.optJSONObject(i)?.toSearchAuthor()
                },
                totalCount = total
            )
        }
        return SearchResult(
            videos = (0 until result.length()).mapNotNull { i ->
                result.optJSONObject(i)?.toSearchVideoItem()
            },
            totalCount = total
        )
    }

    private fun JSONObject.toSearchVideoItem(): VideoItem? {
        val bvid = optString("bvid")
        if (bvid.isEmpty()) return null
        val owner = optJSONObject("owner")
        val stat = optJSONObject("stat")
        return VideoItem(
            id = bvid,
            bvid = bvid,
            aid = optLong("aid"),
            cid = optLong("cid"),
            title = cleanHtml(optString("title")),
            // 搜索结果视频项用顶层 author / mid，而不是 owner 对象
            author = optString("author").ifEmpty { owner?.optString("name").orEmpty() }.ifEmpty { "UP 主" },
            authorAvatar = optString("face").ifEmpty { owner?.optString("face").orEmpty() }.https(),
            authorMid = optLong("mid").takeIf { it > 0L } ?: owner?.optLong("mid") ?: 0L,
            coverUrl = optString("pic").https(),
            // 搜索视频结果接口返回顶层 like / review 字段，而非 nested stat 对象
            likeCount = optInt("like").takeIf { it > 0 } ?: stat?.optInt("like") ?: 0,
            commentCount = optInt("review").takeIf { it > 0 } ?: stat?.optInt("reply") ?: 0,
            durationSec = parseDurationText(optString("duration"))
        )
    }

    private fun JSONObject.toSearchAuthor(): SearchAuthor? {
        val mid = optLong("mid")
        if (mid <= 0L) return null
        return SearchAuthor(
            mid = mid,
            name = cleanHtml(optString("uname")),
            face = optString("face").https(),
            fans = optLong("fans"),
            sign = cleanHtml(optString("usign")),
            videoCount = optInt("videos")
        )
    }

    /** 搜索结果标题带 <em class="keyword"> 高亮标签与 HTML 实体，统一清洗为纯文本。 */
    private fun cleanHtml(raw: String): String = raw
        .replace(Regex("<[^>]+>"), "")
        .replace("&quot;", "\"")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&#39;", "'")
        .trim()

    // ---------- UP 主资料与关注 ----------

    override suspend fun authorProfile(mid: Long): AuthorProfile? {
        val data = api.get(BiliEndpoints.CARD, mapOf("mid" to mid.toString(), "photo" to "false"))
            .optJSONObject("data") ?: return null
        val card = data.optJSONObject("card") ?: return null
        return AuthorProfile(
            mid = mid,
            name = card.optString("name").ifEmpty { "UP 主" },
            face = card.optString("face").https(),
            fans = card.optLong("fans"),
            sign = card.optString("sign"),
            videoCount = data.optInt("archive_count"),
            following = card.optInt("attention", 0) == 1 || data.optBoolean("following")
        )
    }

    override suspend fun follow(mid: Long, follow: Boolean): Boolean {
        requireLogin()
        api.postForm(
            BiliEndpoints.RELATION_MODIFY,
            mapOf(
                "fid" to mid.toString(),
                "act" to if (follow) "1" else "2",
                "csrf" to credentials.csrf()
            )
        )
        return true
    }

    override suspend fun checkLogin(): Boolean {
        val data = api.getUnchecked(BiliEndpoints.NAV).optJSONObject("data") ?: return false
        return data.optBoolean("isLogin")
    }

    // ---------- M5 互动与详情 ----------
    // 端点与参数参考开源接口集合 SocialSisterYi/bilibili-API-collect 的 Web 端公开接口文档，
    // 写操作一律由用户主动登录后携带本机 csrf 发起，不做私有协议 / 风控绕过。

    override suspend fun videoDetail(video: VideoItem): VideoDetail? {
        if (video.bvid.isEmpty()) return null
        val data = view(video.bvid) ?: return null
        val stat = data.optJSONObject("stat")
        val owner = data.optJSONObject("owner")
        val ownerMid = owner?.optLong("mid") ?: 0L
        val ownerFace = owner?.optString("face").orEmpty().https()
        // 详情接口带 owner.face：顺便写入头像缓存，供后续 App 推荐解析同一 UP 主时直接复用
        if (ownerMid > 0L && ownerFace.isNotBlank()) appAvatarCache[ownerMid] = ownerFace
        val pages = data.optJSONArray("pages")?.let { array ->
            (0 until array.length()).mapNotNull { i ->
                val p = array.optJSONObject(i) ?: return@mapNotNull null
                PagePart(
                    cid = p.optLong("cid"),
                    page = p.optInt("page", i + 1),
                    part = p.optString("part"),
                    durationSec = p.optInt("duration")
                )
            }
        }.orEmpty()
        // 合集（ugc_season）：可能包含多个分区，按官方顺序拍平全部单集；字段缺失时安全跳过
        val season = data.optJSONObject("ugc_season")
        val seasonEpisodes = mutableListOf<SeasonEpisode>()
        season?.optJSONArray("sections")?.let { sections ->
            for (i in 0 until sections.length()) {
                val episodes = sections.optJSONObject(i)?.optJSONArray("episodes") ?: continue
                for (j in 0 until episodes.length()) {
                    val ep = episodes.optJSONObject(j) ?: continue
                    val arc = ep.optJSONObject("arc")
                    val epBvid = arc?.optString("bvid").orEmpty().ifEmpty { ep.optString("bvid") }
                    if (epBvid.isEmpty()) continue
                    seasonEpisodes += SeasonEpisode(
                        bvid = epBvid,
                        cid = ep.optLong("cid").takeIf { it > 0L } ?: arc?.optLong("cid") ?: 0L,
                        title = arc?.optString("title").orEmpty().ifEmpty { ep.optString("title") },
                        coverUrl = arc?.optString("pic").orEmpty().https(),
                        durationSec = arc?.optInt("duration") ?: ep.optInt("duration")
                    )
                }
            }
        }
        return VideoDetail(
            bvid = data.optString("bvid").ifEmpty { video.bvid },
            aid = data.optLong("aid", video.aid),
            cid = data.optLong("cid", video.cid),
            title = data.optString("title").ifEmpty { video.title },
            desc = data.optString("desc").ifEmpty { data.optString("dynamic") },
            pubdate = data.optLong("pubdate"),
            durationSec = data.optInt("duration"),
            tname = data.optString("tname"),
            tid = data.optInt("tid"),
            stat = VideoStat(
                view = stat?.optInt("view") ?: 0,
                danmaku = stat?.optInt("danmaku") ?: 0,
                reply = stat?.optInt("reply") ?: 0,
                favorite = stat?.optInt("favorite") ?: 0,
                coin = stat?.optInt("coin") ?: 0,
                share = stat?.optInt("share") ?: 0,
                like = stat?.optInt("like") ?: 0
            ),
            pages = pages,
            ownerMid = ownerMid,
            ownerName = owner?.optString("name").orEmpty(),
            ownerFace = ownerFace,
            copyright = data.optInt("copyright"),
            seasonId = season?.optLong("id") ?: 0L,
            seasonTitle = season?.optString("title").orEmpty(),
            seasonEpisodes = seasonEpisodes
        )
    }

    override suspend fun videoStat(video: VideoItem): VideoStat? {
        if (video.bvid.isEmpty()) return null
        val stat = view(video.bvid)?.optJSONObject("stat") ?: return null
        return VideoStat(
            view = stat.optInt("view", 0),
            danmaku = stat.optInt("danmaku", 0),
            reply = stat.optInt("reply", 0),
            favorite = stat.optInt("favorite", 0),
            coin = stat.optInt("coin", 0),
            share = stat.optInt("share", 0),
            like = stat.optInt("like", 0)
        )
    }

    override suspend fun onlineCount(video: VideoItem): String? {
        if (video.bvid.isEmpty()) return null
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        if (cid <= 0L) return null
        // 官方 Web 播放器以 30 秒时间窗统计实时在看人数
        val ts = (System.currentTimeMillis() / 1000L / 30L).toString()
        val data = api.get(
            BiliEndpoints.ONLINE_TOTAL,
            mapOf(
                "bvid" to video.bvid,
                "cid" to cid.toString(),
                "ts" to ts
            )
        ).optJSONObject("data") ?: return null
        if (data.optJSONObject("show_switch")?.optBoolean("total", true) == false) return null
        return data.optString("total")
            .takeIf { it.isNotBlank() && it != "null" && it != "0" }
    }

    override suspend fun videoBgm(video: VideoItem): String? {
        if (video.bvid.isEmpty()) return null
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        val params = buildMap {
            put("bvid", video.bvid)
            if (cid > 0L) put("cid", cid.toString())
        }
        val data = api.get(BiliEndpoints.ARCHIVE_TAGS, params).optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val tag = data.optJSONObject(i) ?: continue
            if (tag.optString("tag_type") == "bgm") {
                extractBgmTitle(tag.optString("tag_name"))?.let { return it }
            }
        }
        return null
    }

    override suspend fun videoTags(video: VideoItem): List<String> {
        if (video.bvid.isEmpty()) return emptyList()
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        val params = buildMap {
            put("bvid", video.bvid)
            if (cid > 0L) put("cid", cid.toString())
        }
        val data = api.get(BiliEndpoints.ARCHIVE_TAGS, params).optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val tag = data.optJSONObject(i) ?: return@mapNotNull null
            // bgm 标签已经在左下角 BGM 行展示，这里只保留话题 / 分区类标签
            if (tag.optString("tag_type") == "bgm") return@mapNotNull null
            tag.optString("tag_name").takeIf { it.isNotBlank() }
        }.distinct()
    }

    override suspend fun interactionState(video: VideoItem): InteractionState {
        if (!credentials.isLoggedIn || video.bvid.isEmpty()) return InteractionState()
        var liked = false
        var coined = false
        var multiply = 0
        var faved = false
        try {
            liked = api.get(BiliEndpoints.ARCHIVE_HAS_LIKE, mapOf("bvid" to video.bvid)).optInt("data", 0) == 1
        } catch (_: Exception) { }
        try {
            val data = api.get(BiliEndpoints.ARCHIVE_COINED, mapOf("bvid" to video.bvid)).optJSONObject("data")
            multiply = data?.optInt("multiply", 0) ?: 0
            coined = multiply > 0
        } catch (_: Exception) { }
        try {
            val mediaId = defaultFavFolder()
            val aid = if (mediaId > 0L) archiveAid(video) else 0L
            if (mediaId > 0L && aid > 0L) {
                val medias = api.get(
                    BiliEndpoints.FAV_RESOURCES,
                    mapOf("media_id" to mediaId.toString(), "pn" to "1", "ps" to "40", "platform" to "web")
                ).optJSONObject("data")?.optJSONArray("medias")
                if (medias != null) {
                    faved = (0 until medias.length()).any {
                        medias.optJSONObject(it)?.optLong("id") == aid
                    }
                }
            }
        } catch (_: Exception) { }
        return InteractionState(liked, coined, multiply, faved)
    }

    override suspend fun coin(video: VideoItem, multiply: Int, alsoLike: Boolean): Boolean {
        requireLogin()
        api.postForm(BiliEndpoints.COIN_ADD, buildMap {
            put("bvid", video.bvid)
            put("multiply", multiply.coerceIn(1, 2).toString())
            if (alsoLike) put("select_like", "1")
            put("csrf", credentials.csrf())
        })
        return true
    }

    private suspend fun defaultFavFolder(): Long {
        val mid = credentials.mid()
        if (mid <= 0L) return 0L
        val folders = api.get(BiliEndpoints.FAV_FOLDERS, mapOf("up_mid" to mid.toString()))
            .optJSONObject("data")?.optJSONArray("list") ?: return 0L
        return folders.optJSONObject(0)?.optLong("id") ?: 0L
    }

    private suspend fun archiveAid(video: VideoItem): Long =
        if (video.aid > 0L) video.aid else view(video.bvid)?.optLong("aid") ?: 0L

    override suspend fun favorite(video: VideoItem, add: Boolean): Boolean {
        requireLogin()
        val aid = archiveAid(video)
        val mediaId = defaultFavFolder()
        if (aid <= 0L || mediaId <= 0L) return false
        api.postForm(BiliEndpoints.FAV_DEAL, mapOf(
            "rid" to aid.toString(),
            "type" to "2",
            "add_media_ids" to if (add) mediaId.toString() else "",
            "del_media_ids" to if (add) "" else mediaId.toString(),
            "csrf" to credentials.csrf()
        ))
        return true
    }

    override suspend fun tripleAction(video: VideoItem): Boolean {
        requireLogin()
        // 依次调用三个公开写接口；已点赞 / 已投币时平台会返回业务错误，忽略后继续完成其余动作
        try { like(video, true) } catch (_: Exception) { }
        try { coin(video, 2, alsoLike = true) } catch (_: Exception) { }
        try { favorite(video, true) } catch (_: Exception) { }
        return true
    }

    override suspend fun addWatchLater(video: VideoItem): Boolean {
        requireLogin()
        api.postForm(BiliEndpoints.TOVIEW_ADD, mapOf("bvid" to video.bvid, "csrf" to credentials.csrf()))
        return true
    }

    override suspend fun share(video: VideoItem): Boolean {
        if (video.bvid.isEmpty()) return false
        return try {
            api.postForm(BiliEndpoints.SHARE_ADD, mapOf("bvid" to video.bvid, "csrf" to credentials.csrf()))
            true
        } catch (_: Exception) { false }
    }

    override suspend fun sendDanmaku(
        video: VideoItem,
        text: String,
        progressMs: Long,
        mode: Int,
        color: Int,
        fontSize: Int
    ): Boolean {
        requireLogin()
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        if (cid <= 0L || text.isBlank()) return false
        api.postForm(BiliEndpoints.DM_POST, mapOf(
            "type" to "1",
            "oid" to cid.toString(),
            "bvid" to video.bvid,
            "msg" to text.trim().take(100),
            "progress" to progressMs.coerceAtLeast(0L).toString(),
            "color" to color.toString(),
            "fontsize" to fontSize.toString(),
            "mode" to mode.toString(),
            "rnd" to (System.currentTimeMillis() / 1000L).toString(),
            "csrf" to credentials.csrf()
        ))
        return true
    }

    override suspend fun related(video: VideoItem): List<VideoItem> {
        if (video.bvid.isEmpty()) return emptyList()
        val json = api.get(BiliEndpoints.ARCHIVE_RELATED, mapOf("bvid" to video.bvid))
        val array = json.optJSONArray("data")
            ?: json.optJSONObject("data")?.optJSONArray("list")
            ?: return emptyList()
        return parseList(array)
    }

    override suspend fun pageList(video: VideoItem): List<PagePart> {
        if (video.bvid.isEmpty()) return emptyList()
        val array = api.get(BiliEndpoints.PAGELIST, mapOf("bvid" to video.bvid))
            .optJSONArray("data") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val p = array.optJSONObject(i) ?: return@mapNotNull null
            PagePart(p.optLong("cid"), p.optInt("page", i + 1), p.optString("part"), p.optInt("duration"))
        }
    }

    override suspend fun refreshFeed(): Boolean {
        // 推荐流下一次请求会自动递增 fresh_idx 取新一批；关注流重置游标从最新动态开始
        followingOffset = null
        followingHasMore = true
        return true
    }

    override suspend fun reportHistory(
        video: VideoItem,
        progressSec: Long,
        durationSec: Long,
        startTsSec: Long
    ): Boolean {
        if (!credentials.isLoggedIn) return false
        val cid = if (video.cid > 0L) video.cid else runCatching { view(video.bvid)?.optLong("cid") ?: 0L }
            .onFailure { AppLog.w(TAG, "history cid lookup failed bvid=${video.bvid}: ${it.message}") }
            .getOrDefault(0L)
        val aid = archiveAid(video)
        if (!appHistoryAttemptLogged) {
            appHistoryAttemptLogged = true
            AppLog.d(TAG, "history attempt aid=$aid cid=$cid progress=$progressSec duration=$durationSec")
        }
        if (cid <= 0L || aid <= 0L) return false
        val accessKey = appTokens.ensureAccessKey()
        if (!accessKey.isNullOrEmpty()) {
            val nowSec = System.currentTimeMillis() / 1000L
            val dur = durationSec.takeIf { it > 0L } ?: video.durationSec.toLong()
            // 官方原生判定：剩最后 5 秒即已看完，progress 上报 -1
            val finished = dur > 0L && progressSec + HISTORY_FINISH_MARGIN_SEC >= dur
            val progress = if (finished) -1L else progressSec.coerceAtLeast(0L)
            val params = buildMap {
                put("access_key", accessKey)
                put("build", APP_BUILD)
                put("mobi_app", "android_hd")
                put("platform", "android")
                put("channel", "master")
                put("c_locale", "zh_CN")
                put("s_locale", "zh_CN")
                put("aid", aid.toString())
                put("cid", cid.toString())
                put("source", "player-old")
                put("duration", dur.toString())
                put("progress", progress.toString())
                put("type", "3")
                put("device_ts", nowSec.toString())
                put("start_ts", (startTsSec.takeIf { it > 0L } ?: nowSec).toString())
                put("scene", "front")
            }
            try {
                api.postAppForm(BiliEndpoints.HISTORY_REPORT, params, base = BiliEndpoints.API)
                if (finished) {
                    AppLog.d(TAG, "app history finished aid=$aid cid=$cid")
                } else if (!appHistoryLogged) {
                    appHistoryLogged = true
                    AppLog.d(TAG, "app history ok aid=$aid progress=${progress}s duration=${dur}s")
                }
                return true
            } catch (e: Exception) {
                AppLog.w(TAG, "app history report failed aid=$aid progress=$progress: ${e.message}")
                // 回退 Web csrf 表单（仅 Web 登录态 / App 接口异常时）
            }
        }
        if (credentials.csrf().isEmpty()) return false
        return try {
            api.postForm(BiliEndpoints.HISTORY_REPORT, mapOf(
                "aid" to aid.toString(),
                "cid" to cid.toString(),
                "progress" to progressSec.toString(),
                "csrf" to credentials.csrf()
            ))
            true
        } catch (_: Exception) { false }
    }

    /**
     * 官方推荐「不感兴趣」负样本（v0.37.0 对齐 App）：
     * - 持有 App access_key 且条目带 track_id（来自 App 首页推荐流）时，调用 App 端 `x/feed/dislike`
     *   （与官方 App 卡片「不感兴趣」同一套反馈；参数对齐官方 HD 客户端：id=aid / goto=av /
     *   build=1 / mobi_app=android / reason_id），直接作用于 App 推荐画像；
     * - 否则回退 Web 端 `feedback/dislike`（登录态 Web 语境）。
     * 需要登录；失败静默返回 false，本地过滤仍然生效。
     */
    override suspend fun dislike(video: VideoItem, reasonId: Int): Boolean {
        if (!credentials.isLoggedIn) return false
        val aid = archiveAid(video)
        if (aid <= 0L) return false
        val accessKey = appTokens.ensureAccessKey()
        if (!accessKey.isNullOrEmpty() && video.trackId.isNotEmpty()) {
            val appReported = try {
                val mid = credentials.mid()
                val extra = buildMap {
                    put("x-bili-aurora-zone", "sh001")
                    if (mid > 0L) put("x-bili-mid", mid.toString())
                }
                api.getAppSigned(
                    BiliEndpoints.APP_FEED_DISLIKE,
                    mapOf(
                        "access_key" to accessKey,
                        "id" to aid.toString(),
                        "goto" to "av",
                        "build" to "1",
                        "mobi_app" to "android",
                        "reason_id" to reasonId.toString()
                    ),
                    extra
                )
                AppLog.d(TAG, "dislike app reported aid=$aid reason=$reasonId")
                true
            } catch (e: Exception) {
                AppLog.w(TAG, "dislike app report failed aid=$aid: ${e.message}")
                false
            }
            if (appReported) return true
        }
        return try {
            api.postForm(BiliEndpoints.FEEDBACK_DISLIKE, mapOf(
                "app_id" to "100",
                "platform" to "5",
                "from_spmid" to "",
                "spmid" to "333.1007.0.0",
                "goto" to "av",
                "id" to aid.toString(),
                "mid" to video.authorMid.toString(),
                "track_id" to video.trackId,
                "feedback_page" to "1",
                "reason_id" to reasonId.toString(),
                "csrf" to credentials.csrf()
            ))
            AppLog.d(TAG, "dislike reported aid=$aid reason=$reasonId")
            true
        } catch (e: Exception) {
            AppLog.w(TAG, "dislike report failed aid=$aid: ${e.message}")
            false
        }
    }

    /**
     * 观看行为心跳（Web 兜底）：官方 H5 播放器同款 `/x/report/web/heartbeat`。
     * 持有 App access_key 时由 [reportAppWatchHeartbeat] 走官方原生 `/x/report/heartbeat/mobile`，
     * 这里直接返回 true 不再发 Web 心跳（避免重复与语义混用）。
     */
    override suspend fun reportWatchHeartbeat(
        video: VideoItem,
        playType: Int,
        playedSec: Long,
        realtimeSec: Long,
        startTsSec: Long,
        videoDurationSec: Long,
        lastProgressSec: Long,
        maxProgressSec: Long,
        session: String,
        quality: Int,
        fromSpmid: String,
        spmid: String
    ): Boolean {
        if (!credentials.isLoggedIn) return false
        if (!appTokens.ensureAccessKey().isNullOrEmpty()) return true
        val aid = archiveAid(video)
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        if (aid <= 0L || cid <= 0L) return false
        return try {
            api.postForm(BiliEndpoints.WEB_HEARTBEAT, mapOf(
                "aid" to aid.toString(),
                "cid" to cid.toString(),
                "bvid" to video.bvid,
                "mid" to credentials.mid().toString(),
                "csrf" to credentials.csrf(),
                "played_time" to playedSec.toString(),
                "realtime" to realtimeSec.toString(),
                "real_played_time" to realtimeSec.toString(),
                "start_ts" to startTsSec.toString(),
                "type" to "3",
                "dt" to "7",
                "play_type" to playType.toString(),
                "refer" to "",
                "quality" to quality.toString(),
                "video_duration" to videoDurationSec.toString(),
                "last_play_progress_time" to lastProgressSec.toString(),
                "max_play_progress_time" to maxProgressSec.toString(),
                "session" to session,
                "statistics[appId]" to "100",
                "statistics[platform]" to "6",
                "mobi_app" to "web",
                "device" to "h5",
                "platform" to "web",
                "spmid" to spmid,
                "from_spmid" to fromSpmid
            ))
            if (playType != 0) {
                AppLog.d(TAG, "web heartbeat ok type=$playType played=${playedSec}s realtime=${realtimeSec}s max=${maxProgressSec}s")
            }
            true
        } catch (e: Exception) {
            AppLog.w(TAG, "watch heartbeat failed play_type=$playType aid=$aid: ${e.message}")
            false
        }
    }

    /**
     * 官方 App 原生起播 VV 点击上报（v0.38.0）：`POST /x/report/click/android2`。
     * 参数按官方 29 字段构造后整体 AES 加密为二进制（见 [AppVvReport]）；仅持有 App access_key 时上报。
     */
    override suspend fun reportAppVvClick(video: VideoItem, quality: Int, session: String): Boolean {
        if (!credentials.isLoggedIn) return false
        val accessKey = appTokens.ensureAccessKey() ?: return false
        val aid = archiveAid(video)
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        if (aid <= 0L || cid <= 0L) return false
        val nowSec = System.currentTimeMillis() / 1000L
        val ftime = credentials.firstPlayTimeSec(nowSec)
        val mid = credentials.mid()
        val params = buildMap {
            put("aid", aid.toString())
            put("cid", cid.toString())
            put("part", "1")
            put("mid", mid.toString())
            put("lv", "0")
            put("ftime", ftime.toString())
            put("stime", nowSec.toString())
            put("did", credentials.rpdid())
            put("type", "3")
            put("sub_type", "0")
            put("sid", "")
            put("epid", "0")
            put("platform", "android")
            put("auto_play", "1")
            put("access_key", accessKey)
            put("play_mode", "1")
            put("cur_language", "zh-Hans")
            put("perfer_type", "")
            put("is_auto_qn", "0")
            put("is_audio_play", "2")
            put("build", APP_BUILD)
            put("mobi_app", "android_hd")
            put("spmid", "main.videodetail.0.0")
            put("from_spmid", "tm.recommend.0.0")
            put("track_id", video.trackId)
            put("session", session)
            put("oaid", "")
            put("polaris_action_id", "")
            put("statistics", AppApiSigner.APP_STATISTICS)
        }
        return try {
            val json = api.postAppBinary(BiliEndpoints.APP_VV_REPORT, AppVvReport.encryptBody(params))
            val data = json.optJSONObject("data")
            val rpdid = data?.optString("rpdid").orEmpty().ifEmpty { json.optString("rpdid") }
            if (rpdid.isNotEmpty()) credentials.saveRpdid(rpdid)
            AppLog.d(TAG, "app vv ok aid=$aid cid=$cid rpdid=${rpdid.isNotEmpty()}")
            true
        } catch (e: Exception) {
            AppLog.w(TAG, "app vv failed aid=$aid cid=$cid: ${e.message}")
            false
        }
    }

    /**
     * 官方 App 原生播放心跳（v0.38.0）：`POST /x/report/heartbeat/mobile`。
     * START（isStart=true）：累计字段清零、start_ts=0；END：带会话累计（播放 / 暂停 / 倍速加权 / 最大进度）。
     * 使用与登录一致的 HD appkey 签名（appkey/ts/sign）+ access_key，字段对齐官方客户端 36 项。
     */
    override suspend fun reportAppWatchHeartbeat(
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
        quality: Int
    ): Boolean {
        if (!credentials.isLoggedIn) return false
        val accessKey = appTokens.ensureAccessKey() ?: return false
        val aid = archiveAid(video)
        val cid = if (video.cid > 0L) video.cid else view(video.bvid)?.optLong("cid") ?: 0L
        if (aid <= 0L || cid <= 0L) return false
        val params = buildMap {
            put("access_key", accessKey)
            put("build", APP_BUILD)
            put("mobi_app", "android_hd")
            put("platform", "android")
            put("channel", "master")
            put("c_locale", "zh_CN")
            put("s_locale", "zh_CN")
            put("start_ts", if (isStart) "0" else startTsSec.coerceAtLeast(0L).toString())
            put("session", session)
            put("mid", credentials.mid().toString())
            put("aid", aid.toString())
            put("cid", cid.toString())
            put("sid", "")
            put("epid", "0")
            put("type", "3")
            put("sub_type", "0")
            put("quality", quality.toString())
            put("total_time", if (isStart) "0" else totalTimeSec.coerceAtLeast(0L).toString())
            put("paused_time", if (isStart) "0" else pausedTimeSec.coerceAtLeast(0L).toString())
            put("played_time", if (isStart) "0" else playedTimeSec.coerceAtLeast(0L).toString())
            put("video_duration", videoDurationSec.coerceAtLeast(0L).toString())
            put("play_type", "1")
            put("network_type", "1")
            put("last_play_progress_time", if (isStart) "0" else lastProgressSec.coerceAtLeast(0L).toString())
            put("max_play_progress_time", if (isStart) "0" else maxProgressSec.coerceAtLeast(0L).toString())
            put("from", "6")
            put("from_spmid", "tm.recommend.0.0")
            put("spmid", "main.videodetail.0.0")
            put("epid_status", "")
            put("play_status", "")
            put("user_status", "0")
            put("actual_played_time", if (isStart) "0" else actualPlayedTimeSec.coerceAtLeast(0L).toString())
            put("auto_play", "1")
            put("list_play_time", "0")
            put("miniplayer_play_time", "0")
            put("play_mode", "1")
            put("cur_language", "zh-Hans")
            put("perfer_type", "")
            put("track_id", video.trackId)
            put("oaid", "")
            put("polaris_action_id", "")
            put("is_auto_qn", "0")
            put("is_audio_play", "2")
        }
        return try {
            api.postAppForm(BiliEndpoints.APP_HEARTBEAT_MOBILE, params, base = BiliEndpoints.API)
            AppLog.d(
                TAG,
                "app heartbeat ok ${if (isStart) "START" else "END"} aid=$aid " +
                    "played=${if (isStart) 0 else playedTimeSec}s " +
                    "actual=${if (isStart) 0 else actualPlayedTimeSec}s " +
                    "paused=${if (isStart) 0 else pausedTimeSec}s " +
                    "total=${if (isStart) 0 else totalTimeSec}s"
            )
            true
        } catch (e: Exception) {
            AppLog.w(TAG, "app heartbeat failed ${if (isStart) "START" else "END"} aid=$aid: ${e.message}")
            false
        }
    }

    // ---------- 临时刷流来源：搜索 / UP 主投稿 / 历史 / 稍后再看 / 收藏夹 ----------

    /** 官方历史 IFS 游标：max / view_at / business 三元组共同决定下一页，首页从 0 开始实时拉取。 */
    private var historyCursorMax: Long = 0L
    private var historyViewAt: Long = 0L
    private var historyBusiness: String = ""

    override suspend fun feedCustom(spec: CustomFeedSpec, page: Int, pageSize: Int): List<VideoItem> {
        buvid.ensure()
        return when (spec) {
            is CustomFeedSpec.Search -> search(spec.keyword, spec.tab, spec.order, spec.duration, spec.partition, page).videos
            is CustomFeedSpec.Author -> authorVideos(spec.mid, page, pageSize)
            CustomFeedSpec.History -> history(page, pageSize)
            CustomFeedSpec.WatchLater -> watchLater(page, pageSize)
            CustomFeedSpec.Favorites -> favorites(page, pageSize)
            is CustomFeedSpec.Related -> related(VideoItem(id = spec.bvid, bvid = spec.bvid))
            is CustomFeedSpec.Season -> seasonVideos(
                spec.seasonId, spec.mid, spec.authorName, spec.authorAvatar, page, pageSize
            )
        }
    }

    /**
     * 合集全部单集（公开空间接口）：与官方 Web 合集页一致的顺序，供简介页合集区域点进后连续刷合集。
     * 合集接口条目不含 owner 字段，用进入合集时当前视频的作者信息补齐，避免左下角显示成「@UP 主」。
     * 恢复操作：接口失败直接返回空列表，不影响当前视频播放；下次重新进入合集会重新请求。
     */
    private suspend fun seasonVideos(
        seasonId: Long,
        mid: Long,
        fallbackAuthor: String,
        fallbackAvatar: String,
        page: Int,
        pageSize: Int
    ): List<VideoItem> {
        if (seasonId <= 0L) return emptyList()
        val json = api.get(
            BiliEndpoints.SEASON_ARCHIVES,
            mapOf(
                "mid" to mid.toString(),
                "season_id" to seasonId.toString(),
                "sort_reverse" to "false",
                "page_num" to page.toString(),
                "page_size" to pageSize.toString()
            )
        )
        val data = json.optJSONObject("data") ?: return emptyList()
        return parseList(data.optJSONArray("archives")).map { item ->
            if (item.authorMid == 0L) {
                item.copy(
                    author = fallbackAuthor.ifBlank { item.author },
                    authorMid = mid,
                    authorAvatar = fallbackAvatar.ifBlank { item.authorAvatar }
                )
            } else {
                item
            }
        }
    }

    private suspend fun authorVideos(mid: Long, page: Int, pageSize: Int): List<VideoItem> {
        val params = mapOf(
            "mid" to mid.toString(),
            "pn" to page.toString(),
            "ps" to pageSize.toString(),
            "order" to "pubdate"
        )
        val array = api.getSigned(BiliEndpoints.SPACE_ARC, signer.signQuery(params))
            .optJSONObject("data")?.optJSONObject("list")?.optJSONArray("vlist") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            array.optJSONObject(i)?.toSpaceVideoItem()
        }.distinctBy { it.id }
    }

    private fun JSONObject.toSpaceVideoItem(): VideoItem? {
        val bvid = optString("bvid")
        if (bvid.isEmpty()) return null
        val stat = optJSONObject("stat")
        return VideoItem(
            id = bvid,
            bvid = bvid,
            aid = optLong("aid"),
            title = cleanHtml(optString("title")),
            author = optString("author").ifEmpty { "UP 主" },
            authorMid = optLong("mid"),
            coverUrl = optString("pic").https(),
            likeCount = 0,
            // 投稿列表接口（vlist）返回顶层 comment 字段，无 nested stat 对象
            commentCount = optInt("comment").takeIf { it > 0 } ?: stat?.optInt("reply") ?: 0,
            durationSec = parseDurationText(optString("length"))
        )
    }

    private suspend fun history(page: Int, pageSize: Int): List<VideoItem> {
        if (page <= 1) {
            // 每次重新进入历史页都从「当前时间」实时拉取，与官方账号历史保持一致
            historyCursorMax = 0L
            historyViewAt = 0L
            historyBusiness = ""
        }
        val params = mutableMapOf(
            "ps" to pageSize.coerceAtMost(30).toString(),
            "type" to "archive"
        )
        if (historyCursorMax > 0L) {
            params["max"] = historyCursorMax.toString()
            params["view_at"] = historyViewAt.toString()
            if (historyBusiness.isNotEmpty()) params["business"] = historyBusiness
        }
        val data = api.get(BiliEndpoints.HISTORY_CURSOR, params).optJSONObject("data") ?: return emptyList()
        val cursor = data.optJSONObject("cursor")
        historyCursorMax = cursor?.optLong("max") ?: 0L
        historyViewAt = cursor?.optLong("view_at") ?: 0L
        historyBusiness = cursor?.optString("business").orEmpty()
        val array = data.optJSONArray("list") ?: return emptyList()
        return (0 until array.length())
            .mapNotNull { i -> array.optJSONObject(i)?.toHistoryItem() }
            .distinctBy { it.id }
    }

    /** 历史游标条目：字段在顶层（title/cover/author_name）与嵌套 history（bvid/oid/cid）中，与稍后再看不同。 */
    private fun JSONObject.toHistoryItem(): VideoItem? {
        val h = optJSONObject("history") ?: return null
        val bvid = h.optString("bvid")
        if (bvid.isEmpty()) return null
        val stat = optJSONObject("stat")
        return VideoItem(
            id = bvid,
            bvid = bvid,
            aid = h.optLong("oid"),
            cid = h.optLong("cid"),
            title = cleanHtml(optString("title")),
            author = optString("author_name").ifEmpty { "UP 主" },
            authorAvatar = optString("author_face").https(),
            authorMid = optLong("author_mid"),
            coverUrl = optString("cover").https(),
            likeCount = stat?.optInt("like") ?: 0,
            commentCount = stat?.optInt("reply") ?: 0,
            durationSec = optInt("duration"),
            trackId = optString("track_id")
        )
    }

    private suspend fun watchLater(page: Int, pageSize: Int): List<VideoItem> {
        // 每次打开都实时请求官方稍后再看列表，不做本地缓存
        val array = api.get(BiliEndpoints.WATCH_LATER).optJSONObject("data")?.optJSONArray("list")
            ?: return emptyList()
        val all = (0 until array.length())
            .mapNotNull { i -> array.optJSONObject(i)?.toArchiveItem() }
            .distinctBy { it.id }
        val from = (page - 1) * pageSize
        return if (from >= all.size) emptyList() else all.drop(from).take(pageSize)
    }

    private suspend fun favorites(page: Int, pageSize: Int): List<VideoItem> {
        val mid = credentials.mid()
        if (mid <= 0L) throw BiliApiException(-101, "收藏夹需要登录后才能使用")
        val folders = api.get(BiliEndpoints.FAV_FOLDERS, mapOf("up_mid" to mid.toString()))
            .optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        val mediaId = folders.optJSONObject(0)?.optLong("id") ?: 0L
        if (mediaId <= 0L) return emptyList()
        return favFolderVideos(mediaId, page, pageSize)
    }

    /** 当前账号的全部收藏夹分组（默认收藏夹 + 自建收藏夹），按官方返回顺序。 */
    override suspend fun favFolders(): List<io.github.roc9579.biliflow.data.model.FavFolder> {
        val mid = credentials.mid()
        if (mid <= 0L) throw BiliApiException(-101, "收藏夹需要登录后才能使用")
        val list = api.get(BiliEndpoints.FAV_FOLDERS, mapOf("up_mid" to mid.toString()))
            .optJSONObject("data")?.optJSONArray("list") ?: return emptyList()
        val parsed = (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optLong("id")
            if (id <= 0L) return@mapNotNull null
            io.github.roc9579.biliflow.data.model.FavFolder(
                id = id,
                title = cleanHtml(o.optString("title")).ifEmpty { "收藏夹" },
                mediaCount = o.optInt("media_count")
            )
        }
        io.github.roc9579.biliflow.util.AppLog.d(
            "BiliFlowPlayback",
            "favFolders count=${parsed.size}"
        )
        return parsed
    }

    /** 指定收藏夹分组内的视频列表（官方 resource/list 接口，按返回顺序）。 */
    override suspend fun favFolderVideos(folderId: Long, page: Int, pageSize: Int): List<VideoItem> {
        if (folderId <= 0L) return emptyList()
        val array = api.get(
            BiliEndpoints.FAV_RESOURCES,
            mapOf(
                "media_id" to folderId.toString(),
                "pn" to page.toString(),
                "ps" to pageSize.toString(),
                "platform" to "web"
            )
        ).optJSONObject("data")?.optJSONArray("medias") ?: return emptyList()
        return (0 until array.length())
            .mapNotNull { i -> array.optJSONObject(i)?.toArchiveItem() }
            .distinctBy { it.id }
    }

    /** 历史 / 稍后再看 / 收藏夹共用的稿件条目字段。 */
    private fun JSONObject.toArchiveItem(): VideoItem? {
        val bvid = optString("bvid")
        if (bvid.isEmpty()) return null
        // 收藏夹 / 历史 / 稍后再看的 UP 主字段可能是 owner 或 upper
        val owner = optJSONObject("owner") ?: optJSONObject("upper")
        val stat = optJSONObject("stat")
        val cntInfo = optJSONObject("cnt_info")
        return VideoItem(
            id = bvid,
            bvid = bvid,
            // 收藏夹接口 medias 项使用顶层 id 表示 aid
            aid = optLong("aid").takeIf { it > 0L } ?: optLong("id"),
            cid = optLong("cid"),
            title = cleanHtml(optString("title")),
            author = owner?.optString("name").orEmpty().ifEmpty { "UP 主" },
            authorAvatar = owner?.optString("face").orEmpty().https(),
            authorMid = owner?.optLong("mid") ?: 0L,
            coverUrl = optString("pic").ifEmpty { optString("cover") }.https(),
            likeCount = stat?.optInt("like") ?: 0,
            commentCount = stat?.optInt("reply") ?: cntInfo?.optInt("reply") ?: 0,
            durationSec = optInt("duration")
        )
    }

    /** 同一 qn 下可能有多条编码 / 码率不同的流：优先 AVC，其次低带宽，保证兼容与稳定。 */
    private fun JSONArray.objectForQuality(qn: Int): JSONObject? {
        val candidates = (0 until length())
            .mapNotNull { optJSONObject(it) }
            .filter { it.optInt("id", 0) == qn }
        return candidates.minWithOrNull(
            compareBy<JSONObject> { if (it.optInt("codecid", 7) == 7) 0 else 1 }
                .thenBy { it.optLong("bandwidth", Long.MAX_VALUE) }
        )
    }

    /**
     * 一条流（dash.video / dash.audio / durl 条目）的全部候选 CDN 地址：
     * baseUrl + backupUrl（durl 为 url + backup_url），去重后按可靠性稳定排序——
     * mcdn 节点（*mcdn.bilivideo.cn，P2P 类边缘，真机实测会 ECONNREFUSED / 403）排在最后。
     */
    private fun JSONObject.streamUrls(): List<String> {
        val urls = LinkedHashSet<String>()
        optString("baseUrl").takeIf { it.isNotEmpty() }?.let { urls += it.https() }
        optJSONArray("backupUrl")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotEmpty() }?.let { urls += it.https() }
            }
        }
        if (urls.isEmpty()) {
            optString("url").takeIf { it.isNotEmpty() }?.let { urls += it.https() }
            optJSONArray("backup_url")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optString(i).takeIf { it.isNotEmpty() }?.let { urls += it.https() }
                }
            }
        }
        return orderCdnCandidates(urls)
    }

    private fun JSONArray.lowestBandwidthUrls(): List<String> {
        var best: JSONObject? = null
        var bestBandwidth = Long.MAX_VALUE
        for (i in 0 until length()) {
            val item = optJSONObject(i) ?: continue
            val bandwidth = item.optLong("bandwidth", Long.MAX_VALUE)
            if (bandwidth < bestBandwidth) {
                bestBandwidth = bandwidth
                best = item
            }
        }
        return best?.streamUrls().orEmpty()
    }

    private fun String.https(): String = when {
        startsWith("//") -> "https:$this"
        startsWith("http://") -> replaceFirst("http://", "https://")
        else -> this
    }

    /** 只在进程内首次成功 / 首次尝试时打一条历史日志，避免每 10s 刷屏。 */
    private var appHistoryLogged = false
    private var appHistoryAttemptLogged = false

    private companion object {
        const val TAG = "BiliFlowFeed"
        /** 官方 HD 客户端版本号（build 2001100，与 AppApiSigner 的 HD profile 保持一致）。 */
        const val APP_BUILD = AppApiSigner.APP_BUILD
        /** 一页最多请求次数：仅当一批过滤广告后不足下限时补拉。 */
        const val APP_FEED_MAX_REQUESTS = 3
        /** 单批推荐至少要有这么多条可播视频，否则继续用同一锚点补拉（正常情况下 1 批即返回）。 */
        const val MIN_PAGE_ITEMS = 6
        /** 官方原生历史：剩最后 5 秒即视为已看完，progress 上报 -1。 */
        const val HISTORY_FINISH_MARGIN_SEC = 5L
    }
}

/**
 * 候选 CDN 排序（v0.35.0）：把真机实测会 ECONNREFUSED / 403 的边缘节点排到后面——
 * - mcdn 节点（`*mcdn.bilivideo.cn`，P2P 类边缘）
 * - mountaintoys 边缘节点（`*.edge.mountaintoys.cn`，v0.35.0 OP8 实测首选返回 403）
 * 其余保持官方原始顺序（sortedBy 稳定排序，组内顺序不变）。
 */
internal fun orderCdnCandidates(urls: Collection<String>): List<String> =
    urls.filter { it.isNotBlank() }.distinct().sortedBy { url ->
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase().orEmpty()
        if (host.contains("mcdn") || host.contains("mountaintoys")) 1 else 0
    }

/**
 * 从官方 BGM 标签名中提取曲名：官方常见格式为「发现《曲名》」，
 * 没有书名号时退回去掉前缀「发现」后的原始文案；空文本返回 null。
 */
internal fun extractBgmTitle(raw: String?): String? {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return null
    val inBrackets = Regex("《(.+?)》").find(text)?.groupValues?.getOrNull(1)?.trim()
    return inBrackets?.takeIf { it.isNotEmpty() }
        ?: text.removePrefix("发现").trim().takeIf { it.isNotEmpty() }
}

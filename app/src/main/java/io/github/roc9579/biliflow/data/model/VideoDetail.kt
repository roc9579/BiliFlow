package io.github.roc9579.biliflow.data.model

/**
 * M5 互动与详情：Web 端 `/x/web-interface/view` 与互动状态接口的结构化结果。
 * 只描述界面要展示的字段，不缓存任何账号凭据或接口原始响应。
 */
data class VideoStat(
    val view: Int = 0,
    val danmaku: Int = 0,
    val reply: Int = 0,
    val favorite: Int = 0,
    val coin: Int = 0,
    val share: Int = 0,
    val like: Int = 0
)

/** 分 P / 合集条目，cid 可直接用于 playurl 与弹幕 oid。 */
data class PagePart(
    val cid: Long,
    val page: Int,
    val part: String,
    val durationSec: Int = 0
)

/** 合集（ugc_season）里的单集；bvid / cid 可直接用于播放或定位分 P。 */
data class SeasonEpisode(
    val bvid: String,
    val cid: Long = 0L,
    val title: String = "",
    val coverUrl: String = "",
    val durationSec: Int = 0
)

data class VideoDetail(
    val bvid: String,
    val aid: Long = 0L,
    val cid: Long = 0L,
    val title: String = "",
    val desc: String = "",
    val pubdate: Long = 0L,
    val durationSec: Int = 0,
    val tname: String = "",
    val tid: Int = 0,
    val stat: VideoStat = VideoStat(),
    val pages: List<PagePart> = emptyList(),
    val ownerMid: Long = 0L,
    val ownerName: String = "",
    val ownerFace: String = "",
    /** 版权标记（官方 view 接口 copyright）：1 自制（未经作者授权禁止转载），2 转载。 */
    val copyright: Int = 0,
    /** 合集 id / 标题 / 全部单集（来自 view 接口 ugc_season，非合集视频为空）。 */
    val seasonId: Long = 0L,
    val seasonTitle: String = "",
    val seasonEpisodes: List<SeasonEpisode> = emptyList()
)

/** 当前账号对该视频的互动状态；未登录时全部为 false，UI 只在登录态下读取。 */
data class InteractionState(
    val liked: Boolean = false,
    val coined: Boolean = false,
    val coinMultiply: Int = 0,
    val faved: Boolean = false
)

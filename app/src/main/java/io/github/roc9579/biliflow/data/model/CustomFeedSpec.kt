package io.github.roc9579.biliflow.data.model

/**
 * 刷流的临时来源：搜索结果 / UP 主投稿 / 账号个人内容。
 *
 * 与正式三源（推荐 / 关注 / 热门）一样，只按平台返回顺序消费，不排序、不加权、不自建推荐。
 */
sealed class CustomFeedSpec(open val label: String) {
    data class Search(
        val keyword: String,
        val order: String = "totalrank",
        val duration: Int = 0,
        val partition: String = "",
        val tab: String = "video"
    ) : CustomFeedSpec("搜索：$keyword")

    data class Author(val mid: Long, val name: String) : CustomFeedSpec(name)

    /** 某条视频的官方相关推荐，按返回顺序直接进刷流。 */
    data class Related(val bvid: String, val title: String = "相关推荐") : CustomFeedSpec("相关推荐：$title")

    /** 某条视频所属合集（ugc_season）的全部单集，按官方顺序直接进刷流；作者信息用于补齐合集接口缺失的 owner 字段。 */
    data class Season(
        val seasonId: Long,
        val mid: Long,
        val title: String = "合集",
        val authorName: String = "",
        val authorAvatar: String = ""
    ) : CustomFeedSpec("合集：$title")

    data object History : CustomFeedSpec("历史记录")
    data object WatchLater : CustomFeedSpec("稍后再看")
    data object Favorites : CustomFeedSpec("收藏夹")
}

/** 收藏夹分组（v0.34.0）：官方 created/list-all 返回的全部收藏夹，按分组展示。 */
data class FavFolder(
    val id: Long,
    val title: String,
    val mediaCount: Int = 0
)

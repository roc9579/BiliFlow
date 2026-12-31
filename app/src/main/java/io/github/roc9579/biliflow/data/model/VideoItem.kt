package io.github.roc9579.biliflow.data.model

/**
 * 刷流中的一条视频。
 *
 * M1 只含播放与基础展示字段；M2 扩展为可承接真实数据源（bvid/aid/cid/封面/作者头像/时长）。
 * localResId 仅用于 M1 离线示例与接口失败时的兜底，真实数据使用 coverUrl + resolvePlayback。
 */
data class VideoItem(
    val id: String,
    val title: String = "",
    val author: String = "",
    val likeCount: Int = 0,
    val commentCount: Int = 0,
    val videoUrl: String = "",
    val localResId: Int? = null,
    val coverUrl: String = "",
    val authorAvatar: String = "",
    val authorMid: Long = 0L,
    val durationSec: Int = 0,
    val aid: Long = 0L,
    val cid: Long = 0L,
    val bvid: String = ""
)

/** 一条评论；replies 为楼中楼预览，rootId 表示回复所属主评论，replyCount 为回复总数。 */
data class CommentItem(
    val id: String,
    val author: String,
    val content: String,
    val timeText: String = "",
    val likeCount: Int = 0,
    val authorAvatar: String = "",
    val mid: Long = 0L,
    val liked: Boolean = false,
    val replies: List<CommentItem> = emptyList(),
    val rootId: String = "",
    val replyCount: Int = 0
)

/** playurl 返回的清晰度档位；available 表示本次响应实际下发了该档位的视频流。 */
data class QualityOption(
    val qn: Int,
    val label: String,
    val shortLabel: String = label,
    val available: Boolean = true
)

/** playurl 解析结果：视频流必选，DASH 时音频流分离需由播放器合并。 */
data class PlayStreams(
    val videoUrl: String,
    val audioUrl: String? = null,
    val currentQn: Int = 0,
    val qualities: List<QualityOption> = emptyList(),
    /**
     * 本次下发视频流的显示宽高（playurl dash.video 条目自带，0 表示未知）。
     * 用于在 setMediaSource 之前就能确定该条视频的宽高比，切页瞬间页面布局一步到位，
     * 不必等播放器 onVideoSizeChanged 回调，也不会回退到 16:9 造成整页重排。
     */
    val videoWidth: Int = 0,
    val videoHeight: Int = 0
) {
    /** 宽高比（宽 / 高）；宽高未知时为 0f。 */
    val aspectRatio: Float
        get() = if (videoWidth > 0 && videoHeight > 0) {
            (videoWidth.toFloat() / videoHeight.toFloat()).coerceIn(0.3f, 4f)
        } else {
            0f
        }
}

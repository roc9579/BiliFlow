package io.github.roc9579.biliflow.data.remote

/**
 * B 站公开接口集中管理。
 *
 * Web 端公开路径 + 官方 App 端公开 HTTP 接口（首页推荐 / 观看反馈，v0.36.0 起）。
 * 不含 grpc 私有协议、设备指纹伪造、风控绕过、付费内容或会员清晰度相关能力；接口变动时只需维护这一处。
 */
object BiliEndpoints {
    const val API = "https://api.bilibili.com"
    const val APP = "https://app.bilibili.com"
    const val PASSPORT = "https://passport.bilibili.com"

    const val NAV = "/x/web-interface/nav"
    /** App 首页推荐流（HD 客户端 profile，App 签名）：`access_key` 由 HD 扫码登录下发，带它才返回个性化内容。 */
    const val APP_FEED_INDEX = "/x/v2/feed/index"
    /** App 首页推荐「不感兴趣」：与官方 App 卡片 three_point 同源，需 access_key。 */
    const val APP_FEED_DISLIKE = "/x/feed/dislike"
    /** App 扫码登录（HD profile）：申请 auth_code（`mobi_app=android_hd`，返回二维码 URL）。 */
    const val APP_QR_AUTH_CODE = "/x/passport-tv-login/qrcode/auth_code"
    /** App 扫码登录轮询：确认成功后同时返回 access_token（App 凭据）与 cookie_info（Web Cookie）。 */
    const val APP_QR_POLL = "/x/passport-tv-login/qrcode/poll"
    /** App 端 access_token 自动续期：用 access_key + refresh_token 换新 token 与 Cookie（v0.38.0）。 */
    const val APP_TOKEN_REFRESH = "/x/passport-login/oauth2/refresh_token"
    /** 续期备用路径（与主路径同族，社区实测同样可用）。 */
    const val APP_TOKEN_REFRESH_ALT = "/api/v2/oauth2/refresh_token"
    /** 官方 App 原生播放行为：起播 VV 点击（AES 加密封装，v0.38.0）。 */
    const val APP_VV_REPORT = "/x/report/click/android2"
    /** 官方 App 原生播放心跳：START（全零）/ END（累计播放、暂停与倍速加权时长）。 */
    const val APP_HEARTBEAT_MOBILE = "/x/report/heartbeat/mobile"
    const val FINGER_SPI = "/x/frontend/finger/spi"
    const val RCMD = "/x/web-interface/wbi/index/top/feed/rcmd"
    const val POPULAR = "/x/web-interface/popular"
    const val VIEW = "/x/web-interface/view"
    /** 视频标签接口：tag_type=bgm 的条目带背景音乐名称（免登录只读）。 */
    const val ARCHIVE_TAGS = "/x/web-interface/view/detail/tag"
    /** Web 播放器公开在线人数接口：data.total 即「xx 人正在看」文案。 */
    const val ONLINE_TOTAL = "/x/player/online/total"
    const val PLAYURL = "/x/player/wbi/playurl"
    const val REPLY = "/x/v2/reply"
    const val REPLY_ADD = "/x/v2/reply/add"
    const val ARCHIVE_LIKE = "/x/web-interface/archive/like"
    /** Web 播放器正常访问的公开弹幕列表（deflate 压缩 XML），只读、免登录。 */
    const val DM_LIST = "/x/v1/dm/list.so"
    const val DYNAMIC_FEED_ALL = "/x/polymer/web-dynamic/v1/feed/all"

    // 搜索：热搜 / 联想 / 分类结果（均为 Web 端浏览器正常访问的公开路径）
    const val SEARCH_SUGGEST_HOST = "https://s.search.bilibili.com"
    const val SEARCH_HOT = "/x/web-interface/search/square"
    const val SEARCH_SUGGEST = "/main/suggest"
    const val SEARCH_TYPE = "/x/web-interface/search/type"
    // UP 主资料与投稿列表
    const val CARD = "/x/web-interface/card"
    const val SPACE_ARC = "/x/space/wbi/arc/search"
    const val RELATION_MODIFY = "/x/relation/modify"
    // 评论扩展：楼中楼 / 点赞点踩 / 删除
    const val REPLY_REPLY = "/x/v2/reply/reply"
    const val REPLY_ACTION = "/x/v2/reply/action"
    const val REPLY_DEL = "/x/v2/reply/del"
    // 账号个人内容：历史 / 稍后再看 / 收藏夹
    const val HISTORY_CURSOR = "/x/web-interface/history/cursor"
    const val WATCH_LATER = "/x/v2/history/toview"
    const val FAV_FOLDERS = "/x/v3/fav/folder/created/list-all"
    const val FAV_RESOURCES = "/x/v3/fav/resource/list"
    // M5 互动：点赞状态 / 投币 / 收藏 / 分享 / 稍后再看 / 发弹幕（Web 端公开写接口）
    const val ARCHIVE_HAS_LIKE = "/x/web-interface/archive/has/like"
    const val ARCHIVE_COINED = "/x/web-interface/archive/coined"
    const val COIN_ADD = "/x/web-interface/coin/add"
    const val FAV_DEAL = "/x/v3/fav/resource/deal"
    const val SHARE_ADD = "/x/web-interface/share/add"
    const val TOVIEW_ADD = "/x/v2/history/toview/add"
    const val DM_POST = "/x/v2/dm/post"
    const val ARCHIVE_RELATED = "/x/web-interface/archive/related"
    /** UP 主合集（ugc_season）单集列表：公开空间接口，免登录只读。 */
    const val SEASON_ARCHIVES = "/x/polymer/web-space/seasons_archives_list"
    const val PAGELIST = "/x/player/pagelist"
    const val HISTORY_REPORT = "/x/v2/history/report"
    /** 推荐「不感兴趣」反馈：官方 Web 首页同款负样本接口（需登录 + csrf）。 */
    const val FEEDBACK_DISLIKE = "/x/web-interface/feedback/dislike"
    /** 观看行为心跳：官方 H5/Web 播放器同款（首帧 + 每 15s + 暂停/续播/退出，需登录 + csrf）。 */
    const val WEB_HEARTBEAT = "/x/report/web/heartbeat"

    /** 桌面浏览器 UA；与 Web 端正常访问保持一致，不伪装官方 App。 */
    const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    const val REFERER = "https://www.bilibili.com/"
    const val ORIGIN = "https://www.bilibili.com"
}

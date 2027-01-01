package io.github.roc9579.biliflow.data.remote

import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 官方 App 端 HTTP 接口签名（appkey / ts / sign）。
 *
 * App 首页推荐（/x/v2/feed/index）等接口使用这套签名：除 sign 外的参数按 key 升序拼接
 * （值经 URL 编码），末尾拼 appsec 做 MD5 即 sign。appkey / appsec 为公开的 Android 客户端常量。
 * 只做正常客户端请求，不伪造设备指纹（buvid 使用本机真实设备号）。
 */
object AppApiSigner {
    /** 官方 Android 客户端公开 appkey（社区文档记录）。 */
    const val APP_KEY = "1d8b6e7d45233436"
    const val APP_SEC = "560c52ccd288fed045859ed18bffd973"

    /** App 端 UA：与官方 Android 客户端请求头一致，不伪装浏览器。 */
    const val APP_UA = "Mozilla/5.0 BiliDroid/7.0.0 (bbcallen@gmail.com)"

    /** 生成带 appkey / ts / sign 的 encodedQuery（参数按 key 升序，值 URL 编码）。 */
    fun signedQuery(
        params: Map<String, String>,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        val withKey = HashMap(params).apply {
            put("appkey", APP_KEY)
            put("ts", nowSec.toString())
        }
        val query = withKey.toSortedMap().entries.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
        return "$query&sign=${signOf(query)}"
    }

    /** 对已按 key 升序拼接（不含 sign）的查询串计算 sign。 */
    internal fun signOf(sortedQueryWithoutSign: String): String =
        md5(sortedQueryWithoutSign + APP_SEC)

    /** 与官方客户端一致的标准表单编码（空格编码为 +）。 */
    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun md5(value: String): String = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}

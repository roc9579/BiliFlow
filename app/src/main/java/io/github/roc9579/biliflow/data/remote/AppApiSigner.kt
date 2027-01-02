package io.github.roc9579.biliflow.data.remote

import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 官方 App 端 HTTP 接口签名（appkey / ts / sign）。
 *
 * 对齐官方 HD 客户端（android_hd，appkey `dfca71928277209b`，公开常量，亦用于 HD 扫码登录签发凭据）：
 * 除 sign 外的参数按 key 升序拼接（值经 URL 编码），末尾拼 appsec 做 MD5 即 sign。
 * App 推荐流（/x/v2/feed/index）必须使用与登录一致的 HD 客户端身份，且只有携带 HD 扫码登录
 * 下发的 access_key 才会返回账号个性化内容。
 * 只做正常客户端请求，不伪造设备指纹（buvid 使用本机真实设备号）。
 */
object AppApiSigner {
    /** 官方 HD 客户端公开 appkey（社区文档记录）。 */
    const val APP_KEY = "dfca71928277209b"
    const val APP_SEC = "b5475a8825547a4fc26c7d518eaaa02e"

    /** HD 客户端版本（build）与统计参数：推荐接口参数对齐 HD 客户端。 */
    const val APP_BUILD = "2001100"
    const val APP_STATISTICS = """{"appId":5,"platform":3,"version":"2.0.1","abtest":""}"""

    /** HD 客户端 UA：与官方 android_hd 客户端请求头一致，不伪装浏览器。 */
    const val APP_UA =
        "Mozilla/5.0 BiliDroid/2.0.1 (bbcallen@gmail.com) os/android model/android_hd " +
            "mobi_app/android_hd build/2001100 channel/master innerVer/2001100 osVer/15 network/2"

    /** 官方 HD 客户端请求头 app-key。 */
    const val APP_KEY_HEADER = "android_hd"

    /** 生成带 appkey / ts / sign 的 encodedQuery（参数按 key 升序，值 URL 编码）。 */
    fun signedQuery(
        params: Map<String, String>,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): String {
        val sorted = withAppKeyAndTs(params, nowSec)
        val query = sorted.entries.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
        return "$query&sign=${signOf(query)}"
    }

    /** 生成含 appkey / ts / sign 的参数表（供 HD 扫码登录等以 form 表单提交的接口使用）。 */
    fun signedParams(
        params: Map<String, String>,
        nowSec: Long = System.currentTimeMillis() / 1000L
    ): Map<String, String> {
        val sorted = withAppKeyAndTs(params, nowSec)
        val query = sorted.entries.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
        val out = LinkedHashMap<String, String>()
        sorted.forEach { (k, v) -> out[k] = v }
        out["sign"] = signOf(query)
        return out
    }

    private fun withAppKeyAndTs(
        params: Map<String, String>,
        nowSec: Long
    ): java.util.SortedMap<String, String> {
        val withKey = HashMap(params).apply {
            put("appkey", APP_KEY)
            put("ts", nowSec.toString())
        }
        return withKey.toSortedMap()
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

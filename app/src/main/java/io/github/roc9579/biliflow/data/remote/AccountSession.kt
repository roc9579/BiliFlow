package io.github.roc9579.biliflow.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 当前登录账号的展示信息（不含任何凭据字段）。 */
data class AccountProfile(
    val name: String,
    val faceUrl: String,
    val mid: Long
)

/** 从用户主动粘贴的 Cookie 中解析出的必要字段。 */
data class CookieFields(
    val sessdata: String,
    val biliJct: String,
    val dedeUserId: String
)

/**
 * 账号会话：只读校验登录态、Cookie 导入与退出登录。
 *
 * 凭据只在用户主动授权 / 主动粘贴后写入本地加密存储；导入前先用临时 Cookie 请求一次
 * `/x/web-interface/nav` 验证有效性，避免把无效或误粘贴的内容落盘。不代登录、不代理身份验证。
 */
class AccountSession(
    private val api: BiliApiClient,
    private val credentials: CredentialStore
) {
    suspend fun profile(): AccountProfile? = withContext(Dispatchers.IO) {
        val data = api.getUnchecked(BiliEndpoints.NAV).optJSONObject("data")
            ?: return@withContext null
        if (!data.optBoolean("isLogin")) return@withContext null
        AccountProfile(
            name = data.optString("uname").ifEmpty { "已登录用户" },
            faceUrl = data.optString("face").https(),
            mid = data.optLong("mid")
        )
    }

    /** 校验并保存用户粘贴的 Cookie；失败时不改动已有登录态。 */
    suspend fun importCookie(raw: String): Result<AccountProfile> = withContext(Dispatchers.IO) {
        val fields = parseCookie(raw)
            ?: return@withContext Result.failure(
                IllegalArgumentException("未识别到 SESSDATA / bili_jct，请粘贴完整 Cookie")
            )
        val probeCookie = buildList {
            credentials.deviceCookieHeader().takeIf { it.isNotEmpty() }?.let { add(it) }
            add("$K_SESS=${fields.sessdata}")
            add("$K_JCT=${fields.biliJct}")
            if (fields.dedeUserId.isNotEmpty()) add("$K_UID=${fields.dedeUserId}")
        }.joinToString("; ")
        val data = try {
            api.getUncheckedWithCookie(BiliEndpoints.NAV, probeCookie).optJSONObject("data")
        } catch (e: Exception) {
            return@withContext Result.failure(
                IllegalArgumentException("校验失败：${e.message ?: "网络不可用"}")
            )
        }
        if (data == null || !data.optBoolean("isLogin")) {
            return@withContext Result.failure(IllegalArgumentException("Cookie 无效或已过期，请重新获取"))
        }
        credentials.saveLogin(fields.sessdata, fields.biliJct, fields.dedeUserId)
        Result.success(
            AccountProfile(
                name = data.optString("uname").ifEmpty { "已登录用户" },
                faceUrl = data.optString("face").https(),
                mid = data.optLong("mid")
            )
        )
    }

    fun logout() = credentials.clearLogin()

    /** 是否具备 App 推荐个性化授权（HD 扫码登录下发的 access_key 仍有效）。 */
    fun hasAppRecommendAuth(): Boolean = credentials.hasValidAccessKey()

    private fun String.https(): String =
        if (startsWith("http://")) replaceFirst("http://", "https://") else this

    companion object {
        private const val K_SESS = "SESSDATA"
        private const val K_JCT = "bili_jct"
        private const val K_UID = "DedeUserID"
        private val KEYS = setOf(K_SESS, K_JCT, K_UID)

        /**
         * 兼容浏览器复制的整串 Cookie（`Cookie:` 前缀、分号 / 换行 / & 分隔、键名引号）。
         * 值保持原样不做 URL 解码，SESSDATA 本身常带 `%2C` 等编码字符。
         */
        fun parseCookie(input: String): CookieFields? {
            val values = HashMap<String, String>()
            input.trim()
                .removePrefix("Cookie:")
                .trim()
                .split(Regex("[;\\r\\n&]+"))
                .forEach { part ->
                    val eq = part.indexOf('=')
                    if (eq <= 0) return@forEach
                    val key = part.substring(0, eq).trim().trim('"', '\'')
                    val value = part.substring(eq + 1).trim().trim('"', '\'')
                    if (key in KEYS && value.isNotEmpty() && key !in values) values[key] = value
                }
            val sessdata = values[K_SESS] ?: return null
            val jct = values[K_JCT] ?: return null
            return CookieFields(sessdata, jct, values[K_UID].orEmpty())
        }
    }
}

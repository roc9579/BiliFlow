package io.github.roc9579.biliflow.data.remote

import io.github.roc9579.biliflow.util.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 官方 App 扫码登录（HD 客户端 profile：`mobi_app=android_hd`，HD appkey 签名）。
 *
 * 为什么不再用 Web 扫码：官方 App 首页推荐接口 `/x/v2/feed/index` 只有携带 `access_key`
 * 才返回账号个性化内容；Web 扫码只能拿到 Web Cookie，无法换取 access_key
 * （实测用 Web 会话确认 TV 登录在 confirm 阶段返回 -101，社区项目 BiliSail 2026-10 同样结论）。
 * HD 扫码由用户本人用 B 站手机 App 扫码确认，一次同时下发：
 * - `cookie_info.cookies` → SESSDATA / bili_jct / DedeUserID（Web 接口登录态）；
 * - `token_info` → access_token（App 推荐 / App 负反馈凭据）、refresh_token、expires_in。
 *
 * 只访问 passport.bilibili.com 的官方扫码路径；凭据只从官方响应解析后写入本机加密存储，
 * 不代登录、不代理身份验证、不做任何风控规避。
 */
class QrLoginClient(
    private val api: BiliApiClient,
    private val credentials: CredentialStore,
    private val buvid: BuvidProvider
) {
    suspend fun generate(): QrTicket = withContext(Dispatchers.IO) {
        buvid.ensure()
        val json = api.postAppForm(
            BiliEndpoints.APP_QR_AUTH_CODE,
            mapOf("local_id" to "0", "platform" to "android", "mobi_app" to "android_hd")
        )
        val data = json.optJSONObject("data")
        QrTicket(data?.optString("url").orEmpty(), data?.optString("auth_code").orEmpty())
    }

    suspend fun poll(ticket: QrTicket): QrStatus = withContext(Dispatchers.IO) {
        val json = api.postAppForm(
            BiliEndpoints.APP_QR_POLL,
            mapOf("auth_code" to ticket.key, "local_id" to "0"),
            unchecked = true
        )
        val code = json.optInt("code", -1)
        when (code) {
            0 -> {
                val data = json.optJSONObject("data") ?: return@withContext QrStatus.WAITING
                // 等待态部分版本放在 data.status_code：86038 过期 / 86090 已扫码待确认 / 其余等待
                val statusCode = data.optInt("status_code", 0)
                if (statusCode != 0) {
                    return@withContext when (statusCode) {
                        86038 -> QrStatus.EXPIRED
                        86090 -> QrStatus.SCANNED
                        else -> QrStatus.WAITING
                    }
                }
                val token = data.optJSONObject("token_info") ?: data
                val accessToken = token.optString("access_token")
                val cookieInfo = data.optJSONObject("cookie_info")
                if (accessToken.isEmpty() || cookieInfo == null) {
                    // 风控验证（status=2：需手机号验证）或字段不完整：不写入任何凭据
                    AppLog.w(
                        TAG,
                        "hd login blocked: status=${data.optInt("status")} " +
                            "msg=${data.optString("message")} token=${accessToken.isNotEmpty()} cookie=${cookieInfo != null}"
                    )
                    return@withContext QrStatus.BLOCKED
                }
                if (!storeCredentials(token, accessToken, cookieInfo)) QrStatus.BLOCKED else QrStatus.SUCCESS
            }
            86038 -> QrStatus.EXPIRED
            86090 -> QrStatus.SCANNED
            86039, 86101 -> QrStatus.WAITING
            else -> {
                AppLog.w(TAG, "hd login poll code=$code msg=${json.optString("message")}")
                QrStatus.WAITING
            }
        }
    }

    /** 解析 HD 登录成功响应：保存 Web Cookie 与 App access_token（失败时不落盘任何新凭据）。 */
    private fun storeCredentials(
        token: org.json.JSONObject,
        accessToken: String,
        cookieInfo: org.json.JSONObject
    ): Boolean {
        val cookies = cookieInfo.optJSONArray("cookies")
        var sessdata = ""
        var biliJct = ""
        var dedeUserId = ""
        for (i in 0 until (cookies?.length() ?: 0)) {
            val name = cookies?.optJSONObject(i)?.optString("name").orEmpty()
            val value = cookies?.optJSONObject(i)?.optString("value").orEmpty()
            when (name) {
                "SESSDATA" -> sessdata = value
                "bili_jct" -> biliJct = value
                "DedeUserID" -> dedeUserId = value
            }
        }
        val mid = token.optLong("mid").takeIf { it > 0L }
            ?: dedeUserId.toLongOrNull() ?: 0L
        if (sessdata.isEmpty() || biliJct.isEmpty()) {
            AppLog.w(
                TAG,
                "hd login missing web cookies: sess=${sessdata.isNotEmpty()} biliJct=${biliJct.isNotEmpty()} mid=$mid"
            )
            return false
        }
        if (dedeUserId.isEmpty()) dedeUserId = mid.takeIf { it > 0L }?.toString().orEmpty()
        // 先保存 Web 登录态（同时清掉旧账号的 App 令牌），再保存本次下发的 App 令牌
        credentials.saveLogin(sessdata, biliJct, dedeUserId)
        val expiresIn = token.optLong("expires_in").takeIf { it > 0L } ?: DEFAULT_APP_TOKEN_TTL_SEC
        val expiresAt = System.currentTimeMillis() / 1000L + expiresIn
        credentials.saveAppToken(accessToken, token.optString("refresh_token"), expiresAt)
        AppLog.d(
            TAG,
            "hd login ok mid=$mid accessKey=${accessToken.isNotEmpty()} " +
                "refresh=${token.optString("refresh_token").isNotEmpty()} ttl=${expiresIn}s"
        )
        return true
    }

    private companion object {
        const val TAG = "BiliFlowFeed"

        /** 响应未带 expires_in 时的保守 App 令牌有效期（1 天，提前 1 小时视为到期）。 */
        const val DEFAULT_APP_TOKEN_TTL_SEC = 86_400L
    }
}

data class QrTicket(val url: String, val key: String)

enum class QrStatus { WAITING, SCANNED, EXPIRED, BLOCKED, SUCCESS }

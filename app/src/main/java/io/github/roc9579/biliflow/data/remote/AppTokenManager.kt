package io.github.roc9579.biliflow.data.remote

import io.github.roc9579.biliflow.util.AppLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * App 端 access_key 生命周期管理（v0.38.0）：有效性判断 + 用 refresh_token 自动续期。
 *
 * 官方 App 推荐流 / 行为上报都依赖扫码登录下发的 access_key（有效期约 180 天）。
 * 续期走官方 passport 接口 `POST /x/passport-login/oauth2/refresh_token`（HD appkey 签名），
 * 成功时一次返回新的 token_info（access_token / refresh_token / expires_in）与 cookie_info
 * （新的 SESSDATA / bili_jct / DedeUserID）：两套凭据一并覆盖保存，旧 refresh_token 作废。
 *
 * 并发安全：同一时刻只允许一个续期请求；续期失败不破坏当前仍有效的 token。
 */
class AppTokenManager(
    private val api: BiliApiClient,
    private val credentials: CredentialStore
) {
    private val mutex = Mutex()

    /** 最近一次「临近过期自动续期」成功的时间：1 小时内不重复自动续期，避免刷新风暴。 */
    @Volatile
    private var lastAutoRefreshMs: Long = 0L

    /** 最近一次续期尝试（含失败）时间：失败后 60s 内不重复请求 passport。 */
    @Volatile
    private var lastRefreshAttemptMs: Long = 0L

    /** 本地仍有可用的 access_key（未过期，且距过期超过 [REFRESH_AHEAD_SEC] 或暂不强制续期）。 */
    fun usableAccessKey(nowSec: Long = System.currentTimeMillis() / 1000L): String? {
        val key = credentials.accessKey()
        if (key.isEmpty() || !credentials.hasValidAccessKey(nowSec)) return null
        return key
    }

    /**
     * 取可用 access_key：未登录返回 null；本地仍有效且不临近过期时直接返回；
     * 距过期不足 [REFRESH_AHEAD_SEC]（或 [forceRefresh]）时先自动续期，续期失败时
     * 若旧 token 尚未真正过期仍可继续使用。
     */
    suspend fun ensureAccessKey(forceRefresh: Boolean = false): String? {
        if (!credentials.isLoggedIn) return null
        val nowSec = System.currentTimeMillis() / 1000L
        val existing = credentials.accessKey()
        val expiresAt = credentials.accessKeyExpiresAt()
        val stillValid = existing.isNotEmpty() && credentials.hasValidAccessKey(nowSec)
        val nowMs = System.currentTimeMillis()
        val autoRefreshAllowed = nowMs - lastAutoRefreshMs >= AUTO_REFRESH_MIN_INTERVAL_MS
        val attemptAllowed = nowMs - lastRefreshAttemptMs >= REFRESH_FAILURE_COOLDOWN_MS
        val nearExpiry = stillValid && expiresAt - nowSec < REFRESH_AHEAD_SEC &&
            autoRefreshAllowed && attemptAllowed
        if (stillValid && !forceRefresh && !nearExpiry) return existing
        return mutex.withLock {
            val now = System.currentTimeMillis() / 1000L
            val keyNow = credentials.accessKey()
            val validNow = keyNow.isNotEmpty() && credentials.hasValidAccessKey(now)
            val nowMsLocked = System.currentTimeMillis()
            val autoAllowedNow = nowMsLocked - lastAutoRefreshMs >= AUTO_REFRESH_MIN_INTERVAL_MS
            val attemptAllowedNow = nowMsLocked - lastRefreshAttemptMs >= REFRESH_FAILURE_COOLDOWN_MS
            val nearNow = validNow && credentials.accessKeyExpiresAt() - now < REFRESH_AHEAD_SEC &&
                autoAllowedNow && attemptAllowedNow
            if (validNow && !forceRefresh && !nearNow) return@withLock keyNow
            if (!forceRefresh && !attemptAllowedNow) {
                return@withLock keyNow.takeIf { credentials.hasValidAccessKey() }
            }
            if (refreshLocked()) {
                lastAutoRefreshMs = System.currentTimeMillis()
                credentials.accessKey().takeIf { credentials.hasValidAccessKey() }
            } else {
                // 续期失败：旧 token 若仍有效继续用；已过期返回 null（调用方按游客处理）
                keyNow.takeIf { credentials.hasValidAccessKey() }
            }
        }
    }

    /** 强制续期一次（例如 App 接口提示令牌失效时）；成功后返回 true。 */
    suspend fun forceRefresh(): Boolean = mutex.withLock { refreshLocked() }

    private suspend fun refreshLocked(): Boolean {
        lastRefreshAttemptMs = System.currentTimeMillis()
        val accessKey = credentials.accessKey()
        val refreshToken = credentials.refreshToken()
        if (accessKey.isEmpty() || refreshToken.isEmpty()) return false
        val params = mapOf(
            "access_key" to accessKey,
            "access_token" to accessKey,
            "refresh_token" to refreshToken,
            "mobi_app" to "android_hd",
            "platform" to "android",
            "build" to AppApiSigner.APP_BUILD
        )
        // 两个官方路径都试一次：主路径失败时换同族备用路径（同一 appkey 签名）
        for (path in listOf(BiliEndpoints.APP_TOKEN_REFRESH, BiliEndpoints.APP_TOKEN_REFRESH_ALT)) {
            val json = try {
                api.postAppForm(path, params, base = BiliEndpoints.PASSPORT)
            } catch (e: Exception) {
                AppLog.w(TAG, "app token refresh failed path=$path: ${e.message}")
                continue
            }
            if (applyRefreshResponse(json)) return true
        }
        return false
    }

    private fun applyRefreshResponse(json: org.json.JSONObject): Boolean {
        val data = json.optJSONObject("data") ?: return false
        val token = data.optJSONObject("token_info") ?: data
        val newAccess = token.optString("access_token")
        val newRefresh = token.optString("refresh_token")
        val expiresIn = token.optLong("expires_in").takeIf { it > 0L } ?: DEFAULT_TTL_SEC
        if (newAccess.isEmpty()) {
            AppLog.w(TAG, "app token refresh response missing access_token")
            return false
        }
        val nowSec = System.currentTimeMillis() / 1000L
        // 先更新 Cookie（不清 App 令牌），再覆盖新的 App 令牌对：任一步失败都保留旧值
        val cookies = data.optJSONObject("cookie_info")?.optJSONArray("cookies")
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
        if (sessdata.isNotEmpty() && biliJct.isNotEmpty()) {
            credentials.saveLogin(sessdata, biliJct, dedeUserId, clearAppToken = false)
        }
        credentials.saveAppToken(
            newAccess,
            newRefresh.ifEmpty { credentials.refreshToken() },
            nowSec + expiresIn
        )
        AppLog.d(
            TAG,
            "app token refreshed ttl=${expiresIn}s newRefresh=${newRefresh.isNotEmpty()} " +
                "cookieRefreshed=${sessdata.isNotEmpty()}"
        )
        return true
    }

    private companion object {
        const val TAG = "BiliFlowFeed"
        /** 提前 7 天自动续期，避免临界失效导致推荐 / 行为上报退化。 */
        const val REFRESH_AHEAD_SEC = 7L * 24L * 3600L
        /** 自动续期成功后 1 小时内不重复触发。 */
        const val AUTO_REFRESH_MIN_INTERVAL_MS = 3600_000L
        /** 续期失败后 60s 内不重复请求 passport（避免每 10s 上报一次就重试一次）。 */
        const val REFRESH_FAILURE_COOLDOWN_MS = 60_000L
        const val DEFAULT_TTL_SEC = 86_400L
    }
}

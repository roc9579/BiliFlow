package io.github.roc9579.biliflow.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 凭据本地加密存储：AES-256/GCM 密钥放在 Android Keystore，密文与随机 IV 存 SharedPreferences。
 *
 * 只保存用户主动授权后下发的 Cookie 字段与设备指纹；不收集密码、不上传、不打印明文，
 * 支持一键退出清除。参考 BiliPai 的「登录信息仅保存在本地」实践。
 */
class CredentialStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("biliflow_credentials", Context.MODE_PRIVATE)

    private val keyStore: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /**
     * 明文凭据内存缓存（v0.30.0 帧预算关键修复）：
     * Android Keystore 的 AES-GCM 解密是一次 binder + TEE 调用，实测单次可达数十至 300ms。
     * 此前 [isLoggedIn] / [mid] / [cookieHeader] 每次调用都现场解密——组合期（FeedScreen 顶部
     * `activeRepository.isLoggedIn`）与播放器主线程 `httpFactory()` → `cookieHeader()`（一次 5 个 key）
     * 都会同步撞上 Keystore，直接造成过半页 / 切源时 100–300ms 的主线程长任务（Slow UI thread / 掉帧）。
     * 现在：后台线程预热一次把密文解密进内存，之后全部读 [cache]；写入 / 退出同步更新缓存。
     */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile
    private var loaded = false
    private val loadLock = Any()

    init {
        // 后台线程预热：避免首次组合 / 首次请求在主线程触发 Keystore 解密
        Thread({ runCatching { ensureLoaded() } }, "BiliFlowCredPreload").apply { isDaemon = true }.start()
    }

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(loadLock) {
            if (loaded) return
            for (key in KNOWN_KEYS) {
                decrypt(prefs.getString(key, null))?.takeIf { it.isNotEmpty() }?.let { cache[key] = it }
            }
            loaded = true
        }
    }

    private fun secretKey(): SecretKey {
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String?): String? {
        if (stored.isNullOrEmpty()) return null
        val parts = stored.split(":", limit = 2)
        if (parts.size != 2) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey(),
                GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    private fun put(key: String, value: String) {
        prefs.edit().putString(key, encrypt(value)).apply()
        // 同步更新内存缓存，后续读不再走 Keystore 解密
        if (value.isEmpty()) cache.remove(key) else cache[key] = value
    }

    private fun get(key: String): String? {
        ensureLoaded()
        return cache[key]
    }

    fun saveBuvid(buvid3: String, buvid4: String) {
        if (buvid3.isNotEmpty()) put("buvid3", buvid3)
        if (buvid4.isNotEmpty()) put("buvid4", buvid4)
    }

    fun saveLogin(sessdata: String, biliJct: String, dedeUserId: String, clearAppToken: Boolean = true) {
        if (sessdata.isNotEmpty()) put("SESSDATA", sessdata)
        if (biliJct.isNotEmpty()) put("bili_jct", biliJct)
        if (dedeUserId.isNotEmpty()) put("DedeUserID", dedeUserId)
        // 账号可能切换：清掉旧的 App 访问令牌（refresh_token 续期时保留新令牌，由调用方随后覆盖）
        if (clearAppToken) clearAppToken()
    }

    /**
     * 保存 App 端访问令牌（用本机 Web 登录态通过官方 TV 登录流程换取）：
     * 官方 App 推荐接口 /x/v2/feed/index 只有带 access_key 才返回个性化内容。
     */
    fun saveAppToken(accessKey: String, refreshToken: String, expiresAtSec: Long) {
        if (accessKey.isNotEmpty()) put("access_key", accessKey)
        if (refreshToken.isNotEmpty()) put("access_refresh", refreshToken)
        if (expiresAtSec > 0L) put("access_expires", expiresAtSec.toString())
    }

    fun accessKey(): String = get("access_key").orEmpty()

    /** 自动续期用的 refresh_token（扫码登录下发，随每次续期覆盖为最新值）。 */
    fun refreshToken(): String = get("access_refresh").orEmpty()

    fun accessKeyExpiresAt(): Long = get("access_expires")?.toLongOrNull() ?: 0L

    /** App 行为上报（VV）：设备首次播放时间（秒级，持久化，服务端用于 VV 去重）。 */
    fun firstPlayTimeSec(nowSec: Long): Long {
        val existing = get("app_first_play")?.toLongOrNull() ?: 0L
        if (existing > 0L) return existing
        put("app_first_play", nowSec.toString())
        return nowSec
    }

    /** App VV 上报返回的设备播放 id（rpdid），后续 VV 作为 did 带上。 */
    fun rpdid(): String = get("app_rpdid").orEmpty()
    fun saveRpdid(value: String) { if (value.isNotEmpty()) put("app_rpdid", value) }

    /** 本地 access_key 是否仍有效（提前 1 小时视为过期，避免临界失效）。 */
    fun hasValidAccessKey(nowSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        accessKey().isNotEmpty() && accessKeyExpiresAt() > nowSec + ACCESS_KEY_EXPIRY_SKEW_SEC

    fun clearAppToken() {
        prefs.edit()
            .remove("access_key")
            .remove("access_refresh")
            .remove("access_expires")
            .apply()
        cache.remove("access_key")
        cache.remove("access_refresh")
        cache.remove("access_expires")
    }

    fun hasBuvid(): Boolean = !get("buvid3").isNullOrEmpty()
    /** 设备指纹 buvid3：App 端推荐接口参数与匿名请求标识。 */
    fun buvid3(): String = get("buvid3").orEmpty()
    val isLoggedIn: Boolean get() = !get("SESSDATA").isNullOrEmpty()
    fun csrf(): String = get("bili_jct").orEmpty()
    fun mid(): Long = get("DedeUserID")?.toLongOrNull() ?: 0L

    /** 按浏览器正常请求方式组装 Cookie；未登录时也带 buvid 设备指纹。 */
    fun cookieHeader(): String = buildList {
        listOf("buvid3", "buvid4", "DedeUserID", "SESSDATA", "bili_jct").forEach { key ->
            get(key)?.takeIf { it.isNotEmpty() }?.let { add("$key=$it") }
        }
    }.joinToString("; ")

    /** 只含设备指纹的 Cookie，用于拼接待校验的导入凭据，不混入旧登录态。 */
    fun deviceCookieHeader(): String = buildList {
        listOf("buvid3", "buvid4").forEach { key ->
            get(key)?.takeIf { it.isNotEmpty() }?.let { add("$key=$it") }
        }
    }.joinToString("; ")

    /** 退出登录：只清除账号凭据，保留浏览器正常访问也会用的 buvid 设备指纹。 */
    fun clearLogin() {
        prefs.edit()
            .remove("SESSDATA")
            .remove("bili_jct")
            .remove("DedeUserID")
            .apply()
        cache.remove("SESSDATA")
        cache.remove("bili_jct")
        cache.remove("DedeUserID")
        clearAppToken()
    }

    fun clear() {
        prefs.edit().clear().apply()
        cache.clear()
    }

    private companion object {
        const val ALIAS = "biliflow_credential_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        val KNOWN_KEYS = listOf(
            "buvid3", "buvid4", "DedeUserID", "SESSDATA", "bili_jct",
            "access_key", "access_refresh", "access_expires",
            "app_first_play", "app_rpdid"
        )
        const val ACCESS_KEY_EXPIRY_SKEW_SEC = 3600L
    }
}

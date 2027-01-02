package io.github.roc9579.biliflow.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 接口业务错误码，携带可直接展示的可读信息。 */
class BiliApiException(val code: Int, message: String) : Exception(message)

/**
 * 统一网络入口：集中处理 UA / Referer / Origin / Cookie，并把错误码翻译成可读提示。
 *
 * 分层方式参考 BiliPai 的 network-core：请求头策略、签名器、凭据存储各自独立，
 * 调用方只描述「请求哪个公开接口」，不感知底层鉴权细节。
 */
class BiliApiClient(private val credentials: CredentialStore) {

    /** 共享 OkHttp 客户端：API 请求与播放器 CDN 数据源共用连接池（预连接可被播放器直接复用）。 */
    val http: OkHttpClient get() = client

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            val builder = request.newBuilder()
            // 显式传入 UA（如 App 端接口）时保留，其余统一使用桌面浏览器 UA
            if (request.header("User-Agent") == null) builder.header("User-Agent", BiliEndpoints.UA)
            // App 端请求（带 app-key 头）：与官方 App 一致，不附加 Web 的 Referer / Origin / Cookie，
            // 由 App 接口自身参数（access_key、buvid 头）鉴权
            val isAppRequest = request.header("app-key") != null
            if (!isAppRequest) {
                // 默认 Referer/Origin 只施加于 B 站自有域名，避免污染其它来源的请求
                if (usesBiliHeaders(request.url.host)) {
                    builder.header("Referer", BiliEndpoints.REFERER)
                        .header("Origin", BiliEndpoints.ORIGIN)
                }
                // 显式传入的 Cookie（如导入前校验）优先，未指定时才注入本地凭据
                if (request.header("Cookie") == null) {
                    val cookie = credentials.cookieHeader()
                    if (cookie.isNotEmpty()) builder.header("Cookie", cookie)
                }
            }
            chain.proceed(builder.build())
        }
        .build()

    /**
     * CDN 预连接（M-2）：对播放地址提前完成 DNS + TCP + TLS 建连并放回连接池，
     * 播放器首次请求数据时直接复用，省去 ~100–300ms 建连开销。
     * 用 Range bytes=0-0 只取 1 字节；服务器不支持 Range（回 200 全量）时立即取消，不下载正文。
     * 必须在 IO 线程调用；任何失败静默忽略——预连接只是优化，绝不影响播放正确性。
     */
    fun preconnect(url: String) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-0")
                .build()
            val call = client.newCall(request)
            // 预连接只是优化：单次最多等 2.5s（连接超时 4s 更久会拖住调用方协程）
            call.timeout().timeout(2_500, TimeUnit.MILLISECONDS)
            val response = call.execute()
            response.use { resp ->
                if (resp.code == 206) {
                    // 服务器支持 Range：正文只有 1 字节，读完即回连接池
                    resp.body?.bytes()
                } else {
                    // 不支持 Range：正文是全量视频，直接取消（连接不进池，但不浪费带宽）
                    call.cancel()
                }
            }
        }
    }

    /** 普通 GET：参数交给 OkHttp 编码，并检查业务 code。 */
    suspend fun get(
        path: String,
        params: Map<String, String> = emptyMap(),
        base: String = BiliEndpoints.API
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = (base + path).toHttpUrl().newBuilder().apply {
            params.forEach { (k, v) -> addQueryParameter(k, v) }
        }.build()
        requestJson(Request.Builder().url(url).get().build()).also { checkCode(it) }
    }

    /** 不检查业务 code 的 GET（nav 未登录时返回 -101 但 wbi_img 仍可用）。 */
    suspend fun getUnchecked(path: String, base: String = BiliEndpoints.API): JSONObject =
        withContext(Dispatchers.IO) {
            requestJson(Request.Builder().url(base + path).get().build())
        }

    /** 用指定 Cookie 做一次只读校验（Cookie 导入前验证有效性，不落盘）。 */
    suspend fun getUncheckedWithCookie(path: String, cookie: String): JSONObject =
        withContext(Dispatchers.IO) {
            requestJson(
                Request.Builder().url(BiliEndpoints.API + path).header("Cookie", cookie).get().build()
            )
        }

    /** WBI 签名 GET：encodedQuery 与签名字节严格一致，不再二次编码。 */
    suspend fun getSigned(path: String, encodedQuery: String): JSONObject = withContext(Dispatchers.IO) {
        val url = (BiliEndpoints.API + path).toHttpUrl().newBuilder()
            .encodedQuery(encodedQuery)
            .build()
        requestJson(Request.Builder().url(url).get().build()).also { checkCode(it) }
    }

    /** HD 客户端公共请求头：与官方 android_hd 客户端一致（app-key / env / buvid / HD UA）。 */
    private fun Request.Builder.hdHeaders(extra: Map<String, String> = emptyMap()): Request.Builder {
        header("User-Agent", AppApiSigner.APP_UA)
            .header("app-key", AppApiSigner.APP_KEY_HEADER)
            .header("env", "prod")
            .header("Accept", "application/json")
            .header("referer", "https://www.bilibili.com")
        credentials.buvid3().takeIf { it.isNotEmpty() }?.let { header("buvid", it) }
        extra.forEach { (k, v) -> if (v.isNotEmpty()) header(k, v) }
        return this
    }

    /**
     * App 端签名 GET（HD profile，appkey / ts / sign）：用于官方 HD App 首页推荐 / 负反馈等接口。
     * [extraHeaders]：推荐接口的会话级头（x-bili-mid / session_id / x-bili-trace-id 等）。
     */
    suspend fun getAppSigned(
        path: String,
        params: Map<String, String>,
        extraHeaders: Map<String, String> = emptyMap()
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = (BiliEndpoints.APP + path).toHttpUrl().newBuilder()
            .encodedQuery(AppApiSigner.signedQuery(params))
            .build()
        requestJson(
            Request.Builder()
                .url(url)
                .hdHeaders(extraHeaders)
                .get()
                .build()
        ).also { checkCode(it) }
    }

    /**
     * HD 客户端扫码登录（passport-tv-login）：参数签名后以 form 表单 POST。
     * [unchecked] 为 true 时不把非 0 code 当异常（轮询等待码需由调用方自行处理）。
     */
    suspend fun postAppForm(
        path: String,
        params: Map<String, String>,
        base: String = BiliEndpoints.PASSPORT,
        unchecked: Boolean = false
    ): JSONObject = withContext(Dispatchers.IO) {
        val signed = AppApiSigner.signedParams(params)
        val form = FormBody.Builder().apply {
            signed.forEach { (k, v) -> add(k, v) }
        }.build()
        val request = Request.Builder()
            .url(base + path)
            .hdHeaders()
            .post(form)
            .build()
        val json = requestJson(request)
        if (!unchecked) checkCode(json)
        json
    }

    /**
     * App 端二进制 POST（起播 VV 上报 /x/report/click/android2）：body 为客户端加密后的裸密文，
     * 带 HD 客户端公共头与 App 签名 query 不参与（协议本身把参数与签名加密在 body 中）。
     */
    suspend fun postAppBinary(path: String, body: ByteArray): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(BiliEndpoints.API + path)
            .hdHeaders()
            .post(body.toRequestBody("application/octet-stream".toMediaType()))
            .build()
        requestJson(request).also { checkCode(it) }
    }

    /** 写操作表单提交（点赞 / 发评论）。 */
    suspend fun postForm(path: String, form: Map<String, String>): JSONObject = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        requestJson(Request.Builder().url(BiliEndpoints.API + path).post(body).build())
            .also { checkCode(it) }
    }

    /** 二进制 GET（弹幕 XML）；服务端以 Content-Encoding: deflate 返回，由调用方解压。 */
    suspend fun getBytes(path: String, params: Map<String, String> = emptyMap()): ByteArray =
        withContext(Dispatchers.IO) {
            val url = (BiliEndpoints.API + path).toHttpUrl().newBuilder().apply {
                params.forEach { (k, v) -> addQueryParameter(k, v) }
            }.build()
            client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
                if (!response.isSuccessful) throw BiliApiException(response.code, "HTTP ${response.code}")
                response.body?.bytes() ?: ByteArray(0)
            }
        }

    private fun requestJson(request: Request): JSONObject {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw BiliApiException(response.code, "HTTP ${response.code}")
            val text = response.body?.string().orEmpty()
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                throw BiliApiException(response.code, "响应不是合法 JSON（可能被风控拦截）")
            }
        }
    }

    private fun checkCode(json: JSONObject) {
        val code = json.optInt("code", 0)
        if (code != 0) throw BiliApiException(code, readableError(code, json.optString("message")))
    }

    companion object {
        fun readableError(code: Int, raw: String): String = when (code) {
            -101 -> "需要登录后才能使用该功能"
            -111 -> "CSRF 校验失败，请重新登录"
            -352 -> "请求被风控拦截（-352），请稍后重试"
            -412 -> "请求被拦截（-412），请稍后重试"
            -403 -> "账号权限不足"
            -509 -> "操作过于频繁，请稍后再试"
            86038 -> "二维码已过期，请重新获取"
            else -> raw.ifEmpty { "接口返回错误码 $code" }
        }

        fun usesBiliHeaders(host: String): Boolean {
            val h = host.lowercase()
            return listOf(
                "bilibili.com", "biliapi.net", "biliapi.com",
                "hdslb.com", "bilivideo.com", "bilivideo.cn"
            ).any { h == it || h.endsWith(".$it") }
        }
    }
}

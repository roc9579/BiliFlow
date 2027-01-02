package io.github.roc9579.biliflow.data.remote

import org.junit.Assert.assertEquals
import org.junit.Test

/** App 端签名：与官方客户端一致的排序 + 编码 + MD5 规则（对照 Python 参考实现固定值）。 */
class AppApiSignerTest {

    @Test
    fun signedQueryMatchesReferenceImplementation() {
        val params = mapOf(
            "build" to "8490300",
            "mobi_app" to "android",
            "platform" to "android",
            "buvid" to "XZ123",
            "idx" to "0",
            "pull" to "true"
        )
        val query = AppApiSigner.signedQuery(params, nowSec = 1_700_000_000L)
        assertEquals(
            "appkey=dfca71928277209b&build=8490300&buvid=XZ123&idx=0&mobi_app=android" +
                "&platform=android&pull=true&ts=1700000000&sign=7908be2853d7677678a2659b6afa585b",
            query
        )
    }

    @Test
    fun signCoversAllParamsExceptSign() {
        val query = AppApiSigner.signedQuery(mapOf("idx" to "123"), nowSec = 1_700_000_000L)
        val withoutSign = query.substringBefore("&sign=")
        assertEquals(withoutSign, query.substringBefore("&sign="))
        assertEquals(AppApiSigner.signOf(withoutSign), query.substringAfter("&sign="))
    }

    /** HD 扫码登录的 form 参数（appkey / ts / sign 一并生成）：与 Python 参考实现固定值对照。 */
    @Test
    fun signedParamsMatchReferenceImplementation() {
        val params = AppApiSigner.signedParams(
            mapOf("local_id" to "0", "platform" to "android", "mobi_app" to "android_hd"),
            nowSec = 1_700_000_000L
        )
        assertEquals("dfca71928277209b", params["appkey"])
        assertEquals("1700000000", params["ts"])
        assertEquals("android_hd", params["mobi_app"])
        assertEquals("dd272e45c74b628f1fb818a56127c4f1", params["sign"])
    }

    @Test
    fun hdProfileConstants() {
        assertEquals("2001100", AppApiSigner.APP_BUILD)
        assertEquals("android_hd", AppApiSigner.APP_KEY_HEADER)
    }
}

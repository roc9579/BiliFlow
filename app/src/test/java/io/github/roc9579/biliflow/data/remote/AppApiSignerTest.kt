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
            "appkey=1d8b6e7d45233436&build=8490300&buvid=XZ123&idx=0&mobi_app=android" +
                "&platform=android&pull=true&ts=1700000000&sign=9c8960c166c4399c34252fe25f7d26dd",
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
}

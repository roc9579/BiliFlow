package io.github.roc9579.biliflow.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** 起播 VV（/x/report/click/android2）载荷构造与 AES 加密固定向量。 */
class AppVvReportTest {

    @Test
    fun encodeQuerySortsKeysAndPercentEncodesLikeUriEncode() {
        val query = AppVvReport.encodeQuery(
            mapOf(
                "statistics" to """{"appId":5,"platform":3}""",
                "aid" to "100",
                "cid" to "200"
            )
        )
        assertEquals(
            "aid=100&cid=200&statistics=%7B%22appId%22%3A5%2C%22platform%22%3A3%7D",
            query
        )
    }

    @Test
    fun percentEncodeMatchesAndroidUriEncode() {
        assertEquals("hello%20world", AppVvReport.percentEncode("hello world"))
        assertEquals("a-b_c.d!e~f*g'h(i)j", AppVvReport.percentEncode("a-b_c.d!e~f*g'h(i)j"))
        assertEquals("%E4%B8%AD%E6%96%87", AppVvReport.percentEncode("中文"))
        assertEquals("a%2Fb%3Fc%3Dd", AppVvReport.percentEncode("a/b?c=d"))
    }

    @Test
    fun signMatchesSha256OfQueryPlusSalt() {
        val query = "aid=100&cid=200&statistics=%7B%22appId%22%3A5%2C%22platform%22%3A3%7D"
        assertEquals(
            "f3512bda078dc3408f6326896c35c56ee28c8bd9fa6a7783da72bf6029250ed8",
            AppVvReport.signOf(query)
        )
    }

    @Test
    fun encryptedBodyMatchesReferenceVector() {
        val body = AppVvReport.encryptBody(
            mapOf(
                "aid" to "100",
                "cid" to "200",
                "statistics" to """{"appId":5,"platform":3}"""
            )
        )
        // 由 Python sign + OpenSSL AES-256-CBC/PKCS5（key=fd6b… / iv=77b0…）生成的参考密文
        assertEquals(
            "IhCh7TxIe5Ng8NTIl8k3sa2ZWnznjUM6GnZ58T9XTY+yYNOeVOs2ZmHlNT9S4p2m+YU5TvUweSzkSq3GAEOk7" +
                "brG+s2OF6LkrxLq5HCqLgGG5daQMTPWEUUvLEUfznb+9IF9Dx6SVUYhrOjKllM1ODUUiZy5nlfjbgX5VIO/eVyiwmpfzGpIsHb5Bb6rG0NY",
            Base64.getEncoder().encodeToString(body)
        )
        // 密文为 16 字节对齐的裸二进制（无 Base64 包装）
        assertTrue(body.isNotEmpty() && body.size % 16 == 0)
    }
}

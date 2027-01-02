package io.github.roc9579.biliflow.data.remote

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 官方 App 起播 VV 上报（`POST /x/report/click/android2`）的载荷构造与加密（v0.38.0）。
 *
 * 协议（社区对官方客户端反编译确认，默认常量来自客户端配置默认值）：
 * 1. 参数按 key 字典序排列，值做 URI 编码后拼成 `k=v&...`；
 * 2. `sign = lower(hex(SHA-256(query + salt)))`；
 * 3. 明文为 `query + "&sign=" + sign`；
 * 4. 用 AES-256-CBC / PKCS5Padding（固定 key / iv）整体加密为裸密文，作为
 *    `application/octet-stream` 请求体发送，无 Base64 包装。
 *
 * 纯 Kotlin（不依赖 Android），便于单元测试固定向量。
 */
object AppVvReport {
    /** 官方客户端内置默认参数（服务端可通过配置下发覆盖；当前公开实现均使用默认值）。 */
    private const val DEFAULT_KEY = "fd6b639dbcff0c2a1b03b389ec763c4b"
    private const val DEFAULT_IV = "77b07a672d57d64c"
    private const val DEFAULT_SALT = "9cafa6466a028bfb"

    /** 生成最终二进制请求体（AES-256-CBC 密文）。 */
    fun encryptBody(
        params: Map<String, String>,
        key: String = DEFAULT_KEY,
        iv: String = DEFAULT_IV,
        salt: String = DEFAULT_SALT
    ): ByteArray {
        val query = encodeQuery(params)
        val sign = signOf(query, salt)
        val plain = "$query&sign=$sign"
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.US_ASCII), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.US_ASCII))
        )
        return cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    }

    /** 参数按 key 升序、值 URI 编码（与 Android `Uri.encode` 一致：空格编码为 %20）。 */
    internal fun encodeQuery(params: Map<String, String>): String =
        params.toSortedMap().entries.joinToString("&") { (k, v) ->
            "${percentEncode(k)}=${percentEncode(v)}"
        }

    internal fun signOf(query: String, salt: String = DEFAULT_SALT): String =
        sha256Hex(query + salt)

    internal fun percentEncode(value: String): String {
        val out = StringBuilder(value.length)
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt() and 0xFF
            val ch = c.toChar()
            if (ch.isLetterOrDigit() && c < 0x80 || ch in "-_.!~*'()") {
                out.append(ch)
            } else {
                out.append('%')
                out.append(HEX[c shr 4])
                out.append(HEX[c and 0x0F])
            }
        }
        return out.toString()
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private const val HEX = "0123456789ABCDEF"
}

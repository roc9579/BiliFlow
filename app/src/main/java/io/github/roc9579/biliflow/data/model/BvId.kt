package io.github.roc9579.biliflow.data.model

/**
 * av 号 → BV 号转换（B 站 2024 起现行的 58 进制编码，支持 aid < 2^51）。
 *
 * App 端推荐卡片只给 aid（param / player_args.aid），项目内播放、详情与互动按 bvid 走，
 * 因此用官方现行算法在本地换算，不额外发请求取 bvid。
 */
object BvId {
    private const val TABLE = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf"
    private const val XOR_CODE = 23442827791579L
    private const val MAX_AID = 1L shl 51
    private const val BASE = 58L

    /** aid 非法（<= 0）时返回空串。 */
    fun fromAid(aid: Long): String {
        if (aid <= 0L) return ""
        val chars = "BV1000000000".toCharArray()
        var i = chars.size - 1
        var tmp = (MAX_AID or aid) xor XOR_CODE
        while (tmp > 0L) {
            chars[i--] = TABLE[(tmp % BASE).toInt()]
            tmp /= BASE
        }
        val c3 = chars[3]
        chars[3] = chars[9]
        chars[9] = c3
        val c4 = chars[4]
        chars[4] = chars[7]
        chars[7] = c4
        return String(chars)
    }
}

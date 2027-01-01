package io.github.roc9579.biliflow.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** av → BV 现行编码（官方 view 接口与热门榜真值核对）。 */
class BvIdTest {

    @Test
    fun convertsCurrentLargeAid() {
        assertEquals("BV1gE1ZzLEV5", BvId.fromAid(117863465616443L))
    }

    @Test
    fun convertsLegacyAid() {
        assertEquals("BV17x411w7KC", BvId.fromAid(170001L))
        assertEquals("BV16x4y1H7M1", BvId.fromAid(1004871019L))
    }

    @Test
    fun invalidAidReturnsEmpty() {
        assertEquals("", BvId.fromAid(0L))
        assertEquals("", BvId.fromAid(-5L))
    }
}

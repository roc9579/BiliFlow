package io.github.roc9579.biliflow.data

import io.github.roc9579.biliflow.data.model.PlayStreams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayStreamsTest {

    @Test
    fun allVideoUrlsKeepsPrimaryFirstAndDeduplicates() {
        val streams = PlayStreams(
            videoUrl = "https://a.example/v.m4s",
            videoUrls = listOf("https://a.example/v.m4s", "https://b.example/v.m4s")
        )
        assertEquals(
            listOf("https://a.example/v.m4s", "https://b.example/v.m4s"),
            streams.allVideoUrls
        )
    }

    @Test
    fun allAudioUrlsEmptyWhenNoAudio() {
        val streams = PlayStreams(videoUrl = "https://a.example/v.m4s")
        assertTrue(streams.allAudioUrls.isEmpty())
    }

    @Test
    fun deadlineParsedFromAnyCandidate() {
        val streams = PlayStreams(
            videoUrl = "https://a.example/v.m4s?deadline=2000000000&gen=x",
            audioUrl = "https://a.example/a.m4s?deadline=1999999000"
        )
        assertEquals(1999999000L, streams.deadlineEpochSec)
    }

    @Test
    fun expiredWhenNowWithinSixtySecondsOfDeadline() {
        val deadlineSec = 2_000_000_000L
        val streams = PlayStreams(videoUrl = "https://a.example/v.m4s?deadline=$deadlineSec")
        // 距失效还有 61s：仍有效
        assertFalse(streams.isExpired(nowMs = (deadlineSec - 61L) * 1000L))
        // 距失效 59s：提前作废
        assertTrue(streams.isExpired(nowMs = (deadlineSec - 59L) * 1000L))
        // 已过期
        assertTrue(streams.isExpired(nowMs = (deadlineSec + 10L) * 1000L))
    }

    @Test
    fun noDeadlineNeverExpiresByDeadlineRule() {
        val streams = PlayStreams(videoUrl = "https://a.example/v.m4s")
        assertNull(streams.deadlineEpochSec)
        assertFalse(streams.isExpired(nowMs = Long.MAX_VALUE / 2))
    }

    @Test
    fun cdnCandidatesPutUnreliableHostsLastAndKeepRelativeOrder() {
        val ordered = orderCdnCandidates(
            listOf(
                "https://b-baaa.edge.mountaintoys.cn/a.m4s",
                "https://xy1.mcdn.bilivideo.cn:8082/v1/a.m4s",
                "https://upos-sz-mirrorcos.bilivideo.com/a.m4s",
                "https://cn-gdfs-ct-01.bilivideo.com/a.m4s",
                "https://upos-hz-mirrorakam.akamaized.net/a.m4s",
                "https://upos-sz-mirrorcos.bilivideo.com/a.m4s"
            )
        )
        assertEquals(
            listOf(
                "https://upos-sz-mirrorcos.bilivideo.com/a.m4s",
                "https://cn-gdfs-ct-01.bilivideo.com/a.m4s",
                "https://upos-hz-mirrorakam.akamaized.net/a.m4s",
                "https://b-baaa.edge.mountaintoys.cn/a.m4s",
                "https://xy1.mcdn.bilivideo.cn:8082/v1/a.m4s"
            ),
            ordered
        )
    }
}

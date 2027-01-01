package io.github.roc9579.biliflow.ui.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 观看心跳状态机：play_type 1/0/2/3/4 语义、realtime 累计与最大进度。 */
class WatchHeartbeatTrackerTest {

    @Test
    fun firstPlayPauseResumeExitSequence() {
        val tracker = WatchHeartbeatTracker(videoId = "BV1test")
        assertNull(tracker.onPaused(0))

        val start = tracker.onPlaying(0, nowSec = 1000)
        assertNotNull(start)
        assertEquals(1, start!!.playType)
        assertEquals(1000, start.startTsSec)
        assertEquals(0, start.lastProgressSec)
        assertTrue(tracker.started)

        // 连续 Playing 不重复发
        assertNull(tracker.onPlaying(5, nowSec = 1005))

        val tick = tracker.onTick(15)
        assertEquals(0, tick!!.playType)
        assertEquals(15, tick.playedSec)
        assertEquals(15, tick.realtimeSec)
        assertEquals(15, tick.maxProgressSec)

        val pause = tracker.onPaused(20)
        assertEquals(2, pause!!.playType)
        assertEquals(20, pause.realtimeSec)
        assertFalse(tracker.playing)

        // 暂停中不再发定时心跳
        assertNull(tracker.onTick(21))

        val resume = tracker.onPlaying(21, nowSec = 1021)
        assertEquals(3, resume!!.playType)
        assertEquals(21, resume.lastProgressSec)

        val exit = tracker.onExit(30)
        assertEquals(4, exit!!.playType)
        assertEquals(30, exit.maxProgressSec)
        assertEquals(30, exit.realtimeSec)
    }

    @Test
    fun seekJumpDoesNotCountAsRealtime() {
        val tracker = WatchHeartbeatTracker(videoId = "BV1seek")
        tracker.onPlaying(10, nowSec = 1000)
        val tick = tracker.onTick(15)!!
        assertEquals(5, tick.realtimeSec)

        // 拖动到 300s：played_time / max 跟到 300，但 realtime 不跳
        val afterSeek = tracker.onTick(300)!!
        assertEquals(300, afterSeek.playedSec)
        assertEquals(300, afterSeek.maxProgressSec)
        assertEquals(5, afterSeek.realtimeSec)

        // 继续正常播放 10s
        val next = tracker.onTick(310)!!
        assertEquals(15, next.realtimeSec)
    }

    @Test
    fun neverStartedVideoDoesNotReportExit() {
        val tracker = WatchHeartbeatTracker(videoId = "BV1idle")
        assertNull(tracker.onTick(0))
        assertNull(tracker.onPaused(0))
        assertNull(tracker.onExit(0))
    }

    @Test
    fun sessionIdStaysStableWithinSession() {
        val tracker = WatchHeartbeatTracker(videoId = "BV1sid")
        val a = tracker.onPlaying(0, nowSec = 1)!!
        val b = tracker.onTick(10)!!
        assertEquals(a.sessionId, b.sessionId)
        assertTrue(a.sessionId.isNotEmpty())
    }
}

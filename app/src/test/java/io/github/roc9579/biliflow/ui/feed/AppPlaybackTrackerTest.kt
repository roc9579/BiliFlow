package io.github.roc9579.biliflow.ui.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 官方 App 原生播放心跳状态机（/x/report/heartbeat/mobile START / END 语义）。 */
class AppPlaybackTrackerTest {

    @Test
    fun firstPlayEmitsZeroedStartSnapshot() {
        val t = AppPlaybackTracker("BV1", sessionId = "s1")
        val start = t.onFirstPlay(positionSec = 12L, nowMs = 1_000_000L, speed = 1f)
        assertNotNull(start)
        assertEquals(true, start!!.isStart)
        assertEquals(0L, start.startTsSec)
        assertEquals(0L, start.playedTimeSec)
        assertEquals(0L, start.actualPlayedTimeSec)
        assertEquals(0L, start.pausedTimeSec)
        assertEquals(0L, start.totalTimeSec)
        assertEquals(0L, start.lastProgressSec)
        assertEquals(0L, start.maxProgressSec)
        assertEquals("s1", start.sessionId)
        // 重复调用不会重置会话
        assertNull(t.onFirstPlay(positionSec = 20L, nowMs = 1_100_000L, speed = 1f))
    }

    @Test
    fun pauseEndCarriesPlayedActualAndMaxProgress() {
        val t = AppPlaybackTracker("BV1", sessionId = "s1")
        t.onFirstPlay(positionSec = 10L, nowMs = 0L, speed = 2f)
        // 2 倍速播放 10s（位置推进 20s）
        t.onTick(positionSec = 30L, nowMs = 10_000L, speed = 2f)
        val end = t.onPause(positionSec = 30L, nowMs = 10_000L, speed = 2f)
        assertNotNull(end)
        assertEquals(false, end!!.isStart)
        assertEquals(0L, end.startTsSec)
        assertEquals(10L, end.playedTimeSec)
        assertEquals(20L, end.actualPlayedTimeSec)
        assertEquals(0L, end.pausedTimeSec)
        assertEquals(10L, end.totalTimeSec)
        assertEquals(10L, end.lastProgressSec)
        assertEquals(30L, end.maxProgressSec)
    }

    @Test
    fun pauseCountsTowardPausedTimeAndTotalTime() {
        val t = AppPlaybackTracker("BV1", sessionId = "s1")
        t.onFirstPlay(positionSec = 0L, nowMs = 0L, speed = 1f)
        t.onPause(positionSec = 5L, nowMs = 5_000L, speed = 1f)
        // 暂停 8s 后恢复；恢复后把倍速从 1.5x 切到 2x 再播 4s
        t.onResume(nowMs = 13_000L, speed = 1.5f)
        t.onSpeedChange(nowMs = 15_000L, speed = 2f)
        t.onTick(positionSec = 11L, nowMs = 17_000L, speed = 2f)
        val end = t.onExit(positionSec = 11L, nowMs = 17_000L, speed = 2f)
        assertNotNull(end)
        // 播放态累计：5s（1x）+ 2s（1.5x）+ 2s（2x）= 9s
        // actual = 5*1 + 2*1.5 + 2*2 = 12
        assertEquals(9L, end!!.playedTimeSec)
        assertEquals(12L, end.actualPlayedTimeSec)
        assertEquals(8L, end.pausedTimeSec)
        assertEquals(17L, end.totalTimeSec)
        assertEquals(0L, end.lastProgressSec)
        assertEquals(11L, end.maxProgressSec)
    }

    @Test
    fun exitBeforeStartEmitsNothing() {
        val t = AppPlaybackTracker("BV1")
        assertNull(t.onPause(0L, 1_000L, 1f))
        assertNull(t.onExit(0L, 1_000L, 1f))
    }

    @Test
    fun exitWhilePlayingIncludesCurrentSegment() {
        val t = AppPlaybackTracker("BV1")
        t.onFirstPlay(positionSec = 0L, nowMs = 1_000L, speed = 1f)
        // 未经过 tick，直接退出：也应按时间差累计
        val end = t.onExit(positionSec = 7L, nowMs = 8_000L, speed = 1f)
        assertNotNull(end)
        assertTrue(end!!.startTsSec == 1L)
        assertEquals(7L, end.playedTimeSec)
        assertEquals(7L, end.actualPlayedTimeSec)
        assertEquals(7L, end.maxProgressSec)
        // 退两次不重复产生快照
        assertNotNull(t.onExit(7L, 9_000L, 1f))
    }
}

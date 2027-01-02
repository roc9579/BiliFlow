package io.github.roc9579.biliflow.ui.feed

import java.util.UUID

/**
 * 官方 App 原生播放心跳状态机（v0.38.0）：对应 `/x/report/heartbeat/mobile` 的 START / END 语义。
 *
 * 与 Web 心跳（play_type 1/0/2/3/4 + 定时轮询）不同，官方原生播放器：
 * - 起播（START）：累计字段全部清零（played_time / total_time / paused_time / actual_played_time /
 *   last_play_progress_time / max_play_progress_time 为 0，start_ts 为 0）；
 * - 暂停 / 切走 / 退出（END）：带上本次会话累计值——played_time 为播放态累计秒（不含暂停），
 *   paused_time 为暂停累计，actual_played_time 按播放倍速加权（`Δ × speed`），
 *   total_time 为会话总时长，last_play_progress_time 为本次起播进度，max 为最大进度；
 * - 没有固定定时心跳，只有事件驱动。
 *
 * 纯逻辑、无 Android 依赖，便于单元测试。
 */
class AppPlaybackTracker(
    val videoId: String,
    val sessionId: String = UUID.randomUUID().toString()
) {
    var started: Boolean = false
        private set
    var playing: Boolean = false
        private set
    var startTsSec: Long = 0L
        private set
    var sessionStartProgressSec: Long = 0L
        private set
    var lastProgressSec: Long = 0L
        private set
    var maxProgressSec: Long = 0L
        private set

    private var lastUpdateMs: Long = 0L
    private var playingMs: Long = 0L
    private var actualPlayingMs: Long = 0L
    private var pausedMs: Long = 0L
    private var lastSpeed: Float = 1f

    /** 首帧起播：返回 START 快照（所有累计字段清零）。重复调用不会重置已有会话。 */
    fun onFirstPlay(positionSec: Long, nowMs: Long, speed: Float): Snapshot? {
        if (started) return null
        started = true
        playing = true
        startTsSec = nowMs / 1000L
        sessionStartProgressSec = positionSec.coerceAtLeast(0L)
        lastProgressSec = sessionStartProgressSec
        maxProgressSec = sessionStartProgressSec
        lastUpdateMs = nowMs
        playingMs = 0L
        actualPlayingMs = 0L
        pausedMs = 0L
        lastSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        return snapshot(start = true)
    }

    /** 暂停后恢复播放：只恢复计时，不产生新的 START / VV（等待下一次 END 带上完整累计值）。 */
    fun onResume(nowMs: Long, speed: Float) {
        if (!started || playing) return
        accumulate(nowMs)
        playing = true
        lastUpdateMs = nowMs
        lastSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
    }

    /** 切倍速：先按旧倍速结算已过去的时间，再切换新倍速（actual_played_time 因此精确加权）。 */
    fun onSpeedChange(nowMs: Long, speed: Float) {
        if (!started) {
            lastSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
            return
        }
        accumulate(nowMs)
        lastUpdateMs = nowMs
        lastSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
    }

    /** 周期采样（不产生网络上报）：累计时长并更新最大进度。 */
    fun onTick(positionSec: Long, nowMs: Long, speed: Float) {
        if (!started) return
        accumulate(nowMs)
        lastUpdateMs = nowMs
        lastSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        observe(positionSec)
    }

    /** 暂停 / 切 P / seek：返回 END 快照（仅处于播放态时）。 */
    fun onPause(positionSec: Long, nowMs: Long, speed: Float): Snapshot? {
        if (!started || !playing) return null
        lastSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        accumulate(nowMs)
        observe(positionSec)
        playing = false
        return snapshot(start = false)
    }

    /** 退出 / 切走：返回 END 快照（已起播即上报，包含暂停阶段累计）。 */
    fun onExit(positionSec: Long, nowMs: Long, speed: Float): Snapshot? {
        if (!started) return null
        if (positionSec > 0L) observe(positionSec)
        if (playing) {
            lastSpeed = speed.coerceIn(MIN_SPEED, MAX_SPEED)
        }
        accumulate(nowMs)
        playing = false
        return snapshot(start = false)
    }

    private fun accumulate(nowMs: Long) {
        val delta = (nowMs - lastUpdateMs).coerceAtLeast(0L)
        if (delta == 0L) return
        if (playing) {
            playingMs += delta
            actualPlayingMs += (delta * lastSpeed).toLong()
        } else {
            pausedMs += delta
        }
        lastUpdateMs = nowMs
    }

    private fun observe(positionSec: Long) {
        val pos = positionSec.coerceAtLeast(0L)
        lastProgressSec = pos
        if (pos > maxProgressSec) maxProgressSec = pos
    }

    private fun snapshot(start: Boolean): Snapshot = Snapshot(
        isStart = start,
        startTsSec = if (start) 0L else startTsSec,
        playedTimeSec = playingMs / 1000L,
        actualPlayedTimeSec = actualPlayingMs / 1000L,
        pausedTimeSec = pausedMs / 1000L,
        totalTimeSec = (playingMs + pausedMs) / 1000L,
        lastProgressSec = if (start) 0L else sessionStartProgressSec,
        maxProgressSec = if (start) 0L else maxProgressSec,
        sessionId = sessionId
    )

    data class Snapshot(
        val isStart: Boolean,
        val startTsSec: Long,
        val playedTimeSec: Long,
        val actualPlayedTimeSec: Long,
        val pausedTimeSec: Long,
        val totalTimeSec: Long,
        val lastProgressSec: Long,
        val maxProgressSec: Long,
        val sessionId: String
    )

    private companion object {
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
    }
}

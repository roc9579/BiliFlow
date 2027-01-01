package io.github.roc9579.biliflow.ui.feed

import java.util.UUID

/**
 * 观看行为心跳状态机（v0.36.0）：与官方 H5 播放器 /x/report/web/heartbeat 的 play_type 语义一致。
 *
 * play_type：1=首帧开始，0=定时心跳（15s），2=暂停，3=续播，4=退出。
 * - playedSec 是当前播放位置（秒）；
 * - realtimeSec 只累计正常播放推进（播放倍率 ≤ 3x 的相邻采样差值），seek 跳变不计入，
 *   对应官方参数 realtime / real_played_time；
 * - maxProgressSec 记录本次会话到达过的最大进度（用于完播画像）。
 *
 * 纯逻辑、无 Android 依赖，便于单元测试。
 */
class WatchHeartbeatTracker(
    val videoId: String,
    val sessionId: String = UUID.randomUUID().toString()
) {
    var started: Boolean = false
        private set
    var playing: Boolean = false
        private set
    var startTsSec: Long = 0L
        private set
    var lastProgressSec: Long = 0L
        private set
    var maxProgressSec: Long = 0L
        private set
    private var realtimeSec: Long = 0L
    private var lastPositionSec: Long = -1L

    /** 进入播放态：首帧发 1，暂停后恢复发 3；连续 Playing 回调不重复发。 */
    fun onPlaying(positionSec: Long, nowSec: Long): Snapshot? {
        if (playing) return null
        val pos = positionSec.coerceAtLeast(0L)
        observePosition(pos)
        playing = true
        val playType = if (!started) {
            started = true
            startTsSec = nowSec
            lastProgressSec = pos
            PLAY_TYPE_START
        } else {
            // 续播：本次起播进度更新为恢复播放的位置
            lastProgressSec = pos
            PLAY_TYPE_RESUME
        }
        return snapshot(playType, pos)
    }

    /** 暂停：play_type=2（仅已开始播放且此前处于播放态时上报）。 */
    fun onPaused(positionSec: Long): Snapshot? {
        if (!started || !playing) return null
        val pos = positionSec.coerceAtLeast(0L)
        observePosition(pos)
        playing = false
        return snapshot(PLAY_TYPE_PAUSE, pos)
    }

    /** 定时心跳：play_type=0（仅播放中）。 */
    fun onTick(positionSec: Long): Snapshot? {
        if (!started || !playing) return null
        val pos = positionSec.coerceAtLeast(0L)
        observePosition(pos)
        return snapshot(PLAY_TYPE_TIMER, pos)
    }

    /** 退出 / 切走：play_type=4（仅已开始播放时）。 */
    fun onExit(positionSec: Long): Snapshot? {
        if (!started) return null
        val pos = positionSec.coerceAtLeast(0L)
        observePosition(pos)
        playing = false
        return snapshot(PLAY_TYPE_EXIT, pos)
    }

    private fun observePosition(pos: Long) {
        if (lastPositionSec >= 0L) {
            val delta = pos - lastPositionSec
            // 正常播放推进：15s 心跳间隔内最高 4x 速也只会推进 60s，超过视为 seek 不累计
            if (delta in 0L..MAX_PLAY_STEP_SEC) realtimeSec += delta
        }
        lastPositionSec = pos
        if (pos > maxProgressSec) maxProgressSec = pos
    }

    private fun snapshot(playType: Int, pos: Long): Snapshot {
        if (pos > maxProgressSec) maxProgressSec = pos
        return Snapshot(
            playType = playType,
            playedSec = pos,
            realtimeSec = realtimeSec,
            startTsSec = startTsSec,
            lastProgressSec = lastProgressSec,
            maxProgressSec = maxProgressSec,
            sessionId = sessionId
        )
    }

    data class Snapshot(
        val playType: Int,
        val playedSec: Long,
        val realtimeSec: Long,
        val startTsSec: Long,
        val lastProgressSec: Long,
        val maxProgressSec: Long,
        val sessionId: String
    )

    companion object {
        const val PLAY_TYPE_TIMER = 0
        const val PLAY_TYPE_START = 1
        const val PLAY_TYPE_PAUSE = 2
        const val PLAY_TYPE_RESUME = 3
        const val PLAY_TYPE_EXIT = 4

        /** 相邻两次采样视为「正常播放推进」的最大步长（秒，覆盖 15s 心跳间隔 × 4x 倍速）。 */
        const val MAX_PLAY_STEP_SEC = 60L
    }
}

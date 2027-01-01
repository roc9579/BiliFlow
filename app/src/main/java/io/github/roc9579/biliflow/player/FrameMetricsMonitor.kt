package io.github.roc9579.biliflow.player

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import io.github.roc9579.biliflow.util.AppLog as Log
import android.view.FrameMetrics
import android.view.Window
import android.view.WindowManager
import kotlin.math.roundToInt

/**
 * P2-5 轻量帧指标采集（不引入 `metrics-performance` 依赖，线上 / 真机验证可直接读 logcat）：
 * 用 Window.OnFrameMetricsAvailableListener 在独立 HandlerThread 上汇总帧耗时，
 * 每 10s 输出一次 `BiliFlowPerf` 统计（帧数、jank > 1.5×有效帧间隔、slow > 2×、P95 / P99 / 最大帧耗时）。
 *
 * 关键：SurfaceView + Compose 可能让同一帧收到多次回调，按 `INTENDED_VSYNC_TIMESTAMP` 去重；
 * 有效帧间隔由相邻 vsync 差值的中位数推算（避免系统把高刷屏应用锁到 60Hz 时误判 jank）。
 * 每帧仅写几个整数，主线程零额外工作；onDestroy 自动解绑。
 */
object FrameMetricsMonitor {
    private const val TAG = "BiliFlowPerf"
    private const val WINDOW_MS = 10_000L
    private const val RING_CAPACITY = 2048

    private var thread: HandlerThread? = null
    private var listener: Window.OnFrameMetricsAvailableListener? = null

    fun install(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val window = activity.window
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        val displayHz = runCatching { (wm?.defaultDisplay?.refreshRate ?: 60f).roundToInt() }.getOrDefault(60)

        val worker = HandlerThread("biliflow-frame-metrics").apply { start() }
        thread = worker
        val durations = IntArray(RING_CAPACITY)
        val vsyncDeltas = ArrayList<Long>(128)
        var lastVsync = -1L
        var count = 0
        var budgetNs = 1_000_000_000L / displayHz.coerceIn(30, 240)
        var baselineNs = budgetNs
        var jank = 0
        var slow = 0
        var windowStartMs = System.currentTimeMillis()

        val cb = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val intendedNs = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
            if (intendedNs <= 0L || intendedNs == lastVsync) return@OnFrameMetricsAvailableListener
            if (lastVsync > 0L) {
                val delta = intendedNs - lastVsync
                if (delta in 4_000_000L..100_000_000L && vsyncDeltas.size < 128) {
                    vsyncDeltas.add(delta)
                    if (vsyncDeltas.size == 32 || vsyncDeltas.size == 128) {
                        val sorted = vsyncDeltas.sorted()
                        budgetNs = sorted[sorted.size / 2]
                    }
                }
            }
            lastVsync = intendedNs
            val totalNs = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (totalNs <= 0L) return@OnFrameMetricsAvailableListener
            val ms100 = (totalNs / 10_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            durations[count % RING_CAPACITY] = ms100
            count++
            // 部分系统（MIUI / SurfaceView）的 TOTAL_DURATION 含固定合成延迟，直接拿 1.5×刷新周期
            // 判 jank 会误报；用「典型帧耗时 + 1 个 vsync」作为相对门槛，仍能捕获真实掉帧尖峰。
            // 每 120 帧才更新一次中位数基线，避免每帧排序。
            if (count % 120 == 0) {
                val n = minOf(count, 120).coerceAtLeast(1)
                val recent = IntArray(n) { durations[(count - n + it) % RING_CAPACITY] }
                recent.sort()
                baselineNs = (recent[n / 2].toLong() * 10_000L).coerceAtMost(budgetNs * 3L)
            }
            if (totalNs > baselineNs + budgetNs) jank++
            if (totalNs > baselineNs + 2L * budgetNs) slow++
            val now = System.currentTimeMillis()
            if (now - windowStartMs >= WINDOW_MS && count > 0) {
                val sample = minOf(count, RING_CAPACITY)
                val sorted = IntArray(sample) { durations[it] }
                sorted.sort()
                val p95 = sorted[(sample * 0.95).toInt().coerceIn(0, sample - 1)] / 100f
                val p99 = sorted[(sample * 0.99).toInt().coerceIn(0, sample - 1)] / 100f
                val max = sorted[sample - 1] / 100f
                val effectiveHz = (1_000_000_000.0 / budgetNs).roundToInt()
                Log.d(
                    TAG,
                    "window=${(now - windowStartMs) / 1000}s displayHz=$displayHz effectiveHz=$effectiveHz " +
                        "baseline=${baselineNs / 1_000_000f}ms frames=$count " +
                        "jank=$jank(${(jank * 100f / count).roundToInt()}%) slow=$slow " +
                        "p95=${p95}ms p99=${p99}ms max=${max}ms"
                )
                count = 0
                jank = 0
                slow = 0
                windowStartMs = now
            }
        }
        listener = cb
        window.addOnFrameMetricsAvailableListener(cb, Handler(worker.looper))
    }

    fun uninstall(activity: Activity) {
        listener?.let { runCatching { activity.window.removeOnFrameMetricsAvailableListener(it) } }
        listener = null
        thread?.quitSafely()
        thread = null
    }
}

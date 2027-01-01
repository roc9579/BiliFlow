package io.github.roc9579.biliflow

import android.app.Activity
import android.graphics.Color
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast

/**
 * M-3 技术探针（ROADMAP 主线）：验证 SurfaceView 在**原生 View 层级**驱动下的两个关键问题，
 * 结论决定视频层直通合成（SurfaceView 替代 TextureView）是否可行。
 *
 * - Phase 1 位置同步：SurfaceView 随容器 translationY 跟随一条 Overlay 轨道移动，
 *   若视频画面与轨道文字分离 / 拖影，说明 View.translationY 不能可靠同步 Surface 位置。
 * - Phase 2 alpha 隐藏：SurfaceView.setAlpha(1→0→1)，验证渐隐是否真正生效（v0.31.0 失败根因就是 alpha 不同步）。
 * - Phase 3 visibility 隐藏：GONE→VISIBLE，验证瞬切隐藏是否可靠（零过渡方案）。
 *
 * 不进桌面图标（无 launcher intent），由自动化验收脚本经 adb 启动：
 * `adb shell am start -n io.github.roc9579.biliflow/.SurfaceViewProbeActivity`
 * 纯技术验证用途：只播放内置示例视频，不联网、不写存储。
 */
class SurfaceViewProbeActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var players = mutableListOf<MediaPlayer>()
    private lateinit var statusText: TextView
    private lateinit var trackRow: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var trackLabel: TextView

    private var surfaceReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        // 真实宽高比的视频画面（16:9），放进与刷流页一致的居中 fit 框
        surface = SurfaceView(this)
        trackRow = FrameLayout(this).apply { setBackgroundColor(Color.DKGRAY) }
        trackRow.addView(
            surface,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        trackLabel = TextView(this).apply {
            text = "轨道标记 · 必须始终贴着画面顶边"
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        trackRow.addView(
            trackLabel,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        )
        root.addView(
            trackRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                resources.displayMetrics.widthPixels * 9 / 16
            )
        )

        statusText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(24, 40, 24, 24)
        }
        root.addView(
            statusText,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        )

        val log = StringBuilder()
        fun updateStatus(text: String) {
            statusText.text = text
            log.appendLine(text)
            toFile(log.toString())
        }

        root.addView(
            Button(this).apply {
                text = "结束探针"
                setOnClickListener { finish() }
            },
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        )

        setContentView(root)

        surface.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                startPlayer()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
                players.forEach { runCatching { it.release() } }
                players.clear()
            }
        })

        // 进入页面 1s 后依次执行三个 Phase，每个 Phase 之间留 800ms 稳定帧给截屏
        updateStatus("probe: 等待 surface…")
        handler.postDelayed({ phase1PositionSync(::updateStatus) }, 1_000L)
        handler.postDelayed({ phase2AlphaFade(::updateStatus) }, 7_000L)
        handler.postDelayed({ phase3Visibility(::updateStatus) }, 12_000L)
        handler.postDelayed({
            updateStatus("probe: DONE（三个 Phase 已跑完，结论以截图与 logcat 为准）")
        }, 15_500L)
    }

    /** Phase 1：轨道平移——SurfaceView 与轨道标记用同一个动画值移动，截图检查是否分离。 */
    private fun phase1PositionSync(update: (String) -> Unit) {
        update("probe: phase1 位置同步开始（6 次往返平移）")
        val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 420
            repeatCount = 5
            repeatMode = android.animation.ValueAnimator.REVERSE
            interpolator = android.view.animation.LinearInterpolator()
        }
        val screenHeight = resources.displayMetrics.heightPixels.toFloat()
        animator.addUpdateListener { a ->
            val fraction = a.animatedValue as Float
            val dy = -fraction * screenHeight * 0.35f
            trackRow.translationY = dy
        }
        animator.start()
    }

    /** Phase 2：alpha 渐隐——SurfaceView.setAlpha 是否对 Surface 内容真实生效。 */
    private fun phase2AlphaFade(update: (String) -> Unit) {
        update("probe: phase2 alpha 渐隐开始")
        val animator = android.animation.ValueAnimator.ofFloat(1f, 0f, 1f).apply {
            duration = 1_600
            repeatCount = 2
        }
        animator.addUpdateListener { a ->
            surface.alpha = a.animatedValue as Float
        }
        animator.start()
    }

    /** Phase 3：visibility 瞬切——GONE / VISIBLE 来回切，检查黑块或残留。 */
    private fun phase3Visibility(update: (String) -> Unit) {
        update("probe: phase3 visibility 瞬切开始")
        val ticks = intArrayOf(0, 1, 2, 3)
        var i = 0
        val runnable = object : Runnable {
            override fun run() {
                surface.visibility = if (i % 2 == 0) View.GONE else View.VISIBLE
                i++
                if (i < ticks.size) handler.postDelayed(this, 700)
            }
        }
        handler.post(runnable)
    }

    private fun startPlayer() {
        val player = MediaPlayer.create(
            this,
            resources.getIdentifier("sample_flower", "raw", packageName)
        ) ?: run {
            Toast.makeText(this, "探针视频不可用", Toast.LENGTH_SHORT).show()
            return
        }
        player.isLooping = true
        player.setVolume(0f, 0f)
        player.setSurface(surface.holder.surface)
        player.start()
        players.add(player)
    }

    /** 结论与各 Phase 状态落盘，供验收脚本读取（应用私有目录，不占用户可见存储）。 */
    private fun toFile(content: String) {
        runCatching {
            java.io.File(getExternalFilesDir(null), "probe_log.txt").writeText(content)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        players.forEach { runCatching { it.release() } }
        players.clear()
        super.onDestroy()
    }
}

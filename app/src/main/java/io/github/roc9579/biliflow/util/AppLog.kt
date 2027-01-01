package io.github.roc9579.biliflow.util

import android.content.Context
import android.os.Build
import android.util.Log as AndroidLog
import io.github.roc9579.biliflow.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 应用内文件日志（v0.34.0）：镜像 android.util.Log 的静态接口，同时写入 logcat 与私有日志文件，
 * 供「设置 → 反馈」导出分析问题与崩溃。
 *
 * - 文件轮转：单文件上限 1.5MB，超限时重命名为 biliflow.log.1（只保留一份历史），避免无限增长；
 * - 崩溃捕获：installCrashHandler 注册未捕获异常处理器，崩溃堆栈单独写入 crash.log 后再交还系统默认处理；
 * - 内存回环：最近 2000 行同时保留在内存，导出时即使文件 IO 滞后也能拿到近期日志；
 * - 所有文件写入在单独的后台线程串行执行，不阻塞调用线程；导出时同步等待队列落盘。
 *
 * 用法：`import io.github.roc9579.biliflow.util.AppLog as Log` 后替换原来的 android.util.Log 导入即可。
 */
object AppLog {
    private const val MAX_FILE_BYTES = 1_500_000L
    private const val KEEP_LINES = 2000

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "BiliFlowLog").apply { isDaemon = true }
    }
    private val lock = Any()
    private val recent = ArrayDeque<String>()
    private val timeFmt = ThreadLocal.withInitial { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US) }

    @Volatile
    private var logFile: File? = null
    @Volatile
    private var crashFile: File? = null
    @Volatile
    private var appVersion: String = BuildConfig.VERSION_NAME

    /** 在 Application.onCreate 最先调用：初始化日志目录、轮转旧文件、安装崩溃捕获。 */
    fun init(context: Context) {
        if (logFile != null) return
        val dir = File(context.applicationContext.filesDir, "logs").apply { mkdirs() }
        logFile = File(dir, "biliflow.log")
        crashFile = File(dir, "crash.log")
        rotateIfNeeded()
        writeLine("I", "AppLog", "---- session start · BiliFlow $appVersion · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) ----")
    }

    /** 未捕获异常：先把堆栈同步写入 crash.log 与主日志，再交还之前的处理器（通常是系统默认）。 */
    fun installCrashHandler(context: Context) {
        init(context)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val stack = AndroidLog.getStackTraceString(throwable)
                val line = "${timestamp()} E/Crash: uncaught in ${thread.name}: $stack"
                synchronized(lock) { recent.addLast(line); trimRecent() }
                crashFile?.let { f ->
                    runCatching {
                        f.appendText(line + "\n")
                        if (f.length() > MAX_FILE_BYTES) {
                            val backup = File(f.parentFile, "crash.log.1")
                            if (backup.exists()) backup.delete()
                            f.renameTo(backup)
                        }
                    }
                }
                // 等主日志队列把崩溃行落盘，避免进程退出丢日志
                runCatching { executor.submit { appendToFile(line) }.get() }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun d(tag: String, msg: String): Int {
        writeLine("D", tag, msg)
        return AndroidLog.d(tag, msg)
    }

    fun i(tag: String, msg: String): Int {
        writeLine("I", tag, msg)
        return AndroidLog.i(tag, msg)
    }

    fun w(tag: String, msg: String): Int {
        writeLine("W", tag, msg)
        return AndroidLog.w(tag, msg)
    }

    fun e(tag: String, msg: String): Int {
        writeLine("E", tag, msg)
        return AndroidLog.e(tag, msg)
    }

    fun e(tag: String, msg: String, tr: Throwable?): Int {
        val full = if (tr == null) msg else "$msg\n${AndroidLog.getStackTraceString(tr)}"
        writeLine("E", tag, full)
        return AndroidLog.e(tag, msg, tr)
    }

    /**
     * 导出反馈日志到缓存目录的 exports/ 下：包含应用与设备信息、Recent 内存日志尾部与 crash.log，
     * 供「反馈」入口通过系统分享面板发给开发者定位问题与崩溃。返回导出的文件；失败返回 null。
     */
    fun exportReport(context: Context): File? {
        return runCatching {
            // 等后台队列全部落盘
            runCatching { executor.submit {}.get() }
            val outDir = File(context.cacheDir, "exports").apply { mkdirs() }
            // 清理旧导出，只保留最近几份
            outDir.listFiles()
                ?.filter { it.name.startsWith("biliflow-report-") }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(4)
                ?.forEach { it.delete() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val out = File(outDir, "biliflow-report-$stamp.txt")
            out.bufferedWriter().use { w ->
                w.appendLine("BiliFlow 反馈日志")
                w.appendLine("应用版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                w.appendLine("设备: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                w.appendLine("导出时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
                w.appendLine("================================")
                w.appendLine("【最近运行日志】")
                synchronized(lock) { recent.forEach { w.appendLine(it) } }
                crashFile?.takeIf { it.exists() && it.length() > 0 }?.let { f ->
                    w.appendLine("================================")
                    w.appendLine("【崩溃记录 crash.log】")
                    runCatching { f.readText().takeLast(200_000).let { w.append(it) } }
                }
            }
            AndroidLog.i("BiliFlowLog", "exportReport file=${out.name} bytes=${out.length()} recentLines=${synchronized(lock) { recent.size }}")
            out
        }.getOrNull()
    }

    private fun rotateIfNeeded() {
        val f = logFile ?: return
        if (f.exists() && f.length() > MAX_FILE_BYTES) {
            val backup = File(f.parentFile, "biliflow.log.1")
            if (backup.exists()) backup.delete()
            f.renameTo(backup)
        }
    }

    private fun writeLine(level: String, tag: String, msg: String) {
        val line = "${timestamp()} $level/$tag: $msg"
        synchronized(lock) {
            recent.addLast(line)
            trimRecent()
        }
        if (logFile == null) return
        runCatching { executor.execute { appendToFile(line) } }
    }

    private fun trimRecent() {
        while (recent.size > KEEP_LINES) recent.removeFirst()
    }

    private fun appendToFile(line: String) {
        val f = logFile ?: return
        runCatching {
            synchronized(lock) {
                if (f.length() > MAX_FILE_BYTES) {
                    val backup = File(f.parentFile, "biliflow.log.1")
                    if (backup.exists()) backup.delete()
                    f.renameTo(backup)
                }
                f.appendText(line + "\n")
            }
        }
    }

    private fun timestamp(): String = timeFmt.get()?.format(Date()) ?: ""
}

package io.github.roc9579.biliflow.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf

/**
 * 本地偏好设置：只保存展示与播放偏好、播放续播进度与搜索历史，不含任何账号凭据，不上传。
 * 观看记录统一由官方历史接口维护，本机只保留用于续播的播放位置（非历史列表）。
 */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("biliflow_settings", Context.MODE_PRIVATE)

    init {
        // 旧版本曾在本机缓存「本地观看记录」元数据；该功能已移除，顺手清理遗留数据
        prefs.edit().remove(KEY_LEGACY_WATCHED).apply()
    }

    /** 偏好变更版本号：Compose 界面读取它即可在设置变更后自动重组，不必把 SharedPreferences 变成 Flow。 */
    private val _revision = mutableIntStateOf(0)
    val revision: Int get() = _revision.intValue
    private fun bump() { _revision.intValue++ }

    /** 进入应用时是否默认静音（v0.35.0 加入设置，默认开启；静音态可点音频栏右侧玻璃静音按钮或按音量键解除）。 */
    var defaultMuted: Boolean
        get() = prefs.getBoolean(KEY_DEFAULT_MUTED, true)
        set(value) { prefs.edit().putBoolean(KEY_DEFAULT_MUTED, value).apply(); bump() }

    /** 当前视频播完后是否自动切到下一条（关闭则停在结束帧）。 */
    var autoPlayNext: Boolean
        get() = prefs.getBoolean(KEY_AUTO_PLAY_NEXT, true)
        set(value) { prefs.edit().putBoolean(KEY_AUTO_PLAY_NEXT, value).apply(); bump() }

    /** 画中画小窗：默认关闭，仅在用户于设置中主动开启后离开应用才进入小窗。 */
    var pipEnabled: Boolean
        get() = prefs.getBoolean(KEY_PIP_ENABLED, false)
        set(value) { prefs.edit().putBoolean(KEY_PIP_ENABLED, value).apply(); bump() }

    /** 切到后台是否继续播放：默认关闭，离开应用立即暂停；由用户在设置中主动开启。 */
    var backgroundPlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_BACKGROUND_PLAY, false)
        set(value) { prefs.edit().putBoolean(KEY_BACKGROUND_PLAY, value).apply(); bump() }

    /** 默认清晰度 qn，0 表示自动（由平台本次下发档位决定）。 */
    var defaultQuality: Int
        get() = prefs.getInt(KEY_DEFAULT_QUALITY, 0)
        set(value) { prefs.edit().putInt(KEY_DEFAULT_QUALITY, value).apply(); bump() }

    var danmakuEnabled: Boolean
        get() = prefs.getBoolean(KEY_DANMAKU_ENABLED, true)
        set(value) { prefs.edit().putBoolean(KEY_DANMAKU_ENABLED, value).apply(); bump() }

    /** 弹幕整体不透明度，0.4..1.0。 */
    var danmakuOpacity: Float
        get() = prefs.getFloat(KEY_DANMAKU_OPACITY, 0.9f)
        set(value) { prefs.edit().putFloat(KEY_DANMAKU_OPACITY, value.coerceIn(0.4f, 1f)).apply(); bump() }

    /** 弹幕显示行数，2..6。 */
    var danmakuLines: Int
        get() = prefs.getInt(KEY_DANMAKU_LINES, 4)
        set(value) { prefs.edit().putInt(KEY_DANMAKU_LINES, value.coerceIn(2, 6)).apply(); bump() }

    /** 是否提前解析下一条视频的播放地址（抖音式无缝切页）。 */
    var preloadEnabled: Boolean
        get() = prefs.getBoolean(KEY_PRELOAD, true)
        set(value) { prefs.edit().putBoolean(KEY_PRELOAD, value).apply(); bump() }

    /** 仅在 WiFi 下预加载（避免消耗移动数据）。 */
    var wifiOnlyPreload: Boolean
        get() = prefs.getBoolean(KEY_WIFI_ONLY_PRELOAD, false)
        set(value) { prefs.edit().putBoolean(KEY_WIFI_ONLY_PRELOAD, value).apply(); bump() }

    /**
     * 预载强度档位覆盖（真机对比 / 排障用）：0 自动（按设备内存分级）/ 1 低端 / 2 中端 / 3 高端。
     * 默认自动；PlayerController 在构造时读取一次，修改后需重启应用生效。
     * 真机复现低端机行为：`adb shell run-as io.github.roc9579.biliflow` 改写 shared_prefs 或调试时置 1。
     */
    var preloadTierOverride: Int
        get() = prefs.getInt(KEY_PRELOAD_TIER_OVERRIDE, 0)
        set(value) { prefs.edit().putInt(KEY_PRELOAD_TIER_OVERRIDE, value.coerceIn(0, 3)).apply(); bump() }

    /** 默认启动来源：RECOMMEND / TRENDING / FOLLOWING。 */
    var defaultSource: String
        get() = prefs.getString(KEY_DEFAULT_SOURCE, "RECOMMEND") ?: "RECOMMEND"
        set(value) { prefs.edit().putString(KEY_DEFAULT_SOURCE, value).apply(); bump() }

    /** 记住上次倍速并在下次启动恢复。 */
    var rememberSpeed: Boolean
        get() = prefs.getBoolean(KEY_REMEMBER_SPEED, false)
        set(value) { prefs.edit().putBoolean(KEY_REMEMBER_SPEED, value).apply(); bump() }

    var lastSpeed: Float
        get() = prefs.getFloat(KEY_LAST_SPEED, 1f)
        set(value) { prefs.edit().putFloat(KEY_LAST_SPEED, value).apply(); bump() }

    /** 定时关闭（分钟）：0 关闭 / 15 / 30 / 60。 */
    var sleepTimerMinutes: Int
        get() = prefs.getInt(KEY_SLEEP_TIMER, 0)
        set(value) { prefs.edit().putInt(KEY_SLEEP_TIMER, value).apply(); bump() }

    /** 弹幕屏蔽等级：0 不屏蔽 / 1 屏蔽固定弹幕 / 2 屏蔽固定与彩色弹幕。 */
    var danmakuBlockLevel: Int
        get() = prefs.getInt(KEY_DM_BLOCK_LEVEL, 0)
        set(value) { prefs.edit().putInt(KEY_DM_BLOCK_LEVEL, value.coerceIn(0, 2)).apply(); bump() }

    /** 弹幕屏蔽词，逗号分隔。 */
    var danmakuBlockWords: String
        get() = prefs.getString(KEY_DM_BLOCK_WORDS, "") ?: ""
        set(value) { prefs.edit().putString(KEY_DM_BLOCK_WORDS, value).apply(); bump() }

    fun blockWords(): List<String> = danmakuBlockWords
        .split(',', '，', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }

    /** 本地续播进度：以 bvid 为键保存上次播放位置（毫秒），最多保留最近 200 条（仅用于续播，不是观看记录）。 */
    fun savedProgress(bvid: String): Long {
        if (bvid.isBlank()) return 0L
        return progressEntries().firstOrNull { it.first == bvid }?.second ?: 0L
    }

    fun saveProgress(bvid: String, positionMs: Long) {
        if (bvid.isBlank()) return
        val next = (listOf(bvid to positionMs) + progressEntries().filter { it.first != bvid }).take(200)
        prefs.edit().putString(KEY_PROGRESS, next.joinToString("|") { "${it.first}:${it.second}" }).apply()
    }

    /** 续播进度条目（按最近播放排序）。 */
    fun progressEntries(): List<Pair<String, Long>> =
        prefs.getString(KEY_PROGRESS, "").orEmpty()
            .split("|")
            .mapNotNull { entry ->
                val parts = entry.split(":")
                val bvid = parts.getOrNull(0).orEmpty()
                val ms = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
                if (bvid.isEmpty()) null else bvid to ms
            }

    fun searchHistory(): List<String> {
        val raw = prefs.getString(KEY_SEARCH_HISTORY, "").orEmpty()
        return if (raw.isEmpty()) emptyList() else raw.split(SEP).filter { it.isNotEmpty() }
    }

    fun addSearchHistory(keyword: String) {
        val clean = keyword.trim()
        if (clean.isEmpty()) return
        // 固定上限 8 条并去重，避免历史列表随使用无限增长
        val next = (listOf(clean) + searchHistory().filter { it != clean }).take(8)
        prefs.edit().putString(KEY_SEARCH_HISTORY, next.joinToString(SEP)).apply()
    }

    fun removeSearchHistory(keyword: String) {
        val next = searchHistory().filter { it != keyword }
        prefs.edit().putString(KEY_SEARCH_HISTORY, next.joinToString(SEP)).apply()
    }

    fun clearSearchHistory() {
        prefs.edit().remove(KEY_SEARCH_HISTORY).apply()
    }

    private companion object {
        const val KEY_AUTO_PLAY_NEXT = "auto_play_next"
        const val KEY_DEFAULT_MUTED = "default_muted"
        const val KEY_PIP_ENABLED = "pip_enabled"
        const val KEY_BACKGROUND_PLAY = "background_play_enabled"
        const val KEY_DEFAULT_QUALITY = "default_quality"
        const val KEY_DANMAKU_ENABLED = "danmaku_enabled"
        const val KEY_DANMAKU_OPACITY = "danmaku_opacity"
        const val KEY_DANMAKU_LINES = "danmaku_lines"
        const val KEY_SEARCH_HISTORY = "search_history"
        const val KEY_PRELOAD = "preload_enabled"
        const val KEY_WIFI_ONLY_PRELOAD = "wifi_only_preload"
        const val KEY_PRELOAD_TIER_OVERRIDE = "preload_tier_override"
        const val KEY_DEFAULT_SOURCE = "default_source"
        const val KEY_REMEMBER_SPEED = "remember_speed"
        const val KEY_LAST_SPEED = "last_speed"
        const val KEY_SLEEP_TIMER = "sleep_timer"
        const val KEY_DM_BLOCK_LEVEL = "dm_block_level"
        const val KEY_DM_BLOCK_WORDS = "dm_block_words"
        const val KEY_LEGACY_WATCHED = "watched_videos"
        const val KEY_PROGRESS = "watch_progress"
        const val SEP = "\u0001"
    }
}

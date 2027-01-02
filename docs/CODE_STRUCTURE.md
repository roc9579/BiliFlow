# 代码结构与开发流程

> 交互手势与播放架构底线以 [UX_SPEC.md](UX_SPEC.md) 为准；功能清单见 [FEATURES.md](FEATURES.md)。

## 目录结构

```
app/src/main/java/io/github/roc9579/biliflow/
├── MainActivity.kt              # 入口、PiP、后台播放暂停
├── BiliFlowApplication.kt       # Koin 初始化
├── di/AppModule.kt              # 单例装配
├── data/
│   ├── FeedRepository.kt        # 分页仓储接口
│   ├── BiliFeedRepository.kt    # 官方 Web 公开接口 + HD App 推荐 / 负反馈 / 原生行为上报实现
│   ├── SampleFeedRepository.kt  # 离线示例兜底
│   ├── SettingsStore.kt         # 本地偏好、搜索历史与预载强度覆盖
│   ├── model/                   # VideoItem / CommentPage / CustomFeedSpec 等
│   └── remote/                  # BiliApiClient / BiliEndpoints / WbiSigner / BuvidProvider / AppApiSigner（HD profile）/
│                                # AppTokenManager（refresh_token 自动续期）/ AppVvReport（VV 加密载荷）/
│                                # CredentialStore / AccountSession / QrLoginClient（HD 扫码）/ DanmakuXmlParser
├── player/
│   ├── PlayerController.kt      # 固定槽位 ExoPlayer（5 个：主 / 预览 / 保留 / 2 来源待命，角色互换零重载）、共享磁盘缓存与预热、预载池与门控
│   ├── PlaybackTuning.kt        # 统一播放策略（槽位 / 缓冲 / 抓帧 / 封面尺寸，所有受支持机型同一套参数）
│   ├── PlaybackState.kt         # 播放状态机
│   ├── PlaybackService.kt       # MediaSessionService 前台媒体会话（角色互换后改绑新主播放器）
│   ├── VideoPlayer.kt           # 常驻 PlayerView / TextureView
│   └── VideoCoverLoader.kt      # 内置示例资源封面兜底
└── ui/
    ├── feed/                    # FeedScreen / FeedViewModel / GestureStateMachine / VideoSheet（简介 + 评论双页签）/
    │                            # PlayerGestures / QuickActionPanel / SendDanmakuSheet
    ├── drawer/                  # DrawerSheet（菜单 / 设置 / 关于）
    ├── search/                  # SearchScreen（热搜 / 联想 / 分类结果）
    ├── library/                 # LibraryScreen（历史 / 稍后再看 / 收藏夹有序卡片页）
    ├── account/                 # AccountSheet / AuthorSheet / QrCodeImage
    ├── components/              # VideoProgressBar / LiquidGlass / DanmakuLayer / PlayerFeedback /
    │                            # VideoCardRow / AppIcons
    └── theme/                   # DesignTokens / IosMotion / Theme
.github/workflows/release.yml    # GitHub Actions 在线编译、签名与发布 Releases
```

## 分层约定

- UI 只依赖 `FeedRepository` 抽象与 `PlayerController` / `FeedViewModel`；播放状态与事件归属集中在 Activity 作用域 `FeedViewModel`，5 个固定 `ExoPlayer` 槽位（主 / 预览 / 保留 / 2 个来源待命）由 App 级单例 `PlayerController` 持有，切页 / 切源优先角色互换（零重载），`PlaybackService` 媒体会话随主槽位改绑；运行期不新建 / 不重建 Player 与 PlayerView。
- 所有认证、签名与请求头细节集中在 `data/remote/`；新增公开接口登记在 `BiliEndpoints.kt`，新增偏好登记在 `SettingsStore.kt`。
- 动效曲线统一在 `IosMotion`（弹簧物理 + iOS 缓动），配色统一在 `BiliFlowTokens`。
- 手势阈值与状态迁移在纯 Kotlin 的 `GestureStateMachine`（不依赖 Compose，带单元测试）；统一播放策略在 `PlaybackTuning.kt`（纯数据 + 单测，不随设备档位变化）。
- 播放观测日志统一使用 tag `BiliFlowPlayback`：活跃 Player 数、预载 START / PAUSE / RELEASE、抓帧耗时、切页到首帧耗时。

## 开发流程

1. **需求与方案**：交互以 `docs/UX_SPEC.md` 手势表为准，动手前复述需求并与用户确认；工作归属看 `docs/ROADMAP.md` 主线 / 支线；架构底线变更同步到 UX_SPEC §2。
2. **实现**：按「数据层 → 播放器 → UI → 动效 / 视觉」分层改动，优先复用既有抽象与约定。
3. **验证**：
   - `./gradlew assembleDebug testDebugUnitTest --offline` 确认编译与单测通过；
   - `adb install -r` 安装到真机，用 `adb exec-out screencap -p`、`uiautomator dump`、`logcat -s BiliFlowPlayback` 验证页面、控件坐标、播放日志与异常；
   - 检查 `logcat` 无 `FATAL EXCEPTION`，多页面与网络降级场景均可用。
4. **版本与文档**：更新 `app/build.gradle.kts` 的 `versionCode` / `versionName`，同步 `README.md` 与 `docs/CHANGELOG.md`，如实记录验证范围与局限。
5. **提交**：主分支 `main`，中文提交信息；本机 `.githooks/pre-commit` 会在提交前拦截疑似 Cookie / 密钥内容（通过 `git config core.hooksPath .githooks` 启用）。仓库只保存公开代码与文档，不保存账号凭据、Cookie、本地配置或签名密钥。
6. **在线发版**：见 [RELEASE.md](RELEASE.md)。

## 真机观测

```bash
# 活跃 ExoPlayer 数 / 预载启停 / 抓帧耗时 / 切页到首帧耗时
adb logcat -c && adb logcat -s BiliFlowPlayback
# 应用内帧指标（vsync 去重 + 自适应基线，每 10s 汇总一次）
adb logcat -s BiliFlowPerf
# 系统帧统计：Janky / P90 / P95 / P99 / Slow UI / Slow draw
adb shell dumpsys gfxinfo io.github.roc9579.biliflow
# 解码器实例数（与日志中的 players 数对照）
adb shell dumpsys media.codec | grep -c "decoder"
# 统一播放策略（v0.36.1 起不再有设备档位覆盖；所有受支持机型同一套参数）
```

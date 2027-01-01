# 版本线

> 交互手势与播放架构底线以 [UX_SPEC.md](UX_SPEC.md) 为准；优化路线（主线 / 支线、下一步、长线）见 [ROADMAP.md](ROADMAP.md)。

## 当前版本

**v0.33.1（M38，源码，未发版）**：Android 13 旧机（OnePlus 8 / IN2010 / API 33 / 1080×2400 / 90Hz / MID 档）实测反馈修复——「卡顿、画面显示不正常、视频滑走了声音还在、最终闪退」四类问题的根因与修复：① **画面错乱 / 视频滑走声音还在**：Android 13 及以下 `SurfaceView.setAlpha()` 不传播到独立 Surface 层（SurfaceFlinger 图层 alpha 恒为 1，旧机图层 dump 实测 5 层全为 1.0；Android 14+ 才生效，8gen3 API 36 已验证）；旧实现按 alpha 隐藏槽位 → 保留槽位（上一张主卡片）停在 `ty=0` 屏内 alpha=0 却完全可见，角色互换 3 次后主槽位索引低于保留槽位时**旧视频盖在新视频上**（看到的是上一条画面，听到的是新视频声音），一次上滑后实测有 2 个 SurfaceView 层同时带 buffer 参与合成。`SlotVideoStage` 改为**位移隐藏**：不可见槽位整层移到屏幕下方（`height+8`），初始也停屏外；评论面板上挤位移改作用在 `PlayerView` 上（SurfaceView 自身 translation 在旧系统不可靠）；不再依赖 SurfaceView.alpha。修复后同场景图层 dump 仅主槽位在屏内带 buffer，其余停在屏外。② **画面卡住 / 停在旧帧无恢复（「闪退」前的冻结）**：`SlotListener.onPlayerError` 先把状态设为 `Error`，ExoPlayer 随即转 `STATE_IDLE` 回调 `onPlaybackStateChanged` → `syncState()` 把 Error 覆盖成 `Idle`（界面既无错误提示也无恢复路径，进度停在 `00:00`）。新增 `stickyMainError`：错误保持到下一次 `beginLoad / invalidateFirstFrame / 角色升级`。`FeedScreen` 新增**主播放器瞬时错误自愈**：状态为 Error 时清 playUrl 缓存 + 主槽位重载，最多 5 次退避重试（0.35s+0.6s·n），`Playing/Ready` 清零；并监听 `ConnectivityManager.NetworkCallback.onAvailable`，断网超过重试窗口后网络恢复仍停在 Error 也立刻重新解析加载。**预览槽位出错自愈**：`previewErrorTick` + `previewHasError()`，滑到 URL 过期 / CDN 4xx 的预览页时清缓存重解析重载该槽位（最多 2 次），不再白等 1.2s 再走主槽位兜底。③ **卡顿 / ANR**：旧机日志里每个页面切换都会堆积多个 `MediaMetadataRetriever`（`setDataSource` 0.3–2.6s、大量 2.6s 超时失败，ANR 现场 91% CPU / 32 万次缺页 / 内存压力 avg10=18.3）：`grabFirstFrame` 改为**全局单飞**（`Semaphore(1)`，抢不到直接放弃由封面占位兜底）+ 失败备忘（失败过本会话不再重试）+ `release()` 移出主线程（`NonCancellable + IO`）；滚动中（`isScrollInProgress`）不发起抓帧；进度条 `FrameThumbnailLoader.warmUp()` 不再随组合 / 切视频触发，改为真正长按进入精细调节时再建立 Retriever。代码清理：`SlotVideoStage` 去掉 surface alpha 字段，`FeedScreen` 帧循环改传 `visible`。④ **S-4 低端机回归顺带完成**：OP8 自动化验收（versionCode 56）：冷启 378ms、首条首帧 751ms、竖滑 2.31% / 切源 2.11% / 评论 1.74% / 静止 1.50% janky（均 <3%）、切源 3/3 命中零重载（101–110ms）、FATAL 0、ANR 0；75 秒连续快滑 + 24 次切源压测 FATAL 0 / ANR 0 / playerError 0，画面始终正常，仅 janky 11.4%（重度连续快滑场景，受旧机 90Hz + 系统内存压力 7.2/7.7GB 影响，未达抖音级，记录为遗留）。报告与截图：`docs/verification/0.33.1/`。

**v0.33.0（M37，源码，未发版）**：M-3 落地整合——视频槽位层迁出 Compose，SurfaceView 直通合成成为主线路径——① **`SlotVideoStage`（player/）**：5 个固定槽位的 PlayerView（SurfaceView）收进原生 FrameLayout 容器，轨道数学（横滑切源轨道 / 竖向 Pager 轨道 / 角色 alpha / 槽位黑底 / 捏合 zoom / 评论面板上挤）由 `withFrameNanos` 帧循环逐帧同步到 View 属性，与旧 graphicsLayer 完全一致，空闲按值比较零写入；alpha 直接作用在 SurfaceView 上——RenderNode alpha 不传播到独立 HWC 层是 v0.31.0 失败根因，`SurfaceViewProbeActivity` 探针已验证原生 View 层级下三项能力全部可用；**Android 15+ 容器 alpha 与视图层级同步，容器 alpha 恒为 1 避免与 SurfaceView.alpha 双重相乘抹除画面（首测踩坑：容器 alpha=0 导致整屏黑）**。② FeedScreen 槽位循环只保留占位 / 冻结帧等 Compose 覆盖物（黑底迁入原生 backing），`captureCurrentFrame` 支持 SurfaceView（PixelCopy 后台 HandlerThread 读回 48–58ms，TextureView 分支保留）；切源 / 翻页 / 角色互换语义不变。③ **S-1**：新增 `:benchmark` Macrobenchmark module（BaselineProfileRule 1.4.1，采集冷启动 / 竖滑 / 切源 / 评论 / 抽屉热路径；app 增加 `benchmark` 变体与 `<profileable android:shell>`），`tools/merge_baseline_profile.py` 把采集产物合并进 `baseline-prof.txt`——真机采集 **11,967 条方法级规则**，装机验证 `ProfileInstaller` 安装 ✓、`speed-profile`（odex 9.4MB）、冷启 TotalTime 190–198ms；MIUI 备注：gfxinfo framestats 无 PROFILEDATA 需 benchmark 1.4.1 的 LaunchState 判定 + 手动 `am instrument`（产物目录需 `appops` 授权）。④ **S-2**：32 分钟 / 352 采样连续快刷 soak——janky 0.00–0.10%、PSS 中位 375MB / 末值 332MB 无单调增长、Graphics 119–180MB 有界。8gen3 装机实测（versionCode 52）：四场景 janky ≤0.13%（竖滑 / 切源 P95 9–14ms），切源 6/6 零重载（65–86ms），**滑动进行中视频与 UI 严格同步**（`m3_swipe_mid*.jpg`），PixelCopy 抓帧 ok=true，FATAL 0。已知问题：约 45 分钟高强度自动化测试后会触发 B 站 CDN 风控限流（`IO_BAD_HTTP_STATUS`，重启重新解析即恢复，人工使用不触发）；MIUI 会收回 USB 安装确认，需 `pm install -i com.android.vending` 绕过。

**v0.32.0（M36，源码，未发版）**

**v0.32.0（M36，源码，未发版）**：M-2 首帧链路提速 + M-3 直通合成技术验证 + 自动化验收工具化——① **M-2**：播放器 CDN 数据源从 `DefaultHttpDataSource`（HttpURLConnection，keep-alive 短、与 API 不共享连接）切换为 `media3-datasource-okhttp`，与 `BiliApiClient` 共享同一 OkHttp 连接池（UA / Referer / Origin / Cookie 由客户端拦截器统一注入）；playUrl 解析成功后对视频 / 音频 CDN 发起 `Range: bytes=0-0` 预连接（DNS+TCP+TLS 进池供播放器复用）；playUrl 增加跨会话磁盘缓存（独立 prefs，TTL 45 分钟、上限 32 条、起播失败按 bvid 整组失效）。② **M-3 探针**：新增 `SurfaceViewProbeActivity`（仅 adb 启动）在原生 View 层级验证 SurfaceView 三项能力——位置随 View.translationY 同步 ✓、setAlpha 渐隐真实生效 ✓、visibility 瞬切恢复干净 ✓（8gen3 / API 36 截图证据），确认 v0.31.0 失败根因是「Compose graphicsLayer 的 RenderNode 属性不传播到 HWC 层」而非 SurfaceView 本身；直通合成路线可行，落地整合列入下一步。③ **自动化验收**：新增 `tools/acceptance.py`（UX_SPEC §4.2 的自动化执行：构建→装机→冷启计时→四场景逐场景 gfxinfo+截屏→logcat 汇总→可选 soak→输出 `docs/verification/<版本>/REPORT.md`）。④ **文档**：新增 `docs/ROADMAP.md`（主+预渲染评估：抖音方案是 5 槽位方案的严格子集，无需对齐；差距分析、主线/支线、下一步/长线）；README 精简。8gen3 装机实测（versionCode 51）：四场景 janky 全 0.00%（竖滑 P90/P95/P99 5/6/21ms）、稳态切源 6/6 零重载且首帧 52–65ms（v0.31.2 为 66–82ms）、6 分钟 soak 无内存泄漏、FATAL 0。

**v0.31.2（M35，源码，未发版）**：快速滑动残帧修复 + 反复切源卡顿累积治理——① **残帧根因**：惯性 fling 期间 `playbackPage` 只认落定页（旧逻辑刻意不让惯性阶段推进），跨过半页后共享视频层的内容身份仍停在上一条视频，旧画面骑在新页轨道位置上形成残帧；现在利用 `PagerSnapDistance.atMost(1)`（每次 fling 最多跨 1 页、跨半页时的 `currentPage` 即落定目标）把拖动与惯性阶段统一为「跨半页瞬间推进 `playbackPage`」，与视觉页同帧对齐，预览槽位就绪时跨半页直接零重载互换（实测连续 6 次 fling 全部 `swapPromote first=true`）。② 切源残留的旧页冻结底图只跟随横向轨道，开始竖向滑动时立即撤下，不再滞留屏幕中央。③ **卡顿累积根因**：首帧级占位图缓存 `firstFrames` 无上限（每条视频一张 1/4 屏位图 ≈1.1MB，长刷 / 反复切源累积几十上百 MB → GC 递增），加 LRU 上限 12 张；`PlayerController` 的签名 URL → 缓存 key 映射表加上限 512。8gen3 真机复测：连续快速竖滑 + 反复左右切源总 janky 0.02%（25195 帧）、P99 12ms、GPU P95 8ms，TOTAL PSS 184MB 无膨胀，FATAL 0；文档同步精简（UX_SPEC 只保留手势规范与架构底线，删除需求方案 / 优化路线图历史文档）。

**v0.31.1（M34，源码，未发版）**：显示正确性回退与系统状态栏修复——8gen3 真机实测 v0.31.0 的 SurfaceView 方案存在三类显示缺陷：① 5 个独立 HWC SurfaceView 层不跟随 Compose `alpha=0` / `graphicsLayer` 变换，快速滑动与切源时「某一帧卡在屏幕中间」「UI 跟手滑走但视频主体停在原地」；② Android 16 / MIUI 在 edge-to-edge 下把系统栏时间 / 信号图标渲染成黑色（黑底不可见）。修复：① `VideoPlayer` 与 `FeedScreen` 统一回退 TextureView（删除 `player_surface_view.xml`、PixelCopy 抓帧分支，`surfaceViewEnabled=false`），保留 `setKeepContentOnPlayerReset(true)`、R8 + Baseline Profile、后台播放器构造、首帧全覆盖、非当前页降载与全部 P2 优化；② `MainActivity` 显式 `WindowInsetsControllerCompat.isAppearanceLightStatusBars=false` / `isAppearanceLightNavigationBars=false`，状态栏时间 / 信号 / 电量恢复正常；③ `FrameThumbnailLoader` 增加 `released` 标记消除异步释放时的线程池拒绝警告，DASH 预览取帧失败降级为 debug 日志。8gen3 复测：SurfaceFlinger 中本应用 SurfaceView 层 0 个；快速竖滑（80ms）与连续快速切源（推荐→热门→关注→推荐，60–69ms firstFrame、hits=3 misses=0）UI 与视频严格同步、无卡帧；五大场景 `gfxinfo` janky 0%、Missed Vsync / Slow UI / Slow draw 全 0（竖滑稳态 P90/P95/P99 6–9/9–11/23–30ms，GPU P95 3–8ms）；播放 / 暂停 / 拖动 seek / 倍速 / 弹幕开关 / 双击评论 / 横拖切源 / 抽屉 / 搜索全部正常，FATAL 0；37 项单测通过。

**v0.31.0（M33，源码，未发版）**：完成 `OPTIMIZATION_ROADMAP` P1 / P2 全部剩余项，8gen3（Redmi K70 Pro / SM8650 / Android 16 / API 36 / 1440×3200 / 120Hz）全场景实测 janky 0%。① **P0-5 收尾**：5 个 ExoPlayer 在 `Dispatchers.IO` 后台构造（主线程全部 getter 幂等补做 repeatMode / volume / listener 设置，避免 runBlocking 死锁），`BiliFlowApplication.onCreate` 后台预解析 `CredentialStore` 与 `PlayerController`，后台构造实测 10–41ms 且不占首滑主线程。② **P1-1 / P1-2 SurfaceView + PixelCopy**：API 34+ 切换 `player_surface_view.xml`（`surface_type="surface_view"` + `setKeepContentOnPlayerReset(true)` + `setEnableComposeSurfaceSyncWorkaround(true)`），API<34 回退 TextureView；`captureCurrentFrame()` 统一处理 SurfaceView（PixelCopy 回调落后台 HandlerThread）与 TextureView，slot 容器改透明底以免遮挡 HWC 画面；8gen3 抓帧 18–86ms、竖滑 GPU P95 8→3ms。③ **P1-4 / P1-6**：`LocalGlassReduced` 让非当前页玻璃控件只画单层渐变底；预加载 effect 在 `page+1/page+2` 后台抓 360px 首帧（2 路并发、2.6s 超时），消除落定深色空窗。④ **P1-7**：release 开启 `isMinifyEnabled` + `isShrinkResources`，补 `proguard-rules.pro`，接入 `profileinstaller:1.4.1` + 手工梳理 `baseline-prof.txt`（ART 实测 `speed-profile, compilation-reason=baseline`），APK 20.2MB → 5.4MB，冷启动 `am start -W` TotalTime 211ms。⑤ **P2**：`setScrubbingMode` 拖动禁用音轨 + 提高 codec 运行频率；`VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS`；`DeviceTuning` 加入硬件解码器实例数（CodecCapabilities.maxSupportedInstances）与刷新率封顶；`FrameMetricsMonitor`（按 vsync 去重 + 自适应基线，每 10s 输出 `BiliFlowPerf`）；双击爆心 `LikeBurst`（240ms、纯 graphicsLayer）；进度条稳定 4s 后低优先级预取 ±2s 缩略图。全量 37 项单测通过；8gen3 同脚本 `gfxinfo`：竖滑 janky 0%（4022 帧，P90/P95/P99 5/5/18ms，GPU P95 3ms）、切源 0%（4002 帧，P95 9ms）、评论面板 0%（2930 帧，P95 18ms）、抽屉 0%（P95 22ms）、搜索推入 0%（P95 19ms），Missed Vsync / Slow UI / Slow draw 全 0；功能 smoke 覆盖启动、竖滑、横拖切源、双击爆心 + 评论面板、抽屉、搜索与返回，FATAL 0。局限：OnePlus 8（API 33 / TextureView 回退）已断开 adb，未对本版复测；Baseline Profile 未用 Macrobenchmark 生成方法级规则；FeedScreen 拆分列为可选工程债。

**v0.30.0（M32，源码，未发版）**：面向「刷起来像抖音一样顺」的帧预算治理（对标抖音同款短视频最佳实践）——① **根因：`CredentialStore` 每次读取凭据都在调用线程做 Android Keystore AES-GCM 解密（binder + TEE，实测单次数十至 300ms）**，而 `isLoggedIn / cookieHeader / mid` 被 `FeedScreen` 组合期（`activeRepository.isLoggedIn`）与 `PlayerController.httpFactory()`（主线程，每次换源解 5 个 key）同步调用，导致过半页 / 切源出现 100–300ms 主线程长任务；改为后台线程预热解密进内存缓存（`ConcurrentHashMap`），读写 / 清退全部走缓存。② 摘除主视频层整屏 AGSL 运行时 `RenderEffect`（1440p 每像素 6 次 SDF + 3 次 content.eval，转场挂载/摘除还重建离屏层），`GlassRefractionShader` 标记弃用；`LiquidGlassSurface` 去掉 elevation 投影，玻璃装饰改为按尺寸 / 状态缓存的预渲染位图（`remember` 缓存 + `drawBehind` 单次 drawImage，避免 `drawWithCache` 在每次重组重建位图）。③ 组合期零动画读取：`sheetFraction / pushFraction / drawerFraction / overlayFreezeAlpha` 只在 `graphicsLayer{}` 内按 `.value` 读取；`pagerState` 读取移入 `snapshotFlow`（播放提前、预览起播/前移语义不变），`visualPage` 下沉到页面 lambda；拖拽状态改用 `DragInteraction` 流跟踪。④ `VideoProgressBar` 重做进度读取：接收 `progressProvider`（绘制 / 手势阶段读 `controller.progress.value`，不订阅 StateFlow），轨道 / 缓冲 / 已播放 / 彩虹尾迹 / 滑块在单个 Canvas 的 draw 阶段逐帧绘制，播放中由 `withFrameNanos` 帧时钟驱动（90Hz 设备静止播放实测 475 帧 / 5s、0 janky），时间文本独立子树 4Hz 轮询；外层页面不再因 200ms 进度 tick 重组。⑤ 面板 / 抽屉 / 卡片页可见性门控 + 关闭后延迟 450ms 卸载（`VideoSheet / LibraryScreen / DrawerSheet` 不再无条件参与每次根重组）；来源卡片覆层用 `derivedStateOf` 只在横拖 / 切源过渡期间组合；页面压暗渐变 brush 复用。⑥ 播放器：新增 `SlotLoadControl`（主槽位 max 12–25s、起播 1.5–2s；预览 / 保留 / 待命槽位 max 2s 且 `playWhenReady=false` 即停载；角色互换只切 volatile 标记），预载路缓冲 8–16s → 1.5–3s、`warmCache` 1.8MB → 1MB；关闭 `MediaMetricsListener` 平台诊断；`SimpleCache` 后台预热。⑦ 手感：`VerticalPager` 显式 `PagerDefaults.flingBehavior`（`PagerSnapDistance.atMost(1)` + `IosMotion.PagerSnapSpring` stiffness 600 / damping 0.9）；来源横滑 / 胶囊切换把松手速度（`VelocityTracker`）交接给 `feedEnter` 弹簧初速度，回弹同带初速度。⑧ 其他主线程减负：弹幕 `prepare`（数千条 TextMeasurer.measure）移入 `Dispatchers.Default`；帧缩略图 loader 释放改后台；弹幕重绘改为仅播放时帧时钟驱动（暂停零重绘）。真机实测（OnePlus 8 / Android 13 / MID 档 / 90Hz，同脚本 `gfxinfo` 对比 v0.29.0 → v0.30.0）：「上下滑 6 上 3 下」janky **13.05% → 2.00–2.49%**（两次采样 21/1052、39/1569）、P90 48→10ms、P95 89→18ms、P99 250→36ms、Slow issue draw commands 58→1；切源 3 次往返 janky **6.31% → 1.62–1.83%**、P95 40→14–17ms；评论面板 **2.75% → 1.45–2.76%**（P99 65→40ms）、抽屉 3.35%（P95 16ms）、搜索推入 3.45%（P95 22ms）；单次滑动逐帧采样最差 UI 帧 287ms → < 80ms；修复预览前移快照一致性后竖滑连续两次均 `swap promote from=preview first=true` 零重载；36 项单测通过。局限：SurfaceView 替换因 Media3 / Compose 在 API 34+ 的已知闪烁 / 裁切问题（androidx/media#1237、#2158）暂未启用，仍用 TextureView；R8 / Baseline Profile 未开启；8gen3 设备未接入 adb 未实测。

**v0.29.0（M31，源码，未发版）**：用户 8gen3 真机录屏逐帧分析后的切源 / 上下滑性能与可靠性治理——① **修复死待命槽位导致的 2-3s 切源慢路径**：`previewStreams` 此前因「任意槽位已持有该视频」直接跳过，CDN 签名 URL 过期的待命槽位既不能互换也挡住预览接管，最终掉进主槽位全量重载；现在切源 MISS 时异步解析新流并 `reloadStandby` 在**原槽位**原地重载，`slotFrames` 出首帧后立即 `promoteStandbyToMain`（`sourceReloadJob`，主加载 effect 等它完成再决定全量重载），主画面全程保持不动；② **互换只升级已渲染的真实画面**：`promotePreviewToMain` / `promoteReserveToMain` / `promoteStandbyToMain` 增加 `STATE_READY` 门禁，BUFFERING / 解码中的槽位不允许互换（避免互换后主画面黑帧）；③ **降低并发解码压力**（8gen3 + 1440p 高分屏实测）：HIGH 档预载 2 → 1 路（主 + 预览 + 保留 + 2 待命已占 5 路，`maxActivePlayers` 7 → 6），冷启动待命槽位改为**主播放首帧渲染完成后错峰串行加载**（间隔 500ms，`standbyLoadGate`），不再与主播放 / 预取 / 预载同时抢解码器；④ **待命槽位图层空闲隐藏**：只在切源过渡（滑入 / 横拖）期间 alpha=1，空闲与竖滑时 alpha=0，GPU 少合成两路屏外 TextureView——且 `transitionActive` 在 graphicsLayer lambda 内计算，动画期间只更新图层属性不触发重组（第一版在 composition 读 `feedEnter.value` 曾把切源 janky 推高到 30%，修正后回落）。真机实测（OnePlus 8 / Android 13，MID 档，versionCode 46）：连续 6 次来源往返全部 `first=true`、进度连续，`cardSwitch firstFrame` **94–163ms**（v0.28 为 224–319ms）；竖滑 janky 12.56% → 9.11%（95 分位 57 → 48ms）、切源 janky ~11%；35 项单测 0 失败。

**v0.28.0（M30，已发版，2026-12-31）**：三张来源卡片「全页常驻已加载」——① 移除启动视频加载占位背后「圆圈 + 字母 B」的兜底图标（`VideoPlaceholder` 无封面时只保留深色渐变，三点脉冲加载动画独立呈现）；② `PlayerController` 从中高端 3 槽位扩展为 5 个固定物理槽位（主播放 / 预览 / 保留 / **2 个来源待命槽位**，`SLOT_COUNT = 5`，低端仍只用前 3 个）：启动时把推荐 / 关注 / 热门中另外两张来源卡片的当前视频分别预解码到待命槽位并静音暂停在首帧（`loadStandby`、`slotFrames`、`slotAspect`、`slotPositionMs`），切源时 `promoteStandbyToMain` / `promoteAnyToMain` 在动画开始前直接把目标待命槽位升为主播放，旧主槽位带着已解码画面与精确进度原样变成该来源的新待命槽位；③ `FeedScreen` 视频层渲染全部物理槽位，待命槽位随横向轨道 1:1 滑入 / 滑出（`sourceLayerOffsetX`），并新增 `SourceCardOverlay` 按 `PageCardSnapshot` 还原左下文案与右侧互动栏（与真实页同字号 / 间距 / 玻璃控件），横拖与切源过渡期间看到的就是「视频 + 文案 + 右侧栏都已加载好的整页」，落定后与真实交互页无缝衔接；④ 切源 effect 在启动滑入动画之前先完成角色互换（1–3ms）、同步清晰度 / 比例 / 进度并清掉旧来源的预览与保留槽位；⑤ `PlaybackTuning` 新增 `standbySlots`（LOW 0 / MID 2 / HIGH 2），`maxActivePlayers = 1 + previewSlots + standbySlots + preloadSlots`（LOW 2 / MID 6 / HIGH 7）；`clearSlot` 去掉冗余 `clearMediaItems()` 减少切源关键路径主线程开销。真机实测（OnePlus 8 / Android 13，MID 档，versionCode 45）：切源互换 1–3ms 且 `first=true`，`cardSwitch firstFrame` 224–319ms（v0.27 首次切热门 710–871ms），连续 6 次横拖全部命中待命槽位、进度连续，上下滑 `from=preview` / `from=reserve` 回归通过，35 项单测 0 失败，FATAL 0。

**v0.27.0（M29，源码，未发版）**：播放器升级为**三槽位角色互换**（抖音级切源 / 翻页，突破单 Player 约束）——① `PlayerController` 持有 3 个固定物理 `ExoPlayer` 槽位（主播放 / 预览 = 下一张卡片 / 保留 = 上一张主卡片）+ 每槽位一个常驻 `PlayerView`，`player` / `previewPlayer` 改为按角色索引计算的只读属性；`promotePreviewToMain` / `promoteReserveToMain` / `promoteAnyToMain(videoId)` 做角色互换：待播视频已由预览或保留槽位承载时，同一路 ExoPlayer 连同已渲染首帧的 TextureView 直接成为主画面（不 `setMediaSource` / `prepare` / 重建视图 / 重绑 Surface），旧主槽位静音暂停转为保留槽位、原保留槽位清空转为预览槽位；② `PlaybackService` 监听 `controller.mainSlot`，角色互换后重建 `MediaSession` 改绑新主播放器；③ `FeedScreen` 视频层改为 3 个固定槽位图层（`graphicsLayer` 按角色算位移与透明度），切源 effect 把目标视频立即交给预览槽位、旧页抓帧改为并行异步回填不再阻塞转场，加载 effect 统一「互换优先、不可用才回退主槽位重新加载」；④ 启动预取新增 `warmCache`（按同一 cacheKey 把其它来源首条视频 / 音频开头字节写入共享 `SimpleCache`，不新建播放器），首帧预取 `grabFirstFrame` 改用带 Chrome UA + 超时保护的取帧器（修复裸 `MediaMetadataRetriever` 卡住预取协程导致切源慢数秒的问题）；⑤ 修复预览槽位与预载池并发读写同一缓存键导致预览卡住并报网络错误的问题（`previewStreams` 先停同键预载、预载门控跳过主 / 预览持有键、互换后停同键预载）；⑥ `PlaybackTuning` 新增 `previewSlots`（LOW 0 / MID 2 / HIGH 2），`maxActivePlayers = 1 + previewSlots + preloadSlots`（LOW 2 / MID 4 / HIGH 5）。

**v0.26.0（M28，源码，未发版）**：长按进度条升级为「帧级胶片预览 + 实时拨动」——① 新增 `FrameThumbnailLoader`（`MediaMetadataRetriever` + 标准 Chrome UA / Referer、`setDataSource` 2.6s 超时保护、LruCache、进入页面即预热，实测预热 570ms、单格 50–100ms）；② 新增 `FrameSeekPreview` 浮层：7 格 1 秒间隔胶片缩略图条（中心格优先加载、中央指示线）、`mm:ss.SSS · 帧 N · 精准调节进度中` 提示，悬于进度条上方不遮挡按钮；③ `VideoProgressBar` 新增 `videoUrl / onFinePreviewChange / onFinePreviewPosition`：长按约 400ms 进入精细模式即暂停并跳到按下位置，左右拨动以整轨 8%（约 1 帧/像素）灵敏度移动、节流 90ms 让主播放器 seek 到预览帧（主画面实时跟手变化，画面即大预览），松手统一 seek 并恢复播放，精细模式隐藏原时间气泡避重复；④ 切源体验治理：启动预取改为每个来源独立协程并行 + 失败重试（修复热门源长期未被预取、切源仍需 0.5s 网络解析的问题），`prefetchCache` 窗口 8 → 16；切源首次进入时由第二路预览播放器即时接管（缓存命中 40ms 级加载，未命中先异步解析再交由预览层），主播放器等预览出首帧后再接管（最多 1.2s，避免两路争解码拖慢首帧）；转场改为「旧画面留在原位垫底、新页整页滑入覆盖」，共享层在新页无画面时透明（`layerHasFrame`）、主 TextureView 首帧前 alpha 归 0，旧页底图等新页真正有画面（主层首帧或预览层接管）后再撤下（3s 兜底），切源全程不再出现整屏黑。

**v0.25.0（M27，源码，未发版）**：突破单 Player——新增第二路静音「预览播放器」常驻预解码下一张卡片：上下滑时下一页是真实视频画面（停在首帧，拖过半页后起播），落定后主播放器从预览进度接管（`previewStreams / resumePreview / previewPositionMs`，与主播放器共用磁盘缓存与 cacheKey；MID/HIGH 启用，LOW 自动关闭；预载池在启用预览时只预载后第 2 条避免重复解码）；推荐 / 关注 / 热门做成可横向 1:1 跟手拖动的三张卡片（横滑超过 22% 屏宽或快速 fling 切换，松手由 `feedEnter` 从当前拖动进度接续，顶栏固定、内容区整体平移，边界与未登录的关注源不可拖入）；切源与横拖卡片占位升级为「首帧级」——后台 `MediaMetadataRetriever` 预取各源首条真实首帧（360 宽小图，缓存于 `firstFrames`，播放首帧就绪时也会补抓），切源 / 相邻页 / 卡片预览优先用它（构图与视频一致，不再用 16:9 封面裁切）；底部进度条支持长按（约 400ms）进入帧级精细调节：灵敏度降为整轨对应总时长 8%（约 1 帧/像素），气泡显示 `mm:ss.SSS · 帧 N`，松手 seek。

**v0.24.0（M26，源码，未发版）**：对照抖音录屏重做上下滑与切页动画的连续性——① 布局尺寸不再塌陷：`PlayStreams` 带出 playUrl `dash.video` 的显示宽高，`FeedScreen` 以 `layoutAspect`（切页先取已知比例 / 沿用上一页，`loadAspect` 真实尺寸回调后校准）取代直接读共享播放器 `videoSize`，`PlayerController.beginLoad` 不再把 `_videoSize` 重置为 UNKNOWN，切页瞬间不再回退 16:9 造成「画面变横条 + 文案整页上跳」；② 共享视频层整层跟手不淡出：`translationY = -currentPageOffsetFraction * h`（与 Pager 当前页轨道位置一致），去掉 `alpha` 淡出，视觉页改为 `pendingPage ?: pagerState.currentPage`（`isVisualPage`），跨过半页瞬间共享层与相邻页内容一致、落定前后不跳；③ 相邻页与旧页冻结帧统一放进按比例居中的 fit 框（与共享层同构图），从占位到视频不再缩放/裁切跳变；④ 切源转场统一为整页 1:1 轨道位移（旧帧反向滑出，去掉 0.30 视差 / 5% 缩放 / 压暗），启动预取其它来源时同时解析首条 playUrl 并记入已知比例（切源首帧 1.54s → 0.67s）。

**v0.23.0（M25，源码，未发版）**：切页 / 切源流畅度治理与可观测——`PlaybackTuning` 新增缓冲水位双阈值（中高端 ≥15s 才启动预载、<5s 立即停；低端 8s/3s），冻结帧抓取统一 1/4 下采样（高端不再 1/2）；`PlayerController` 增加低水位停预载（`preload PAUSE event=lowBuffer`）、预载启动 / 取消 / 低水位停止计数并写入 `firstFrame` 日志，`preload WAIT` 日志去重限频；`FeedScreen` 来源卡片改为 `PageCardSnapshot`（列表 / 页码 / 停留页 / bvid / 精确进度 / 画质 / 播放态 / 小尺寸视觉快照，进程内常驻不落盘），切源打印 `cardSwitch` 命中 / 未命中与「切源 → 首帧」总耗时 `cardSwitch firstFrame`；修正 `playbackVideoId` 与 `firstFrameRendered` 更新顺序导致的占位提前撤下竞态。

**v0.22.5（M24，源码，未发版）**：来源卡片模型——推荐 / 关注 / 热门各自是一张独立卡片（`SourceCardState`：列表含已加载多页、页码、停留视频、离开瞬间画面帧、是否播放）；切走时抓帧并存现场，切回直接按现场恢复，不请求网络、不播虚化占位，画面从离开时那一帧无缝接管（播放器按记住的地址与进度后台续播，首帧就绪后无感切换），离开前暂停则回来仍暂停；旧卡片切换过渡加大视差（0.30 屏宽）并轻微缩小（5%），更像切到另一张卡片。

**v0.22.4（M23.4，源码，未发版）**：手势修正——侧边栏只响应向左拖拽关闭，向右拖拽钳到 0 不再产生位移（卡片不会被右滑带走）；简介 / 评论面板的向右横滑不再横移面板，改为映射为面板纵向**向下**位移（与下拉同一套 1:1 跟手、视频同步下移、动量投射与弹簧回弹/抛出关闭），向左横滑不响应。

**v0.22.3（M23.3，源码，未发版）**：互动小图标按 B 站官方造型重绘（`AppIcons.kt`）——点赞 / 不喜欢改为「独立圆角袖口 + 圆润掌部与拇指」的厚实剪影（线性 / 实心两态），投币改为圆环内官方「币」字符号（顶横 + 中竖 + 向下外撇的拱形），收藏改为饱满圆角五角星（程序化生成 10 顶点并倒圆），新增官方同款右向弯尾实心分享箭头 `AppIcons.Share` 并替换简介页互动行与功能面板里的 Material 分享图标。

**v0.22.2（M23.2，源码，未发版）**：新增自绘「bilibili 风格」BiliFlow 字标 SVG（Baloo 2 ExtraBold 转曲、B 内孔换右向播放三角、i 圆点换双斜杠、整体右倾 10°、可改色 `#FF6699`/`#00AEEC`、可回退底字，交付于 `docs/brand/biliflow-wordmark.svg`），并把该字标用于启动图标——纯白底、极浅灰小电视底纹、中间横跨粉色字标（墨迹宽约 82% 画布）；`tools/generate_launcher_icon.py` 改为读取 `tools/biliflow-wordmark.png` 透明渲染合成各密度图标。

**v0.22.1（M23.1，源码，未发版）**：图标细化——主体放大（电视外框约 68% 宽 / 54% 高，短粗圆头天线，去掉眼睛与微笑，更贴近官方白色版电视形态）；字标改用 Comic Sans Bold 逐字母手写感排版（每字轻微旋转 ±6°、大小 0.96–1.06 倍、上下错位，加描边加粗，宽度约 78% 并横跨电视外框）。

**v0.22.0（M23，源码，未发版）**：重新设计启动图标（参考 B 站白色版图标）——纯白圆角底、极浅灰小电视底纹（天线 / 圆角外框 / 眼睛 / 微笑），B 站粉（#FB7299）粗体字标「BiliFlow」横跨电视中央；同步生成各密度 `ic_launcher` / `ic_launcher_round` / 自适应前景，自适应背景改为纯白；`tools/generate_launcher_icon.py` 重写为 Pillow 2x 超采样绘制。

**v0.21.9（M22.9，源码，未发版）**：评论「最热 / 最新」排序胶囊缩小——字号 11sp → 10.5sp，文字内边距 10×5dp → 8×3dp，容器内边距 2dp → 1.5dp，圆角 14/12dp → 12/10dp。

**v0.21.8（M22.8，源码，未发版）**：移除「简介 / 评论」页签栏下方的 1dp 分隔线，页签胶囊与面板玻璃底直接衔接。

**v0.21.7（M22.7，源码，未发版）**：简介页去掉嵌套玻璃卡片——内容直接铺在面板玻璃底上，仅用留白与 7% 白细分隔线分区，标签 chip 去掉描边；「简介 / 评论」页签选中态改为玻璃胶囊（浅粉染色半透渐变 + 高光边，未选中透明），去掉底部下划线；页签内容统一回到屏幕 16dp 左基线。

**v0.21.6（M22.6，源码，未发版）**：面板 Liquid Glass 化与间距加强——面板底改为半透暖粉深色渐变（顶部 90% → 底部 95%）+ 顶部镜面高光描边，下拉时可透出下方视频；简介卡片、评论排序胶囊、标签 chip 改为半透渐变 + 高光细边玻璃质感；顶部横杠区 26dp → 14dp、页签栏 36dp → 28dp，页签明显上移贴近横杠；评论排序胶囊贴紧页签分隔线（顶部 0dp）、与首条评论间距增至 10dp（列表顶部 4dp）；简介统计区底部 2dp、简介卡顶部 2dp，BV 号与简介内容间距进一步收紧。

**v0.21.5（M22.5，源码，未发版）**：间距微调——评论排序胶囊上方间距再收窄（3dp → 1dp）、与下方第一条评论间距略增（底部 0dp → 5dp）；简介页 BV 号与简介正文 / 标签卡间距缩小（统计区底部 8dp → 5dp、简介卡顶部内边距 8dp → 5dp）。

**v0.21.4（M22.4，源码，未发版）**：简介页与评论区间距、对齐细调——简介内容卡与上方视频信息卡间距缩小（卡片上下外边距 3dp → 2dp、简介卡上下内边距 10dp → 8dp）；评论「最热 / 最新」排序胶囊上方间距缩小（顶部 8dp → 3dp、底部 2dp → 0dp）；简介面板所有内容左对齐到同一 16dp 基线（卡片外边距 12dp + 内边距 4dp，作者头像 / 标题 / 统计 / BV 号 / 简介正文 / 标签 / 合集标题与单集 / 相关推荐标题与卡片封面全部对齐）。

**v0.21.3（M22.3，源码，未发版）**：修复切换「简介 / 评论」页签时视频区域会动一下的问题。`FeedScreen` 原来分别用 `commentFraction` 与 `detailFraction` 两条弹簧进度取 `maxOf`，切页签时一条 1→0、另一条 0→1，过渡中最大值短暂小于 1 导致视频上挤位移回弹；现合并为单一 `sheetFractionState`，目标值只取决于面板是否可见（`showComments || captionExpanded`），切页签不改变目标值，视频区域保持不动、只刷新面板内容。

**v0.21.2（M22.2，源码，未发版）**：合并面板交互与间距细调——「简介 / 评论」页签字号回调到 15sp、上下间距进一步收窄（顶栏 40dp → 36dp、下划线 16×2dp）；评论主楼 / 楼中楼行距与上下留白整体收紧；简介页顶部与卡片间距缩小；合集 / 选集单独成卡并加「合集 / 选集」粉色竖条分区标题；下拉面板时视频随面板纵向位移同步下移（最多回到原位，松手随弹簧回弹 / 抛出）；新增向右横滑关闭面板（跟手右移、松手按位移 / 速度投射关闭或回弹，纵向滚动不受影响）。

**v0.21.1（M22.1，源码，未发版）**：合并面板视觉微调——「简介 | 评论」页签字号 15sp → 13sp、顶栏 46dp → 40dp、下划线 18×3dp → 14×2dp；评论排序胶囊从页签栏移出，改为页签下方独立一行（不再与页签抢同一行）；简介页改为浅底圆角卡片分区（头部信息 / 简介正文 + 标签 / 功能按钮 / 合集选集 / 相关推荐，后者标题加浅粉竖条）；标签 chip 字号 12sp → 11sp、内边距与间距缩小；所有视频发布时间精确到分钟（`MM-dd HH:mm` / `yyyy-MM-dd HH:mm`），「xx人正在看」前统一加圆头 + 圆肩的人头小图标（刷流页左下与简介页统计行共用）。

**v0.21.0（M22）**：视频详情面板与评论面板合并为同一底部面板 `VideoSheet`（删除 `VideoDetailSheet.kt`，`CommentSheet.kt` 重命名为 `VideoSheet.kt`）。顶部居中「简介 | 评论」双页签（选中白色加粗 + 粉色下划线，未选中粉灰；评论页签附评论数），左侧排序胶囊只在评论页签显示，右侧关闭按钮与下拉关闭不变；弹出逻辑不变（双击中央开评论页签、点标题 / 简介 / 展开 / 选集开简介页签、与画质面板互斥、视频上挤弹簧、下拉 / 遮罩 / 返回关闭），配色沿用暖粉近黑底 / 柔白 / 粉灰 / 浅粉强调。简介页签按 B 站视频详情编排：作者行（头像、昵称、粉丝与视频数、关注胶囊）→ 标题与收起箭头 → 播放量 · 弹幕数 · 发布日期 · 正在看人数 → BV 号与「未经作者授权禁止转载」→ 简介正文 → 话题标签 chip → 点赞 / 不喜欢 / 投币 / 收藏 / 分享功能行 → 合集 / 选集（可展开，点击切换分 P 或进入合集刷流）→ 相关推荐（点击接入刷流）。数据层扩展 `VideoDetail` 的 `copyright` 与 `ugc_season`（`seasonId` / `seasonTitle` / `seasonEpisodes`），新增 `ARCHIVE_TAGS` 标签接口与 `SEASON_ARCHIVES` 合集接口及 `CustomFeedSpec.Season`。切页签保留评论数据与滚动位置，切离评论页签才收起键盘与焦点；作者资料 / 标签 / 相关推荐按需加载。

**v0.20.1（M21.1，真机复测修正）**：低端档位不再抓取 `TextureView` 冻结帧（真机实测 1/4 下采样读回仍需 51–95ms，占位统一用降采样封面），预载门控跳过主 Player 当前播放的缓存 key 并从挂起请求中剔除，避免停稳后重复预载正在播放的视频。其余同 v0.20.0。

**v0.20.0（M21）**：低端机播放流畅度降载——按设备内存分级（低 / 中 / 高）限制预载路数（低端最多 1 路，滑动 / fling 期间释放预载 Player），预载仅在主播放器缓冲达标且空闲时启动；冻结帧改为后台线程下采样（中端 1/4、高端 1/2，低端不抓帧）；封面占位与预取按实际显示高度降采样、不再使用 `Size.ORIGINAL`，低 / 中端关闭全屏模糊；`BiliFlowPlayback` 日志输出活跃 Player 数、抓帧耗时与切页到首帧耗时。不改交互、手势、评论区、抽屉与 letterbox。

## 全量版本线（M4–M22）

| 版本 | 里程碑 | 摘要 |
| --- | --- | --- |
| `0.31.1` | M34 | 显示正确性回退：回退 TextureView 消除 SurfaceView HWC 卡帧 / UI 视频分离，强制浅色系统栏图标修复状态栏（未发版） |
| `0.31.0` | M33 | P1/P2 收尾：SurfaceView+PixelCopy、R8+Baseline Profile、首帧全覆盖、非当前页降载、scrubbing/帧率匹配/分级、帧指标与双击爆心（未发版） |
| `0.30.0` | M32 | 帧预算治理：CredentialStore Keystore 解密缓存、摘除整屏 AGSL、玻璃预渲染位图、组合期零动画读取、进度逐帧绘制、角色化 LoadControl 首帧停载、面板门控卸载、fling 速度交接与弹幕后台 prepare（未发版） |
| `0.3.0-m3` | M4 | 功能扩展 |
| `0.4.0` | M5 | 互动与视频详情 |
| `0.5.0` | M6 | 内容广度与连续播放 |
| `0.6.0` | M7 | 个性化与打磨 |
| `0.7.0` | M8 | 页面转场与抖音式评论 |
| `0.7.1` | M8.1 | Apple 流体弹簧物理 |
| `0.8.0` | M9 | 播放页交互与视觉打磨 |
| `0.9.0` | M10 | 评论贴合、图标重绘与接口修正 |
| `0.10.0` | M11 | 整页滑动、移除发现、彩虹猫、浅粉配色 |
| `0.11.0` | M12 | 经典 Nyan Cat 精灵、收窄胶囊、加载时机 |
| `0.12.0` | M13 | 交互一致性、实时同步与返回逻辑 |
| `0.13.0` | M14 | 个人内容卡片列表、切换去大图卡顿、透亮胶囊与 GitHub Actions 在线发版 |
| `0.14.0` | M15 | 抓帧冻结底图的丝滑切换、首屏预取、计数补全与列表去重 |
| `0.15.0` | M16 | 共享媒体缓存预加载、播放会话记忆与个人内容返回入口页 |
| `0.15.1` | M16.1 | 切页黑屏修复、两路预加载与封面预取、个人内容返回侧边栏 |
| `0.16.0` | M17 | 可展开详细简介、发布时间与实时在看人数、B 站官方互动图标与长按点赞一键三连、功能面板精简 |
| `0.17.0` | M18 | 评论区式视频详情底部面板、个人内容无感返回侧边栏与遮挡期真实帧冻结 |
| `0.18.0` | M19 | FeedViewModel 唯一播放归属与 playUrl 缓存、唯一常驻 PlayerView、纯 Kotlin 手势状态机与双击点赞、对齐官方 B 站抽屉 / 历史页过渡 |
| `0.19.0` | M20 | 双击中央改回打开评论区、跨过半页即起播、抽屉橡胶边界与动量投射、手势触感反馈、GitHub Secrets 正式签名发版 |
| `0.20.0` | M21 | 低端机播放降载：设备分级预载上限、滑动暂停预载、后台线程下采样抓帧、封面占位按显示尺寸请求、播放观测日志 |
| `0.20.1` | M21.1 | 低端跳过抓帧改用降采样封面、预载跳过主 Player 当前播放 key（真机复测修正） |
| `0.25.0` | M27 | 突破单 Player：第二路静音预览播放器预解码下一张卡片 + 落定接管；推荐/关注/热门三卡片横向跟手拖动；首帧级占位（MediaMetadataRetriever 预取首帧）；进度条长按帧级精细调节（未发版） |
| `0.26.0` | M28 | 长按进度条帧级胶片预览（缩略图条 + 实时 seek 预览 + 帧号/毫秒）+ 切源并行预取 / 预览层优先接管 / 旧画面垫底不黑屏（未发版） |
| `0.29.0` | M31 | 8gen3 录屏逐帧治理：死待命槽位原地重载 + 就绪即互换（修复 2-3s 慢路径）；互换增加 READY 门禁；HIGH 预载 2→1、待命槽位冷启动错峰加载、空闲图层隐藏且不触发重组；切源 firstFrame 94–163ms（未发版） |
| `0.28.0` | M30 | 三张来源卡片全页常驻：2 个来源待命槽位预解码首帧 + 文案/右侧栏快照，切源动画前完成角色互换（224–319ms）；移除启动加载背后的「圆圈 + B」；关于页版本号同步 BuildConfig.VERSION_NAME |
| `0.27.0` | M29 | 三槽位角色互换（主/预览/保留）+ 会话改绑：切源、翻页、翻回直接互换升级零重载；启动缓存预热、抓帧异步化、首帧预取超时保护（未发版） |
| `0.24.0` | M26 | 上下滑 / 切页动画对齐抖音：布局比例不塌陷（layoutAspect + playUrl 宽高）、共享视频层 1:1 跟手不淡出、占位同构图、切源整页轨道位移与首条 playUrl 预解析（未发版） |
| `0.23.0` | M25 | 切页 / 切源流畅度治理：预载水位双阈值、1/4 抓帧统一、PageCardSnapshot 与全链路可观测日志（未发版） |
| `0.22.5` | M24 | 推荐 / 关注 / 热门改为独立卡片：保存列表、停留视频、画面帧与播放态，切回原样恢复（未发版） |
| `0.22.4` | M23.4 | 侧边栏禁止右滑位移；面板右滑改为向下位移模拟下拉退出（未发版） |
| `0.22.3` | M23.3 | 互动图标按 B 站官方造型重绘：点赞 / 不喜欢 / 投币 / 收藏 / 分享（未发版） |
| `0.22.2` | M23.2 | 自绘 BiliFlow 字标 SVG 并用于启动图标（白底 + 浅灰小电视 + 粉色字标） |
| `0.22.1` | M23.1 | 图标主体放大、电视形态贴近官方白色版、字标改逐字母手写感艺术排版（未发版） |
| `0.22.0` | M23 | 新启动图标：白底 + 浅灰小电视 + B 站粉 BiliFlow 字标（未发版） |
| `0.21.9` | M22.9 | 缩小「最热 / 最新」排序胶囊（未发版） |
| `0.21.8` | M22.8 | 移除页签栏下方分隔线（未发版） |
| `0.21.7` | M22.7 | 简介去掉玻璃卡片改为玻璃底上细分隔线分区；页签选中态改玻璃胶囊并去掉下划线（未发版） |
| `0.21.6` | M22.6 | 面板与卡片 Liquid Glass 化、页签上移贴近横杠、排序胶囊与首条评论间距加大、BV 与简介间距再收紧（未发版） |
| `0.21.5` | M22.5 | 排序胶囊更贴页签、与首条评论间距略增；BV 号与简介内容间距缩小（未发版） |
| `0.21.4` | M22.4 | 简介内容与上方信息间距缩小、排序胶囊上移、简介所有内容左对齐同一 16dp 基线（未发版） |
| `0.21.3` | M22.3 | 合并面板展开进度为单一状态，切换简介 / 评论页签时视频区域保持不动（未发版） |
| `0.21.2` | M22.2 | 页签字号回调 + 间距收窄、评论行距收紧、合集分区卡片、下拉时视频跟手下移、右滑关闭面板（未发版） |
| `0.21.1` | M22.1 | 合并面板视觉微调：小号页签、排序胶囊下移一行、简介卡片分区、标签紧凑、发布时间精确到分钟、人头图标（未发版） |
| `0.21.0` | M22 | 合并视频详情与评论面板为 `VideoSheet`（「简介 / 评论」双页签），简介页按 B 站视频详情编排，新增标签 / 合集 / 选集 / 相关推荐数据 |

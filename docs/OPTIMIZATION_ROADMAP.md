# BiliFlow 性能与动效优化路线图（对标抖音短视频最佳实践）

> 分析日期：2027-01-01　分析对象：v0.29.0（versionCode 46）源码
> 关联文档：[UX_SPEC.md](UX_SPEC.md)（现行硬约束）、[CHANGELOG.md](CHANGELOG.md)、[需求方案.md](需求方案.md)
> 本文是**分析与方案**，不直接改代码；第 4 节给出 UX_SPEC v2 约束修订建议，第 5 节给出按收益/风险排序的落地路线。
>
> **落地状态（2027-01-01，v0.31.0）**：**P0 / P1 / P2 全部完成**，8gen3（Redmi K70 Pro / SM8650 / Android 16 / 120Hz / 1440×3200）真机全场景 `gfxinfo` **janky 0%**、Missed Vsync 0、Slow UI / Slow draw 0。v0.30.0 完成 P0 + 玻璃位图缓存 / 面板门控 / fling 速度交接 / 弹幕后台 prepare，并修复第一根因 **CredentialStore Keystore 同步解密**；v0.31.0 完成 P0-5 收尾（5 个 ExoPlayer 后台构造）、P1-1/1-2 SurfaceView + PixelCopy（API 34+，低版本回退 TextureView）、P1-4 非当前页降载、P1-6 首帧占位全覆盖、P1-7 R8 + Baseline Profile、P2-1 scrubbing 加速、P2-3 解码器实例数/刷新率分级、P2-4 帧率匹配、P2-5 轻量帧指标、P2-6 双击爆心、P2-7 帧预览预生成。详见 `docs/CHANGELOG.md` v0.31.0 与 `docs/需求方案.md` §53。**相对原方案的偏差**：① SurfaceView 已在 v0.31.1 回退为 TextureView（8gen3 / API 36 实测 5 个独立 HWC 层不跟随 Compose alpha/translation，出现卡帧与 UI/视频分离、状态栏异常；相关性优先于 GPU 收益，P1-1 记为「已验证并回退」）；② JankStats 改用自研 `FrameMetricsMonitor`（离线依赖不可用，且按 vsync 去重 + 自适应基线适配 MIUI 合成延迟）；③ Baseline Profile 为手工梳理热路径规则而非 Macrobenchmark 生成；④ P1-3 拆 FeedScreen 未做（当前帧指标已全绿，大重构收益/风险比不划算，列为可选工程债）。

---

## 0. 结论摘要（先看这 6 条）

1. **项目方向是对的，不用换技术栈。** Kotlin + Compose + Media3 +「固定槽位角色互换」在架构上已经具备抖音级前提（预解码下一张、来源三卡片常驻、播放提前、水位门控）。当前离「抖音级」差的不是架构，而是**帧预算执行**与**约束残留**。
2. **最大单一热点：主视频层整屏挂着一张 AGSL 运行时着色器 `RenderEffect`**（`FeedScreen.kt:2376`，Shader 见 `GlassRefractionShader.kt:54-72`）。它在静止播放时对整块 1440×3200 画面每像素做 6 次圆角矩形 SDF + 3 次 `content.eval` 采样，转场开始/结束时又反复挂载/摘除 → 离屏层重建，直接打中「胶囊动画 <30fps」和日常掉帧。
3. **组合期逐帧读取动画状态**：`sheetFraction / pushFraction / drawerFraction` 在 FeedScreen 根部用 `by` 读值（`FeedScreen.kt:2152-2155`），面板/推入/抽屉弹簧每帧都会让**整个 3952 行 FeedScreen 重组**；4096 行里还散落着约 100 个 `remember` 局部状态。这与 UX_SPEC「所有交互状态外置到 ViewModel」自相矛盾。
4. **播放器缓冲没有按角色限流**：5 个槽位用默认 `ExoPlayer.Builder`（默认 `DefaultLoadControl` 上限 50s），只有预载路配了 LoadControl（`PlayerController.kt:165-171` vs `591-603`）。预览/待命槽位静音暂停后仍会往 50s 缓冲，5 路并发拉流 + 5 路解码，抢带宽、抢解码器、抢内存带宽；预载路 8–16s 缓冲（`PlaybackTuning.kt:160-161, 183-184`）也远超抖音最佳实践的 **800KB/条**。
5. **TextureView 是 GPU 负担的来源**：5 个槽位各绑一块全屏 TextureView（`player_texture_view.xml`），每帧由 codec 输出经 GPU 拷贝进 HWUI 图层再参与合成；改用 SurfaceView（API 29+ 由 HWC 直通）可把主/预览两路全屏纹理合成从 GPU 上摘掉。
6. **约束文档需要一次系统性修订**：现行 `UX_SPEC` 里 ①「全屏 AGSL 折射玻璃」②「所有状态外置 ViewModel」③「Material 3 时长表 + 单动效 ≤400ms」与 Apple 弹簧参数并存 ④「单 Player 骨架示例」已经和实现/目标互相打架。第 4 节给出「保留 / 改写 / 降级 / 新增」四类结论。

---

## 1. 项目现状速览（我已读过的部分）

**产品形态**：单 Activity 全 Compose；`VerticalPager` 上下滑整页切换；顶部「推荐 / 关注 / 热门」三张来源卡片横滑 + 胶囊切换；底部合并面板 `VideoSheet`（简介 / 评论）；`DrawerSheet`、`SearchScreen`、`LibraryScreen`、`AccountSheet`、`AuthorSheet`、`QuickActionPanel`。

**播放核心（`player/PlayerController.kt`，1256 行）**

| 机制 | 实现 |
| --- | --- |
| 槽位模型 | App 级单例持有 `SLOT_COUNT = 5` 个固定 `ExoPlayer`：主 / 预览（下一张卡片）/ 保留（上一张）/ 2 个来源待命。低端档 `previewSlots = 0 / standbySlots = 0` |
| 切页 / 切源 | `promotePreviewToMain / promoteReserveToMain / promoteStandbyToMain / promoteAnyToMain` 角色互换，零 `setMediaSource`；互换带 `STATE_READY` 门禁；死待命槽位 `reloadStandby` 原地重载后即刻互换（v0.29） |
| 缓存 | 共享 `SimpleCache`（LRU 256MB）+ 稳定 `cacheKey = bvid_cid_qn`；`warmCache` IO 线程直接写缓存 |
| 预载 | 独立无声预载 `ExoPlayer` 池（低/中/高端 1 路），水位门控：前方缓冲 ≥15s 启动、<5s 停、滑动暂停 |
| 进度 | 200ms ticker 更新 `_progress: StateFlow<PlaybackProgress>` |
| 会话 | `PlaybackService` 监听 `mainSlot`，角色互换后重建 `MediaSession` 改绑新主播放器 |

**UI 核心（`ui/feed/FeedScreen.kt`，3952 行；`VideoSheet.kt`，2367 行）**
- 固定槽位图层：`for (slot in 0 until controller.slotCount)`，每层 `graphicsLayer { translationX/Y, alpha }`，内嵌 `VideoPlayer`（PlayerView + TextureView）。
- 共享视频层跟随 `pagerState.currentPageOffsetFraction`；相邻页用冻结帧 / 首帧级占位；集成了大量 `LaunchedEffect`（加载、预览、预取、互动、弹幕、在线人数…）。
- 视觉：`LiquidGlassSurface`（阴影 + 多层渐变 + 顶光 + 内倒角）、全屏 AGSL 折射、`DanmakuLayer`（Canvas + 离屏合成）、`VideoProgressBar`（含 Nyan Cat 倍速彩蛋、长按帧级胶片预览）。

**已达成（v0.28–v0.29 真机数据，OnePlus 8 / Android 13 / MID 档）**
- 切源 `cardSwitch firstFrame` 94–163ms（v0.28 为 224–319ms）；连续 6 次来源往返全部 `first=true`；
- 竖滑 gfxinfo janky 12.56% → **9.11%**（P95 57 → 48ms）；切源 janky ~**11%**（修复重组风暴前 30.37%）；
- 8gen3 录屏（v0.28）暴露的 2–3s 慢路径已通过 `reloadStandby` + 就绪即互换修复，但**竖滑落定后 0.7–0.9s 空窗**与**胶囊动画 <30fps** 仍待根治；
- 35 项单测通过；`assembleDebug` / `assembleRelease` 正常。

**一个值得正视的工程事实**：这个项目由 AI 多轮迭代而来，文档与代码都出现了「补丁摞补丁」的特征——`FeedScreen.kt` 3952 行、单函数超过 1500 行；`PlayerController.kt` 头部注释仍描述 v0.27 的三槽位；`UX_SPEC` §6 骨架仍是单 Player。继续加功能之前，先把「帧预算」写成约束并补上度量手段，比再调一次参数更值。

---

## 2. 对标：抖音同款短视频最佳实践

### 2.1 火山引擎官方文档要点（[抖音同款短视频最佳实践](https://docs.volcengine.com/docs/video-on-demand/ios-player-short-video-best-practices)，更新于 2026-10）

| 策略 | 官方要点 / 数值 | BiliFlow 现状 | 差距 |
| --- | --- | --- | --- |
| 目标 | 首帧 **100–300ms**，「零首帧」感知 | 切源 94–163ms（已达标）；竖滑落定偶发 0.7–0.9s 空窗 | 竖滑稳定性 |
| 预加载 | 预加载后续 **3–5 条**；单条约 **800KB**；缓冲 **≥15s 启动、<5s 停止** | 15s/5s 阈值已对齐；实际预载缓冲 8–16s（≈数 MB），只预载后 1–2 条 | 单条体积、条数 |
| 预渲染 | 只预渲染**下一条**，首帧当封面；不宜过多 | 预渲染下一条 + 保留上一张 + 2 张来源待命 = 5 路常驻；无「单条 800KB 级」缓冲上限 | 并发解码与带宽 |
| 播放提前 | 手指抬起 / 下页将露出即起播，不等滑停 | 已实现（跨过半页 `playbackPage` 切换） | 已对齐 |
| 异步调用 | 播放器操作异步，不阻塞 UI | `setMediaSource` 等在主线程调用；5 个 ExoPlayer 在单例首次解析时于主线程构造 | 创建与关键路径异步化 |
| 封面图 | 用非黑首帧做封面，避免黑屏 | 首帧级占位 `firstFrames` + 冻结帧 + 封面兜底 | 覆盖率（仅来源首条与已访问条） |

### 2.2 火山引擎文档之外的「抖音级」工程实践（业界共识）

- **手势期间零重组、零布局**：跟手位移全部走 `graphicsLayer` / draw 阶段读状态；动画只在 RenderThread 发生。
- **帧预算**：60Hz 16.7ms、90Hz 11.1ms、120Hz 8.3ms。任何一帧的主线程 / RenderThread 工作超过预算就是一次 jank；旗舰机（1.5K/2K 屏）更敏感。
- **视频渲染与 UI 分层**：SurfaceView 交给 HWC 直通合成；避免整屏离屏图层、整屏 blur/shader、`CompositingStrategy.Offscreen` 大面积使用。
- **解码器是稀缺资源**：按 `MediaCodecInfo.CodecCapabilities.getMaxSupportedInstances()` 控制并发路数；「静音待命」槽位首帧后应**停载**而不是继续缓冲。
- **预载字节预算**：按字节而非按时长限流（短视频单条前 800KB–1.5MB 足以起播）。
- **发布构建**：R8 混淆压缩 + Baseline Profile + ProfileInstaller（首屏/首滑的 AOT 编译，避免首次动画靠 JIT）。
- **帧率匹配**：`setVideoChangeFrameRateStrategy(VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)`，避免 120Hz 屏播 30fps 视频时重复帧抖动。
- **可观测**：`FrameMetrics`/`JankStats` 线上采集 + Macrobenchmark（`FrameTimingMetric`）回归 + Perfetto 追 UI/RenderThread 栈。

---

## 3. 差距诊断（带代码定位）

按一帧的生命周期分四层。每一条都标注证据位置、影响与改法（改法详见第 5 节）。

### 3.1 组合期（Composition，主线程）

| # | 问题 | 证据 | 影响 |
| --- | --- | --- | --- |
| C1 | **根部用 `by` 读取 3 条弹簧进度**：`val pushFraction by pushFractionState` / `drawerFraction` / `sheetFraction`，后续整段 1500+ 行全部处于同一重组作用域 | `FeedScreen.kt:2152-2155` | 面板上滑/下拉、搜索/历史推入、抽屉开合的**每一帧**都会重组整个 FeedScreen；虽然大部分子项状态没变可跳过，但 5 槽位循环、`associate` 分配、VerticalPager 与全部 inline lambda 无法跳过 |
| C2 | `overlayFreezeAlpha`、`sheetDragPx` 在组合期读取并参与 `if` | `FeedScreen.kt:2436`、`2389` | 遮挡冻结淡入淡出、面板拖动每帧触发根作用域重组 |
| C3 | `visualEffectsIdle`（derivedStateOf 读 5 个动画状态）在组合期做 `if` 决定是否挂 RenderEffect | `FeedScreen.kt:1248-1257, 2376` | 每次转场开始/结束各触发一次重组 + 主层离屏层重建；转场首帧卡顿的常见来源 |
| C4 | `progress`（200ms 一次）被页面作用域读取 | `FeedScreen.kt:190, 3100` | 播放时每 200ms 重组当前页整个 overlay（右侧栏、文案、进度条、手势层） |
| C5 | 巨型单函数 + ~100 个 `remember` 局部状态；`currentPage`/`visualPage` 在根部读 `pagerState.currentPage` | `FeedScreen.kt:201-385, 230-237` | 可维护性差；任何一处状态变化都可能扩大重组范围；与 UX_SPEC「状态外置 ViewModel」冲突 |
| C6 | `standbySourceBySlot` 每次重组都 `associate` 分配；每页背景 `Brush.verticalGradient(...)` 每次组合重建 | `FeedScreen.kt:2311, 2485-2492` | 每次重组产生大量临时对象，增加 GC 压力 |
| C7 | 非当前页（`beyondViewportPageCount = 1` 共 3 页）仍完整组合 Liquid Glass 按钮组（阴影 + 4 层渐变 + 径向高光）与手势层 | `FeedScreen.kt:2468-3130` | 竖滑时同时移动 3 页完整 UI + 2 层实时视频，GPU/CPU 都重 |

> 说明：v0.29 已把 `transitionActive` 与 `alpha` 移进 `graphicsLayer` lambda，把切源 janky 从 30% 压回 11%，方向完全正确；C1–C4 是同一类问题的残留。

### 3.2 绘制与 GPU（RenderThread / HWC）

| # | 问题 | 证据 | 影响 |
| --- | --- | --- | --- |
| G1 | **整屏 AGSL 运行时着色器常驻主视频层**：`Modifier.graphicsLayer(clip = true, renderEffect = refractionEffect)` 挂在 `fillMaxSize()` 的主角色容器上；shader 对每个像素计算 6 个圆角矩形 SDF，并做 R/G/B 三次 `content.eval` | `FeedScreen.kt:2376-2378`；`GlassRefractionShader.kt:18-73, 76-85` | ① 主画面每帧被强制走离屏 RenderTarget + 运行时着色器；② 1440×3200 分辨率下这是最贵的单点；③ 转场开始/结束挂载/摘除 RenderEffect → 离屏层重建 → 首/末帧掉帧（胶囊动画启动顿一下的强嫌疑）；④ 持续发热与降频 |
| G2 | 5 个槽位都是全屏 `TextureView`（`surface_type="texture_view"`），含隐藏槽位 | `player_texture_view.xml`；`FeedScreen.kt:2298-2454`；`VideoPlayer.kt` | codec 输出经 GPU 拷贝到 TextureView 的 HWUI 图层；主 + 预览两路同时解码时，全屏纹理写入 + 合成吃掉大量内存带宽；隐藏槽位仍在接收帧（`onSurfaceTextureUpdated` 触发图层更新），GPU 无法真正「省掉」 |
| G3 | 每页约 9 个 `LiquidGlassSurface`（`shadow(16.dp)` + 4 层渐变 + `drawWithContent` 叠加），3 页常驻 ≈ 27 个 | `LiquidGlassSurface` 需 `.shadow` + 多层 `drawRoundRect` | 页面滑动时每个玻璃控件都在重绘；阴影在滚动层里是典型的 RenderThread 开销 |
| G4 | 弹幕层 `CompositingStrategy.Offscreen` + 两次 `DstIn` 整层混合，且 `rememberInfiniteTransition` 在暂停时也持续驱动重绘 | `DanmakuLayer.kt:60-106` | 中等开销；暂停时白耗 GPU 与电量 |
| G5 | 占位渐变的整页 `Brush.verticalGradient` 叠在每一页 | `FeedScreen.kt:2485` | 低开销但每页一层全屏渐变混合，可合并到一处 |

### 3.3 播放器与 IO（解码器 / 网络 / 缓存）

| # | 问题 | 证据 | 影响 |
| --- | --- | --- | --- |
| P1 | **槽位播放器没有角色化 LoadControl**：`ExoPlayer.Builder(appContext).build()` 用默认 50s 缓冲上限；只有预载路配了 8–16s | `PlayerController.kt:165-171`、`591-603` | 预览 / 待命槽位「出首帧后 `pause()`」不会停止加载，会一直缓冲到 50s；5 路槽位 + 1 路预载同时拉流，挤占带宽、磁盘缓存与解码器；竖滑落定空窗很大程度源于预览首帧被抢慢 |
| P2 | 预载路缓冲 8–16s、`warmCache` 单条 1.8MB + 音频 200KB | `PlaybackTuning.kt:160-161,183-184`；`PlayerController.kt:1135-1178` | 相对抖音「单条 800KB」偏大；256MB LRU 被少数几条大缓冲快速轮换 |
| P3 | **5 个 ExoPlayer 在 Koin 单例首次解析时同步构造**（主线程）；`mediaCache: SimpleCache by lazy` 首次访问（建目录 + SQLite）也可能落在主线程 `loadStreams` 路径 | `AppModule.kt:27`；`PlayerController.kt:165-171, 112-118` | 冷启动 / 首次进入刷流的主线程长任务；建议放到后台 Looper 线程创建，缓存提前预热 |
| P4 | 进度由 200ms ticker 驱动 | `PlayerController.kt:1207-1224` | 进度条 5Hz 跳变（抖音是每帧平滑）；同时 5Hz 触发页面重组（C4） |
| P5 | 帧级缩略图用 `MediaMetadataRetriever` 单线程串行，单格 50–100ms | `FrameThumbnailLoader.kt` | 长按 400ms 后要等首格 + 7 格逐步补齐；可接受但可优化（见 P2 路线） |
| P6 | 设备分级只看内存 / lowRam | `PlaybackTuning.kt:100-117` | 8gen3 16GB 与 8gen2 12GB 同属 HIGH；未参考 `maxSupportedInstances`、屏幕分辨率/刷新率 |

### 3.4 构建、启动与手感

| # | 问题 | 证据 | 影响 |
| --- | --- | --- | --- |
| B1 | `release` 未开 R8 / 资源压缩；无 Baseline Profile / ProfileInstaller | `app/build.gradle.kts:43-55` | 首次滑动与首次动画靠 JIT/解释执行；APK 体积偏大（~20MB）；这是「首滑不如抖音顺」的系统性原因之一 |
| B2 | 动画参数双轨：`UX_SPEC §5` Material 时长表 +「单动效 ≤400ms」 vs `IosMotion` Apple 弹簧 `RESPONSE_PAGE = 0.40s / SHEET = 0.30s` | `UX_SPEC.md:70-80`；`IosMotion.kt:50-97` | 规范自相矛盾；不同页面手感不统一，也无法评估「是否超时」 |
| B3 | 上下滑用 `VerticalPager` 默认 fling/snap 参数，未做抖音式调校（未显式设置 `flingBehavior`、`pageSnapDistance`、snap 弹簧） | `FeedScreen.kt:2457-2467` | 惯性落点与吸附节奏与抖音不同；慢拖松手回弹手感依赖默认值 |
| B4 | 双击只有轻震动 + 打开评论，没有抖音式点赞爆心等微交互；点赞/收藏按压只做 0.82 缩放 | `LiquidGlass.kt:100-107` | 「动画质感」层面与抖音的差距（优先级低于帧率） |
| B5 | 竖向翻页时预览层只覆盖 `page + 1`；回滑上一条若不在保留槽位则退回静态占位；来源内翻页后保留槽位会被挤出 | `FeedScreen.kt:1599-1656`；`PlayerController` 角色模型 | 回滑 / 二次切源时偶发首帧慢 |
| B6 | 验收靠 `gfxinfo` 汇总 + 录屏抽帧，缺少逐帧帧时与重组计数 | `docs/CODE_STRUCTURE.md:60-69` | 无法定位「这一帧是谁超的预算」 |

---

## 4. 约束项重新评估（UX_SPEC v2 建议）

原则：**保留真正保护体验的约束，改写自相矛盾或与现状脱节的约束，降级「好看但昂贵」的视觉约束，新增可验收的帧预算约束。**

### 4.1 逐条结论

| 编号 | 现行约束（出处于 `UX_SPEC.md`） | 结论 | 理由 | 建议新表述 |
| --- | --- | --- | --- | --- |
| K1 | §1 技术栈：Kotlin + Compose + Media3 + OkHttp/Coil/Room/Koin | **保留 + 补充** | 选型正确，无结构性问题 | 补充：视频画面渲染目标为 **SurfaceView（API 29+）**，低版本回退 TextureView；release 开启 R8 + Baseline Profile |
| K2 | §2.1「5 个固定物理槽位，运行期绝不重建」；低端只用前 3 个、`previewSlots / standbySlots = 0` | **保留核心，改写低端策略** | 角色互换是抖音级切源的关键，必须保留。但低端「仅主槽位」体验断档；且槽位创建线程、缓冲上限未约束 | 改写为：① 槽位实例运行期不重建，**在后台线程创建**；② 每槽位必须有**角色化 LoadControl**（主：上限 ≤15s；预览/待命：≤2s 或 ≤1.5MB 当量，**首帧后停载**）；③ 低端档改为「主 + 1 预览（首帧后停载，不常驻解码）+ 0 待命 + 0 独立预载」——总 ExoPlayer 数仍为 2，但体验远好于 0 预览 |
| K3 | §2.2 切页/切源角色互换优先，不可用才回退主槽位重载 | **保留** | v0.29 已修掉死槽位慢路径 | 补充：「互换只允许升级已渲染首帧的槽位；互换后旧主槽位带帧转为待命并**停止加载**」 |
| K4 | §2.3 `playUrl` 按 `bvid_cid_qn` 缓存 | **保留** | 无需改动 | 补充 CDN URL 过期时原槽位 `reloadStandby` 的既有语义 |
| K5 | §2.4「所有交互状态外置到 `FeedViewModel`；Composable 只读状态、只发事件」 | **改写** | 现状 3952 行 FeedScreen 内有约 100 个局部 `remember`，与约束严重脱节；一刀切外置成本高、收益低。真正导致掉帧的不是状态放哪，而是**组合期读了逐帧变化的状态** | 改写为两条：① 播放 / 路由 / 数据状态归 `ViewModel` / `PlayerController`；视图局部状态允许留在**最小 Composable 作用域**；② **帧隔离硬约束**：任何逐帧变化的动画值、滚动偏移、播放进度，只允许在 `graphicsLayer {}` / `drawWithContent {}` / `Canvas` 绘制 lambda 中读取；组合期禁止读取。单文件上限与拆分清单写入 `CODE_STRUCTURE.md` |
| K6 | §2.5 手势阈值与状态迁移为纯 Kotlin 类 | **保留 + 补充** | 方向好，已有单测 | 补充：跟手位移只允许写 `graphicsLayer` 属性；松手必须把速度交接给弹簧（`Animatable.animateTo(..., initialVelocity = ...)` 或 `AnchoredDraggable`），不做「先停住再播动画」 |
| K7 | §2.6 `VerticalPager beyondBoundsPageCount = 1` | **保留（修正属性名）** | 属性实际名为 `beyondViewportPageCount` | 补充：翻页吸附参数（`PagerSnapDistance.atMost(1)`、snap 弹簧、速度阈值）统一放 `IosMotion`，可单测 |
| K8 | §2.7 `onDestroy` 是唯一释放点 | **保留** | 无问题 | — |
| K9 | §3 播放策略表「预加载 3–5 条 / 800KB / 15s 起 5s 停 / 预渲染下一条」 | **保留为硬指标，补齐未落地部分** | 阈值已对齐但缓冲字节与条数未对齐 | 写成可验收数字：① 非主槽位单条缓冲上限 **≤ 1.5MB 或 ≤2s**；② 主槽位缓冲上限 ≤15s；③ 预载条数按档位（MID 2 / HIGH 3），每条仅前 **800KB–1.5MB**；④ 预渲染仅「下一张 + 上一张 + 两张来源首帧」，**禁止对更多视频做完整解码渲染** |
| K10 | §3「封面图：非黑首帧当封面」 | **保留 + 强化** | 2026-12 8gen3 录屏里竖滑落定仍有 0.7–0.9s 深色空窗 | 强化：`page+1`、`page+2` 在进入页面后立即后台抓 360px 首帧图（≤3s 超时），保证任何一页落定瞬间都有首帧级画面，不允许出现「只有深色渐变」的页面 |
| K11 | §4 手势规范 | **保留** | 已通过大量单测 | 补充：手势跟手只走图层属性；手势处理期间禁止分配大对象 / 禁止同步 binder 调用（抓帧、`setMediaSource` 等） |
| K12 | §5 动效规范：Material 时长表 +「单动效 ≤400ms」 | **废除，改为统一 Token 表** | 与 `IosMotion` Apple 弹簧 `response 0.40s / 0.30s` 矛盾；弹簧无固定「时长」，「400ms」既无法度量也无法遵守 | 用「响应时间 + 阻尼比 + 是否可中断 + 是否交接速度」描述：**来源横滑 / 整页推入** `spring(response 0.32s, damping 0.9)`；**底部面板** `spring(0.30s, 0.85)`；**同层切换** `spring(0.25s, 0.9)`；**微交互** 120–250ms；**退出比进入快**。并加一条硬约束：**动画期间零重组、零布局、零 RenderEffect 挂载/摘除** |
| K13 | 视觉约定：全屏 Liquid Glass + AGSL 边缘折射 | **降级** | G1：整屏运行时着色器是当前最大 GPU 热点；且 SurfaceView 后无法对视频像素做背景采样 | 降级为：折射着色器**禁止作用于视频层或任何全屏图层**，仅允许用于非视频背景的小面积控件；视频之上的玻璃按钮改为「半透明渐变 + rim 高光」的静态材质，**不加投影**（`shadow` 仅保留在底部面板等小面积表面） |
| K14 | §6 参考骨架（单 ExoPlayer、Pager 内无 PlayerView） | **重写** | 与 v0.27+ 实现完全不符，继续保留会误导后续 AI 迭代 | 替换为 v2 骨架：5 槽位后台创建 + 角色互换 + 图层只在 `graphicsLayer` 里读状态 + 进度只在下游读 |
| K15 | §7 验收清单（功能项） | **保留 + 新增帧指标** | 目前只有功能验收，没有帧率门槛 | 新增：竖滑 / 切源 / 面板开合 gfxinfo **janky < 3%**、P95 ≤ 1.5×刷新周期、P99 ≤ 2×；转场期间每帧主线程任务 < 8ms；首帧 P50 ≤ 200ms / P90 ≤ 400ms；组合计数（debug）动画期间每帧 0 次根重组 |
| K16 | **新增**：帧预算与构建约束 | 新增 | B1 / G1 的直接对策 | ① 禁止新增全屏 `RenderEffect` / `blur` / `CompositingStrategy.Offscreen`（面积 > 20% 屏需评审）；② 5 个槽位中同时渲染视频的 ≤ 2 路（主 + 预览/待命过渡期），其余 alpha=0 且不接收新帧（SurfaceView 天然满足）；③ release 必须开启 R8 + Baseline Profile，任何新增动效必须附改前/改后 `gfxinfo` 或 Perfetto 数据 |
| K17 | **新增**：测量工具链 | 新增 | B6 | 建立 `benchmark` 模块（Macrobenchmark `FrameTimingMetric` + `CompilationMode.Full/None` 对比），并在 debug 开启 Compose 重组计数 / 帧耗时浮层 |

### 4.2 哪些约束「不要动」

- 15s / 5s 预载水位阈值（已对齐抖音）；
- 固定槽位 + 角色互换 + READY 门禁（这是项目最值钱的架构资产）；
- 播放提前（跨过半页即切 `playbackPage`）；
- 纯 Kotlin 手势状态机 + 单测；
- 首帧占位以 `onRenderedFirstFrame` 为准、`Shutter = TRANSPARENT`。

### 4.3 哪些约束「必须让路」

- **「全屏 AGSL 折射玻璃」让路于帧率**：它的美学价值集中在玻璃边缘窄带，却把整屏视频拖进运行时着色器。改为静态材质 + 局部高光，肉眼差异很小，GPU 收益是数量级的。
- **「所有状态外置 ViewModel」让路于帧隔离**：外置不是目的，帧内不做多余工作才是。
- **「5 路全量实时解码」让路于字节预算**：待命 / 预览槽位只保留「首帧已解码」这一件事，不保留 50s 缓冲。

---

## 5. 优化路线图

按「收益 × 确定性 ÷ 改动风险」排序。P0 是本周就能做、风险低、直接改善动画流畅度的项。

### P0 — 帧预算治理（预计收益最大、改动集中在 FeedScreen / PlayerController）

| 项 | 做法 | 涉及文件 | 预期收益 | 风险 |
| --- | --- | --- | --- | --- |
| P0-1 摘掉整屏 AGSL 折射 | 删除主层 `Modifier.graphicsLayer(clip=true, renderEffect=refractionEffect)`；`LiquidGlassSurface` 去掉 `.shadow(16.dp)`（视频之上）；`GlassRefractionShader.kt` 标记弃用或仅保留给非视频背景的小组件；`glassRects` / `updateGlassRect` / `visualEffectsIdle` 的 shader 门控随之简化 | `FeedScreen.kt:1190,1248-1257,1324-1330,2145-2149,2375-2379`；`LiquidGlass.kt` | 主画面从「离屏 + 运行时着色器」回到直通合成；消除转场挂/摘 RenderEffect 的首帧卡顿；8gen3「胶囊 <30fps」的最大嫌疑被去掉 | 低（纯删除/简化，视觉只少一层边缘折射） |
| P0-2 组合期零动画读取 | ① 删除 `2152-2155` 的 `by` 读值，改为在各自 `graphicsLayer {}` / `drawWithContent {}` 里直接读 `xxxState.value`；② 根 Box 的 scale/translationX 移进 `graphicsLayer` lambda；③ `overlayFreezeAlpha`、`sheetDragPx`、`sheetFraction` 的 `if` 判断全部移入 `graphicsLayer` lambda；④ `DanmakuLayer` 的 `alpha` 同样保持在 lambda 内 | `FeedScreen.kt:2152-2155,2222-2234,2385-2395,2436-2447,2506-2510,2527-2530,3058-3125,3231` | 面板/抽屉/推入/切源动画期间根作用域 **0 重组**；消除逐帧重组带来的分配与 GC | 低 |
| P0-3 进度只给进度条 | `progress` 不再经 FeedScreen 透传：`VideoProgressBar` 直接接收 `controller`（或 `State<PlaybackProgress>` + `currentPosition()` 取值器），在 `Canvas` 的 draw lambda 里读；用 `withFrameNanos` 驱动每帧重绘（替代 200ms ticker 的 UI 侧消费），暂停时停止驱动；`controller.syncProgress()` 降频为 500ms 仅服务于日志/记忆 | `FeedScreen.kt:190,3100`；`VideoProgressBar.kt:90-135`；`PlayerController.kt:1207-1224` | 进度条 60/120fps 平滑（对齐抖音）；页面外层 5Hz 重组消失 | 低 |
| P0-4 槽位角色化 LoadControl + 首帧后停载 | 主槽位：`DefaultLoadControl(min 2s, max 12–15s, bufferForPlayback 1.5s, afterRebuffer 3s)`；预览/待命：`max ≤ 2s`（或自定义 `LoadControl` 在 `playWhenReady=false` 时返回 `false` 停止加载），首帧回调 `pause()` 后不再续载；预载路 `preloadMaxBufferMs` 从 8–16s 降到 **1.5–2s**（≈800KB–1.5MB）；`warmCache` 单条上限 1.8MB → **1MB** | `PlayerController.kt:165-171,591-603,1135-1178`；`PlaybackTuning.kt:136-137,160-161,183-184` + `PlaybackTuningTest` | 5 路并发拉流 → 1 主 + 短缓冲；预览首帧不再被抢带宽；磁盘缓存不被大缓冲刷掉；发热与降频改善 | 中低（需实测起播是否变慢；可先只改 HIGH 档对比） |
| P0-5 播放器 / 缓存在后台线程创建 | 5 个 `ExoPlayer` 改在 `HandlerThread` Looper 上创建（`Builder.setLooper`）；`SimpleCache` 改为应用启动即 `scope.launch(Dispatchers.IO)` 预热，`loadStreams` 前确保初始化完成（或 `by lazy` 改为 `CompletableDeferred`） | `PlayerController.kt:112-118,165-171`；`AppLifecycle`/`BiliFlowApplication.kt` | 冷启动与首次进播放页主线程长任务消失 | 中（线程切换需回归 MediaSession / 回调线程；Media3 支持 `setLooper`） |

### P1 — 渲染架构与手感（达到「抖音级」的关键一跳）

| 项 | 做法 | 涉及文件 | 预期收益 | 风险 |
| --- | --- | --- | --- | --- |
| P1-1 SurfaceView + PixelCopy | `player_texture_view.xml` 改为 `surface_view`（`app:surface_type="surface_view"`），`PlayerView` 设 `setKeepContentOnPlayerReset(true)` 减少重载黑帧；抓帧从 `TextureView.getBitmap` 换 `PixelCopy.request(surfaceView, …)`（API 26+ 可用，回调式，<15ms）；**API < 29 回退 TextureView**（旧系统上 SurfaceView 在滚动容器中位置同步有 1 帧滞后） | `player_texture_view.xml`；`VideoPlayer.kt`；`FeedScreen.kt` 抓帧函数（`captureCurrentFrame` 等） | 主/预览两路全屏纹理合成从 GPU 移交给 HWC；每帧省 GB/s 级带宽；隐藏槽位零合成成本；温控更好 | 中（需真机回归裁剪/圆角/缩放/画中画/抓帧；与 P0-1 配套，因为去掉视频层折射后不再需要 TextureView） |
| P1-2 SurfaceView 后同时渲染路数上限 | 保证「主 + 至多 1 路过渡层」alpha>0；待命 / 保留层在空闲时 `visibility = GONE` 或 alpha=0 且不参与 draw | `FeedScreen.kt:2343-2374` | GPU 合成层数从 3–4 降到 2 | 低 |
| P1-3 拆 FeedScreen | 先「止血版拆分」：把顶层代码按职责抽成 `FeedRoute`（状态与 effect）/ `SlotLayerStack` / `FeedPager` / `PageOverlay`（右侧栏、文案、进度条、弹幕）/ `TopBar` / `SourceCardLayer` / `SheetHost`，每个子组件参数用 `@Immutable data class` + `remember` 过的稳定 lambda；`PageOverlay` 内按 `likedIds` 的 `derivedStateOf` 订阅，避免「点赞一次重组整页」 | `FeedScreen.kt`（拆成 6–8 个文件） | 重组范围从「整屏」收敛到「控件」；为后续任何动效优化提供地基；AI 迭代更不易引入新热点 | 中高（纯重构，需逐屏回归 + 单测；建议在 P0 全部落地、指标留底后做） |
| P1-4 非当前页降载 | 非 `visualPage` 的页面：控件不画 `shadow`、不画玻璃多层渐变（用一个纯 `Color` 占位或 `drawWithCache` 预录 `Picture`）；只保留手势层 + 占位 | `LiquidGlass.kt`；`FeedScreen.kt:2468-3130` | 竖滑时同时移动的「重 UI」从 3 页降到 1 页 | 低中 |
| P1-5 竖向翻页手感调校 | 显式 `flingBehavior = PagerDefaults.flingBehavior(state, pagerSnapDistance = PagerSnapDistance.atMost(1), snapAnimationSpec = spring(0.28s, damping 0.9), decelerationSpec = …)`；来源横滑改为 `AnchoredDraggable`（或继续手写但在松手时把速度传入 `animateTo(initialVelocity = …)`），保证「松手速度 → 动画初始速度」连续 | `FeedScreen.kt:679-739,2457-2467`；`IosMotion.kt` | 上下滑落定更干脆、不粘；切换可打断、速度不丢 | 低中（参数需真机对比录屏微调） |
| P1-6 首帧占位全覆盖 | 进入一页后立刻对 `page+1`、`page+2` 后台抓 360px 首帧（复用 `FrameThumbnailLoader`，并发 2、超时 2.6s 保留）；相邻页 / 切源 / 回滑占位优先首帧图；预览槽位首帧就绪前，页内显示首帧图而不是深色渐变 | `FeedScreen.kt:411-431,2535-2566`；`FrameThumbnailLoader.kt` | 消除 8gen3 录屏中「竖滑落定 0.7–0.9s 深色空窗」 | 低 |
| P1-7 发布构建与启动 | release 开启 `isMinifyEnabled = true` + `shrinkResources = true` + 必要 keep 规则；接入 `androidx.profileinstaller` 与 Macrobenchmark 生成 Baseline Profile（冷启动 + 首滑 + 切源）；`benchmark` 模块加 `FrameTimingMetric` 用例 | `app/build.gradle.kts:43-55`；新增 `benchmark/`、`baseline-prof.txt` | 首次启动/首滑靠 AOT 而非 JIT；APK 体积下降；动画首帧更稳 | 中（R8 需回归 Room/Koin/OkHttp/Coil 反射；Profile 需真机跑生成） |
| P1-8 冷启动首屏 | 启动时并行：首屏 playUrl、首条首帧图、来源待命（已错峰）；`PlayerController` 构造移出主线程后，`FeedScreen` 首帧先出骨架，不再等 Koin 解析 PlaybackService | `AppModule.kt`；`MainActivity.kt`；`FeedScreen.kt:1800+` | 冷启动 TTFF 改善 | 中 |

### P2 — 体验细化与持续工程化

| 项 | 做法 | 收益 |
| --- | --- | --- |
| P2-1 进度条拖动加速 | 拖动 / 精细模式期间 `player.setScrubbingModeParams(...)`（Media3 1.11 支持）+ `SeekParameters.CLOSEST_SYNC`，松手后再精确 seek 一次 | 长按帧级预览跟手更顺、seek 等待更短 |
| P2-2 弹幕暂停即停 | `DanmakuLayer` 用 `withFrameNanos` 在播放中逐帧驱动，暂停时不调度；去掉常驻 `rememberInfiniteTransition`；在不透明区域允许时取消 `Offscreen`（例如先画一个半透明底色代替 DstIn 双遮罩） | 省电、少一层离屏混合 |
| P2-3 设备分级升级 | 分级输入加入：屏幕分辨率 / 刷新率、`MediaCodecList` 的 `maxSupportedInstances`、是否支持 `SurfaceView` 同步合成（API≥29）；同时把档位写入日志与设置页可切换（已有 `preload_tier_override`） | 高端机敢开更多预载，中低端不硬撑 |
| P2-4 帧率匹配 | 主槽位 `setVideoChangeFrameRateStrategy(ONLY_IF_SEAMLESS)`；120Hz 屏上避免 30fps 源重复帧 | 高刷屏观感更稳 |
| P2-5 线上帧指标 | 接入 `androidx.metrics:metrics-performance` 的 `JankStats`，在 `BiliFlowPlayback` 同 tag 下按页面/动作记录 jank 帧时长与状态（滑动 / 切源 / 面板 / 静止播放），只在 debug 或采样开关打开时上报 | 有数据说话，回归可量化 |
| P2-6 微交互对齐抖音 | 双击评论/点赞的「爆心/粒子」、关注按钮状态弹跳、分享面板弹簧、评论面板跟手回弹统一走 `IosMotion` token，并约定单个微动效 ≤ 250ms、全部 `graphicsLayer` 实现（缩放/透明度），不触发布局 | 「动画质感」补齐，且不牺牲帧率 |
| P2-7 帧级预览预生成 | 长按前 300ms 预测用户可能长按进度条？不现实；改为进入页面后在后台以低优先级预取当前时间点 ±4s 的 7 格缩略图（复用同一 retriever，限 1 并发） | 长按即出胶片，不等 100–700ms |

---

## 6. 验收与度量方案

### 6.1 指标目标（写入 UX_SPEC §7）

| 场景 | 指标 | 目标 | 现状基线（OnePlus 8 / Android 13 / MID） |
| --- | --- | --- | --- |
| 上下滑 5 次 | `gfxinfo` janky 帧占比 | **< 3%** | 9.11% |
| 上下滑 | 帧耗时 P95 / P99 | ≤ 1.5× / ≤ 2× 刷新周期 | P95 48ms（60Hz 约 2.9×） |
| 切源（胶囊 / 横滑） | janky 帧占比 | **< 3%** | ~11% |
| 切源 | 动画期间 compose 根重组帧数 | **0** | 未知（待测） |
| 切源 | `cardSwitch firstFrame` P50 / P90 | ≤ 120ms / ≤ 250ms | 94–163ms |
| 竖滑落定 | 无画面空窗 | **0 帧** | 8gen3 录屏 0.7–0.9s |
| 长按 / 面板 / 抽屉 | janky 帧占比 | < 5% | 未单独统计 |
| 静止播放（主画面） | GPU 额外负载 | 无整屏 shader | 整屏 AGSL 运行中 |
| 冷启动 | 首帧可见 | < 1.2s（中端） | 未统计 |
| 连续滑 10 条 | 活跃解码器 / 原生内存 | ≤ 3 路稳定 / 不持续上涨 | players=2~6 看档位 |

> 帧预算参考：60Hz 16.7ms、90Hz 11.1ms、120Hz 8.3ms。目标是**任何交互帧不超 2 个 vsync，P99 不超 3 个**。

### 6.2 工具链（补齐 B6）

1. **`adb shell dumpsys gfxinfo <pkg> framestats reset`**：逐帧 `IntendedVsync / Vsync / Input / Animation / Measure / Layout / Draw / Sync / Command / Swap` 九段时间，定位是 UI 线程、RenderThread 还是 GPU。
2. **Perfetto（System Trace）**：抓滑动 / 切源 5s，开 `sched`、`freq`、`binder_driver`、`mm_event`、`compose` 轨迹，看 UI/RenderThread 栈与 GPU 频率。
3. **Macrobenchmark**（新增 `benchmark` 模块）：`FrameTimingMetric` 跑「冷启动 → 进入 Feed → 连续 10 次竖向翻页 → 3 次来源切换 → 打开/关闭面板」，`CompilationMode.Full()` 与 `None()` 各跑一次对比 Baseline Profile 收益。
4. **JankStats / FrameMetrics**（应用内）：只在 debug 构建启用的悬浮层，实时显示最近 60 帧耗时柱状图与「当前是否在动画中」。
5. **Compose 重组计数**：debug 构建开启重组高亮 / 计数器（或临时 `SideEffect` 计数），专门验证「切源 / 面板动画期间根重组 = 0」。
6. **`adb shell dumpsys media.codec`**：对照日志 `players=` 与解码器实例数，验证待命槽位首帧后是否真的停载（P0-4）。

### 6.3 落地顺序建议（版本线）

- **v0.30.0（帧预算止血）**：P0-1 → P0-2 → P0-3 → P0-4 → P0-5。改动集中在现有文件，不动 UI 布局语义。验收：两份 gfxinfo（OnePlus 8 + 8gen3 录屏 / adb 任选其一）前后对比 + 35 项单测。
- **v0.31.0（渲染与构建）**：P1-1 → P1-2 → P1-4 → P1-6 → P1-7 → P1-8。验收：SurfaceView 回归清单（裁剪、圆角、缩放、画中画、抓帧、弹幕位置、竖滑/切源录屏逐帧）。
- **v0.32.0（结构与手感）**：P1-3 拆分 → P1-5 手感调校 → P2 各项。验收：拆完后每个动效都附前后指标；`CODE_STRUCTURE.md` 更新文件职责与上限。

---

## 7. 风险与取舍

1. **SurfaceView 与「视频上做真实折射玻璃」不可兼得**：SurfaceView 由 HWC 独立合成，Compose 无法采样其像素。取舍是去掉视频层折射，换来主/预览两路从 GPU 合成里退出——这个交换对「抖音级流畅」是明确划算的。
2. **SurfaceView 在 API 26–28 的滚动滞后**：旧系统上 SurfaceView 跟随滚动容器可能落后 1 帧，因此按 API 29 分界回退 TextureView，并在低版本继续关闭 shader（P0-1 已经无条件关闭）。
3. **5 槽位与解码器的平衡**：P0-4 之后待命/预览「首帧即停载」，但仍持有已解码 Surface；如果某些机型 `maxSupportedInstances` 紧张，可让待命槽位在首帧后 `clearSlot` 仅保留首帧图 + 缓存预热，切源瞬间再 `previewStreams` 接管（退化为 v0.27 路径），不会回退到主槽位重载。
4. **拆 FeedScreen 的回归成本**：3900 行单函数拆 6–8 个子文件需要按页面清点行为（返回栈、来源横滑、面板、弹幕、进度条、画质面板、手势层），建议在 P0/P1-1 指标落袋后再做，避免「一次性大重构」淹没性能收益。
5. **P0-4 降缓冲可能影响弱网起播**：1.5–2s 的预读对 4G/弱网可能不够一次解码喂饱，保留 `bufferForPlayback 1.5s / afterRebuffer 3s`，并在设置页「预载强度」之外给一个高级开关（不暴露给普通用户）。
6. **R8 与反射**：项目使用 Koin（运行期 DSL，一般无需 keep）、Room（生成代码）、OkHttp/Coil（有 consumer rules）、org.json（无反射），风险主要在 `BiliFeedRepository` 的 JSON 手工解析与 BuildConfig 读取，开启后跑一遍全链路冒烟即可。

---

## 8. 一句话总结

BiliFlow 已经把抖音的结构抄对了（预解码 + 角色互换 + 来源常驻 + 播放提前 + 15s/5s 水位），下一步的核心不是再加一个动效，而是**把「动画期间零重组、零整屏 shader、零多余解码缓冲、SurfaceView 直通、R8 + Baseline Profile」五件事做成约束并用帧指标验收**。做到这五点，竖滑与切源的 gfxinfo janky 有把握从 9–11% 压到 3% 以内，面板/胶囊动画达到与抖音同一档的顺滑度；之后才轮到爆心之类的微交互去拉高「质感」。

---

## 附：本次分析读取的源码范围

- `app/build.gradle.kts`、`settings.gradle.kts`
- `MainActivity.kt`、`BiliFlowApplication.kt`、`di/AppModule.kt`
- `player/PlayerController.kt`、`player/PlaybackTuning.kt`、`player/PlaybackService.kt`、`player/VideoPlayer.kt`、`res/layout/player_texture_view.xml`
- `ui/theme/IosMotion.kt`、`ui/components/LiquidGlass.kt`、`ui/components/GlassRefractionShader.kt`、`ui/components/DanmakuLayer.kt`、`ui/components/VideoProgressBar.kt`、`ui/components/PlayerFeedback.kt`
- `ui/feed/FeedScreen.kt`（状态声明、来源横滑、加载/预览 effect、槽位图层、页面结构、顶栏胶囊）、`ui/feed/FeedViewModel.kt`、`ui/feed/VideoSheet.kt`（结构扫描）
- 文档：`README.md`、`docs/UX_SPEC.md`、`docs/CODE_STRUCTURE.md`、`docs/CHANGELOG.md`、`docs/FEATURES.md`、`docs/需求方案.md`（§45–§51）、`.workbuddy/memory/2027-01-01.md`
- 外部参考：[火山引擎「抖音同款短视频最佳实践」](https://docs.volcengine.com/docs/video-on-demand/ios-player-short-video-best-practices)

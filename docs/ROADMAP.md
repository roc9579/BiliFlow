# 优化路线（ROADMAP）

> 主线 = 直接服务「刷起来和抖音一样流畅 + 播放画面正常」；支线 = 工程化与体验上限。
> 规矩见 [UX_SPEC.md](UX_SPEC.md) §4：动手前复述需求，收尾后更新本文档。
> 自动化验收数据见 [docs/verification/](verification/)（装机实测报告 + 截图）。

---

## 0. 当前基线（v0.33.0，8gen3 / Redmi K70 Pro / 120Hz / 1440×3200）

| 指标 | 数值 | 来源 |
| --- | --- | --- |
| 视频渲染容器 | **SurfaceView 直通合成**（SlotVideoStage 原生容器，M-3 落地） | 代码 |
| 快速竖滑 gfxinfo | janky 0.00%，P90/P95/P99 14/30/105ms，GPU P95 7ms | 自动化验收 |
| 反复左右切源 gfxinfo | janky 0.00%，P95 17ms | 自动化验收 |
| 稳态切源 → 首帧 | **65–86ms**，6/6 命中待命槽位零重载 | 自动化验收 |
| 滑动同步性 | 滑动进行中视频与 UI 严格同步（无分离 / 残帧） | m3_swipe_mid*.jpg 截图 |
| PixelCopy 抓帧 | ok=true，48–58ms（冻结帧链路可用） | logcat |
| 冷启 TotalTime / 首帧 | 198–241ms / 1129–1281ms | 自动化验收 |
| APK | ~5.4MB（R8 + Baseline Profile） | 构建 |

---

## 0.5 「主 + 预渲染」方案评估（goal 问题：是否更稳定、要不要对齐）

**结论：不需要对齐，维持 5 槽位方案；抖音方案是我们方案的严格子集。**

- 抖音「主 + 预渲染」= 1 个常驻主播放器 + 1 个预渲染播放器（预解码下一条到首帧即停载），常驻实例 2 路。它的稳定性优势本质是「解码器并发路数少」。
- 我们的 5 槽位包含完全等价的组件：预览槽位 = 抖音的预渲染播放器（预解码下一张卡片首帧后静音暂停、缓冲上限 2s 立即停载）；保留 / 待命槽位额外服务「翻回上一条」与「多来源卡片切换」——这是抖音没有的交互，属于用并发换体验的主动选择。
- 稳定性实证：8gen3 上 6 路并发（5 槽位 + 1 预载）连续快滑 + 反复切源 janky 0%、soak 无泄漏、解码器无错误；低端机 `DeviceTuning` 自动降级为单槽位 = 抖音方案的严格子集（LOW 档 previewSlots=0、standbySlots=0）。
- 唯一风险点（待命槽位 URL 过期 MISS）已有 `reloadStandby` 原槽位重载兜底（实测 758–774ms 兜底路径可用）。
- 若未来在中端机发现 6 路并发不稳，退路就是关闭待命槽位（standbySlots=0），一行配置回到抖音形态——不需要架构迁移。

---

## 1. 与抖音的差距分析（v0.32.0 更新）

| 维度 | 抖音做法 | BiliFlow 现状 | 评估 |
| --- | --- | --- | --- |
| 预渲染 / 零重载切换 | 主 + 预渲染（2 路） | 5 固定槽位角色互换 + 1 预载路 | **已对齐**（见 §0.5，能力超集） |
| 播放提前 | 跨半页即起播 | 跨半页推进播放目标 + 预览槽位起播 | **已对齐** |
| UI 流畅度 | 原生 View + Choreographer | Compose 帧隔离 + graphicsLayer，实测 janky 0.00% | **数字层面已对齐** |
| 切源首帧 | ~100ms 级 | **52–65ms**（预连接 + 待命槽位） | **已对齐** |
| 视频合成 | SurfaceView 直通 HWC | **SurfaceView 直通合成（SlotVideoStage 原生容器）** | **已对齐**（v0.33.0 落地） |
| 首帧速度 | 100–300ms（自研 CDN 调度） | 冷启 1129–1281ms（新装）；重启命中磁盘缓存跳过 playUrl 解析 | M-2 已做预连接 + 磁盘缓存，剩余差距主要在 CDN 调度（自研内核才有的能力，不追） |
| Baseline Profile | 宏基准自动生成 | `:benchmark` Macrobenchmark module（BaselineProfileRule 采集 → merge 脚本合并） | **已工具化**（S-1） |
| 长会话稳定性 | 专业 soak | ≥30 分钟自动化 soak（`tools/acceptance.py --soak-min 32`） | **已工具化**（S-2） |
| 解码器复用 | 共享解码器池 | 5 个 ExoPlayer 各自 MediaCodec 实例 | 槽位常驻已等效「不重建」，无需改动 |

**结论：UI 流畅度、切源首帧、视频合成路径均已对齐抖音；剩余不可追的只有自研 CDN 调度与内核级优化。**

---

## 2. 主线（对齐抖音体验）

- **M-1 残帧与反复切源卡顿治理** —— ✅ v0.31.2 完成（fling 跨半页推进播放目标、撤切源残留底图、firstFrames LRU 上限、URL 映射上限）。
- **M-2 首帧链路提速** —— ✅ v0.32.0 完成：
  1. CDN 预连接：播放器数据源切换为 `media3-datasource-okhttp`，与 API 客户端共享 OkHttp 连接池；playUrl 解析成功后立即对视频 / 音频 CDN 发起 Range 预连接（DNS+TCP+TLS 进池，播放器首次请求直接复用）；
  2. DNS 预解析：由预连接涵盖（连接池内 DNS 已解析）；
  3. playUrl 跨会话磁盘缓存：独立 prefs（TTL 45 分钟，上限 32 条，起播失败按 bvid 整组失效重解析）。
- **M-3 视频层直通合成** —— ✅ v0.33.0 落地整合完成：
  - 探针（v0.32.0）：原生 View 层级下位置 / alpha / visibility 三项能力全部可用，确认 v0.31.0 失败根因是「Compose graphicsLayer 的 RenderNode 属性不传播到 HWC 层」；
  - 落地（v0.33.0）：新增 `player/SlotVideoStage.kt`——5 个固定槽位 PlayerView（SurfaceView）收进原生容器，`withFrameNanos` 帧循环把与旧 graphicsLayer 一致的轨道数学（横滑轨道 / Pager 轨道 / 角色 alpha / 黑底 / zoom / 面板上挤）逐帧同步到 View 属性；alpha 直接作用在 SurfaceView；FeedScreen 只保留占位 / 冻结帧覆盖物；`captureCurrentFrame` 走 PixelCopy（48–58ms）；
  - 踩坑记录：Android 15+ 容器 alpha 与视图层级同步，容器 alpha=0 会与 SurfaceView.alpha 双重相乘导致整屏黑——容器 alpha 恒为 1，可见性只走 SurfaceView.alpha + 黑底控制；
  - 回归数据：四场景 janky 0.00%、切源 6/6 零重载（65–86ms）、滑动进行中视频与 UI 严格同步（截图证据）、PixelCopy ok、FATAL 0。

## 3. 支线（工程化）

- **S-1** Macrobenchmark —— ✅ 工具化完成（v0.33.0）：新增 `:benchmark` module（`BaselineProfileRule`，覆盖冷启 / 竖滑 / 切源 / 评论 / 抽屉），app 增加 `benchmark` 变体与 `<profileable android:shell>`，`tools/merge_baseline_profile.py` 合并采集产物进 `baseline-prof.txt`；运行 `./gradlew :benchmark:connectedBenchmarkAndroidTest`。
- **S-2** 长会话 soak —— `tools/acceptance.py --soak-min N` 自动化；v0.33.0 已跑 32 分钟（结果见 verification/0.33.0/）。
- **S-3** FeedScreen.kt（4000+ 行）拆分 —— 待做（纯工程债，改前必须全场景回归）。
- **S-4** 低端机（OnePlus 8）复测 —— 待做。

## 4. 验收工具

`tools/acceptance.py`（UX_SPEC §4.2 的自动化执行）：构建 → 装机 → 冷启计时 → 四场景（竖滑 / 切源 / 评论面板 / 静止播放）逐场景 gfxinfo + 截屏 → logcat 汇总（swapPromote / sourcePromote / firstFrame / FATAL）→ 可选 soak 内存采样 → 输出 `docs/verification/<版本>/REPORT.md` + 截图。`tools/merge_baseline_profile.py` 合并 Macrobenchmark 采集的 Baseline Profile。

## 5. 下一步（按优先级）

1. S-1 实跑：`connectedBenchmarkAndroidTest` 采集方法级 profile 并合并、随包验证。
2. S-3 FeedScreen 拆分（M-3 之后结构更清晰，时机成熟）。
3. S-4 低端机复测。

## 6. 长线

- 弹幕引擎性能上限（大量弹幕时 Canvas 逐帧绘制成本）与抖音对比。
- 多窗口 / 折叠屏 / 平板适配（视频槽位布局自适应）。
- CDN 调度层优化评估（HTTP-DNS / 多 CDN 竞速，向抖音首帧 100–300ms 靠拢）。

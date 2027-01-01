# 优化路线（ROADMAP）

> 主线 = 直接服务「刷起来和抖音一样流畅 + 播放画面正常」；支线 = 工程化与体验上限。
> 规矩见 [UX_SPEC.md](UX_SPEC.md) §4：动手前复述需求，收尾后更新本文档。

---

## 0. 当前基线（v0.31.2，8gen3 / Redmi K70 Pro / 120Hz / 1440×3200）

| 指标 | 数值 |
| --- | --- |
| 快速竖滑 + 反复切源 gfxinfo | janky 0.02%，P95 18ms，P99 23ms，GPU P95 16ms |
| 切源 → 首帧（命中待命槽位） | 82ms |
| 切源 → 首帧（槽位 MISS 重载） | 259–325ms |
| 冷启动起播（含 playUrl 网络解析） | ~800–1150ms |
| APK | 5.4MB（R8 + Baseline Profile） |
| 长会话内存 | 184MB PSS（暂无膨胀迹象，未做长时间 soak） |

---

## 1. 与抖音的差距分析（v0.31.2 时点）

| 维度 | 抖音做法 | BiliFlow 现状 | 评估 |
| --- | --- | --- | --- |
| 预渲染 / 零重载切换 | 主播放器 + 独立预渲染播放器，提前解码下一条到首帧 | 5 固定槽位角色互换（主 / 预览 / 保留 / 2 来源待命）+ 1 预载路 | **已对齐**（来源卡片常驻比抖音更激进） |
| 播放提前 | 跨半页即起播 | 跨半页推进播放目标 + 预览槽位起播 | **已对齐** |
| UI 流畅度 | 原生 View + Choreographer | Compose 帧隔离 + graphicsLayer，实测 janky 0.02% | **数字层面已对齐** |
| 视频合成 | SurfaceView 直通 HWC，GPU 近零合成 | TextureView（GPU 合成 + UI 线程参与） | **最大架构差距**。SurfaceView 直上已失败回退（与 Compose graphicsLayer 不同步，v0.31.0/31.1 教训）；对齐路径见主线 M-3 |
| 首帧速度 | 100–300ms（自研 CDN 调度 / QUIC / 预连接） | 冷启 ~1s：playUrl API 往返 + CDN 新连接 | 中等差距，可做网络层优化（M-2） |
| Baseline Profile | 宏基准（Macrobenchmark）自动生成 | 手工规则 | 支线 S-1 |
| 长会话稳定性 | 专业 soak 治理 | 缓存上限已补，未做小时级长刷 | 支线 S-2 |
| 解码器复用 | 共享解码器池 | 5 个 ExoPlayer 各自 MediaCodec 实例 | 槽位常驻已等效「不重建」，无需改动 |

**结论：帧指标层面已达到抖音同一水平，可以「体验对齐」；完全复刻其技术栈（自研内核 / CDN）既不必要也不现实。剩余差距按收益排序是：视频层直通合成 > 首帧网络链路 > 工程化。**

---

## 2. 主线（对齐抖音体验）

- **M-1 残帧与反复切源卡顿治理** —— ✅ v0.31.2 完成（fling 跨半页推进播放目标、撤切源残留底图、firstFrames LRU 上限、URL 映射上限）。
- **M-2 首帧链路提速**（下一步，风险低收益高）
  1. CDN 预连接：启动预取 playUrl 后用 OkHttp 对视频 CDN host 预热连接（连接池复用），切源 / 翻页省去 TLS+TCP 建连；
  2. DNS 预解析：对播放 API 与 CDN 域名提前解析；
  3. playUrl 结果跨会话缓存（有效期按官方签名时效），二次进入跳过解析。
  验收：冷启起播与切源 firstFrame 数据对比，目标冷启 < 500ms。
- **M-3 视频层直通合成**（长线，高收益高风险）
  把槽位视频层移出 Compose——用原生 View 层级（AndroidView 包裹独立容器 + View.translationX/Y 驱动轨道位移），绕开「SurfaceView 不跟随 Compose graphicsLayer」的根因；需先做技术验证（View 层与 Pager 轨道同步、多槽位 z 序、抓帧兼容），全场景回归后才可替换。**未验证前保持 TextureView。**

## 3. 支线（工程化）

- **S-1** Macrobenchmark 生成方法级 Baseline Profile（替换手工 baseline-prof.txt）。
- **S-2** 长会话 soak：≥1h 连续刷流，监控 PSS / GC / MediaCodec 实例数与 gfxinfo 趋势。
- **S-3** FeedScreen.kt（4000+ 行）拆分为子组件（纯工程债，改前必须全场景回归）。
- **S-4** 低端机（OnePlus 8 / TextureView 路径）复测回归。

## 4. 下一步（按优先级）

1. M-2 首帧链路提速（1–3 全做，改后跑 §UX_SPEC 验收全套）。
2. M-3 技术验证：只做 demo 分支验证 View 层直通 + 轨道同步可行性，出结论后与用户确认是否替换。
3. S-1 / S-2 穿插进行。

## 5. 长线

- 主线 M-3 落地后重新评估 SurfaceView 抓帧（PixelCopy）与冻结帧链路。
- 弹幕引擎性能上限（大量弹幕时 Canvas 逐帧绘制成本）与抖音对比。
- 多窗口 / 折叠屏 / 平板适配（视频槽位布局自适应）。

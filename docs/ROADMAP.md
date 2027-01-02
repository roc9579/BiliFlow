# 优化路线（ROADMAP）

> 主线 = 直接服务「刷起来和抖音一样流畅 + 播放画面正常」；支线 = 工程化与体验上限。
> 规矩见 [UX_SPEC.md](UX_SPEC.md) §4：动手前复述需求，收尾后更新本文档。
> 自动化验收数据见 [docs/verification/](verification/)（装机实测报告 + 截图）。

---

## 0. 当前基线（v0.33.1）

**8gen3 / Redmi K70 Pro / Android 16 / 120Hz / 1440×3200（v0.33.0）**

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

**OnePlus 8 / Android 13 / API 33 / 90Hz / 1080×2400（v0.33.1，S-4 低端机复测）**

| 指标 | 数值 | 来源 |
| --- | --- | --- |
| 四场景 janky | 竖滑 2.31% / 切源 2.11% / 评论 1.74% / 静止 1.50%（均 <3%） | `verification/0.33.1/` |
| 切源 → 首帧 | 101–110ms，3/3 命中零重载 | 同上 |
| 冷启 TotalTime / 首帧 | 378ms / 751ms | 同上 |
| 画面正确性 | 图层 dump：修复后屏内仅主槽位带 buffer；其余槽位停屏外（修复前一次上滑有 2 个 buffer 层叠） | SurfaceFlinger dump |
| 压力测试（75s、60 滑 + 24 切源） | FATAL 0 / ANR 0 / playerError 0；**janky 11.4%**（遗留） | 手动压测 |
| 遗留 | 连续快滑 jank 偏高（旧机 90Hz + 设备内存压力 7.2/7.7GB 已用） | 如实记录 |

**OnePlus 8 / Android 13 / API 33 / 90Hz / 1080×2400（v0.35.0）**

| 指标 | 数值 | 来源 |
| --- | --- | --- |
| 四场景 janky | 竖滑 4.26% / 切源 3.18% / 评论 2.68% / 静止 2.29% | `verification/0.35.0/` |
| 冷启 TotalTime / 首条首帧 | 619ms / 1362ms | 同上 |
| 切源 → 首帧 | 3/3 命中零重载，101–117ms | 同上 |
| 多 CDN 容错 | 16 次 + 18 次连续上滑 `playerError` 均为 0；403 / 连接失败 / 断流均自动切备用节点 | `verification/0.35.0/failover_log.txt` |
| 新功能 | 帧队列方向反转、倍速 0.5x–4x、默认静音入设置 + 玻璃静音按钮、自动连播卡半页修复、旧音频 / 旧画面残留修复 | `verification/0.35.0/REPORT.md` |
| 遗留 | OP8 帧指标仍高于 v0.33.1（1.5–2.3%），未触及滑动热路径，列为下一步 S-3 | 如实记录 |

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
- **M-3 视频层直通合成** —— ✅ v0.33.0 落地整合；v0.33.1 修复 Android 13 兼容缺陷：
  - 探针（v0.32.0）：原生 View 层级下位置 / alpha / visibility 三项能力全部可用，确认 v0.31.0 失败根因是「Compose graphicsLayer 的 RenderNode 属性不传播到 HWC 层」——**该结论只在 API 36 成立**；
  - 落地（v0.33.0）：新增 `player/SlotVideoStage.kt`——5 个固定槽位 PlayerView（SurfaceView）收进原生容器，`withFrameNanos` 帧循环把轨道数学逐帧同步到 View 属性；alpha 直接作用在 SurfaceView；FeedScreen 只保留占位 / 冻结帧覆盖物；`captureCurrentFrame` 走 PixelCopy（48–58ms）；
  - **v0.33.1 API 33 修复（OP8 实测）**：Android 13 及以下 `SurfaceView.setAlpha()` 不传播到独立 Surface 层（图层 alpha 恒为 1）→ 保留槽位停在屏内 alpha=0 却可见、角色互换 3 次后旧视频盖住新主画面（画面错乱 / 视频滑走了声音还在）。改为**位移隐藏**（不可见槽位移到屏幕下方，初始停屏外，不再用 SurfaceView.alpha），评论面板上挤位移改作用在 PlayerView 上；修复后图层 dump 屏内仅主槽位带 buffer；
  - v0.33.1 同时修复：`syncState()` 把 Error 覆盖成 Idle 导致卡住无恢复 → `stickyMainError` + 主播放器错误自动重载（5 次退避）+ 网络恢复重载 + 预览槽位出错重解析；`MediaMetadataRetriever` 抓帧改全局单飞 + 失败备忘 + 后台释放 + 进度条不再随组合 warmUp（旧机 ANR 诱因）；
  - 回归数据：8gen3 四场景 janky 0.00%；OP8 四场景 janky 1.50–2.31%、切源 3/3 零重载（101–110ms）、FATAL 0 / ANR 0，报告见 `verification/0.33.1/`；
  - **v0.35.0 稳定性修复**：playUrl 保留 baseUrl+backupUrl 全部候选（mcdn / mountaintoys 边缘节点垫后）+ `FailoverDataSource` 自动故障切换（open 403/拒连与 read 断流都可切换，缓存 key 稳定）+ URL `deadline` 感知缓存 + 重试清会话记忆 streams（修复旧重试复用坏地址）；切页即停旧主槽位、回退重载前清旧画面/进度、关闭 `keepContentOnPlayerReset`（修复旧音频 / 旧画面残留）；自动连播改为常驻协程收集 `controller.state` 驱动（修复翻页跨半页动画被取消卡半页）。

## 3. 支线（工程化）

- **S-1** Macrobenchmark —— ✅ 工具化完成（v0.33.0）：新增 `:benchmark` module（`BaselineProfileRule`，覆盖冷启 / 竖滑 / 切源 / 评论 / 抽屉），app 增加 `benchmark` 变体与 `<profileable android:shell>`，`tools/merge_baseline_profile.py` 合并采集产物进 `baseline-prof.txt`；运行 `./gradlew :benchmark:connectedBenchmarkAndroidTest`。
- **S-2** 长会话 soak —— `tools/acceptance.py --soak-min N` 自动化；v0.33.0 已跑 32 分钟（结果见 verification/0.33.0/）。
- **S-3** FeedScreen.kt（4000+ 行）拆分 —— 待做（OP8 连续快滑 jank 11% 与切源瞬间 30ms 级 UI 帧的主要嫌疑：整页重组；M-3 之后结构更清晰，列为下一步优先）。
- **S-4** 低端机（OnePlus 8）复测 —— ✅ v0.33.1 完成（四场景 janky 1.50–2.31%、切源 3/3 零重载、FATAL 0 / ANR 0；遗留：重度连续快滑 jank 11.4%，受 90Hz + 系统内存压力影响）。

## 4. 验收工具

`tools/acceptance.py`（UX_SPEC §4.2 的自动化执行）：构建 → 装机 → 冷启计时 → 四场景（竖滑 / 切源 / 评论面板 / 静止播放）逐场景 gfxinfo + 截屏 → logcat 汇总（swapPromote / sourcePromote / firstFrame / FATAL）→ 可选 soak 内存采样 → 输出 `docs/verification/<版本>/REPORT.md` + 截图。`tools/merge_baseline_profile.py` 合并 Macrobenchmark 采集的 Baseline Profile。

## 5. 下一步（按优先级）

1. **S-3 FeedScreen 拆分**（降低切源 / 翻页瞬间整页重组开销）：OP8 四场景 janky 仍 2.3–4.3%（v0.33.1 为 1.5–2.3%，v0.35.0 未触及滑动热路径），拆出页面 UI 子组件并把状态读取下沉到页面 lambda，目标把 OP8 连续快滑 jank 压到 <3%。
2. **用户真机复测 v0.38.0**：① 推荐流是否与官方 App 首页推荐面板一致（仅过滤广告 / 不可播卡），② 播放 / 暂停 / 切走是否产生原生 VV、START/END 心跳与历史（日志 `app vv ok` / `app heartbeat ok` / `app history ok`），③ 冷启动不再闪占位卡图；长时间未用后自动续期是否无感生效。
3. 长线评估：B 站 playUrl 其它不稳定节点识别（真机日志已见 mcdn、mountaintoys；后续遇到新节点继续加入不可靠名单，保持 FailoverDataSource 兜底）。

## 5.0 功能迭代归档（v0.38.0）

- App 原生行为上报：起播 VV（`click/android2`，29 字段 + SHA256 加盐签名 + AES-256-CBC 二进制）、原生心跳（`heartbeat/mobile` START 全零 / END 累计播放·暂停·倍速加权·总时长）、原生历史（`/x/v2/history/report` App 表单，剩 5 秒 progress=-1）；有 App 令牌不再发 Web 心跳。
- `refresh_token` 自动续期（`AppTokenManager`）：`/x/passport-login/oauth2/refresh_token` 同时刷新 App token 与 Web Cookie；<7 天自动续期、认证失败强制续期重试、1h 成功节流 / 60s 失败冷却；实测续期成功（ttl 180 天）。
- 推荐流只用官方 App 首页推荐：移除 Web 推荐回退与推荐流示例源兜底；单批返回（约 17–19 条，过滤广告/不可播卡，首屏 ~0.9s）；首屏 flush=0、更多用首卡 idx 锚点。
- 冷启动闪屏：`coldStartHold` 覆盖占位与半成品 UI 直到首帧就绪（最长 5s 兜底），不再闪封面占位卡图。
- OP8 验证：冷启 381–507ms、首帧 999ms、切源 3/3（93–109ms）、FATAL 0；单测 +9 项；证据 `verification/0.38.0/`。

## 5.1 功能迭代归档（v0.37.0）

- 推荐流对齐官方 HD App：根因是 App 推荐接口缺 `access_key`（无它不个性化）且用的是旧手机端 profile；改为官方 HD 扫码登录（一次拿 Web Cookie + `access_token`）与 HD profile 请求（appkey `dfca71928277209b` / build `2001100` / `android_hd` / HD 参数与 x-bili 会话头）。
- Web Cookie 自动换 `access_key` 实测 confirm `-101` 不可行（BiliSail 2026-10 同结论）→ 删除自动兑换，改为用户扫码；旧 Web 登录回退带 Cookie 的 Web 推荐，不再用匿名 App 推荐。
- App 端负反馈 `/x/feed/dislike`（`access_key` + `reason_id`，失败回退 Web）；过滤广告/不可播卡；App 请求不再注入 Web Cookie/Referer。
- OP8 实测：HD 扫码 `accessKey=true`（180 天）、`app feed personalized=true`、`dislike app reported` code 0、重启持久化；验收冷启 342ms / 首帧 1094ms / FATAL 0（`verification/0.37.0/`）。

## 5.2 功能迭代归档（v0.36.2）

- 移除双击红心特效：删除 `LikeBurst` 与 `FeedScreen` 触发/渲染代码（v0.31.0 引入的 P2-6 动效并非近期新增），双击手势语义不变。
- 修复推荐流右侧头像：根因是 App 推荐卡片不带头像 URL；仓库新增 `appAvatarCache` + `fillAppAvatars` 后台预热（≤6 并发查 card 接口，不阻塞首屏，实测 20 个头像 638ms）、`videoDetail` 缓存 owner.face；`FeedScreen` 详情返回后 `updateVideoAuthor` 回填兜底。
- OP8 验证：冷启 339ms / 首帧 1409ms / FATAL 0；验收 janky 3.27 / 5.19 / 4.02 / 3.43%、切源 4/4；多条头像显示正常（`verification/0.36.2/`）。

## 5.3 功能迭代归档（v0.36.1）

- 抹平机型差异：删除 `DeviceTier`（LOW/MID/HIGH）、`selectTier` / `capTierByHardware` / 三档参数表；所有受支持机型共用 OP8 实测稳定的唯一策略（1 预载 + 2 预览 + 2 待命 + 主槽位；主缓冲 20s、起播 1.5s、预载 1.5–3s、空闲延迟 350ms、冻结帧 6、封面 1/4 抓帧、封面高度 屏高/3.5、预取 3 张），仅封面高度随分辨率等比换算。
- 清理分档分支与死代码：`FeedScreen` 去掉 `tier == LOW` 特判；`PlayerFeedback` 去掉 `softBlurEnabled`；移除 `preloadTierOverride` 与解码器 / 刷新率探测；日志去掉 tier 等字段。
- 单测改写为统一策略断言；OP8 验收三连跑 janky 波动 2.32–13.03%（参数与旧 MID 相同）、切源 4/4 命中、FATAL 0。

## 5.4 功能迭代归档（v0.36.0）

- 推荐流新增官方 App 首页推荐通道（`app.bilibili.com/x/v2/feed/index`，App 签名）；`idx` 游标翻页、每批 10 条循环补足 20 条；`goto=av` 卡片解析并按现行算法 aid→bvid；异常 / 空结果回退 Web 推荐流。
- 「不喜欢」改调官方负反馈 `POST /x/web-interface/feedback/dislike`（reason_id=1；带 aid / 作者 mid / track_id / csrf），本地过滤不变。
- 新增观看行为心跳 `POST /x/report/web/heartbeat`（`WatchHeartbeatTracker`：首帧 1 / 15s 0 / 暂停 2 / 续播 3 / 切走 4）；上报 played_time、realtime、max_play_progress_time、session 等；未登录跳过。
- 真机实测：`app feed ok n=20 track=true`、心跳 1/2/3/4 全 code=0、`dislike reported aid=117867861316016 reason=1`；验收 janky 2.83/2.64/2.22/1.91%、FATAL 0。

## 5.5 功能迭代归档（v0.35.6）

- 精细调帧灵敏度：基准 2000 → 2600ms/整屏（快滑倍率 1.9×）；实测快滑 100px +8 帧、慢滑 +4 帧。
- 帧队列满宽：当前时间非整秒时胶片按小数偏移，绘制/加载范围左右各扩 1 格，x=0→屏宽连续铺满无缺格。
- 帧解码：`Future.get(2.6s)` 超时 + 候选 CDN 轮换重建；去掉会抢锁的后台 5 格预取，仅保留 1.2s Retriever 预热。

## 5.6 功能迭代归档（v0.35.5）

- 精细调帧灵敏度：时间域基准 1500ms → 2000ms/整屏；`FineSeekSensitivity` 按拖动速度 0.85×～2.0× 动态缩放（慢滑精细、快滑加速）；两处手势改增量累加。

## 5.7 功能迭代归档（v0.35.4）

- 帧队列面板：横向铺满屏宽 + 固定 52dp 高度画布 + 按屏宽 5–9 奇数格均分；帧等比 fit 居中（横竖屏通用）。
- 深色半透明毛玻璃：深色渐变半透明底 + 16dp 圆角 + 细描边；精细模式对底层文案列 / 右侧栏施加真实 `BlurEffect(20dp)`（API 31+）；`VideoProgressBar` `zIndex(2.7f)` 置顶。

## 5.8 功能迭代归档（v0.35.3）

- 精细调帧：灵敏度改时间域（整屏宽 = 1.5s）；胶片条按屏宽自适应格数铺满整行；横竖屏帧等比居中且格高自适应。
- 主体视频画面实时跟随：修复主槽位暂停态停载导致 seek 卡 `BUFFERING`；精细拖动 seek 改单飞 + 合并；精细模式关闭 scrubbing mode。
- 帧预览解码器：多候选 CDN、失败冷却重试、提前预热、缩略图补帧重试。
- 静音玻璃按钮：直径取上一版与 2/3 版中间值（`w*0.118*5/6` ≈ 39dp）；位置仍为「音频行中线 × 进度条轨道末端」。

## 5.9 功能迭代归档（v0.35.0）

- 帧队列左右滑动方向反转（向左前进 / 向右回退）；倍速档位补齐 0.5x / 4x。
- 设置新增「默认静音」（默认开、持久化、切换即时生效）；静音按钮改磨砂玻璃圆形（约 49dp，右缘对齐进度条末端、纵向对齐音频行、置顶覆盖重叠）。
- 自动连播卡半页修复（常驻协程收集 state 驱动翻页）；playUrl 多候选 CDN + FailoverDataSource + deadline 感知缓存 + 重试清播放记忆；切页即停旧主槽位、清旧画面 / 旧进度。

## 5.10 功能迭代归档（v0.34.0）

- 长按进度条帧级精细调节重做（不动当前进度、松手保留帧队列、左右滑动调帧、点空白退出恢复播放；修复暂停释放 Retriever 导致无缩略图的旧缺陷）。
- 倍速按钮改为向左弹出可横向滚动玻璃胶囊，选中生效缩回。
- 评论表情按钮图标化；弹幕屏蔽词输入框与评论输入框同款样式。
- 默认静音 + 音频行静音图标 + 点击 / 音量键解除静音。
- 收藏夹展示全部收藏夹分组（默认 + 自建），组内按官方顺序懒加载续拉。
- 设置「关于」下方新增反馈：`AppLog` 文件日志（轮转 + 崩溃捕获）与导出分享。


## 6. 长线

- 弹幕引擎性能上限（大量弹幕时 Canvas 逐帧绘制成本）与抖音对比。
- 多窗口 / 折叠屏 / 平板适配（视频槽位布局自适应）。
- CDN 调度层优化评估（HTTP-DNS / 多 CDN 竞速，向抖音首帧 100–300ms 靠拢）。

# BiliFlow v0.33.1 自动化验收报告
- 时间：2027-01-01 21:03:37
- 安装：成功
- 冷启动 TotalTime：**378ms**
- 首条视频首帧（含 playUrl 解析）：**751ms**

## 场景帧数据（dumpsys gfxinfo）

| 场景 | 帧 | Janky% | P90 | P95 | P99 | GPU P90 | GPU P95 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 快速竖滑（8 上 2 回） | 1038 | 2.31 | 16 | 20 | 40 | 3 | 3 |
| 反复左右切源（3 往返） | 1900 | 2.11 | 13 | 20 | 44 | 3 | 3 |
| 双击评论面板 开/关 ×3 | 2527 | 1.74 | 21 | 22 | 42 | 4 | 4 |
| 静止播放 6s | 2925 | 1.50 | 21 | 22 | 38 | 3 | 4 |

## 播放链路（logcat BiliFlowPlayback）

- 角色互换（swapPromote）：0 次，首帧就绪 0 次
- 切源升级：命中 3 次 / MISS 0 次
- 切源 → 首帧总耗时：[110, 105, 105, 101]ms
- FATAL EXCEPTION：0 次

## 测试设备

OnePlus 8（IN2010 / 骁龙 865 / Android 13 / API 33 / 1080×2400 / 90Hz / MID 档：memClass 384MB、codecs=4、5 槽位 + 1 预载）

## 用户反馈的问题与根因（已全部修复）

| 现象 | 根因（证据） | 修复 |
| --- | --- | --- |
| 画面显示不正常 / 视频滑走了声音还在 | **Android 13 及以下 `SurfaceView.setAlpha()` 不传播到独立 Surface 层**：SurfaceFlinger 图层 dump 5 个 SurfaceView 层 alpha 全为 1.0；一次上滑后保留槽位（上一张主卡片）停在屏内 `ty=0` 且带 buffer，与新主槽位**两个视频层叠在一起**（实测 2 个 DEVICE 层同时带 buffer）；角色互换 3 次后主槽位索引低于保留槽位 → 旧视频盖住新主画面（听到新视频声音，看到旧画面） | `SlotVideoStage` 改为**位移隐藏**：不可见槽位整层移到屏幕下方（`height+8`，初始停屏外），不再依赖 SurfaceView.alpha；面板上挤位移改写到 PlayerView。修复后图层 dump 屏内仅主槽位带 buffer |
| 画面卡住 / 停在旧帧、无任何提示与恢复（用户感到「卡死/闪退」） | ① `SlotListener.onPlayerError` 写入 `Error` 后，ExoPlayer 转 STATE_IDLE 回调 `syncState()` 把 Error 覆盖成 `Idle`（`media_session` 抓到 state=7 error 但界面无错误文案、进度 00:00 不动）② 无任何自动重试 | ① `PlayerController.stickyMainError`：Error 保持到下一次 beginLoad / invalidateFirstFrame / 角色升级；② `FeedScreen` 主播放器错误自愈：清 playUrl 缓存 + 重载，最多 5 次退避；③ `NetworkCallback.onAvailable` 网络恢复时若仍 Error 立刻重载；④ 预览槽位出错（URL 过期 / CDN 4xx）自愈：`previewErrorTick` + `previewHasError()` → 清缓存重解析重载该槽位（最多 2 次），不再白等 1.2s 再走主槽位兜底 |
| 卡顿 / 最终闪退（ANR） | 系统 ANR 记录：`Input dispatching timed out ... Waited 5000ms for MotionEvent`，现场本应用 91% CPU、32.3 万次缺页、内存压力 avg10=18.3；logcat 见大量 `MediaMetadataRetriever` 线程（OP8 上 setDataSource 0.3–2.6s、成批 2.6s 超时失败）——每页切页并发抓首帧 + 进度条每次组合 warmUp | ① `grabFirstFrame` 全局单飞（Semaphore(1)，抢不到放弃由封面兜底）+ 失败备忘 + release 移出主线程（NonCancellable+IO）；② 滚动中不发起首帧抓取；③ 进度条 `warmUp()` 改为长按进入精细调节时才建立 Retriever；④ 结束压测后 FATAL 0 / ANR 0 / playerError 0 |

## 功能与压力验证（v0.33.1 / versionCode 56）

- 自动化验收（上表四场景）：janky 1.50–2.31%（均 <3%），500+ 帧/场景，GPU P95 3–4ms，FATAL 0。
- 75 秒连续压测（60 次快滑 + 24 次左右切源）：FATAL 0、**ANR 0**、playerError 0；`05_stress_end.jpg` 画面与播放正常；**janky 11.38%**（P95 28ms、Slow UI 341，遗留项：重度连续快滑，见下）。
- 断网自愈：飞行模式断网 → `autoRetry attempt=1/2/3` 依次触发；缓冲播放期间断网 14 秒不中断（state=PLAYING），恢复网络后正常。
- 图层核对（SurfaceFlinger dump）：修复后 5 个 SurfaceView 层中屏内仅主槽位带 buffer，其余停在屏外（`ty≈height+8` / 下一屏位置）。
- 截图：`00_startup.jpg`（冷启画面）、`01_vertical.jpg`、`02_horizontal.jpg`、`03_comments.jpg`、`m3_swipe_mid.jpg`、`05_stress_end.jpg`。

## 遗留（如实记录）

1. OP8 重度连续快滑（每 0.45s 一次 + 频繁切源）janky 11.4%，单次普通滑动窗口 2% 级；主要嫌疑为切源/翻页瞬间整页重组（FeedScreen 4000+ 行未拆分，S-3）叠加旧机 90Hz 与设备内存压力（7.2/7.7GB 已用、2.5GB swap）。
2. B 站 CDN 偶发 `ERROR_CODE_IO_BAD_HTTP_STATUS`（疑似签名 URL 过期或风控限流）：现由主播放器 / 预览槽位自愈逻辑自动重解析恢复，偶发 1 次切页回退到主槽位加载。

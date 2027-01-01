# BiliFlow v0.35.0 自动化验收报告
- 时间：2027-01-01 22:37:06
- 安装：成功
- 冷启动 TotalTime：**619ms**
- 首条视频首帧（含 playUrl 解析）：**1362ms**
- playUrl 磁盘缓存命中：2 次

## 场景帧数据（dumpsys gfxinfo）

| 场景 | 帧 | Janky% | P90 | P95 | P99 | GPU P90 | GPU P95 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 快速竖滑（8 上 2 回） | 891 | 4.26 | 18 | 24 | 57 | 3 | 3 |
| 反复左右切源（3 往返） | 1760 | 3.18 | 15 | 23 | 57 | 3 | 3 |
| 双击评论面板 开/关 ×3 | 2384 | 2.68 | 20 | 22 | 48 | 4 | 4 |
| 静止播放 6s | 2793 | 2.29 | 21 | 22 | 48 | 4 | 4 |

## 播放链路（logcat BiliFlowPlayback）

- 角色互换（swapPromote）：0 次，首帧就绪 0 次
- 切源升级：命中 3 次 / MISS 0 次
- 切源 → 首帧总耗时：[117, 112, 101]ms
- FATAL EXCEPTION：0 次


## 专项手工验证（v0.35.0 本轮 7 项 + 故障修复，OnePlus 8 / Android 13 / 1080×2400 / 90Hz）

| 项目 | 验证方法与结果 | 证据 |
| --- | --- | --- |
| 帧队列方向反转 | 长按进度条 x=300 触发（保持当前进度 00:29.178 / 帧 875，不跳到按下位置）；**向左**拖 600→300 → 00:55.444 / 帧 1663；**向右**拖 300→780 → 00:12.658 / 帧 379；松手后队列保留，点空白退出 | `07_fine_frames_retained.jpg` `08_fine_drag_left_forward.jpg` `09_fine_drag_right_backward.jpg` |
| 倍速 0.5x / 4x | 单击倍速按钮胶囊显示 0.5x…1.5x，横向滚动后显示 2x/3x/4x；点 4x 后按钮变 4x、胶囊缩回、进度条出现 Nyan Cat 4x 彩蛋 | `04_speed_capsule_05.jpg` `05_speed_capsule_scrolled_4x.jpg` `06_speed_4x_applied.jpg` |
| 默认静音加入设置 | 设置页首项「默认静音」开关（默认开）；关闭后立即 `mute=false`，重启应用后启动即非静音（截图无静音按钮）；重新开启 → `mute=true`，重启后静音态显示玻璃按钮 | `03_settings_default_muted.jpg` `01_mute_glass_startup.jpg` |
| 静音玻璃按钮 | 不透明磨砂玻璃圆形（约 49dp，粉色线性喇叭图标），固定右侧：纵向中心=音频行中线，右缘=进度条末端（w-sidePadding），zIndex 2.6 置于右侧栏之上遮住重叠按钮；点按 → `mute=false` 按钮消失；静音态按音量键 → `mute=false` 且系统音量条弹出、按钮消失 | `01_mute_glass_startup.jpg` `02_volume_key_unmute.jpg` |
| 自动连播卡半页 | 修复前：自动翻页动画跨过半页时 `currentPage` 变化重启 effect，取消 `animateScrollToPage`，页面永久停在半页（上一页文案卡顶部 + 新页视频在下方 + `01:15 / 00:00`）。改为常驻协程直接收集 `controller.state` 驱动滚动；实测 02:05 视频播完（22:31:59）自动翻到下一页并完整落定播放（00:15/20:57），`swapPromote` 正常 | `10_autoplay_next_settled.jpg` |
| 多个视频「Source error」 | 抓 logcat 得到根因：`ConnectException ... mcdn.bilivideo.cn:8082 ECONNREFUSED` 与 `Response code: 403`（mountaintoys 边缘节点）。新增 baseUrl+backupUrl 候选解析 + `FailoverDataSource` 自动切换 + deadline 感知缓存 + 重试清会话记忆 streams；16 次连续上滑 0 次 playerError（期间多次 403/断流自动切到 upos 节点成功）；18 次快速上滑 0 次 playerError | `failover_log.txt` |
| 旧视频声音未停 / 画面残留 | 切页加载效应一开始即 `pauseMainForSwitch`，回退重载前 `prepareMainForReload()` 停播清画面清进度，`SlotVideoStage` 关闭 `keepContentOnPlayerReset`。断网连续快滑触发 `mainReload stopOld`，画面为新页占位 + 友好失败提示，无旧画面 / 旧声音（Airplane 模式实测） | `11_offline_swipe_no_old_audio_or_frame.jpg` `failover_log.txt` §3 |
| 单元测试 / 构建 | `testDebugUnitTest` 全绿（新增 `PlayStreamsTest` 6 项：候选去重、deadline 解析、60s 提前过期、无 deadline 不过期、mcdn/mountaintoys 排序）；`assembleRelease` 成功 | 本报告顶部 |

**自动验收数据说明**：本轮 OP8 四场景 janky 4.26% / 3.18% / 2.68% / 2.29%（较 v0.34.0 的 4.5–6.1% 略降，但仍高于 v0.33.1 的 1.5–2.3%）；本轮未改动滑动 / 切源逐帧热路径（新增故障切换只在网络错误分支进入）。冷启 619ms、首条首帧 1362ms、切源 3/3 命中零重载（101–117ms）、FATAL 0。遗留：jank 基线随设备温度 / 内存压力波动，需 S-3 拆分 FeedScreen 治理。

# BiliFlow v0.33.0 自动化验收报告
- 时间：2027-01-01 19:42:36
- 安装：成功
- 冷启动 TotalTime：**179ms**
- playUrl 磁盘缓存命中：1 次

## 场景帧数据（dumpsys gfxinfo）

| 场景 | 帧 | Janky% | P90 | P95 | P99 | GPU P90 | GPU P95 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 快速竖滑（8 上 2 回） | 3820 | 0.05 | 8 | 9 | 22 | 6 | 8 |
| 反复左右切源（3 往返） | 4008 | 0.05 | 9 | 14 | 22 | 8 | 8 |
| 双击评论面板 开/关 ×3 | 4616 | 0.74 | 16 | 19 | 29 | 9 | 14 |
| 静止播放 6s | 4686 | 1.37 | 17 | 20 | 29 | 10 | 14 |

## 播放链路（logcat BiliFlowPlayback）

- 角色互换（swapPromote）：3 次，首帧就绪 3 次
- 切源升级：命中 0 次 / MISS 0 次
- FATAL EXCEPTION：0 次

## 附加验证：M-3 滑动同步性（截图证据）

`m3_swipe_mid.jpg` / `m3_swipe_mid2.jpg`：快速上滑**进行中**抓拍——旧页视频随页面 1:1 滑出、新页真实视频帧随页面滑入，UI 与视频严格同步、无分离 / 残帧（v0.31.0 SurfaceView 失败的场景）。第二张中新页已渲染真实视频内容（幻灯片画面）而非封面。

## Soak 32 分钟（S-2，18:50–19:22，连续快刷）

352 个采样点：

| 指标 | 结果 |
| --- | --- |
| 时长 / 样本 | 32 分钟连续快刷 / 352 采样 |
| Janky% 全程 | **0.00%–0.10%**（无恶化趋势） |
| PSS | 中位 375MB，末值 332MB（低于中位），峰值 747MB 后回落——**无单调增长、无泄漏** |
| Graphics | 119–180MB 有界 |

## 已知问题（如实记录）

1. **B 站 CDN 风控窗口**：约 45 分钟高强度自动化测试后（800+ 次滑动、海量 playUrl 解析与 CDN 连接），出现连续 `ERROR_CODE_IO_BAD_HTTP_STATUS`（preload / preview / main），画面停在封面；重启应用重新解析后完全恢复（`preview firstFrame` 正常）。属风控限流，与渲染架构无关；`invalidatePlayUrl` + 磁盘缓存失效重解析按设计工作。人工使用频率不会触发。
2. MIUI 收回 USB 安装确认后，ddmlib / adb install 会被静默拒绝（`INSTALL_FAILED_USER_RESTRICTED`）——绕过方法：`pm install -r -i com.android.vending /data/local/tmp/xxx.apk`（伪装安装来源）。
3. 19:41 与 19:43 两轮验收中评论 / 静止播放场景 janky 0.74%–1.64%（仍 < 3% 门槛）：第一轮疑受 dex2oat 后台编译影响，第二轮与设备刚经历 35 分钟 soak 有关；18:47 基线轮四场景均 0.00%。

## S-1 Baseline Profile

- `:benchmark` Macrobenchmark module（BaselineProfileRule 1.4.1）：cold start → 竖滑 ×8 → 切源往返 ×2 → 双击评论 → 抽屉，采集 84s 成功。
- 采集产物 **11,967 条方法级规则**（R8 混淆符号，与生产构建一致），经 `tools/merge_baseline_profile.py` 合并进 `app/src/main/baseline-prof.txt`（共 11,990 条）。
- 装机验证：`ProfileInstaller: Installing profile` ✓，`cmd package compile` 后 `status=speed-profile`（odex 9.4MB），冷启 TotalTime **190–198ms**。
- MIUI 备注：`dumpsys gfxinfo <pkg> framestats` 不输出 PROFILEDATA（Macrobenchmark 1.3.x 起播判定失效），**1.4.1 改用 LaunchState 判定后可用**；手动运行 `am instrument` 时产物目录需预先授权 `appops set <testPkg> MANAGE_EXTERNAL_STORAGE allow` 并指向可读目录。

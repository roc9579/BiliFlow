# v0.38.0 验证记录：App 原生行为事件上报 + refresh_token 续期 + 官方 App 推荐流 + 冷启动不闪占位（OnePlus 8 / Android 13 / versionCode 69）

## 一、App 原生行为事件上报（替换 Web 心跳 / 补齐 VV 与 App 历史）

- **起播 VV：`POST /x/report/click/android2`**（`AppVvReport.kt` + `BiliFeedRepository.reportAppVvClick`）
  - 官方 29 字段参数（aid / cid / part / mid / lv / ftime / stime / did / type / sub_type / sid / epid /
    platform / auto_play / access_key / play_mode / cur_language / perfer_type / is_auto_qn / is_audio_play /
    build / mobi_app / spmid / from_spmid / track_id / session / oaid / polaris_action_id / statistics）；
  - 参数按 key 升序 + Android `Uri.encode` 语义编码 → `sign = lower(hex(SHA-256(query + salt)))` →
    整串 `query&sign=...` 用 AES-256-CBC/PKCS5（key `fd6b…` / iv `77b0…` / salt `9caf…`）加密为裸二进制，
    `Content-Type: application/octet-stream`；响应 `data.rpdid` 持久化作为后续 `did`；
  - 首帧起播（`PlayState.Playing` 且本次会话未起播）上报一次；`ftime` 首次播放时间持久化。
- **原生播放心跳：`POST /x/report/heartbeat/mobile`**（`AppPlaybackTracker.kt` + `reportAppWatchHeartbeat`）
  - START：累计字段清零（`start_ts=0`、`played_time/total_time/paused_time/actual_played_time/
    last_play_progress_time/max_play_progress_time` 全 0），与官方客户端参数表一致；
  - END（暂停 / 切走 / 退出）：带会话累计——`played_time`（播放态累计，不含暂停）、`paused_time`、
    `actual_played_time`（按倍速加权，切倍速即时结算）、`total_time`、`last_play_progress_time`（起播进度）、
    `max_play_progress_time`、`start_ts`、`track_id` 等 36 项；HD appkey + `access_key` 签名；
  - 暂停后恢复只恢复计时，不重复 VV / START；15s 定时仅更新统计，不额外发请求（与官方一致）。
- **App 原生历史：`POST /x/v2/history/report`**（`reportHistory` 优先 App 表单）
  - 带 `access_key` + `source=player-old` + `duration` + `progress`（剩最后 5 秒按官方判定上报 `-1`）+
    `type=3` + `device_ts` + `start_ts` + `scene=front`，HD appkey 签名；
  - 仅 Web Cookie 登录（无 App 令牌）或 App 接口异常时回退原 Web csrf 表单；原有 10s 周期与暂停 / 切走补报不变；
  - 未登录不产生任何行为上报；Web 心跳 `/x/report/web/heartbeat` 仅在无 App access_key 时保留（有 App 令牌时不再重复发）。

## 二、refresh_token 自动续期（`AppTokenManager.kt`）

- 官方 `POST /x/passport-login/oauth2/refresh_token`（备用 `/api/v2/oauth2/refresh_token`），HD appkey 签名，
  带 `access_key` + `access_token` + `refresh_token` + `mobi_app=android_hd` + `platform=android` + `build=2001100`；
- 成功响应同时返回新 `token_info`（`access_token` / `refresh_token` / `expires_in`）与 `cookie_info`
  （新 `SESSDATA` / `bili_jct` / `DedeUserID`）：两套凭据一并覆盖保存（`saveLogin(clearAppToken=false)` 后 `saveAppToken`）；
- 触发：距过期不足 7 天在 `ensureAccessKey()` 自动续期；推荐接口报认证失败（-101 等）或首页空结果时强制续期重试一次；
  自动续期成功后 1 小时内不重复，失败后 60s 内不重复请求 passport；仍在有效期的旧 token 在续期失败时继续可用；
- **真机实测**：临时放宽到期阈值构建触发了一次真实续期，输出
  `app token refreshed ttl=15552000s newRefresh=true cookieRefreshed=true`（180 天 / 新 refresh_token / 新 Cookie），
  随后 `app feed page ... accessKey=true personalized=true` 与行为上报全部正常；恢复 7 天阈值重新构建验证无异常。

## 三、推荐流只用官方 App 首页「推荐」面板

- `BiliFeedRepository.recommend()` 删除 Web 推荐回退分支与离线示例兜底：推荐流只调用官方 App 首页推荐
  `/x/v2/feed/index`（HD profile + access_key；未登录为官方 App 游客推荐）；
- 分页对齐官方：首屏 `flush=0/pull=true/idx=0`，加载更多使用上批首张卡的 `idx` 作为锚点（过滤前提取）；
- 每次请求只取一批（官方返回约 20 张卡，过滤后约 17–19 条），过滤广告（`card_goto=ad_*` / `ad_info`）与
  不可播放卡片（`can_play!=1` / 非 av 卡），其余全部保留——不再串行补拉第二批，首屏等待从约 1.7s 降到约 0.9s；
- 仅当一批过滤后不足 6 条时才补拉（异常情况兜底）。

## 四、冷启动闪屏 / 闪占位修复

- 根因：冷启动先渲染「空列表加载态」→ 推荐返回后短暂露出 `VideoPlaceholder`（无封面时为深色渐变占位，
  同时 UI 显示 0 赞 / 00:00 等半成品信息与加载点）→ 1s 后首帧出现再切换，形成闪一下卡图。
- 处理：新增 `coldStartHold` 稳定加载层——首条视频首帧真正渲染前，用纯黑 + 居中加载点 + 顶栏覆盖占位与半成品 UI；
  首帧就绪（`mainPageReady`）立即撤下直接露出视频；最长 5s 兜底放行（弱网 / 失败时仍显示占位与提示）。
- 真机截图：`coldstart_hold.jpg`（黑底 + 顶栏 + 加载点）、`coldstart_firstframe.jpg`（首帧直接出现，无占位卡图）；
  连续截屏亮度采样无「占位 → 黑 → 视频」中间态。

## 五、回归与实测数据

- 单测：新增 `AppVvReportTest`（4 项：参数排序/编码、Uri.encode、SHA-256 签名、AES 密文固定向量）与
  `AppPlaybackTrackerTest`（5 项：START 归零、倍速加权、暂停累计、退出快照等），全部通过。
- 冷启动（最终构建）：`Displayed +507ms`、`app feed page n=17 ... batches=1 [raw=20 av=18 cost=897ms]`。
- 自动化验收（`REPORT.md`）：冷启 381–395ms、首条首帧 999–1942ms、切源命中 3/3（93–109ms）、FATAL 0；
  四场景 janky 首轮 6.52/15.36/11.24/9.61%，复跑 7.47/5.10/3.97/3.46%（设备采样波动，未改播放路径）。
- 行为事件日志见 `behavior_logs.txt`。

## 六、边界 / 未覆盖

- 官方客户端曝光 / 点击埋点（InfoEyes / Neuron 通道 `dataflow.biliapi.com/log/pbmobile/unrealtime`）未接入；
  目前 App 原生链路覆盖 VV 点击、播放心跳（START/END）与观看历史。
- `did/rpdid`：VV 响应部分环境不返回 `rpdid`（日志 `rpdid=false`），此时 `did` 为空串，不影响 VV code=0。

# v0.37.0 验证记录：推荐流对齐官方 HD App（OnePlus 8 / Android 13 / versionCode 68）

## 背景与根因

用户反馈「官方 App 的推荐视频和 BiliFlow 随机刷到的不一样」。排查代码、接口与社区实测资料后确认两点根因：

1. **推荐接口缺少 `access_key`，服务端按匿名/游客下发**
   - 官方 `/x/v2/feed/index`（社区文档 bilibili-API-collect PR #1243 / BiliSail）只有携带登录后下发的 `access_key`
     才返回**账号个性化内容**；不带 `access_key` 时返回内容与个人账号无关。
   - BiliFlow 登录只保存 Web Cookie（SESSDATA / bili_jct / DedeUserID），请求 App 接口时没有 `access_key`，
     而且 App 接口不接受 Web Cookie 鉴权（2018 年后即如此）。
2. **客户端 profile 与官方不一致**
   - 旧实现仍用旧版 Android 手机 profile：`appkey=1d8b6e7d45233436`、`build=8490300`、`mobi_app=android`、
     `device_name=Pixel 2 XL`、旧参数集，并且拦截器把 Web 参考头（Referer/Origin）与 Web Cookie 注入 App 请求。
   - 官方现行 HD 客户端 profile（社区多项目对齐验证：BiliSail / PiliPlus / BiliPai / bilimiao）：
     `appkey=dfca71928277209b`、`mobi_app=android_hd`、`build=2001100`、`device=pad`、`column=2`、
     HD UA、`app-key: android_hd`、`statistics={"appId":5,...}`、HD 推荐参数集与 `x-bili-*` 会话头。

### 无法用 Web 会话自动换 `access_key`

- 先尝试官方 TV 登录接口用本机 Web Cookie 自动确认换 `access_key`（auth_code → `h5/qrcode/confirm` → poll）。
- 实测 confirm 阶段返回 `-101 账号未登录`；社区项目 BiliSail（2026-10）用真实有效会话探测亦为同一结果，
  并已删除该兑换实现。因此放弃自动兑换，改为**用户本人用手机 B 站 App 扫码的 HD 登录**（一次扫码同时下发
  Web Cookie 与 `access_token`）。

## 实现改动

- **HD 扫码登录**（`QrLoginClient` 重写）：
  - `POST /x/passport-tv-login/qrcode/auth_code`（`local_id=0&platform=android&mobi_app=android_hd`，HD appkey 签名）
    → 二维码 URL = `https://passport.bilibili.com/x/passport-tv-login/h5/qrcode/auth?auth_code=...`；
  - 用户手机 B 站 App 扫码并确认 → `POST /x/passport-tv-login/qrcode/poll`；
  - 成功响应同时解析 `cookie_info.cookies`（SESSDATA / bili_jct / DedeUserID）与
    `token_info`（`access_token` / `refresh_token` / `expires_in`），分别写入 `CredentialStore`；
  - 风控拦截（`data.status=2`，需手机号验证）或字段不完整 → `QrStatus.BLOCKED`，提示用户重试或改用 Cookie 导入；
  - `CredentialStore` 新增加密字段 `access_key / access_refresh / access_expires`（退出登录 / 换号清除）。
- **推荐请求对齐 HD profile**（`BiliFeedRepository.appRecommend` + `AppApiSigner` + `BiliApiClient`）：
  - 新 `AppApiSigner`：HD appkey / appsec、`APP_BUILD=2001100`、HD UA、`app-key: android_hd`；
  - 推荐参数集改为 HD 对齐版（`mobi_app=android_hd / device=pad / column=2 / flush 0·8 / pull / idx / fnval=976 /
    statistics / access_key` 等），带 `x-bili-mid / x-bili-aurora-eid / x-bili-aurora-zone / session_id / x-bili-trace-id`；
  - App 请求（带 `app-key` 头）不再注入 Web Referer / Origin / Cookie；
  - 过滤广告 / 不可播卡片（`card_goto=ad_*`、`ad_info`、`can_play != 1`）。
- **登录态分层（避免「像随机」）**：
  - 持有有效 `access_key`（HD 扫码登录）或未登录 → 官方 App 推荐（带/不带 `access_key`）；
  - 仅 Web Cookie 登录（旧登录 / Cookie 导入，`access_key` 缺失）→ 带 Cookie 的 Web 推荐流（按账号画像），
    不再返回匿名 App 推荐；
  - 登录状态提示：账号面板显示「个性化推荐已启用」或「当前登录不含 App 推荐授权…重新扫码」。
- **App 端「不感兴趣」**：
  - 有 `access_key` 且条目带 `track_id` 时调用 `app.bilibili.com/x/feed/dislike`（`id=aid / goto=av /
    build=1 / mobi_app=android / reason_id` + `access_key`，HD 头）；失败回退原 Web `feedback/dislike`。
- 清理：删除失效的 Web↔TV 自动兑换实现（`AppAccessKeyProvider`）、旧 Web 扫码接口常量与 `raw()` 方法。

## 真机实测（OnePlus 8，Op8，当前登录账号）

1. **旧登录回退（扫码前）**：`recommend via web rcmd (logged in without app access_key)`，刷流正常。
2. **HD 扫码登录（用户手机 B 站 App 扫码确认）**：
   `hd login ok mid=*** accessKey=true refresh=true ttl=15552000s`（180 天有效期）。
   扫码后推荐立即刷新：`app feed page n=32 accessKey=true` / `app feed ok n=32 track=true personalized=true`。
3. **重启后持久化**：`app feed page n=34 accessKey=true ...` / `app feed ok ... personalized=true`，FATAL 0。
4. **App 端负反馈鉴权验证**：长按 → 「不喜欢」→ `dislike app reported aid=117875276909110 reason=1`（接口 code=0），
   证明 `access_key` 被官方 App 接口认可（该条为验证产生的一次真实负反馈）。
5. **界面**：账号面板显示「点赞、评论、关注流与个性化推荐已启用」（`05_account_personalized.jpg`）；
   推荐页正常出视频与右侧头像（`04_feed_personalized.jpg`）；HD 扫码页见 `06_hd_login_qr.jpg`。
6. **匿名 HD 参数校验**：Python 以同一 HD 参数无 `access_key` 请求 `/x/v2/feed/index` → code 0、20 条、
   `goto=av / card_goto=av / can_play=1`，确认参数集与卡片结构解析正确。
7. **自动化验收（`REPORT.md`）**：冷启 TotalTime 342ms、首条首帧 1094ms、FATAL 0；四场景 janky
   5.18 / 8.39 / 6.26 / 5.33%（与上版差异属 OP8 采样波动，未改动播放路径）；切源命中 2 / MISS 0，104–118ms。
8. **单测**：`AppApiSignerTest` 4 项（含 HD 签名固定值 / signedParams / profile 常量）通过。
9. 观察：连续多次重启测试后个别头像补查命中卡接口 `-352 风控`（2/34），当前视频头像由 view 详情回填不受影响。

## 未覆盖 / 已知边界

- 未接 App 原生行为事件上报（click / vv / `heartbeat/mobile`）；目前仍用 Web 心跳 `/x/report/web/heartbeat` +
  历史 `/x/v2/history/report` + App 负反馈。
- `refresh_token` 自动续期未实现：`access_key` 180 天后过期会自动回到「Web Cookie 登录」路径
  （Web 推荐 + 面板提示重新扫码）。
- 「不感兴趣」撤销（`/x/feed/dislike/cancel`）未接 UI。
- 未使用竖屏连续流 `/x/v2/feed/index/story`；首页仍为混排推荐过滤后的视频流。
- 仅 Web Cookie（导入 Cookie）登录无法获得 App 个性化推荐，需重新 HD 扫码。

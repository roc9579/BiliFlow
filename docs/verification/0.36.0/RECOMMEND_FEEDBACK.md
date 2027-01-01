# v0.36.0 推荐行为闭环真机验证（OnePlus 8 / Android 13）

设备：a1911eb2（1080×2400），已登录账号；应用版本 0.36.0 / versionCode 65。

## 1. App 首页推荐流（/x/v2/feed/index）

启动冷启后首次进入推荐流，logcat：

```
D BiliFlowFeed: app feed ok n=20 track=true
```

- `n=20`：一页 20 条 = App 接口 2 批（每批 10 条），第二批复用第一批末条 `idx` 游标（`pull=false`），游标翻页生效。
- `track=true`：解析到官方 `track_id`（`gateway_fb_...`），供负反馈与画像归因使用。
- 首条视频首帧 `firstFrame key=BV1MNS7zqEhk_..._64 costMs=900`：App 卡片 aid→bvid 换算后的 bvid 可直接走 playurl / 播放链路。

## 2. 观看行为心跳（/x/report/web/heartbeat）

```
D BiliFlowFeed: heartbeat ok type=1 played=0s realtime=0s max=0s     # 首帧
D BiliFlowFeed: heartbeat ok type=2 played=27s realtime=27s max=27s  # 单击暂停
D BiliFlowFeed: heartbeat ok type=3 played=27s realtime=27s max=27s  # 续播
D BiliFlowFeed: heartbeat ok type=4 played=47s realtime=47s max=47s  # 上滑切走
D BiliFlowFeed: heartbeat ok type=1 played=0s realtime=0s max=0s     # 新视频首帧
```

- type 1/2/3/4 均 `code=0`（`reportWatchHeartbeat` 返回非 0 时会打 `watch heartbeat failed ...`，全程无失败日志）。
- 15s 定时心跳 type=0 在播放期间按周期发送，全程无失败日志；`played_time` 与 `realtime` 随播放推进（27s → 33s → 47s）。

## 3. 负反馈（/x/web-interface/feedback/dislike）

长按中央 → 功能面板「不喜欢」：

```
D BiliFlowFeed: dislike reported aid=117867861316016 reason=1
D BiliFlowFeed: heartbeat ok type=4 played=38s realtime=38s max=38s  # 旧视频退出
D BiliFlowFeed: heartbeat ok type=1 played=0s realtime=0s max=0s     # 下一条视频首帧
```

接口返回 `code=0`；当前视频被本地过滤并自动切到下一条（aid=117867861316016，来自 App 推荐流、带 track_id）。

## 4. 自动化验收（tools/acceptance.py --version 0.36.0 --skip-build）

- 冷启动 654ms、首条首帧 1120ms；
- 四场景 janky 2.83% / 2.64% / 2.22% / 1.91%；切源 3/3 命中零重载（109–123ms）；FATAL 0。
- 详见同目录 `REPORT.md` 与截图。

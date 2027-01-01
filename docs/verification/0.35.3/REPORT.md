# v0.35.3 验证：帧队列满宽 / 灵敏度 / 画面跟随 / 静音按钮尺寸（OnePlus 8 / Android 13 / 1080×2400）

## 本轮需求（用户）
1. 静音图标直径取「当前版（v0.35.2 ≈ 31dp）」与「上一版（v0.35.1 ≈ 46dp）」的中间值。
2. 帧队列（胶片条）宽度横向占满屏幕。
3. 精细调帧灵敏度降低（之前一滑就跳很多进度）。
4. 帧队列兼容横屏 / 竖屏视频，两种画幅比例都正确；主体视频画面随滑动帧实时跳到当前进度。
（竖屏由用户自行复测。）

## 实现
- **静音按钮**：`muteSize = (w * 0.118f * 5/6).coerceIn(34.dp, 50.dp)`（≈39dp；图标 `muteSize*0.52`），
  圆心仍锚定「音频行中线 × 进度条轨道末端」交点（v0.35.1 页内相对坐标）。
- **灵敏度**：由「总时长百分比」改为**时间域**——整屏宽滑动 = `FINE_SEEK_WINDOW_MS = 1500ms`
  （与视频总时长无关；`VideoProgressBar` 与全屏精细层两处手势同步）。旧 `0.08 × duration` 在 2 分钟视频上
  滑 100px 会跳约 1s（30 帧），现在约 139ms（约 4 帧 @30fps）。
- **横竖屏兼容**：`FrameSeekPreview` 每格内按 bitmap 原始宽高比等比缩放居中（不拉伸），
  并随首帧画幅自适应格高（横屏贴合画幅的矮格、竖屏保持 52dp 高格）。
- **帧队列满宽**：`BoxWithConstraints` 按屏宽估算格数（5–9 格自适应，取奇数格保证当前时间居中），
  `cellWidth = 屏宽 / 格数` 均分铺满整行。
- **主体画面实时跟随**（根因与修复，真机日志定位）：
  1. `SlotLoadControl.shouldContinueLoading` 对 `playWhenReady=false` 一律返回 false，**主槽位暂停态也被停载**
     → 暂停态 seek 到未缓冲位置时一直 `STATE_BUFFERING(2)`、画面永不刷新。修复：主槽位暂停态允许少量加载（≤2s，
     rebuffering 时直接放行）；辅助槽位保持停载。
  2. 精细拖动每 70ms 连续 `seekTo` 会打断上一发未完成的 seek，播放器全程 BUFFERING。修复：`seekForFineScrub`
     **单飞 + 合并**——在途只记录最新目标，`onPlaybackStateChanged(READY)` 时立即投下一发；松手 / 退出用
     `seekTo` 最终精确落到当前帧（同时清在途状态）。
  3. 精细模式不再启用 scrubbing mode（`setFractionalSeekTolerance(0.05)` 会让画面落到几秒外关键帧；
     普通拖动仍保留 scrubbing mode，容差改为 0）。
- **帧预览解码器健壮性**：`FrameThumbnailLoader` 接收全部候选 CDN（按序尝试前两个，单次 2.6s）、
  失败后 2.5s 冷却可重试（旧实现失败一次永久放弃 → 帧队列整条空白）、播放 1.2s 即提前预热 Retriever；
  `FrameSeekPreview` 缩略图加载失败最多重试 3 轮。

## 实测（OnePlus 8 / Android 13 / 1080×2400 / 90Hz）
| 项目 | 结果 | 证据 |
| --- | --- | --- |
| 静音按钮尺寸与位置 | ≈39dp（上一版 46dp、2/3 版 31dp 的中间值）；圆心仍与音频行中线、进度条轨道末端对齐 | `01_mute_mid_size.jpg` |
| 帧队列宽度 | 1080px 屏宽内 7 格均分铺满（边缘到边缘），横屏画面等比显示不拉伸 | `02_filmstrip_fullwidth.jpg` |
| 精细灵敏度 | 02:15 视频长按定位 00:13.025（帧 390），左滑 100px → 00:13.134（帧 394，+4 帧）；竖屏 00:17 视频 00:01.185（帧 35），左滑 200px → 00:01.441（帧 43，+8 帧） | 实测 uiautomator 文案 `mm:ss.SSS · 帧 N` |
| 主体画面跟随 | 拖动中连续截屏：视频区像素变化；最终画面与帧队列时间一致（帧 145 / 00:04.842）；日志显示每次 seek 约 70–110ms 完成 READY 并续投 pending | `03_fine_before.jpg` `04_fine_after_frame145.jpg` |
| 横/竖屏比例 | 竖屏视频 720×1280 实测：胶片格 29×52dp 等比居中；横屏 16:9 自适应矮格 | 竖屏由用户自行复测 |
| 构建 / 单测 | `testDebugUnitTest` 全绿；`assembleRelease` 成功（versionCode 61 / 0.35.3） | 本轮构建输出 |

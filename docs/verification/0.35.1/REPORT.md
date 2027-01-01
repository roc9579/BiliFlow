# v0.35.1 验证：静音玻璃按钮锚定位置修正（OnePlus 8 / Android 13 / 1080×2400）

## 需求
静音图标位置固定：**横向与音频栏对齐（同一水平线）、竖向与进度条末端对齐（同一竖直线）**，即用户标注的
「音频行中线 × 进度条轨道末端」交点；置于最上层、用磨砂玻璃解决错层重叠。

## 实现
- `VideoProgressBar` 新增 `onTrackEnd: (Float) -> Unit`：在轨道 Box `onGloballyPositioned` 回传
  `boundsInRoot().right`（进度条轨道真实右端点，不含右侧时间区）。
- `FeedScreen` 记录 `trackEndX`（轨道末端根 x）与 `audioRowCenterY`（音频行中线**页内相对 y**，
  用 `boundsInRoot().center.y - 页面容器 boundsInRoot().top` 换算，翻页滚动时不变；
  旧实现记录根坐标并加拖拽门控，翻页后会停在滚动中途的旧位置，实测偏高约 68px）。
- 静音按钮改为 `Alignment.TopStart + offset { IntOffset(cx - size/2, cy - size/2) }`，
  `cx = trackEndX - rootRect.left`、`cy = audioRowCenterY`，`opaque = true` 不透明磨砂玻璃、`zIndex(2.6f)`。

## 实测（安装后冷启 + 连续翻页）
| 检查 | 结果 | 证据 |
| --- | --- | --- |
| 首屏位置 | 圆心 x≈766 = 轨道末端 x≈768；圆心 y≈2077 = 音频行中线；圆圈约 46dp | `01_mute_circle_at_track_end.jpg` |
| 点击解除静音 | `mute=false`，玻璃按钮消失，播放恢复正常 | `02_mute_tapped_gone.jpg` |
| 翻页 2（含「展开」多行文案） | 圆圈随音频行下移，仍与轨道末端对齐 | `03_page2_aligned.jpg` |
| 翻页 3（多行简介 + BGM 文案） | 同上，位置稳定一致 | `04_page3_aligned.jpg` |

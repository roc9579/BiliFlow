# v0.35.5 验证：精细调帧灵敏度基准微调 + 力度（速度）自适应（OnePlus 8 / Android 13）

## 需求（用户）
滑动灵敏度现在又有点低，稍微加一点；并且根据滑动力度动态调节灵敏度。

## 实现
- 新增 `ui/components/FineSeek.kt` 的 `FineSeekSensitivity`（`VideoProgressBar` 长按精调手势与 `FeedScreen` 全屏精调层共用）：
  - 时间域基准 `BaseWindowMs = 2000ms`（整屏宽滑动对应当前进度毫秒数，与视频总时长无关；上一版 1500ms，+33%）。
  - 力度自适应倍率 `scaleFor(velocity)`：按拖动速度（px/s，EMA 平滑 α=0.35，停顿 >140ms 重新起算）
    在 `MinScale = 0.85`（≤250px/s 慢速微调，整屏 = 1700ms）与 `MaxScale = 2.0`（≥2000px/s 快滑，整屏 = 4000ms）之间线性过渡。
  - `fractionDelta(dx, width, duration, velocity)` = `dx/width * windowMs(velocity) / duration`，带符号增量累加（左滑前进 / 右滑回退不变）。
- 两处手势均改为「增量累加」（不再用总位移 × 变动窗口，避免变速时跳变）。

## 实测（120s / 30fps 视频，长按进入精细模式，uiautomator 读取 `mm:ss.SSS · 帧 N`）
| 操作（均横向左滑 100px） | 起始 | 结束 | 位移 | 说明 |
| --- | --- | --- | --- | --- |
| 慢速（1200ms / 83px·s⁻¹） | 00:04.144 · 帧 124 | 00:04.265 · 帧 127 | +3 帧（≈121ms） | 慢速微调更稳，可逐帧对齐 |
| 中速（300ms / 333px·s⁻¹） | 00:04.265 · 帧 127 → 续测 | 00:04.624 · 帧 138（含快滑后） | 中速单独 +4 帧（≈133ms） | 与上一版（≈4 帧）基本一致略增 |
| 快速（80ms / 1250px·s⁻¹） | 00:04.265 · 帧 127 | 00:04.492 · 帧 134 | +7 帧（≈233ms） | 约为慢速的 1.9 倍，长距离移动更省手 |

- 单测：新增 `FineSeekSensitivityTest`（慢/快倍率夹取、单调性、符号无关、整屏滑动时间与总时长无关、同位移快滑覆盖更多、非法参数返回 0），`testDebugUnitTest` 全绿；`assembleRelease` 成功（versionCode 63 / 0.35.5）。

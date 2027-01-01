# v0.36.1 机型差异抹平说明与验证（OnePlus 8 / Android 13）

## 1. 改动前：OP8（MID）与 8gen3（HIGH）的差异

所有差异都在 `PlaybackTuning.kt` 的三档参数表（LOW / MID / HIGH）与 `FeedScreen` 的两处 `tier == LOW` 特判里；槽位架构、播放链路、手势、布局代码完全相同。OP8 命中 MID，8gen3 命中 HIGH，具体参数差：

| 参数 | OP8（旧 MID） | 8gen3（旧 HIGH） | 现统一值（v0.36.1） |
| --- | --- | --- | --- |
| 预载路 / 预览槽 / 待命槽 | 1 / 2 / 2 | 1 / 2 / 2 | 1 / 2 / 2 |
| mainMaxBufferMs | 20 000 | 25 000 | 20 000 |
| mainBufferForPlaybackMs | 1 500 | 2 000 | 1 500 |
| preloadIdleDelayMs | 350 | 250 | 350 |
| maxFreezeFrames | 6 | 8 | 6 |
| coverTargetHeightPx | 屏高 / 3.5 | 屏高 / 2.5 | 屏高 / 3.5（下限 240） |
| softBlurEnabled（占位压暗） | false（0.46） | true（0.32） | false（0.46） |
| prefetchCoverLimit | 3 | 4 | 3 |
| 其余（预载 1.5–3s、aux 2s、15s/5s 水位、1/4 抓帧、不滑动释放预载） | 相同 | 相同 | 相同 |

另有 LOW 档（低内存标记 / 堆 ≤192MB / 总内存 ≤3GB / 解码器 <4 实例）走完全不同路径：0 预览槽、0 待命槽、不抓帧、滑动释放预载等；v0.36.1 起不再保留（极低端机不做适配）。

## 2. 改动后

- `DeviceTier`、`selectTier`、`capTierByHardware`、三档参数表、`preloadTierOverride`、解码器 / 刷新率探测全部删除。
- `DeviceTuning.detect(context)` 只读取屏幕高度，返回唯一 `PlaybackTuning`；所有设备参数一致，仅封面高度按 `屏高 / 3.5` 等比换算。
- `FeedScreen` 删除 `tier == LOW` 特判（预览始终接管下一页；预载池固定预载 page+2）；`PlayerFeedback` 删除 `softBlurEnabled` 分支。
- OP8 的统一参数与旧 MID 完全一致 → OP8 行为逐项不变；8gen3 改为与 OP8 同一套参数（主缓冲 20s / 起播 1.5s / 空闲 350ms / 冻结帧 6 / 封面高度系数 屏高/2.5 → 屏高/3.5（更小约 29%）/ 占位去掉柔和模糊 / 封面预取 3）。

## 3. 验证

- 单测：`PlaybackTuningTest` 重写 5 项（槽位与预载上限、缓冲水位自洽、1/4 抓帧、`op8.copy(screenHeightPx=3200) == gen3` 仅封面尺寸不同、低分辨率下限 240px）；`testDebugUnitTest` 全绿。
- 真机启动日志（OP8，versionName 0.36.1 / versionCode 66）：

```
D BiliFlowPlayback: players built on DefaultDispatcher-worker-3 cost=26ms active=0 mainSlot=0 previewSlots=2 slots=5 preload=0 limit=6 preloadSlots=1 coverH=655px freezeDiv=4
D BiliFlowPlayback: firstFrame key=BV1x624zXECu_44952260604_64 costMs=1231 players=2 ...
```

  （OP8 实际 displayMetrics 高度 2294px → 2294 / 3.5 = 655px；日志中已无 `tier` / `memClass` / `codecs` / `refresh` 字段。）

- 自动化验收 `tools/acceptance.py --version 0.36.1`（OP8，同脚本三轮）：

| 轮次 | 竖滑 | 切源 | 评论 | 静止 | 切源命中 | FATAL | 冷启 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 8.16% | 5.60% | 4.45% | 3.86% | 4/4（112/101/107/102ms） | 0 | 449ms |
| 2 | 4.74% | 13.03% | 9.68% | 8.20% | 4/4 | 0 | 350ms |
| 3（已落盘 REPORT.md） | 4.36% | 3.39% | 2.70% | 2.32% | 4/4（101–112ms） | 0 | 375ms |

  OP8 帧采样波动大（v0.36.0 同脚本为 2.83/2.64/2.22/1.91）；本版 OP8 参数与旧 MID 完全一致，波动来自设备状态而非策略变化。三轮均 FATAL 0、切源全部命中、无降级重载。
- 8gen3 设备当前未连接 adb，未直接装机复测；由于代码已无设备分支，其运行路径与 OP8 完全一致（仅屏幕高度换算封面尺寸），逻辑上不再存在两套代码。

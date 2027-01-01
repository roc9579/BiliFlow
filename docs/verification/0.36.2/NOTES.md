# v0.36.2 验证记录（OnePlus 8 / Android 13 / versionCode 67）

## 修复 1：移除双击红心特效

- 根因：v0.31.0 的 P2-6 引入了 `LikeBurst`（`PlayerFeedback.kt`）并在 `FeedScreen` 双击触发处（`GestureAction.OpenComments`）记录 `likeBurstAt` 渲染 240ms 心形动效——并非近期新增，一直存在。
- 处理：删除 `LikeBurst` 函数及 `LikeBurst` import、`likeBurstAt` 状态、`onAction` 中的触发语句、`LikeBurst(...)` 渲染调用；清理 `PlayerFeedback.kt` 中不再使用的 import。
- 双击手势语义保持不变（中央打开评论区、左右 1/4 快进快退）。
- 真机验证：连点中央两次后正常打开评论面板（评论 104 条），全仓已无 `LikeBurst` / `likeBurstAt` 引用。

## 修复 2：推荐流右侧玻璃头像显示不正常

- 根因：App 首页推荐卡片（`/x/v2/feed/index`）**不携带 UP 主头像**（`args` 只有 `up_id / up_name / tid / tname / aid`，递归扫描卡片全字段无 face / avatar URL）。v0.36.0 把推荐流切到 App 推荐后，`toAppFeedVideoItem()` 没有可用的头像来源，`authorAvatar` 恒为空，右侧玻璃按钮只显示作者首字兜底。
- 仓库层（`BiliFeedRepository`）：
  - 新增 `appAvatarCache`（mid → face 内存缓存）与 `appAvatarFetching` 去重集合；
  - `fillAppAvatars()`：解析推荐条目时命中缓存直接带真实头像；未命中的 UP 主在后台以 ≤6 并发补查官方 `x/web-interface/card?mid=...&photo=false` 并写缓存，**不阻塞推荐页返回**（同步版本实测会拖慢首屏 563ms，故改为后台预热）；日志 `app feed avatars prefetched=20/20 costMs=638`；
  - `videoDetail()` 解析 `owner.face` 时同步写入头像缓存，供后续推荐解析复用。
- UI 层（`FeedScreen`）：view 详情返回后 `updateVideoAuthor(videoId, ownerName, ownerMid, ownerFace)` 回填当前条目的作者信息（补查失败时的兜底），`authorAvatar` 同时驱动右侧玻璃按钮、作者半屏页与切源卡片。
- 真机验证：冷启首条 `@芝士华莱士`、上滑后 `@盒子酸奶`、`@丙烯菌` 的右侧圆形玻璃按钮均显示真实头像（截图 `avatar_01.jpg`、`avatar_02.jpg`）；验收切源/评论截图中的头像也正常（`02_horizontal.jpg`、`03_comments.jpg`）。

## 回归数据（OP8，自动化验收 `REPORT.md`）

- 冷启动 TotalTime 339ms（冷启序列 386–502ms，与 v0.36.1 的 350–449ms 同量级，未因头像逻辑劣化）；首条首帧 1409ms。
- 四场景 janky：竖滑 3.27% / 切源 5.19% / 评论 4.02% / 静止 3.43%；切源 4/4 命中，106–113ms；FATAL 0。
- 单测全绿（`PlaybackTuningTest` 等）。

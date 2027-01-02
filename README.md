# BiliFlow

Android 第三方哔哩哔哩客户端，像刷抖音一样刷 B 站。

*Kotlin + Jetpack Compose + Media3*

**非官方声明**：BiliFlow 是独立的非官方项目，与哔哩哔哩及其运营方无任何关联、授权或背书，不使用官方 Logo 与品牌视觉素材。内容版权归对应权利方所有，使用者需自行评估并承担第三方客户端的平台条款与账号风险。本项目以 [GPL-3.0](LICENSE) 开源。

## 特色

- **整页沉浸滑动**：推荐 / 关注 / 热门沿用官方顺序，上下滑整页切视频、左右整页切来源，返回层级「从哪里来就回哪里去」。
- **零重载切换**：5 个固定播放器槽位 + 角色互换——切源 / 翻页 / 翻回直接把已解码的槽位升级为主播放，不重载、不重建、进度连续；所有受支持机型共用同一套槽位 / 预载策略（不再按设备分档）。
- **抖音式手势**：单击暂停、双击评论（左右 1/4 快进快退）、长按倍速 / 功能面板、捏合缩放、长按进度条帧级调节；手势状态机纯 Kotlin 带单测。
- **官方推荐 + 行为反馈**：推荐流只用官方 App 首页「推荐」面板（HD profile：`/x/v2/feed/index` + `idx` 锚点，只过滤广告与不可播卡片；登录用官方 HD 扫码同时下发 Web Cookie 与 App `access_key`，未登录为官方游客推荐）；起播 VV（`click/android2` 加密上报）、原生播放心跳（`heartbeat/mobile` START/END，含倍速加权时长）、原生历史与「不喜欢」负反馈均按官方 App 接口回传，`access_key` 临近过期自动用 `refresh_token` 续期。只调公开接口，不破解会员清晰度；接口异常时其它来源可降级内置示例视频。

## 安装与构建

- 下载：[GitHub Releases](https://github.com/roc9579/BiliFlow/releases)（CI 正式密钥签名，可覆盖安装）。
- 本地构建：`./gradlew assembleDebug testDebugUnitTest --offline`（JDK 17 + Android SDK 36），产物在 `app/build/outputs/apk/`，`adb install -r` 安装。
- 发版与签名：见 [docs/RELEASE.md](docs/RELEASE.md)。

## 文档

| 文档 | 内容 |
| --- | --- |
| [docs/UX_SPEC.md](docs/UX_SPEC.md) | 手势规范、播放架构底线、Agent 工作流与测试验收约束（**规格来源**） |
| [docs/ROADMAP.md](docs/ROADMAP.md) | 优化路线：主线 / 支线、下一步与长线计划 |
| [docs/FEATURES.md](docs/FEATURES.md) | 功能清单 |
| [docs/CODE_STRUCTURE.md](docs/CODE_STRUCTURE.md) | 代码结构、开发流程与真机观测命令 |
| [docs/RELEASE.md](docs/RELEASE.md) | 签名、CI 与发版流程 |
| [docs/CHANGELOG.md](docs/CHANGELOG.md) | 全量版本线 |

## 致谢

- [GPL-3.0](LICENSE) 开源；接口字段参考 [bilibili-API-collect](https://github.com/SocialSisterYi/bilibili-API-collect)。
- 倍速进度条 Nyan Cat 像素精灵版权归原画作者所有，仅作彩蛋；`res/raw/` 内置 MDN CC0 示例视频用于离线兜底。
- 动效参考 Apple HIG / WWDC 流体交互与抖音；依赖感谢 AndroidX / Compose、Media3、OkHttp、Coil、Koin、Room、ZXing 等开源库维护者。

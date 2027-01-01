# BiliFlow

Android 第三方哔哩哔哩客户端，像刷抖音一样刷 B 站。

*用 kotlin + jetpack compose 编写*

> **交互与播放硬约束以 [docs/UX_SPEC.md](docs/UX_SPEC.md) 为准，README 不再是规格来源。**

**非官方声明**：BiliFlow 是独立的非官方项目，与哔哩哔哩及其运营方无任何关联、授权或背书，不使用官方 Logo 与品牌视觉素材。内容版权归对应权利方所有，使用者需自行评估并承担第三方客户端的平台条款与账号风险。本项目以 [GPL-3.0](LICENSE) 开源。

## 核心特色

- **整页沉浸滑动**：沿用官方推荐 / 关注 / 热门顺序，上下滑整页切换、左右整页切来源，视频与每页 UI 一起滑走，顶栏与系统级覆盖层留在屏幕层；返回层级遵循「从哪里来就回哪里去」。
- **来源全页常驻 + 角色互换播放器**：中高端 `PlayerController` 持有 5 个固定 `ExoPlayer` 槽位（主播放 / 预览下一张卡片 / 保留上一张主卡片 / **2 个来源待命槽位**），每个槽位绑定一个常驻 `PlayerView`；启动时把推荐 / 关注 / 热门另外两张来源卡片的当前视频预解码到首帧并静音暂停，配合 `PageCardSnapshot` 恢复的文案与右侧栏，横拖或点胶囊时滑入的就是「视频 + 文案 + 右侧栏都已加载好的整页」，切源前 1–3ms 直接**角色互换**升级为主播放（不重载、不重建视图、进度连续）；上下滑、翻回同样角色互换；`playUrl` 按 `bvid_cid_qn` 缓存、启动时并行预取并预热磁盘缓存，按设备内存分级限制路数（低端仅主槽位 + 最多 1 路预载、滑动中释放），首帧占位始终以 `onRenderedFirstFrame` 撤场。
- **纯 Kotlin 手势状态机**：单击 / 双击 / 拖动 / 长按的消歧与状态迁移全部在 `GestureStateMachine` 中完成并带单元测试；双击中央 2/4 打开底部面板的评论页签且绝不触发单击暂停，250ms 双击窗口，左 / 右 1/4 快退快进，长按两侧倍速、中间呼出功能面板。
- **公开接口 + 离线兜底**：只调用 B 站 Web 端公开接口（WBI 签名、buvid 指纹、Cookie 加密存储），不破解会员清晰度；接口不可用或风控拦截时自动降级到内置 MDN CC0 示例视频，交互链路始终可用。

## 安装

### 下载在线构建产物（推荐）

从 [GitHub Releases](https://github.com/roc9579/BiliFlow/releases) 下载最新 `BiliFlow-v0.28.0.apk` 安装到 Android 8.0+ 设备即可（CI 使用仓库 Secrets 正式密钥签名，可覆盖安装后续版本）。

### 本地构建

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest --offline
```

Windows 下使用 `.\gradlew.bat assembleDebug testDebugUnitTest --offline`；需要 JDK 17 与 Android SDK Platform 36。调试包输出在 `app/build/outputs/apk/debug/app-debug.apk`，可用 `adb install -r` 安装。

### 发布签名 Secrets（4 个名称）

在仓库 **Settings → Secrets and variables → Actions** 配置以下机密后，工作流会使用你的正式密钥签名；未配置时回退一次性 CI 密钥：

- `BILIFLOW_KEYSTORE_BASE64`
- `BILIFLOW_KEYSTORE_PASSWORD`
- `BILIFLOW_KEY_ALIAS`
- `BILIFLOW_KEY_PASSWORD`

完整的 `keytool` / PowerShell 生成与导出步骤见 [docs/RELEASE.md](docs/RELEASE.md)。

## 技术栈

| 层次 | 选型 |
| --- | --- |
| 语言 | Kotlin 2.x、Gradle Kotlin DSL、KSP、Android Gradle Plugin |
| UI | Jetpack Compose（BOM 2025.12.01）、Material 3、`VerticalPager`、Canvas 自绘、AGSL `RenderEffect` 玻璃折射 |
| 播放 | Media3 ExoPlayer 1.11.1（中高端 5 槽位角色互换：主 / 预览 / 保留 / 2 来源待命 + 分级预载池，低端仅主槽位）、`MediaSessionService`（角色互换后改绑会话）、共享 `SimpleCache`（LRU 256MB） |
| 网络 | OkHttp 4.12.0、org.json；WBI 签名、buvid 设备指纹、统一请求头与错误码翻译 |
| 图片 | Coil 3.1.0（封面 / 头像按显示尺寸降采样请求） |
| DI | Koin 4.1.1（`di/AppModule.kt`） |
| 存储 | SharedPreferences（偏好 / 搜索历史 / 续播进度）、Android Keystore AES-256/GCM（凭据加密）、Room 2.8.5 |

## 版本

最新发布版本 **v0.28.0**（`versionCode 45`，源码已到 **v0.31.1 / versionCode 49**，未发版）：v0.31.1 回退 SurfaceView 至 TextureView 修复快速滑动 / 切源卡帧、UI 与视频分离及状态栏图标异常；v0.31.0 收尾路线图 P1/P2——API 34+ SurfaceView + PixelCopy 直通合成、R8（APK 20.2MB → 5.4MB）+ Baseline Profile、`page+1/page+2` 首帧占位全覆盖、非当前页降载、ExoPlayer 后台构造、scrubbing 加速、帧率匹配、解码器/刷新率分级、应用内帧指标、双击爆心；8gen3（120Hz / 1440×3200）五大场景 `gfxinfo` janky 0%。v0.30.0：v0.30.0 为「抖音级流畅」帧预算治理——凭据 Keystore 解密改为内存缓存（根因：组合期 / 换源主线程每次 AES-GCM 解密耗时可达数百 ms）、摘除整屏 AGSL 折射并按尺寸缓存玻璃位图、组合期零动画读取、进度条改为绘制阶段逐帧驱动、面板 / 抽屉 / 卡片页可见性门控延迟卸载、槽位角色化 LoadControl（预览 / 待命首帧即停载）、fling 与横滑速度交接、弹幕准备后台化；OnePlus 8 同脚本实测上下滑 janky 13.05% → 2.00%、切源 6.31% → 1.83%，详见 [docs/OPTIMIZATION_ROADMAP.md](docs/OPTIMIZATION_ROADMAP.md) 与 CHANGELOG。v0.29.0 依据 8gen3 录屏治理性能与可靠性；更早版本把视频详情面板与评论面板合并为同一底部面板（`VideoSheet`，顶部居中「简介 | 评论」双页签，选中白色加粗 + 粉色下划线）；简介页签按 B 站视频详情编排——作者头像 / 昵称 / 粉丝与视频数 / 关注胶囊、标题与收起箭头、播放量 · 弹幕数 · 发布日期 · 正在看人数、BV 号与转载声明、简介正文、话题标签 chip、点赞 / 不喜欢 / 投币 / 收藏 / 分享功能行、合集与选集、相关推荐；弹出逻辑（双击中央开评论、点标题 / 简介 / 选集开简介、与画质面板互斥、上挤视频、下拉关闭）与暖粉近黑配色保持不变。v0.25.0 进一步突破单 Player：第二路静音预览播放器常驻预解码下一张卡片（切页即真实画面、落定无缝接管）、推荐/关注/热门可横向跟手拖成三张卡片、切源占位升级首帧级画面、进度条长按进入帧级精细调节。v0.26.0 长按进度条升级为帧级胶片预览（缩略图条 + 毫秒/帧号 + 拖动实时 seek 预览主画面），并修复切源卡顿：各来源并行预取、切源由预览播放器优先出画面、旧画面垫底不黑屏。v0.27.0 起播放器升级为角色互换（主 / 预览 / 保留）：切源、翻页、翻回直接互换升级为主播放器，不重载不重建视图；启动预热其它来源首条磁盘缓存。v0.28.0 进一步为推荐 / 关注 / 热门各配一个常驻已解码首帧的来源视频与文案 / 右侧栏快照，切源动画启动前即完成角色互换，并移除启动加载背后的「圆圈 + B」图标。v0.29.0 依据 8gen3 真机录屏治理性能与可靠性：URL 过期的待命槽位原槽位重载后就绪即互换（修复 2-3s 慢路径）、互换增加 READY 门禁、HIGH 档预载降为 1 路、冷启动待命槽位错峰加载、待命图层空闲隐藏，切源 firstFrame 实测 94–163ms。完整版本线见 [docs/CHANGELOG.md](docs/CHANGELOG.md)。

## 文档

- [docs/UX_SPEC.md](docs/UX_SPEC.md)：交互与播放硬约束（规格来源）
- [docs/需求方案.md](docs/需求方案.md)：需求复述、实现与验证记录
- [docs/FEATURES.md](docs/FEATURES.md)：详细功能 / 手势 / 画质 / 弹幕 / 返回层级
- [docs/RELEASE.md](docs/RELEASE.md)：GitHub Actions、签名 Secrets 与发版流程
- [docs/CHANGELOG.md](docs/CHANGELOG.md)：M4–M22 全量版本线
- [docs/CODE_STRUCTURE.md](docs/CODE_STRUCTURE.md)：代码结构、分层约定与开发流程
- [docs/OPTIMIZATION_ROADMAP.md](docs/OPTIMIZATION_ROADMAP.md)：对标抖音短视频最佳实践的性能与动效优化分析、约束重评与实测数据

## 致谢与许可

- **GNU GPL v3.0**：以 [LICENSE](LICENSE) 开源，依赖与衍生作品需遵守对应许可。
- **bilibili-API-collect**：公开 Web 接口字段与参数参考（WBI 签名、历史游标、稍后再看、评论与互动写操作等）。
- **Nyan Cat**：倍速进度条使用经典 6 帧 34×21 像素精灵（`app/src/main/res/drawable-nodpi/nyan_frame_1..6.png`），原画版权归原作者所有，仅作彩蛋展示。
- **MDN / CC0 示例视频**：`app/src/main/res/raw/` 内置公共领域示例视频用于离线兜底。
- **Apple Human Interface Guidelines / WWDC 流体交互**：弹簧物理、手势驱动转场、惯性投射与模态层级的参考来源。
- **开源库**：AndroidX / Jetpack Compose & Material 3、Media3 ExoPlayer、OkHttp、Coil、Koin、Room、ZXing、Lottie、Haze、JUnit 及 Gradle / Kotlin 工具链，感谢各自维护者与贡献者。

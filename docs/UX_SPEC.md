# B 站第三方安卓客户端 · UX 与交互规范（UX_SPEC）

> 用途：每次让 AI（Workbuddy 等）修改播放页、手势、动效、生命周期前，**先让它读本文件**，再下具体需求。  
> 项目目标：像刷抖音一样上下滑刷 B 站视频。

---

## 1. 技术栈定稿

| 层           | 选型                                                   |
| ----------- | ---------------------------------------------------- |
| UI          | Kotlin + Jetpack Compose                             |
| 播放器         | Media3 (ExoPlayer)，不自研内核、不接火山引擎 SDK                  |
| 网络/图片/缓存/DI | Ktor 或 OkHttp / Coil / Room / Koin 或 Hilt            |
| 后端（可选）      | Rust + axum + reqwest + tokio，双模式：公开数据直连、登录态/反代走 BFF |

视觉基调：暗色深灰蓝底 + B 站粉点缀，20–28dp 圆角、胶囊底栏、磨砂层（Haze）、Material Symbols Rounded / Phosphor Duotone 图标。

---

## 2. 架构硬约束（最高优先级，违反即不验收）

1. **播放器实例固定且运行期绝不重建**（v0.27.0 起取代原「唯一 ExoPlayer / 唯一 PlayerView」约束；v0.28.0 扩展来源待命槽位）：App 级 `PlayerController` 持有 5 个固定物理槽位（主播放 / 预览 = 下一张卡片 / 保留 = 上一张主卡片 / 2 个来源待命 = 推荐 / 关注 / 热门中另两张来源卡片的当前视频），每个槽位绑定一个常驻 `PlayerView`（`TextureView`），由 App 单例持有、与前台 `PlaybackService` 共用媒体会话。低端机只使用前 3 个槽位（`standbySlots = 0`）。禁止在 Composable 内创建 Player、发网络请求、用局部 `remember` 存播放状态。
2. 切页 / 切源优先**角色互换（零重载）**：待播视频已由预览槽位、保留槽位或来源待命槽位承载时，直接把它升级为主槽位（同一路 ExoPlayer 与已渲染首帧的 TextureView 直接成为主画面，不 `setMediaSource` / `prepare` / 重建视图）；切源时新主槽位在页面滑入动画启动前完成升级，旧主槽位带着已解码画面与精确进度原样变成该来源的新待命槽位，配合 `PageCardSnapshot` / `SourceCardOverlay` 让视频、文案与右侧栏在过渡开始时即全部就绪。只有目标未被任何槽位承载（首次进入未预热来源 / 低端机禁用预览与待命 / 槽位出错）时才回退到主槽位 `setMediaSource` 重新加载，且绝不新建 ExoPlayer 或 PlayerView。
3. `playUrl` 在 ViewModel 内用 `Map<bvid_cid_qn, PlayStreams>` 缓存（key 含 bvid / cid / 清晰度），回滑同一视频不得再次请求；`prefetchPlayUrls()` 预取下一页地址。
4. **帧隔离优先于「状态全部外置」**（v0.30.0 修订）：播放 / 路由 / 数据状态归 `ViewModel` / `PlayerController`（显式 `Idle / Loading / Playing / Paused / Error` 状态机），Composable 只读状态、只发事件（`onTap` / `onDoubleTap` / `onLike` / `onPageChanged`）；视图局部状态允许留在最小 Composable 作用域。**硬约束：任何逐帧变化的动画值、滚动偏移、播放进度只允许在 `graphicsLayer {}` / `drawBehind` / `Canvas` 绘制 lambda 中读取，组合期禁止读取；调试期验收「动画 / 切页 / 切源期间根作用域重组 = 0」。**
5. 手势阈值与状态迁移写成**不依赖 Compose 的纯 Kotlin 类**，便于单测。
6. `VerticalPager` 设置 `beyondBoundsPageCount = 1`，并预取下一页 `playUrl`。
7. `onDestroy` 是 Player 与 MediaSession 的唯一释放点，避免解码器泄漏。
9. **v0.31.0 渲染 / 构建约束**：① 视频层统一 TextureView（v0.31.1：SurfaceView 多槽位 HWC 层与 Compose `graphicsLayer` alpha/translation 不同步，实测卡帧与 UI/视频分离，已回退；不得再启用 SurfaceView，除非改为纯 View 层级变换并全场景回归），空闲槽位不参与绘制，同时渲染路数 ≤2；深色全屏必须显式 `isAppearanceLightStatusBars=false`；② release 必须开启 R8 + 资源压缩并随包携带 `baseline-prof.txt`（`profileinstaller` 安装生效）；③ 非当前页通过 `LocalGlassReduced` 只画单层渐变底，不分配高光装饰位图；④ 解码器并发实例数 < 6 或 120Hz + 堆 ≤384MB 时自动降级档位（用户 override 优先）；⑤ 主槽位启用 `VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS`，进度条拖动启用 Media3 scrubbing mode；⑥ 微交互 ≤250ms 且只走 `graphicsLayer`。

8. **帧预算与主线程禁令（v0.30.0 新增）**：① 禁用整屏 `RenderEffect` / `Modifier.blur` / 整屏 `CompositingStrategy.Offscreen`；`GlassRefractionShader` 自 v0.30.0 弃用，不得再挂到视频层或任何全屏图层；② 禁止在组合期或主线程同步访问 Android Keystore、磁盘或同步 binder（凭据统一走 `CredentialStore` 内存缓存 + 后台线程预热）；③ 重型浮层（`VideoSheet` / `DrawerSheet` / `LibraryScreen` 等）只在可见或退场动画期间入组合，隐藏后延迟卸载，禁止无条件参与根重组；④ 视频之上的玻璃控件使用按尺寸 / 高亮缓存的预渲染位图（单次 `drawImage`），不叠加 elevation 投影；⑤ 进度条只在自身绘制阶段读取 `controller.progress.value`，播放中使用 `withFrameNanos` 帧时钟逐帧重绘，组合期不得订阅进度 StateFlow。

> **落地说明（v0.29.0，取代 v0.19.0 的单实例说明与 v0.27.0 三槽位说明）**：中高端 5 个固定 `ExoPlayer` 槽位（主 / 预览 / 保留 / 2 来源待命）由 App 级单例 `PlayerController` 持有，`player` / `previewPlayer` 是按角色索引计算的只读属性；`PlaybackService`（`MediaSessionService`）监听 `controller.mainSlot`，角色互换后把媒体会话改绑到新的主播放器（只重建会话、绝不重建播放器）。中端 / 高端 `previewSlots = 2`、`standbySlots = 2`（`maxActivePlayers` = MID 6 / HIGH 6，HIGH 档预载 1 路：5 路常驻槽位已占满解码器，2 路预载会挤慢预览与动画），低端均为 0（只用主槽位，行为与旧的单播放器一致）。另有按设备分级懒创建的无 Surface 静音预载播放器只负责把后续视频开头写入共享磁盘缓存（见 §3）；启动预取还会把其它来源首条开头字节预热进同一磁盘缓存并解码到两个来源待命槽位（不新建播放器，且在主播放首帧渲染完成后错峰串行加载），切源时直接角色互换；互换只允许升级 `STATE_READY` 且已出首帧的槽位，URL 过期导致待命槽位不可用时在原槽位重载（`reloadStandby`）后就绪即互换，不走主槽位全量重载。

---

## 3. 播放策略（对齐抖音同款，Android 用 Media3 实现）

目标：首帧压到 100–300ms，上下滑不白屏、不重缓冲。

| 抖音策略 | 含义                                                 | 本项目实现                                                                                                                                                   |
| ---- | -------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 预加载  | 播当前时提前下后续 3–5 条，单条约 800KB；缓冲 ≥15s 启动、<5s 停止，不抢当前带宽 | `DefaultPreloadManager` + `TargetPreloadStatusControl`：**下一条预载 5s、上一条 3s、隔两条只选轨、隔四条只 prepare**；动态流必须用 PreloadManager，不用只线性预载下一个的 `PreloadConfiguration` |
| 预渲染  | 提前解码渲染下一视频，首帧当封面                                   | 预览槽位预解码「下一张卡片」首帧（首帧后暂停、拖过半页起播），2 个来源待命槽位分别预解码推荐 / 关注 / 热门中另两张来源卡片当前视频到首帧（静音暂停）；切页 / 切源在页面滑入前直接把对应槽位升级为主播放器（角色互换，零重载，见 §2），配合快照还原的文案 / 右侧栏实现全页无感切换       |
| 播放提前 | 手指抬起、下页将要露出时就起播，不等滑动停止                             | 手指拖动跨过半页（`currentPage` 变化）即触发 `onPageChanged`，不等 `settledPage`；惯性阶段只认最终落定页，页面底图 / 占位仍以稳定页为准                                                             |
| 异步调用 | 切页播放器操作不阻塞主线程                                      | `setMediaItem` / `prepare` 由 Player 线程处理，不在 Composable 主线程同步执行                                                                                          |
| 封面图  | 非黑首帧当封面，杜绝黑白屏                                      | B 站封面 Coil 加载 + 模糊背景层，首帧出后淡入                                                                                                                            |

**关键**：`DefaultPreloadManager` 必须与 ExoPlayer 使用**同一个 Builder** 构建，才能共享底层组件。

> **落地说明（v0.28.0）**：本项目未接入 `DefaultPreloadManager`，而是用按设备分级懒创建的无声预载 ExoPlayer + `SimpleCache`（LRU 256MB，按 `bvid_cid_qn` 稳定 key）把后续视频开头约 12s 写入共享磁盘缓存；固定槽位角色互换（主 / 预览 / 保留 / 2 来源待命）让切页、翻回、切源与切回刚离开的来源都零重载；启动时并行预取其它来源首屏、首条 playUrl、首条首帧级占位图，并把首条开头字节预热进磁盘缓存。竖向滑动相邻页展示预览槽位实时画面 / 冻结帧 / 首帧级占位，避免闪清晰大图。
>
> **落地说明（v0.30.0，帧 / 带宽预算）**：每个槽位绑定 `SlotLoadControl`——主槽位缓冲上限 12–25s（起播 1.5–2s、重缓冲 3s，仍满足 15s 预载启动水位），预览 / 保留 / 来源待命槽位前方缓冲上限 2s 且 `playWhenReady=false`（首帧渲染后 `pause()`）立即停载；预载路缓冲 1.5–3s（单条约 800KB–1.5MB 量级），`warmCache` 上限 1MB；播放器关闭 `MediaMetricsListener` 平台诊断。进度条播放中逐帧重绘（90Hz 实测静止播放 475 帧 / 5s、0 janky）；弹幕 `prepare`（数千条文本测量）在 `Dispatchers.Default` 执行，且只在播放时逐帧重绘。

横屏中长视频：模糊封面/当前帧铺底 + 中间完整 16:9 画面（沉浸模式开关），不硬裁切；竖屏短视频直接填满。弹幕用 Compose `Canvas` 自绘时间轴引擎，不引老旧重库。

---

## 4. 手势与交互规范（Compose 官方）

- `VerticalPager` 管上下滑；自定义 `pointerInput` 只在透明手势层判单击 / 双击 / 长按，**识别后必须调用 `PointerInputChange.consume()`**，防止与 Pager、右侧互动栏按钮抢事件。
- 双击窗口 **250ms**：命中即发 `onLike` 并**取消待执行的单击**；超时才算单击 → 切换播放/暂停并短暂显示控件。
- 右侧互动栏（头像+关注、点赞、投币、收藏、评论、分享）按钮自行消费事件，不冒泡到手势层。
- 事件表（v0.19.0 起双击中央恢复为打开评论区，与详情面板 / 画质面板互斥、不暂停播放）：
  - 单击 → 播放/暂停 + 短暂显控件
  - 双击中央 2/4 → 打开评论区（不触发单击、不暂停）；双击左 / 右 1/4 → 快退 / 快进 10s
  - 上下滑 → Pager 切页并提前起播（跨过半页即换源）
  - 右侧点击 → 对应互动动作
  - 双击 / 长按等手势结果配轻触感反馈（`HapticFeedback`）
- 快速连滑不得串页播错视频。

---

## 5. 动效规范（Material 3 官方数值）

v0.30.0 起废除「Material 3 时长表 + 单动效 ≤400ms」与 Apple 弹簧双轨并存的写法（弹簧没有固定时长，两套规范互相矛盾），统一为一套 `IosMotion` Token：

| 场景 | 参数（响应 / 阻尼） | 规则 |
| --- | --- | --- |
| 来源横滑 / 整页推入 / 抽屉 | `PageSpring` response 0.40s、damping 1.0；来源横滑与胶囊共用 `TabSpring` 0.28s | 可中断；松手速度必须交接为初速度（`VelocityTracker` → `animateTo(initialVelocity)`） |
| 上下滑吸附 | `PagerSnapSpring` stiffness 600（response≈0.256s）、damping 0.9 | `PagerSnapDistance.atMost(1)`，一次 fling 最多翻 1 页 |
| 底部面板 | `SheetSpring` 0.30s、damping 0.8（下拉跟手 1:1，橡胶越界） | 松手速度交接；退出 `tween 180ms Accelerate` 抛出 |
| 同层内容切换 | `TabSpring` 0.28s、damping 1.0 | — |
| 微交互（按压 / 点赞 / 投币） | 120–250ms 或短弹簧 | 只改 `graphicsLayer` 缩放 / 透明度，不触发布局；单次不超过 300ms |
| 进度条 / 弹幕滚动 | 帧时钟（`withFrameNanos`）逐帧驱动 | 只在绘制阶段读进度，组合期零重组 |

- **退出比进入快**；禁止 AI 自行拍脑袋定随机数值，新动效必须登记在 `IosMotion` 并附改前 / 改后 `gfxinfo`。
- **动画期间零重组、零布局、零 RenderEffect 挂载 / 摘除**：动画状态只允许写进 `graphicsLayer{}` / `draw{}`。

---

## 6. 参考骨架（注释含每步与恢复操作）

```kotlin
// 步骤1：显式播放状态机，UI 按状态渲染，不用一堆布尔值组合
// 恢复操作：播放失败转 Error，只换 mediaItem 重试，不重建 Player
sealed interface PlayState {
    data object Idle : PlayState
    data object Loading : PlayState
    data object Playing : PlayState
    data object Paused : PlayState
    data class Error(val msg: String) : PlayState
}

class FeedViewModel(app: Application) : AndroidViewModel(app) {
    // 步骤2：播放器槽位由 App 级单例持有（示意），切页/切 Tab 都不重建实例
    // 恢复操作：onCleared 统一 release；黑屏或系统回收后重新 setMediaItem 当前页，勿新建实例
    val player = ExoPlayer.Builder(app).build().apply {
        repeatMode = Player.REPEAT_MODE_ONE
    }

    // 步骤3：playurl 缓存，回滑不再重新请求
    private val urlCache = mutableMapOf<String, String>()
    suspend fun playUrl(bvid: String): String =
        urlCache[bvid] ?: repo.fetchPlayUrl(bvid).also { urlCache[bvid] = it }

    // 步骤4：显式状态 + 唯一事件入口，UI 只调这里
    private val _state = MutableStateFlow<PlayState>(PlayState.Idle)
    val state: StateFlow<PlayState> = _state

    fun onPageChanged(bvid: String) {
        viewModelScope.launch {
            _state.value = PlayState.Loading
            player.setMediaItem(MediaItem.fromUri(playUrl(bvid)))
            player.prepare(); player.play()
            _state.value = PlayState.Playing
        }
    }

    override fun onCleared() {
        player.release() // 唯一释放点，避免解码器泄漏
        super.onCleared()
    }
}

@Composable
fun FeedScreen(vm: FeedViewModel) {
    val pager = rememberPagerState { vm.items.size }

    // 步骤5：只发事件，不在 Composable 里创建 Player / 发请求
    LaunchedEffect(pager.currentPage) {
        vm.onPageChanged(vm.items[pager.currentPage].bvid)
    }

    Box(Modifier.fillMaxSize()) {
        // 步骤6：PlayerView 按固定槽位常驻（v0.28.0：中高端 5 槽位 = 主 / 预览 / 保留 / 2 来源待命，各自绑定常驻 TextureView），
        // Pager 翻页 / 切源优先角色互换，不换视图、不重建 Player
        // 恢复操作：若 attach 异常，先 detach 旧父布局再重新 attach，勿 new PlayerView
        AndroidView(
            factory = { ctx -> PlayerView(ctx).apply { useController = false; player = vm.player } },
            modifier = Modifier.fillMaxSize()
        )

        // 步骤7：Pager 层只放透明手势区 + 右侧互动栏 + 信息，绝不放 PlayerView（播放层固定为槽位图层）
        VerticalPager(
            state = pager,
            beyondBoundsPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { page -> VideoOverlay(vm.items[page], vm) }
    }
}
```

> 实际落地时以 App 级单例 `PlayerController` 持有固定槽位（主 / 预览 / 保留，角色互换）、`PlaybackService` 托管 `MediaSession`（角色互换后改绑新主播放器）为准；上述骨架用于说明状态归属与「实例不重建」原则。

---

## 7. 验收清单（逐条通过才算完成）

- [ ] 连续滑 10 条视频：内存不持续上涨，不报 `MediaCodec` 泄漏
- [ ] 回滑第 3 条：**不重新请求** `playUrl`，直接命中缓存起播
- [ ] 切 Tab 再回播放页 / 推荐 ↔ 热门 来回切：走角色互换（或回退重载），Player 实例不变、不新建 / 不重建 PlayerView、无整屏黑帧
- [ ] 双击**不触发**单击暂停；快速连滑不串页播错视频
- [ ] 弱网下先出模糊封面再出首帧，不长时间白屏
- [ ] 手指抬起即切页起播，不等滑动完全停止
- [ ] 所有手势处理均调用 `consume()`，右侧按钮点击不触发播放暂停
- [ ] 性能门槛（v0.30.0）：上下滑 / 切源 / 面板 / 抽屉 / 推入动画 `gfxinfo` **janky < 3%**、P95 ≤ 1.5×刷新周期、P99 ≤ 2×；动画期间根作用域 **0 重组**
- [ ] 播放中进度条逐帧平滑（`withFrameNanos` 驱动），组合期无进度 StateFlow 订阅；静止播放 0 janky
- [ ] 主线程无 Keystore 解密 / 整屏 RenderEffect / 隐藏面板空转组合（可用 25–35ms 主线程看门狗或 Perfetto 复核）

---

## 8. 给 AI 的协作约定

- 每个步骤写清注释并控制篇幅，**恢复操作方法必须写进注释**。
- 先自查播放器实例是否固定（`PlayerController` 的槽位数组，运行期不新建 / 不重建）、是否还有 Composable 内建 Player / 发请求、切页 / 切源是否「角色互换优先」，再交付**完整文件**，不要只给 diff 片段。
- 编译或运行报错时，贴出**完整报错日志**，不要猜着改。
- 本轮只改指定文件，不「顺便美化 UI」、不重写整个 App。
- **帧预算自查（v0.30.0 新增）**：组合期不得读取动画值 / 进度 / 滚动偏移；不得新增整屏 `RenderEffect` / `blur` / 整屏离屏合成；不得在主线程同步访问 Keystore / 磁盘 / 大 JSON；新增重型浮层必须做可见性门控（不可见不入组合）。
- 动效或性能相关改动必须附改前 / 改后 `dumpsys gfxinfo`（Total frames / Janky / P90 / P95 / P99 / Slow UI / Slow draw）或 Perfetto 证据，禁止只凭主观描述声称「更流畅」。

---

## 9. 官方参考文档

- Media3 预加载（DefaultPreloadManager）：<https://developer.android.google.cn/blog/posts/elevating-media-playback-introducing-preloading-with-media3-part-1>
- Compose 手势（consume 规范）：<https://developer.android.com/compose/ui/gestures>
- Compose Pager：<https://developer.android.com/compose/ui/layout/pager>
- MediaSessionService 后台播放：<https://developer.android.com/media/media3/session/background-playback>
- Media3 ExoPlayer 基础：<https://developer.android.com/media/media3/exoplayer>
- Material 3 动效时长与缓动：<https://m3.material.io/styles/motion/easing-and-duration>
- 火山引擎「抖音同款短视频最佳实践」：<https://docs.volcengine.com/docs/video-on-demand/ios-player-short-video-best-practices>

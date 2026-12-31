# BiliFlow 品牌资源（图标 / 字标）

本目录保存 v0.22.2 定稿的启动图标与自绘「bilibili 风格」字标资源，以后想复用或重新生成时从这里找。

## 文件

| 文件 | 说明 |
| --- | --- |
| `biliflow-wordmark.svg` | 自绘 BiliFlow 字标（Baloo 2 ExtraBold 转曲，纯路径、无外链、无字体依赖；B 内孔为右向播放三角、两个 i 为双斜杠、整体右倾 10°）。根节点 `fill="#FF6699"` 单处控色，改 `#00AEEC` 即蓝色；`<g id="base-word-unmodified" style="display:none">` 为未改造底字，交换 `display` 即可回退。 |
| `biliflow-icon-1080.png` | 定稿启动图标 1080×1080 主图（白底圆角、浅灰小电视、粉色字标），即 `tools/icon_preview.png` 的副本。 |

## 定稿图标样式（v0.22.2）

- 纯白圆角底（legacy 圆角半径 500@2160；圆形版为白圆）。
- 极浅灰 `#ECECEF` 小电视底纹：大圆角外框 `[350,560,1810,1720]`（圆角 290、描边 112）+ 两根短粗圆头天线。
- 粉色 `#FF6699` 自绘字标「BiliFlow」：墨迹宽 1780（2160 画布，约 82% 图标宽），垂直中心 y=1128，横跨电视外框中央。

## 怎么重新生成

1. **只重出图标（各密度 mipmap + 预览图）**：在仓库根目录执行

   ```bash
   C:/Python314/python.exe tools/generate_launcher_icon.py
   ```

   脚本读取 `tools/biliflow-wordmark.png`（透明底字标 2048 渲染），输出 5 个密度的 `ic_launcher.png` / `ic_launcher_round.png` / `ic_launcher_foreground.png` 以及 `tools/icon_preview.png`。依赖 Pillow。

2. **由字标 SVG 重新渲染字标 PNG**（如需改色后同步到图标）：把 `docs/brand/biliflow-wordmark.svg` 的 `width/height` 改成 2048、删掉 `base-word-unmodified` 组，保存为临时 SVG，再用 Edge 无头透明渲染：

   ```bash
   msedge --headless=new --disable-gpu --hide-scrollbars --default-background-color=00000000 \
     --window-size=2048,2048 --screenshot=wordmark_2048.png file:///路径/wordmark_render.svg
   ```

   结果覆盖 `tools/biliflow-wordmark.png` 后重新执行第 1 步。

3. **由字体重新生成字标 SVG**：`tools/build_wordmark_svg.py`（依赖 `fonttools`、`skia-pathops` 与 Baloo 2 ExtraBold TTF），输出 `final_wordmark.svg`，覆盖 `docs/brand/biliflow-wordmark.svg`。

## 相关记录

- 需求与实现：`docs/需求方案.md` 第 43 节（字标 SVG）、第 43.1 节（字标用于启动图标与真机验证）。
- 版本：v0.22.2 / versionCode 36；真机（OnePlus 8 / Android 13）桌面实测通过。

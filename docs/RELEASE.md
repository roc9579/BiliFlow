# 发版、CI 与签名

> 交互与播放硬约束以 [UX_SPEC.md](UX_SPEC.md) 为准；功能细节见 [FEATURES.md](FEATURES.md)。

## 1. 在线发版（GitHub Actions，推荐）

工作流文件：`.github/workflows/release.yml`。推送 `v*` 标签或在 Actions 页面手动触发 `Build and Release APK` 时执行：

1. 检出源码、配置 JDK 17 与 Gradle 缓存；
2. 使用 runner 预装 Android SDK，`sdkmanager` 安装 `platforms;android-36` 与 `build-tools;36.0.0`；
3. 读取仓库 Secrets 中的正式签名密钥（未配置 `BILIFLOW_KEYSTORE_BASE64` 时回退一次性 CI 密钥，仅保证产物可安装）；
4. `./gradlew assembleRelease testDebugUnitTest --no-daemon`；
5. 把签名后的 `BiliFlow-v<versionName>.apk` 与自动生成的更新说明发布到 GitHub Releases（需要仓库 Actions 写权限）。

发版步骤：

```bash
git tag v0.28.0 <commit>
git push origin v0.28.0
```

或在本仓库 **Actions → Build and Release APK → Run workflow** 手动触发（tag 留空则使用 `app/build.gradle.kts` 的 `versionName`）。

## 2. 发布签名密钥（GitHub Secrets）

签名密钥不入库。**本机构建**：在 `local.properties`（不入库）中配置 `biliflow.storeFile` / `biliflow.storePassword` / `biliflow.keyAlias` / `biliflow.keyPassword` 四项即可与 CI 同签名（构建脚本优先读 local.properties，缺失时回退环境变量）。

在仓库 **Settings → Secrets and variables → Actions → New repository secret** 添加以下 4 个机密：

| Secret 名称 | 填写内容 |
| --- | --- |
| `BILIFLOW_KEYSTORE_BASE64` | 签名 keystore 文件（`.jks`）的 Base64 单行文本 |
| `BILIFLOW_KEYSTORE_PASSWORD` | keystore 密码（`storepass`） |
| `BILIFLOW_KEY_ALIAS` | 密钥别名（如 `biliflow`） |
| `BILIFLOW_KEY_PASSWORD` | 密钥密码（`keypass`，一般与 keystore 密码相同） |

本地生成 keystore 并导出 Base64（在仓库外目录执行，切勿把 `.jks` 提交进 Git）：

```bash
keytool -genkeypair -v -keystore biliflow-release.jks -alias biliflow \
  -keyalg RSA -keysize 2048 -validity 10000
# Windows PowerShell：导出单行 Base64 到剪贴板，粘贴为 BILIFLOW_KEYSTORE_BASE64
[Convert]::ToBase64String([IO.File]::ReadAllBytes("biliflow-release.jks")) | Set-Clipboard
# macOS / Linux：base64 -w0 biliflow-release.jks（macOS 用 base64 -i biliflow-release.jks）
```

请自行妥善备份该 keystore 与密码；丢失后新版本将无法覆盖安装旧版本。后续版本沿用同一密钥即可保持签名一致、支持覆盖安装。

## 3. 本地构建

环境要求：JDK 17、Android SDK Platform 36（`compileSdk = 36`，`minSdk = 26`，`targetSdk = 36`）。在 `local.properties` 配置本机 SDK 路径（已被 Git 忽略）：

```properties
sdk.dir=/path/to/Android/Sdk
```

```bash
# 调试包
./gradlew assembleDebug

# 本地单元测试（手势状态机、设备分级策略、Cookie 解析、WBI 签名等纯逻辑）
./gradlew testDebugUnitTest

# 安装到已连接的设备
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Windows 下可用 `.\gradlew.bat assembleDebug testDebugUnitTest --offline`（依赖已缓存时可离线构建）。

Release 包在设置 `BILIFLOW_KEYSTORE_PATH` / `BILIFLOW_KEYSTORE_PASSWORD` / `BILIFLOW_KEY_ALIAS` / `BILIFLOW_KEY_PASSWORD` 环境变量后由 `signingConfigs.release` 签名，与 CI 一致；未设置时 release 保持未签名、debug 使用默认调试签名。

## 4. 已发布记录

| 版本 | 发布时间 | 资产 | 说明 |
| --- | --- | --- | --- |
| [v0.28.0](https://github.com/roc9579/BiliFlow/releases/tag/v0.28.0) | 2026-12-31 | `BiliFlow-v0.28.0.apk`（20,229,064 字节） | 沿用 Secrets 正式密钥（证书 SHA-256 `56b087c9…5ef65` 与 v0.21.0 一致，可直接覆盖安装）；versionCode 45，versionName 0.28.0；关于页读取 `BuildConfig.VERSION_NAME`；run `52995419214`，作业约 4 分 36 秒，发布 16:05:00Z |
| [v0.21.0](https://github.com/roc9579/BiliFlow/releases/tag/v0.21.0) | 2026-12-31 | `BiliFlow-v0.21.0.apk`（20,357,920 字节） | 沿用 Secrets 正式密钥（证书 SHA-256 `56b087c9…5ef65` 与 v0.20.1 一致，可直接覆盖安装）；versionCode 24；run `52946052960`，作业约 4 分 08 秒 |
| [v0.20.1](https://github.com/roc9579/BiliFlow/releases/tag/v0.20.1) | 2026-12-31 | `BiliFlow-v0.20.1.apk`（20,341,532 字节） | 沿用 Secrets 正式密钥（证书 SHA-256 `56b087c9…5ef65` 与 v0.20.0 一致，可直接覆盖安装）；versionCode 23；run `52941313278`，作业约 5 分 17 秒 |
| [v0.20.0](https://github.com/roc9579/BiliFlow/releases/tag/v0.20.0) | 2026-12-31 | `BiliFlow-v0.20.0.apk`（20,341,536 字节） | 沿用 Secrets 正式密钥（证书 SHA-256 `56b087c9…5ef65` 与 v0.19.0 一致，可直接覆盖安装）；versionCode 22；run `52938546014`，作业 4 分 22 秒 |
| [v0.19.0](https://github.com/roc9579/BiliFlow/releases/tag/v0.19.0) | 2026-12-30 | `BiliFlow-v0.19.0.apk`（20,325,152 字节） | 首次使用仓库 Secrets 正式密钥签名；versionCode 21；证书 SHA-256 `56b087c9…5ef65` |
| [v0.13.0](https://github.com/roc9579/BiliFlow/releases/tag/v0.13.0) | 2026-12-29 | `BiliFlow-v0.13.0.apk`（约 20 MB） | 一次性 CI 密钥签名；验证 Actions 在线编译发版链路 |

当前源码版本：**v0.31.2**（`versionCode 50`）未发版；已发布至 v0.28.0，后续版本沿用同一 Secrets 密钥即可保持签名一致。

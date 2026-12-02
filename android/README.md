# RevX CarWithin Android

**简体中文** · [English](README.en.md) · [项目首页](../README.md) · [离线回归](../docs/春风6.2寸-离线回归.md) · [交接记录](../docs/交接记录.md)

RevX CarWithin 面向摩托车仪表投屏，在同一台 Android 手机上接收系统 CarLife 画面，支持手机预览、触控回传和兼容仪表投送；主力基于小米手机（CarWith 原生 CarLife）适配春风 6.2 寸与 5 寸摩托车仪表。春风 6.2 寸 MotoPlay 的连接步骤见[使用说明](../docs/春风6.2寸-MotoPlay使用说明.txt)。

## 下载与安装

可从 [GitHub Releases](https://github.com/lumivareth/RevX-CarWithin/releases) 下载或按下文从源码构建 APK，在手机上打开并按系统提示安装。最低安装目标为 Android 8.0（API 26）。同机 CarLife 还需要手机自带兼容的系统车联组件，主力适配与自用实测环境为**小米手机（CarWith 原生 CarLife）+ 春风 6.2 寸 / 5 寸摩托车仪表**，并保留首个上游验证基线 **OPPO Car+**。其他手机、系统版本及车联版本需独立真机验证。

## 开始使用

1. 打开手机 Wi-Fi，让仪表进入其投屏、MotoPlay 二维码或导航互联模式。
2. 打开 RevX CarWithin，点顶部仪表胶囊选择自己的型号（春风 5 寸 / 6.2 寸、九号、台铃、极核等），直接按主按钮扫码或扫描附近仪表并连接。首次扫描按系统提示授予附近设备或位置权限；若春风热点已在系统 WLAN 连上，可点主按钮下方「已连上仪表热点？点此直接接入」。
3. 连上仪表后，主按钮会原地变成「启动 CarLife 全屏」（春风）或「启动本机 CarLife」（其他仪表），点击即可开投，无需切页。投屏运行后可回 RevX CarWithin 直接点「打开手机横屏预览」操作完整的 CarLife 画面，预览页右上/左上角支持在横屏与竖屏之间切换，点返回按钮或按返回键回主控台。
4. 佩戴头盔蓝牙耳机或连接蓝牙音响时，主控台会显示当前蓝牙音频连接状态，CarLife 投屏期间的音乐和导航音频会经蓝牙设备播放；切去微信等其他应用或锁屏前，建议按主控台或「更多工具 → 后台保活与电池设置」提示将本应用设为后台无限制运行。
5. 无画面时，可在主控台或「更多工具」试用「动态测试图」。使用结束后点独立的「停止 CarLife」或「停止投屏」按钮。

右上角 ⚙「设置 → 外观与主题」可预览八套主题。配色与浅色、深色或跟随系统的选择会自动保存。

右上角 ⚙「设置 → 画面帧率」可选 20、25 或 30 FPS，用于本机 CarLife 和九号 5 寸。实际帧率取决于手机和仪表。春风及其他仪表沿用各自的投屏预设。

小米原生 CarLife 投屏期间，RevX CarWithin 会在切换应用或锁屏时继续接收和转发新画面。源端停帧或视频通道断开时，应用会请求恢复出画或尝试重连。能否持续显示实时导航仍取决于手机系统车联是否提供新画面，以及仪表网络能否保持连接。使用「手机镜像」时，Android 15 QPR1 及更高版本会在锁屏时结束系统录屏授权。

App 启动后自动记录诊断，检测到投屏异常或崩溃时会保存故障快照。无需提前操作。需要反馈时，可从「设置 → 诊断与实验 → 导出诊断日志」分享已在本机保留的记录。

## 兼容性

| 设备或功能 | 验证范围 |
|---|---|
| 小米手机（CarWith 原生 CarLife） | 主力环境，搭配春风 6.2 寸 / 5 寸仪表已实车自用可用 |
| 春风 6.2 寸 TFT（MotoPlay） | `1024×516 · 30 FPS`，基于小米手机已实车自用可用 |
| 春风 5 寸（MotoPlay） | `800×386 · 25 FPS`，基于小米手机已实车自用可用 |
| 春风 700MT-ADV / 800MT / 675SRR | `1280×720 · 30 FPS`，实验预设，待对应车型实车验证 |
| OPPO PHB110，Android 16 | 上游基线，已验证本机 CarLife 出画与触控 |
| 九号 / 台铃 / 极核 / 首驱 | 保留上游兼容预设（其中九号 KZ110 5 寸经 OPPO 验证出画） |

## 从源码构建

用 Android Studio 打开本目录。需要 JDK 21 和 Android SDK Platform 37.0。首次构建由 Gradle Wrapper 下载对应版本和依赖。

Windows 从仓库根目录运行本地 CI 入口 `.\scripts\verify.ps1`（若 PowerShell 受执行策略限制，可运行 `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify.ps1`）。脚本也可以使用 `android/work/toolchain/` 中已安装的本地 JDK 和 SDK。Linux 或 macOS 从本目录运行以下等效命令。

```sh
git diff --check HEAD && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue
```

Debug APK 位于 `app/build/outputs/apk/debug/`。正式发行包使用发布者自己的发行签名；应用版本和构建号定义在 `app/build.gradle.kts`。

填写 `gradle.properties` 中的 `revxGithubRepository` 并重新构建后，「关于 → 检查更新」会从所配置仓库的 Latest 发布读取 `update.json`。单独发布且未标记 Latest 的 APK 可从该仓库的 Releases 下载。

代码按仓库的 [AGPL-3.0](../LICENSE) 发布。复用模块和第三方文本见 [Android 第三方声明](THIRD_PARTY_NOTICES.md)。

# RevX CarWithin for Android

**English** · [简体中文](README.md) · [Project home](../README.md) · [Offline regression](../docs/春风6.2寸-离线回归.md) · [Handoff log](../docs/交接记录.md)

RevX CarWithin is a motorcycle-focused Android dashboard projection app that receives the system CarLife interface on the same phone and provides local preview, touch input, and projection to compatible dashboards. It primarily targets **Xiaomi phones (CarWith native CarLife)** with **CFMOTO 6.2-inch and 5-inch motorcycle dashboards** (verified in real-world personal use). See the [MotoPlay guide](../docs/春风6.2寸-MotoPlay使用说明.txt) for CFMOTO 6.2-inch setup.

## Download and install

Download an APK from [GitHub Releases](https://github.com/lumivareth/RevX-CarWithin/releases) or build from source using the steps below, then open it and follow the Android installation prompts. The minimum installation target is Android 8.0 (API 26). Same-phone CarLife also requires a compatible system car connectivity component: primary development and real-world use target **Xiaomi phones (CarWith native CarLife)** with **CFMOTO 6.2-inch and 5-inch motorcycle dashboards**, while keeping the upstream verified **OPPO Car+** baseline. Other phones, OS versions, and car-connectivity versions require separate device verification.

## Quick start

1. Enable Wi-Fi on the phone and put the dashboard into its projection, MotoPlay QR, or connected navigation mode.
2. Open RevX CarWithin and tap the top-bar dashboard pill to pick your model (CFMOTO 5-inch / 6.2-inch, Ninebot, Tailing, ZEEHO, etc.), then tap the primary button to scan QR or nearby dashboards. Grant nearby-device or location permission when prompted. If your phone is already joined to a CFMOTO hotspot in system Wi-Fi, tap the manual hotspot link below the primary button.
3. Once connected, the primary button switches in place to Start full-screen CarLife (`启动 CarLife 全屏`) for CFMOTO or Start local CarLife (`启动本机 CarLife`) for other profiles. Tap it to start projection without switching tabs. While running, tap `打开手机横屏预览` to view and control the full CarLife interface, use the orientation button to toggle between landscape (default) and portrait, and tap Back to return to the console.
4. The console displays live Bluetooth media audio status (for helmet headsets or speakers) and routes CarLife media/TTS audio to the active Bluetooth output. For reliable background and lock-screen projection, grant unrestricted battery usage from the console prompt or the tools sheet.
5. If the dashboard stays blank, try the moving test pattern (`动态测试图`) on the console or in the tools sheet. When finished, use the dedicated Stop CarLife / Stop projection button.

Open Settings (⚙) → Appearance and themes to preview eight palettes. Your palette and light, dark, or system display mode are saved automatically.

Settings offers 20, 25, and 30 FPS for local CarLife and the Ninebot 5-inch profile. Actual rates depend on the phone and dashboard. Other profiles use their own presets.

During Xiaomi native CarLife projection, RevX CarWithin keeps receiving and forwarding fresh video when you switch apps or lock the phone. If the source stops producing video or the video channel closes, the app requests new frames or attempts to reconnect. Continuous navigation depends on the phone's car connectivity component supplying fresh frames and on the instrument connection staying available. In phone mirroring mode, Android 15 QPR1 and later end the system screen capture session when the phone locks.

Diagnostic logging begins automatically at startup. When the app detects a projection fault or a crash, it saves a local fault snapshot. To share the saved records, use Export Diagnostic Log in Settings.

## Compatibility

| Device or feature | Verification |
|---|---|
| Xiaomi phones (CarWith native CarLife) | Primary platform; verified in personal use with CFMOTO 6.2-inch & 5-inch dashboards |
| CFMOTO 6.2-inch TFT (MotoPlay) | `1024×516 · 30 FPS`, verified in real-world personal use with Xiaomi phones |
| CFMOTO 5-inch (MotoPlay) | `800×386 · 25 FPS`, verified in real-world personal use with Xiaomi phones |
| CFMOTO 700MT-ADV / 800MT / 675SRR | `1280×720 · 30 FPS`, experimental presets, hardware verification pending |
| OPPO PHB110, Android 16 | Upstream baseline; local CarLife display and touch input verified |
| Ninebot / Tailing / ZEEHO / Shouqu | Upstream compatibility presets retained (Ninebot KZ110 5-inch verified with OPPO) |

## Build from source

Open this directory in Android Studio with JDK 21 and Android SDK Platform 37.0. On the first build, the Gradle Wrapper downloads its configured Gradle version and dependencies.

On Windows, run the local CI checks with `.\scripts\verify.ps1` from the repository root (if PowerShell blocks script execution, run `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify.ps1`). The script also supports a local JDK and SDK installed under `android/work/toolchain/`. On Linux or macOS, run the equivalent checks from this directory.

```sh
git diff --check HEAD && ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --continue
```

The Debug APK is under `app/build/outputs/apk/debug/`. Sign distributable builds with your own release key. Version name and build number are defined in `app/build.gradle.kts`.

Set `revxGithubRepository` in `gradle.properties` and rebuild to enable About → Check for updates. It reads `update.json` from the configured repository's Latest release. APKs from other releases are available on that repository's Releases page.

The project is distributed under the repository's [AGPL-3.0](../LICENSE). See the [Android third-party notices](THIRD_PARTY_NOTICES.md).

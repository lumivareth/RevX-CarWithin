package com.example.carwithin.ui

import com.example.carwithin.InstrumentModel
import com.example.carwithin.ProjectionState
import com.example.carwithin.StreamProfile

internal enum class PrimaryActionKind {
    SCAN_MOTOPLAY,
    CONNECT_HOTSPOT,
    SCAN_P2P,
    CONNECTING,
    START_CARLIFE,
    OPEN_PREVIEW,
    STOP_MIRROR,
    STOP_TEST_PATTERN,
    STOP_OUTPUT,
}

internal data class ConsolePresentation(
    val stageBadge: String,
    val headline: String,
    val guidance: String,
    val phoneStatus: String,
    val dashboardStatus: String,
    val specLine: String,
    val primaryKind: PrimaryActionKind,
    val primaryText: String,
    val primaryStop: Boolean = false,
    val primaryBusy: Boolean = false,
    val activeLink: Boolean = false,
    val busyLink: Boolean = false,
    val bluetoothAudioConnected: Boolean = false,
    val bluetoothAudioStatus: String = "",
)

internal fun modelSubtitle(model: InstrumentModel): String {
    val profile = model.profile
    val transportLabel = when {
        profile.transport() == StreamProfile.Transport.CFMOTO_TCP -> "MotoPlay 热点"
        model == InstrumentModel.SHOUQU -> "Wi-Fi 热点"
        else -> "Wi-Fi Direct"
    }
    return "${profile.width()}×${profile.height()} · ${profile.fps()} FPS · $transportLabel"
}

internal fun consolePresentation(state: ProjectionState): ConsolePresentation {
    val profile = state.model.profile
    val cfmoto = profile.transport() == StreamProfile.Transport.CFMOTO_TCP
    val transportLabel = when {
        cfmoto -> "MotoPlay 热点"
        state.model == InstrumentModel.SHOUQU -> "Wi-Fi 热点"
        else -> "Wi-Fi Direct"
    }
    val effectiveFps = if (cfmoto) profile.fps() else state.fps
    val specLine = "${profile.width()}×${profile.height()} · $effectiveFps FPS · $transportLabel"
    val bluetoothStatus = if (state.bluetoothAudioConnected) {
        val name = state.bluetoothAudioName.ifBlank { "蓝牙音频设备" }
        "蓝牙音频已连接 · $name"
    } else {
        "蓝牙音频未连接 · 连上头盔耳机或音响即可在 CarLife 时听歌"
    }

    val base = when {
        state.carLifeRunning -> ConsolePresentation(
            stageBadge = if (state.outputRunning) "投屏进行中" else "本机 CarLife 运行中",
            headline = if (state.outputRunning) "仪表正在接收画面" else "CarLife 已启动",
            guidance = if (state.outputRunning) {
                "锁屏或切去其他应用仍会保持转发，需要操控时点下方预览（支持横竖屏切换）。"
            } else {
                "可打开手机横屏预览操作车载界面（支持横竖屏切换），或从更多工具投送到已连仪表。"
            },
            phoneStatus = state.source,
            dashboardStatus = if (state.outputRunning) state.output else state.connection,
            specLine = specLine,
            primaryKind = PrimaryActionKind.OPEN_PREVIEW,
            primaryText = "打开手机横屏预览",
            activeLink = state.outputRunning || state.connected,
        )
        state.screenRunning -> ConsolePresentation(
            stageBadge = "手机镜像进行中",
            headline = "正在镜像手机屏幕",
            guidance = "Android 15 及以上系统锁屏会停止录屏；导航建议改用 CarLife 投屏。",
            phoneStatus = "手机屏幕镜像",
            dashboardStatus = state.output,
            specLine = specLine,
            primaryKind = PrimaryActionKind.STOP_MIRROR,
            primaryText = "停止手机镜像",
            primaryStop = true,
            activeLink = true,
        )
        state.outputRunning && state.testPattern -> ConsolePresentation(
            stageBadge = "链路测试中",
            headline = "正在发送动态测试图",
            guidance = "请观察仪表是否出现连续移动的彩色测试格，确认连接正常后即可启动 CarLife。",
            phoneStatus = "本地测试图",
            dashboardStatus = state.output,
            specLine = specLine,
            primaryKind = PrimaryActionKind.STOP_TEST_PATTERN,
            primaryText = "停止动态测试图",
            primaryStop = true,
            activeLink = true,
        )
        state.outputRunning -> ConsolePresentation(
            stageBadge = "仪表输出中",
            headline = "正在向仪表发送画面",
            guidance = "当前输出处于运行状态，可在下方停止投屏或切换其他工具。",
            phoneStatus = state.source,
            dashboardStatus = state.output,
            specLine = specLine,
            primaryKind = PrimaryActionKind.STOP_OUTPUT,
            primaryText = "停止仪表投屏",
            primaryStop = true,
            activeLink = true,
        )
        state.connecting -> ConsolePresentation(
            stageBadge = "正在配对",
            headline = "正在连接仪表…",
            guidance = if (cfmoto) {
                "正在加入仪表热点并建立传输通道，如系统提示允许连接请点确认。"
            } else {
                "正在建立设备连接，请保持仪表处于可发现或投屏等待页面。"
            },
            phoneStatus = state.source,
            dashboardStatus = state.connection,
            specLine = specLine,
            primaryKind = PrimaryActionKind.CONNECTING,
            primaryText = "正在连接仪表…",
            primaryBusy = true,
            busyLink = true,
        )
        state.connected -> ConsolePresentation(
            stageBadge = "第 2 步 · 仪表已就绪",
            headline = "可以开始 CarLife 投屏",
            guidance = if (cfmoto) {
                "仪表热点已连上，点击下方按钮启动系统 CarLife 并自动全屏投送。"
            } else {
                "仪表已连接，点击下方按钮启动本机 CarLife，也可先试动态测试图。"
            },
            phoneStatus = state.source,
            dashboardStatus = state.connection,
            specLine = specLine,
            primaryKind = PrimaryActionKind.START_CARLIFE,
            primaryText = if (cfmoto) "启动 CarLife 全屏" else "启动本机 CarLife",
            activeLink = true,
        )
        cfmoto -> ConsolePresentation(
            stageBadge = "第 1 步（共 2 步）",
            headline = "对准仪表扫码",
            guidance = "在仪表打开 MotoPlay 二维码，扫描后自动连接热点；已在 WLAN 连上可点下方直接接入。",
            phoneStatus = state.source,
            dashboardStatus = state.connection,
            specLine = specLine,
            primaryKind = PrimaryActionKind.SCAN_MOTOPLAY,
            primaryText = "扫描 MotoPlay 二维码",
        )
        state.model == InstrumentModel.SHOUQU -> ConsolePresentation(
            stageBadge = "Wi-Fi 热点连接",
            headline = "接入首驱仪表热点",
            guidance = "先在系统 WLAN 加入 DIRECT-WJMT_ 开头的热点，再点下方接入仪表。",
            phoneStatus = state.source,
            dashboardStatus = state.connection,
            specLine = specLine,
            primaryKind = PrimaryActionKind.CONNECT_HOTSPOT,
            primaryText = "使用已连接的仪表热点",
        )
        else -> ConsolePresentation(
            stageBadge = "第 1 步（共 2 步）",
            headline = "扫描并连接仪表",
            guidance = "让仪表进入投屏模式，扫描后在列表中点击设备连接；也可直接先启动本机 CarLife。",
            phoneStatus = state.source,
            dashboardStatus = state.connection,
            specLine = specLine,
            primaryKind = PrimaryActionKind.SCAN_P2P,
            primaryText = "扫描附近仪表",
        )
    }
    return base.copy(
        bluetoothAudioConnected = state.bluetoothAudioConnected,
        bluetoothAudioStatus = bluetoothStatus,
    )
}

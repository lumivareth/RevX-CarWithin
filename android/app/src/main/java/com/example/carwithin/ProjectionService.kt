package com.example.carwithin

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.net.wifi.p2p.WifiP2pDevice
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Surface
import androidx.core.content.ContextCompat
import com.example.carwithin.vendor.carlife.CarLifeLink
import com.example.carwithin.vendor.media.H264Decoder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors

internal data class ProjectionState(
    val source: String = "CarLife 未连接",
    val connection: String = "仪表未连接",
    val output: String = "投屏未开始",
    val peers: List<WifiP2pDevice> = emptyList(),
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val carLifeRunning: Boolean = false,
    val screenRunning: Boolean = false,
    val width: Int = InstrumentOutput.WIDTH,
    val height: Int = InstrumentOutput.HEIGHT,
    val outputRunning: Boolean = false,
    val testPattern: Boolean = false,
    val fps: Int = 20,
    val model: InstrumentModel = InstrumentModel.NINEBOT_FIVE,
    val instrumentAddress: String = "",
    val bluetoothAudioConnected: Boolean = false,
    val bluetoothAudioName: String = "",
    val logs: List<String> = emptyList(),
)

class ProjectionService : Service() {
    private data class DiagnosticSession(val id: String, val startedAt: Long)

    internal inner class LocalBinder : Binder() {
        val service get() = this@ProjectionService
    }

    private val main = Handler(Looper.getMainLooper())
    private val receiver = Executors.newSingleThreadExecutor()
    private val sender = Executors.newSingleThreadExecutor()
    private val mutableState = MutableStateFlow(ProjectionState())
    internal val state = mutableState.asStateFlow()
    private val preview = VideoPreview()
    private var previewSurface: Surface? = null
    private lateinit var p2p: P2pController
    private lateinit var audioBridge: CarLifeAudioBridge
    private var route: P2pController.Route? = null
    private var wifiRoute: InstrumentWifiRoute? = null
    private var motoPlayAttempt: MotoPlayAttempt? = null
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private var motoPlayRequest: ConnectivityManager.NetworkCallback? = null
    private var source: CarLifeSession? = null
    private var screen: PhoneScreenSource? = null
    private var output: InstrumentOutput? = null
    private var foreground = false
    private var foregroundType = 0
    private var diagnosticSession: DiagnosticSession? = null
    private var interfaceForeground = false
    private var autoOutput = false
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var nativeWakeLock: PowerManager.WakeLock? = null
    private var nativeWifiLock: WifiManager.WifiLock? = null
    private val settings by lazy { getSharedPreferences("projection", MODE_PRIVATE) }
    private val screenEvents = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = source ?: return
            if (intent.action == PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED) {
                session.logVideoProgress("Android 深度休眠 ${if (power.isDeviceIdleMode) "已进入" else "已退出"}")
            } else {
                val state = when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> "手机熄屏"
                    Intent.ACTION_SCREEN_ON -> "手机亮屏"
                    Intent.ACTION_USER_PRESENT -> "手机解锁"
                    else -> return
                }
                session.logVideoProgress(state)
                session.refreshVideoRecovery()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        val savedModel = InstrumentModel.entries.find { it.name == settings.getString("model", null) }
        audioBridge = CarLifeAudioBridge(
            this,
            main,
            onStatusChanged = { bt ->
                mutableState.update {
                    it.copy(bluetoothAudioConnected = bt.connected, bluetoothAudioName = bt.deviceName)
                }
            },
            onLog = ::record,
        )
        val initialBluetooth = audioBridge.currentStatus()
        mutableState.update {
            it.copy(fps = settings.getInt("fps", 20).takeIf { fps -> fps in listOf(20, 25, 30) } ?: 20,
                model = savedModel ?: it.model,
                instrumentAddress = settings.getString("wifi_address_" + savedModel?.name, "").orEmpty(),
                bluetoothAudioConnected = initialBluetooth.connected,
                bluetoothAudioName = initialBluetooth.deviceName)
        }
        p2p = P2pController(this, object : P2pController.Listener {
            override fun log(message: String) = record(message)
            override fun fault(message: String) {
                if (wifiRoute == null && motoPlayRequest == null && state.value.model != InstrumentModel.SHOUQU) {
                    recordFault("INSTRUMENT_P2P", message)
                }
            }
            override fun peers(peers: List<WifiP2pDevice>) = mutableState.update { it.copy(peers = peers) }
            override fun route(next: P2pController.Route?) {
                if (wifiRoute != null || motoPlayRequest != null || state.value.model == InstrumentModel.SHOUQU) return
                if (next != route) {
                    if (screen == null) stopOutput() else stopScreen()
                }
                route = next
                mutableState.update { it.copy(
                    connected = next != null,
                    connecting = false,
                    connection = next?.let { "已连接 " + it.target().name() } ?: it.connection,
                    output = if (next == null && autoOutput) "等待连接仪表" else it.output,
                ) }
                if (next != null) {
                    val key = state.value.model.name
                    settings.edit().putString("target_name_" + key, next.target().name())
                        .putString("target_mac_" + key, next.target().mac()).apply()
                    if (autoOutput) startOutput(false)
                }
            }
            override fun connectionStatus(message: String, connecting: Boolean) {
                if (wifiRoute != null || motoPlayRequest != null || state.value.model == InstrumentModel.SHOUQU) return
                mutableState.update { it.copy(connection = message, connecting = connecting) }
            }
        })
        CarLifeLink.setSink { message ->
            android.util.Log.d("CarLifeLink", message)
            if (CarLifeAudioConfig.shouldJournalCarLifeLog(message)) {
                record("CarLife · $message")
            }
        }
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "投屏会话", NotificationManager.IMPORTANCE_LOW))
        ContextCompat.registerReceiver(this, screenEvents, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        record("诊断记录开始 · ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.RELEASE} · 当前输出 ${state.value.model.title} · 电池优化豁免 ${power.isIgnoringBatteryOptimizations(packageName)} · 通知权限 ${notifications.areNotificationsEnabled()} · ${audioBridge.diagnosticSummary()}")
    }

    override fun onBind(intent: Intent): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopOutput()
            stopCarLife()
            stopScreen()
        }
        return START_NOT_STICKY
    }

    internal fun scan() {
        record("扫描 Wi-Fi Direct 仪表 · ${state.value.model.title}")
        p2p.scan()
    }

    internal fun selectModel(model: InstrumentModel) {
        if (state.value.connecting || route != null || wifiRoute != null) return
        mutableState.update { it.copy(model = model,
            instrumentAddress = settings.getString("wifi_address_" + model.name, "").orEmpty()) }
        settings.edit().putString("model", model.name).apply()
        record("选择输出 · ${model.title}")
    }

    internal fun connect(device: WifiP2pDevice) {
        if (!state.value.model.matches(device.deviceName)) return
        runCatching { Target(device.deviceName.orEmpty(), device.deviceAddress.orEmpty()) }
            .onSuccess { p2p.connect(it, false) }
            .onFailure { record("设备缺少完整名称或地址") }
    }

    internal fun connectInstrumentWifi(address: String = state.value.instrumentAddress) {
        val model = state.value.model
        if (!model.usesWifiHotspot || wifiRoute != null || route != null || state.value.connecting) return
        val addressMode = if (address.isBlank()) "自动查找仪表地址" else "手动地址"
        val tracksMotoPlay = model.profile.transport() == StreamProfile.Transport.CFMOTO_TCP
        if (tracksMotoPlay) {
            if (motoPlayAttempt?.outcome != MotoPlayAttempt.Outcome.RUNNING) beginMotoPlayAttempt("读取系统 WLAN", addressMode)
            else recordMotoPlay("读取系统 WLAN", addressMode)
        } else record("选择仪表热点 · ${model.title} · $addressMode")
        val attempt = runCatching { InstrumentWifiRoute.fromWifi(this, address) }
        val selection = attempt.getOrNull()
        val selected = selection?.route()
        wifiRoute = selected
        val description = if (selected != null) "仪表网络已选定 · ${selected.remote().hostAddress}"
        else attempt.exceptionOrNull()?.message ?: "系统未提供可用的仪表 IPv4 路由，请确认 WLAN 仍连接仪表热点"
        if (tracksMotoPlay) {
            val detail = selection?.decision()?.detail ?: if (attempt.exceptionOrNull() is IllegalArgumentException) {
                "手填 IPv4 地址无效"
            } else "查询路由异常 · ${attempt.exceptionOrNull()?.javaClass?.simpleName}"
            recordMotoPlay("IPv4 选路", detail,
                if (selected != null) MotoPlayAttempt.Outcome.CONNECTED else MotoPlayAttempt.Outcome.FAILED)
        } else if (selected == null) recordFault("INSTRUMENT_WIFI_ROUTE", description)
        else record(description)
        mutableState.update { it.copy(connected = selected != null, connection = description, instrumentAddress = address) }
        if (selected != null) {
            keepRunning()
            settings.edit().putString("wifi_address_" + model.name, address).apply()
            if (autoOutput) startOutput(false)
        }
    }

    private fun adoptSystemWifiFallback(): InstrumentWifiRoute? =
        runCatching { InstrumentWifiRoute.fromWifi(this, "") }.getOrNull()?.route()

    @androidx.annotation.RequiresApi(29)
    internal fun connectMotoPlay(hotspot: MotoPlayCode.Hotspot) {
        val model = state.value.model
        if (model.profile.transport() != StreamProfile.Transport.CFMOTO_TCP || state.value.connecting || state.value.connected) return
        keepRunning()
        acquireNativeOutputLocks()
        val callback = object : ConnectivityManager.NetworkCallback() {
            private var pending: Network? = null
            private var lastRouteDetail: String? = null
            private var routeGeneration = 0

            override fun onAvailable(network: Network) {
                if (motoPlayRequest !== this) return
                pending = network
                runCatching { connectivity.bindProcessToNetwork(network) }
                val generation = ++routeGeneration
                lastRouteDetail = null
                val message = "系统已连接仪表热点，等待 IPv4 地址"
                mutableState.update { it.copy(connection = message) }
                recordMotoPlay("热点关联", "onAvailable · 等待 IPv4")
                main.postDelayed({
                    if (motoPlayRequest === this && routeGeneration == generation && wifiRoute == null) {
                        failMotoPlay("仪表热点已关联，但系统未提供可用的 IPv4 路由", "IPv4 超时",
                            lastRouteDetail ?: "关联后未收到链路属性")
                    }
                }, 12_000)
            }

            override fun onLinkPropertiesChanged(network: Network, links: LinkProperties) {
                if (motoPlayRequest !== this || pending != network) return
                val lookup = runCatching { InstrumentWifiRoute.fromNetwork(network, links, "") }
                val selection = lookup.getOrNull()
                val selected = selection?.route()
                val detail = selection?.decision()?.detail ?: "查询路由异常 · ${lookup.exceptionOrNull()?.javaClass?.simpleName}"
                if (selected == null) {
                    if (lastRouteDetail != detail) {
                        if (wifiRoute == null) recordMotoPlay("IPv4 选路", detail)
                        else recordMotoPlay("IPv4 选路", "重新选路失败，保留上次路由 · $detail", MotoPlayAttempt.Outcome.CONNECTED)
                    }
                    lastRouteDetail = detail
                    return
                }
                if (wifiRoute == selected && lastRouteDetail == null) return
                if (wifiRoute != selected) {
                    if (wifiRoute != null) {
                        stopScreen()
                        stopOutput("仪表网络地址已变化，请重新开始投屏")
                    }
                    wifiRoute = selected
                    val message = "仪表热点已连接 · ${selected.remote().hostAddress}"
                    mutableState.update { it.copy(connected = true, connecting = false, connection = message) }
                }
                lastRouteDetail = null
                recordMotoPlay("IPv4 选路", detail, MotoPlayAttempt.Outcome.CONNECTED)
                if (autoOutput && source?.link?.isClosed == false) startOutput(false)
            }

            override fun onUnavailable() {
                if (motoPlayRequest === this) failMotoPlay("系统未连接仪表热点。请保持 MotoPlay 页面开启并确认系统连接提示",
                    "热点关联", "onUnavailable · 系统未提供具体原因")
            }

            override fun onLost(network: Network) {
                if (motoPlayRequest !== this || pending != network) return
                runCatching { connectivity.bindProcessToNetwork(null) }
                if (source == null && output == null && !autoOutput) {
                    failMotoPlay("仪表热点已断开", "热点断开", "onLost")
                    return
                }
                val fallback = adoptSystemWifiFallback()
                if (fallback != null) {
                    releaseMotoPlayRequest()
                    wifiRoute = fallback
                    val message = "仪表热点已切换为系统 WLAN · ${fallback.remote().hostAddress}"
                    mutableState.update { it.copy(connected = true, connecting = false, connection = message) }
                    recordMotoPlay("投屏期间热点切换", "onLost 后自动接管系统 WLAN · ${fallback.remote().hostAddress}",
                        MotoPlayAttempt.Outcome.CONNECTED)
                    if (autoOutput && output == null && source?.link?.isClosed == false) startOutput(false)
                    return
                }
                pending = null
                val generation = ++routeGeneration
                wifiRoute = null
                val message = "仪表热点暂时断开，等待系统重新连接"
                recordFault("INSTRUMENT_NETWORK_LOST", "$message · ${videoEnvironment()}")
                stopOutput(message)
                mutableState.update { it.copy(connected = false, connecting = true, connection = message) }
                recordMotoPlay("投屏期间热点断开", "onLost · ${videoEnvironment()} · 保留系统热点请求")
                scheduleFallbackCheck(generation, 3_000)
            }

            private fun scheduleFallbackCheck(generation: Int, elapsedMs: Long) {
                main.postDelayed({
                    if (motoPlayRequest !== this || routeGeneration != generation || wifiRoute != null) return@postDelayed
                    val fallback = adoptSystemWifiFallback()
                    if (fallback != null) {
                        releaseMotoPlayRequest()
                        wifiRoute = fallback
                        val message = "仪表热点已恢复为系统 WLAN · ${fallback.remote().hostAddress}"
                        mutableState.update { it.copy(connected = true, connecting = false, connection = message) }
                        recordMotoPlay("热点恢复", "自动接管系统 WLAN · ${fallback.remote().hostAddress}",
                            MotoPlayAttempt.Outcome.CONNECTED)
                        if (autoOutput && output == null && source?.link?.isClosed == false) startOutput(false)
                    } else if (elapsedMs >= 30_000) {
                        failMotoPlay("仪表热点重新连接超时", "热点恢复", "等待系统提供新网络超时")
                    } else {
                        scheduleFallbackCheck(generation, elapsedMs + 3_000)
                    }
                }, 3_000)
            }
        }
        try {
            val specifier = WifiNetworkSpecifier.Builder().apply {
                setSsid(hotspot.ssid)
                setIsHiddenSsid(hotspot.hidden)
                when (hotspot.security) {
                    MotoPlayCode.Security.OPEN -> Unit
                    MotoPlayCode.Security.WPA2 -> setWpa2Passphrase(hotspot.password)
                    MotoPlayCode.Security.WPA3 -> setWpa3Passphrase(hotspot.password)
                }
            }.build()
            val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build()
            motoPlayRequest = callback
            val message = "正在连接 ${hotspot.ssid}，请确认系统弹窗"
            mutableState.update { it.copy(connecting = true, connection = message) }
            recordMotoPlay("请求连接热点", "认证 ${hotspot.security} · 隐藏网络 ${if (hotspot.hidden) "是" else "否"}")
            connectivity.requestNetwork(request, callback, main, 35_000)
        } catch (error: Exception) {
            failMotoPlay("无法请求仪表热点连接：${error.javaClass.simpleName}", "请求连接热点", error.javaClass.simpleName)
        }
    }

    private fun releaseMotoPlayRequest() {
        runCatching { connectivity.bindProcessToNetwork(null) }
        val request = motoPlayRequest ?: return
        motoPlayRequest = null
        runCatching { connectivity.unregisterNetworkCallback(request) }
    }

    private fun failMotoPlay(
        message: String,
        stage: String,
        detail: String,
        outcome: MotoPlayAttempt.Outcome = MotoPlayAttempt.Outcome.FAILED,
    ) {
        releaseMotoPlayRequest()
        wifiRoute = null
        stopScreen()
        stopOutput(message)
        releaseNativeOutputLocks()
        releaseForegroundIfIdle()
        mutableState.update { it.copy(connected = false, connecting = false, connection = message) }
        recordMotoPlay(stage, detail, outcome)
    }

    internal fun disconnect() {
        record("请求断开仪表 · ${state.value.model.title}")
        autoOutput = false
        if (motoPlayRequest != null) {
            failMotoPlay("仪表热点已断开", "热点断开", "用户主动断开", MotoPlayAttempt.Outcome.CANCELLED)
            return
        }
        if (wifiRoute == null) {
            p2p.disconnect()
            return
        }
        stopScreen()
        stopOutput()
        wifiRoute = null
        mutableState.update { it.copy(connected = false, connection = "仪表未连接") }
        if (state.value.model.profile.transport() == StreamProfile.Transport.CFMOTO_TCP) {
            recordMotoPlay("热点断开", "用户主动断开", MotoPlayAttempt.Outcome.CANCELLED)
        }
    }

    internal fun selectFps(fps: Int) {
        if (source != null || screen != null || output != null || fps !in listOf(20, 25, 30)) return
        mutableState.update { it.copy(fps = fps) }
        settings.edit().putInt("fps", fps).apply()
    }

    internal fun startCarLife(withInstrument: Boolean = false, canReconnect: Boolean = false, xiaomi: Boolean = false) {
        if (source != null || screen != null) return
        if (state.value.testPattern) stopOutput()
        keepRunning()
        acquireNativeOutputLocks()
        val instrumentProfile = state.value.model.profile.takeIf {
            withInstrument && it.transport() == StreamProfile.Transport.CFMOTO_TCP
        }
        val session = CarLifeSession(instrumentProfile, state.value.fps, xiaomi)
        source = session
        autoOutput = withInstrument
        if (instrumentProfile != null) {
            record("启动原生 CarLife 仪表输出 · 目标画布 ${instrumentProfile.width()}×${instrumentProfile.height()}@${instrumentProfile.fps()}")
        }
        session.attach(previewSurface)
        mutableState.update { it.copy(carLifeRunning = true, source = "等待系统车联的本机 CarLife 连接") }
        connectSource(session, session.link)
        if (autoOutput) prepareInstrument(canReconnect)
    }

    private fun connectSource(session: CarLifeSession, link: CarLifeLink) {
        receiver.execute { link.connect(45_000) }
        main.postDelayed({
            if (source === session && session.link === link && !link.isClosed && !session.hasPicture) {
                receiver.execute { link.requestKeyframe() }
            }
        }, 50_000)
        main.postDelayed({
            if (source === session && session.link === link && !link.isClosed && !session.hasPicture) {
                finishSource(session, "等待 CarLife 首帧超时，请检查系统车联和 CarLife 组件", "CARLIFE_FIRST_FRAME")
            }
        }, 75_000)
    }

    private fun prepareInstrument(canReconnect: Boolean) {
        if (route != null || wifiRoute != null) {
            startOutput(false)
            return
        }
        val model = state.value.model
        if (model == InstrumentModel.SHOUQU) {
            mutableState.update { it.copy(output = "请在当前输出中连接仪表热点") }
            return
        }
        val key = model.name
        val name = settings.getString("target_name_" + key, null)
        val mac = settings.getString("target_mac_" + key, null)
        val target = if (name != null && mac != null && model.matches(name)) {
            runCatching { Target(name, mac) }.getOrNull()
        } else null
        val message = when {
            state.value.connecting -> "等待连接仪表"
            target == null -> "请在当前输出中选择仪表"
            !canReconnect -> "请在当前输出中授权并连接仪表"
            else -> "正在重连上次的仪表"
        }
        mutableState.update { it.copy(output = message) }
        record("CarLife 自动输出 · " + message)
        if (target != null && canReconnect && !state.value.connecting) p2p.connect(target, true)
    }

    internal fun stopCarLife() {
        source?.let { finishSource(it, "CarLife 已停止") }
    }

    private fun finishSource(session: CarLifeSession, message: String, fault: String? = null) {
        if (source !== session) return
        session.logVideoProgress("CarLife 会话结束 · $message")
        if (fault != null) recordFault(fault, message)
        source = null
        autoOutput = false
        if (!state.value.testPattern) {
            stopOutput()
            mutableState.update { it.copy(output = "投屏已停止") }
        }
        session.close()
        mutableState.update { it.copy(carLifeRunning = false, source = message) }
        if (fault == null) record(message)
        releaseNativeOutputLocks()
        releaseForegroundIfIdle()
    }

    internal fun startOutput(testPattern: Boolean) {
        if (route == null && wifiRoute == null) return
        if ((!testPattern && source == null && screen == null) || output != null) return
        if (!testPattern && source != null) autoOutput = true
        if (screen == null) keepRunning()
        lateinit var session: InstrumentOutput
        val settings = state.value
        val model = settings.model
        val preset = if (model == InstrumentModel.NINEBOT_FIVE) {
            StreamProfile(model.profile.width(), model.profile.height(), settings.fps,
                model.profile.bitrate(), 0, StreamProfile.Scale.FIT)
        } else model.profile
        val profile = if (!testPattern && source != null && preset.transport() == StreamProfile.Transport.CFMOTO_TCP) {
            StreamProfile(preset.width(), preset.height(), preset.fps(), preset.bitrate(), preset.rotation(),
                StreamProfile.Scale.STRETCH, preset.codec(), preset.jpegQuality(), preset.transport())
        } else preset
        var failed: String? = null
        val sourceName = when {
            testPattern -> "动态测试图"
            screen != null -> "手机镜像"
            else -> "CarLife"
        }
        record("开始投屏 · ${model.title} · 来源 $sourceName")
        val surfaceInput = if (!testPattern && profile.transport() == StreamProfile.Transport.CFMOTO_TCP) {
            source?.createInstrumentSurfaceInput()
        } else null
        val capturedSession = diagnosticSession
        session = InstrumentOutput(
            this, route, wifiRoute, model, profile, if (testPattern) null else preview, surfaceInput,
            onStatus = { status ->
                if (status.contains("后重连")) writeDiagnostic(status, session = capturedSession)
                main.post {
                    if (output === session) {
                        mutableState.update { it.copy(output = status) }
                    }
                }
            },
            onLog = { message ->
                writeDiagnostic(message, session = capturedSession)
                if (message.contains("失败")) main.post { if (output === session) failed = message }
            },
            onFault = { message ->
                writeDiagnostic(message, fault = "INSTRUMENT_OUTPUT", session = capturedSession)
                main.post { if (output === session) failed = message }
            },
            onFinished = {
                main.post {
                    if (output === session) {
                        stopOutput(failed ?: "仪表投屏会话已结束")
                        if (screen != null) stopScreen()
                    }
                }
            },
        )
        output = session
        if (!testPattern && source != null) acquireNativeOutputLocks()
        if (!testPattern && surfaceInput == null) source?.enableInstrument(true)
        mutableState.update { it.copy(
            outputRunning = true,
            testPattern = testPattern,
            output = when {
                testPattern -> "正在发送动态测试图"
                screen != null -> "等待手机镜像画面"
                else -> "等待 CarLife 画面"
            },
        ) }
        sender.execute { session.run() }
        source?.refreshVideoRecovery()
    }

    internal fun pauseOutput() {
        autoOutput = false
        if (screen != null) { stopScreen(); return }
        stopOutput()
    }

    internal fun startScreen(resultCode: Int, data: Intent) {
        if (screen != null || source != null || (route == null && wifiRoute == null)) return
        record("系统已授予手机镜像权限")
        if (state.value.testPattern) stopOutput()
        try {
            keepRunning(mediaProjection = true)
            lateinit var session: PhoneScreenSource
            val capturedSession = diagnosticSession
            session = PhoneScreenSource(this, preview,
                log = { writeDiagnostic(it, session = capturedSession) },
                fault = { writeDiagnostic(it, fault = "PHONE_MIRROR_CAPTURE", session = capturedSession) },
            ) {
                main.post { if (screen === session) stopScreen() }
            }
            screen = session
            session.start(resultCode, data)
            mutableState.update { it.copy(screenRunning = true) }
            startOutput(false)
        } catch (error: Exception) {
            recordFault("PHONE_MIRROR_START", "手机镜像启动失败：${error.message}")
            stopScreen()
            releaseForegroundIfIdle()
        }
    }

    internal fun stopScreen() {
        val session = screen ?: return
        record("手机镜像采集结束")
        screen = null
        session.close()
        stopOutput()
        preview.clear()
        mutableState.update { it.copy(screenRunning = false) }
        releaseForegroundIfIdle()
    }

    private fun stopOutput(message: String = "投屏已停止") {
        val session = output
        if (session != null) source?.logVideoProgress("仪表输出结束 · $message")
        output = null
        session?.stop()
        releaseNativeOutputLocks()
        if (session == null) {
            source?.refreshVideoRecovery()
            return
        }
        record(message)
        source?.enableInstrument(false)
        mutableState.update { it.copy(outputRunning = false, testPattern = false, output = message) }
        source?.refreshVideoRecovery()
        releaseForegroundIfIdle()
    }

    internal fun attachPreview(surface: Surface) {
        previewSurface = surface
        source?.let { session ->
            session.attach(surface)
            receiver.execute { session.requestFrame() }
        }
    }

    internal fun detachPreview(surface: Surface) {
        if (previewSurface !== surface) return
        previewSurface = null
        source?.attach(null)
    }

    internal fun touch(action: Int, x: Float, y: Float): Boolean {
        val session = source ?: return false
        val width = session.link.canvasWidth
        val height = session.link.canvasHeight
        if (!session.hasPicture || width <= 0 || height <= 0) return false
        return session.link.touch(action, (x * width).toInt(), (y * height).toInt())
    }

    internal fun beginMotoPlayAttempt(stage: String, detail: String) {
        motoPlayAttempt = MotoPlayAttempt(java.util.UUID.randomUUID().toString().take(8), android.os.SystemClock.elapsedRealtime())
        recordMotoPlay(stage, detail)
    }

    internal fun recordMotoPlay(stage: String, detail: String, outcome: MotoPlayAttempt.Outcome = MotoPlayAttempt.Outcome.RUNNING) {
        val now = android.os.SystemClock.elapsedRealtime()
        val attempt = motoPlayAttempt ?: MotoPlayAttempt(java.util.UUID.randomUUID().toString().take(8), now).also { motoPlayAttempt = it }
        val message = attempt.step(now, stage, detail, outcome)
        writeDiagnostic(message, attempt.summary(), outcome == MotoPlayAttempt.Outcome.FAILED)
    }

    internal fun record(message: String) {
        writeDiagnostic(message)
    }

    internal fun recordFault(code: String, message: String) {
        writeDiagnostic(message, fault = code)
    }

    private fun writeDiagnostic(
        message: String, motoPlaySummary: String? = null, failed: Boolean = false,
        fault: String? = null, session: DiagnosticSession? = diagnosticSession,
    ): Boolean {
        if (message.isBlank()) return false
        val safe = DiagnosticJournal.sanitize(session?.let {
            "会话 [${it.id}] +${SystemClock.elapsedRealtime() - it.startedAt}ms · $message"
        } ?: message)
        android.util.Log.i("CarWithin", safe)
        val saved = try {
            when {
                fault != null -> DiagnosticJournal.recordFault(noBackupFilesDir, fault, safe)
                motoPlaySummary != null -> DiagnosticJournal.appendAttempt(noBackupFilesDir, safe, motoPlaySummary, failed)
                else -> DiagnosticJournal.append(noBackupFilesDir, safe)
            }
            true
        } catch (error: java.io.IOException) {
            android.util.Log.w("CarWithin", "无法写入诊断文件", error)
            false
        }
        mutableState.update { it.copy(logs = (listOf(safe) + it.logs).take(30)) }
        return saved
    }

    private fun keepRunning(mediaProjection: Boolean = false) {
        val desiredType = when {
            android.os.Build.VERSION.SDK_INT >= 34 && mediaProjection ->
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            android.os.Build.VERSION.SDK_INT >= 34 ->
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            android.os.Build.VERSION.SDK_INT >= 29 && mediaProjection ->
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            android.os.Build.VERSION.SDK_INT >= 29 ->
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            else -> 0
        }
        if (foreground && (foregroundType and desiredType) == desiredType) return
        ContextCompat.startForegroundService(this, Intent(this, ProjectionService::class.java))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 0, Intent(this, ProjectionService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_slideshow)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("车联会话运行中")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .build()
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification, desiredType)
        } else startForeground(1, notification)
        val startedFresh = !foreground
        foreground = true
        foregroundType = desiredType
        if (diagnosticSession == null) {
            val session = DiagnosticSession(java.util.UUID.randomUUID().toString().take(8), SystemClock.elapsedRealtime())
            diagnosticSession = session
            try {
                DiagnosticJournal.beginProjection(noBackupFilesDir, session.id)
            } catch (error: java.io.IOException) {
                android.util.Log.w("CarWithin", "无法标记投屏会话", error)
            }
        }
        if (startedFresh) record("投屏会话开始 · ${state.value.model.title}")
    }

    private fun finishDiagnosticSession() {
        val session = diagnosticSession ?: return
        try {
            DiagnosticJournal.endProjection(noBackupFilesDir, session.id)
        } catch (error: java.io.IOException) {
            android.util.Log.w("CarWithin", "无法清除投屏会话标记", error)
        }
        diagnosticSession = null
    }

    private fun releaseForegroundIfIdle() {
        if (source == null && screen == null && output == null && motoPlayRequest == null && foreground) {
            record("投屏会话结束")
            finishDiagnosticSession()
            foreground = false
            foregroundType = 0
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun phoneLocked() = !power.isInteractive || keyguard.isKeyguardLocked

    internal fun setInterfaceForeground(visible: Boolean) {
        if (interfaceForeground == visible) return
        interfaceForeground = visible
        val event = if (visible) "RevX 界面进入前台" else "RevX 界面离开前台"
        val session = source
        if (session == null) record(event)
        else {
            session.logVideoProgress(event)
            session.refreshVideoRecovery()
        }
    }

    private fun videoEnvironment(): String {
        val display = when {
            !power.isInteractive -> "熄屏"
            keyguard.isKeyguardLocked -> "亮屏锁定"
            else -> "亮屏解锁"
        }
        return "RevX 界面 ${if (interfaceForeground) "前台" else "后台"} · 手机 $display"
    }

    @SuppressLint("WakelockTimeout")
    @Suppress("DEPRECATION")
    private fun acquireNativeOutputLocks() {
        if (nativeWakeLock == null) {
            runCatching {
                power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:CarLifeOutput")
                    .also { it.acquire() }
            }.onSuccess { nativeWakeLock = it }
                .onFailure { recordFault("CPU_WAKE_LOCK", "无法启用原生 CarLife 熄屏保活 · ${it.javaClass.simpleName}") }
        }
        if (nativeWifiLock == null) {
            runCatching {
                val mode = if (android.os.Build.VERSION.SDK_INT >= 34) WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    else WifiManager.WIFI_MODE_FULL_HIGH_PERF
                applicationContext.getSystemService(WifiManager::class.java)
                    .createWifiLock(mode, "$packageName:CarLifeOutput").also { it.acquire() }
            }.onSuccess { nativeWifiLock = it }
                .onFailure { recordFault("WIFI_LOCK", "无法启用 CarLife Wi-Fi 性能模式 · ${it.javaClass.simpleName}") }
        }
    }

    private fun releaseNativeOutputLocks(force: Boolean = false) {
        if (!force && (source != null || output != null || motoPlayRequest != null)) return
        nativeWifiLock?.release()
        nativeWifiLock = null
        nativeWakeLock?.release()
        nativeWakeLock = null
    }

    override fun onDestroy() {
        if (diagnosticSession != null && writeDiagnostic("投屏服务在会话期间结束", fault = "PROJECTION_SERVICE_ENDED")) {
            finishDiagnosticSession()
        }
        unregisterReceiver(screenEvents)
        releaseMotoPlayRequest()
        output?.stop()
        output = null
        releaseNativeOutputLocks(force = true)
        val session = source
        source = null
        session?.close()
        screen?.close()
        screen = null
        CarLifeLink.setSink(null)
        audioBridge.close()
        p2p.close()
        receiver.shutdownNow()
        sender.shutdown()
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private inner class CarLifeSession(private val instrumentProfile: StreamProfile?, private val fps: Int, val xiaomi: Boolean) : H264Decoder.Listener {
        @Volatile private var connection = NativeConnection()
        val link get() = connection.link
        private var videoRecovery: CarLifeVideoRecovery? = null
        private val videoRecoveryCheck = Runnable { checkVideoRecovery() }
        private var sampledOutput: InstrumentOutput? = null
        private var sampledSourceFrames = 0L
        private var sampledInstrumentFrames = 0L
        private var savedStallAtFrame = -1L
        private var watchedOutput: InstrumentOutput? = null
        private var lastSentFrames = 0L
        private var sourceAtLastSend = 0L
        private var lastSendProgressAt = 0L
        private var savedOutputStall = false
        private val surfaceDecoder = SurfaceAvcDecoder(main)
        private val instrumentSurfaceDecoder = SurfaceAvcDecoder(main, immediateDisplay = false)
        private var instrumentSurfaceInput: MirrorSession.SurfaceInput? = null
        private var instrumentSurface: Surface? = null
        private var instrumentSurfaceStartFrame = 0L
        private var instrumentDecoder: H264Decoder? = null
        private var instrumentWaitingForKey = false
        private var sps: ByteArray? = null
        private var pps: ByteArray? = null
        @Volatile private var received = 0L
        private var lastReceived = 0L
        private var lastRendered = 0L
        private var lastRequested = 0L
        private var width = InstrumentOutput.WIDTH
        private var height = InstrumentOutput.HEIGHT
        private var lastPts = 0L
        private var lastReport = 0L
        private var closed = false
        @Volatile var hasPicture = false
            private set

        private inner class NativeConnection : CarLifeLink.Callback {
            val link = CarLifeLink(this, instrumentProfile?.width() ?: InstrumentOutput.WIDTH,
                instrumentProfile?.height() ?: InstrumentOutput.HEIGHT, instrumentProfile?.fps() ?: fps, xiaomi, instrumentProfile != null)

            override fun onState(message: String) = dispatch {
                if (connection === this) updateSource(message)
            }

            override fun onVideoInit(width: Int, height: Int, fps: Int) {
                synchronized(this@CarLifeSession) {
                    if (connection === this) initializeVideo(width, height, fps)
                }
            }

            override fun onVideoFrame(data: ByteArray, timestampSec: Long) {
                synchronized(this@CarLifeSession) {
                    if (connection === this) receiveVideo(data)
                }
            }

            override fun onVideoBackground() {
                val frames = received
                dispatch {
                    if (connection !== this || !refreshVideoRecovery()) return@dispatch
                    logVideoProgress("CarLife 源端报告转入后台")
                    videoRecovery?.peerWentToBackground(frames)
                }
            }

            override fun onAudioInit(tts: Boolean, sampleRate: Int, channelConfig: Int, sampleFormat: Int) {
                if (connection === this && !closed) audioBridge.onAudioInit(tts, sampleRate, channelConfig, sampleFormat)
            }

            override fun onAudioData(tts: Boolean, pcm: ByteArray) {
                if (connection === this && !closed) audioBridge.onAudioData(tts, pcm)
            }

            override fun onAudioStop(tts: Boolean) {
                if (connection === this && !closed) audioBridge.onAudioStop(tts)
            }

            override fun onClosed(reason: String) = dispatch {
                if (connection !== this) return@dispatch
                if (refreshVideoRecovery()) {
                    logVideoProgress("CarLife 源通道断开 · $reason")
                    recordFault("CARLIFE_CHANNEL_CLOSED", reason)
                } else {
                    finishSource(this@CarLifeSession, reason, "CARLIFE_CHANNEL_CLOSED")
                }
            }
        }

        private fun shouldMonitorVideo(): Boolean = !state.value.testPattern &&
            (output != null || (videoRecovery != null && autoOutput &&
                (motoPlayRequest != null || wifiRoute != null || route != null)))

        fun refreshVideoRecovery(): Boolean {
            if (!shouldMonitorVideo()) {
                stopVideoRecovery()
                return false
            }
            val now = SystemClock.elapsedRealtime()
            if (videoRecovery == null) {
                if (!hasPicture) return false
                videoRecovery = CarLifeVideoRecovery(now, received)
                logVideoProgress("开始监测 CarLife 与仪表")
            }
            scheduleVideoRecovery(0)
            return true
        }

        private fun scheduleVideoRecovery(delay: Long) {
            main.removeCallbacks(videoRecoveryCheck)
            main.postDelayed(videoRecoveryCheck, delay)
        }

        private fun checkVideoRecovery() {
            val watch = videoRecovery ?: return
            if (!shouldMonitorVideo()) {
                stopVideoRecovery()
                return
            }
            val now = SystemClock.elapsedRealtime()
            checkInstrumentProgress(now)
            if (watch.shouldReport(now)) logVideoProgress("投屏采样")
            val previous = link
            val action = watch.nextAction(now, received, previous.isClosed, hasPicture,
                watchSilentStall = !interfaceForeground || phoneLocked())
            when (action) {
                CarLifeVideoRecovery.Action.NONE -> Unit
                CarLifeVideoRecovery.Action.RESUME, CarLifeVideoRecovery.Action.RESUME_FROM_BACKGROUND -> {
                    updateSource("CarLife 暂无新帧，正在请求恢复出画")
                    logVideoProgress("请求 CarLife 恢复出画")
                    val frame = received
                    if (savedStallAtFrame != frame) {
                        savedStallAtFrame = frame
                        val reason = if (action == CarLifeVideoRecovery.Action.RESUME_FROM_BACKGROUND) {
                            "CarLife 源端报告转入后台且尚无新帧"
                        } else "CarLife 持续停帧"
                        recordFault("CARLIFE_NO_NEW_FRAMES", "$reason · ${videoEnvironment()} · 收帧累计 $frame")
                    }
                    receiver.execute {
                        val askCarLifeForeground = xiaomi
                        val sent = previous.requestVideoResume(askCarLifeForeground)
                        dispatch {
                            if (link === previous) record("CarLife 恢复请求 · ${if (sent) "已发送" else "未发送"}" +
                                " · ${if (askCarLifeForeground) "恢复协议画面并请求关键帧" else "请求关键帧"}")
                        }
                    }
                }
                CarLifeVideoRecovery.Action.RECONNECT -> {
                    updateSource("正在重连 CarLife 视频通道")
                    logVideoProgress("重连 CarLife 源通道")
                    val replacement = reopenLink()
                    previous.stop()
                    receiver.execute { replacement.connect(4_000) }
                    main.postDelayed({
                        if (source === this && link === replacement && !replacement.isClosed && !hasPicture) {
                            recordFault("CARLIFE_RECOVERY_TIMEOUT", "CarLife 重连后等待新画面超时")
                            replacement.stop()
                        }
                    }, 10_000)
                }
                CarLifeVideoRecovery.Action.STALLED -> {
                    finishSource(this, "CarLife 自动恢复后仍无新画面，投屏已停止，可重新启动 CarLife", "CARLIFE_RECOVERY_EXHAUSTED")
                    return
                }
            }
            scheduleVideoRecovery(1_000)
        }

        private fun checkInstrumentProgress(now: Long) {
            val currentOutput = output ?: return
            if (state.value.model.profile.transport() != StreamProfile.Transport.CFMOTO_TCP) return
            val sent = currentOutput.freshFramesSent
            val incoming = received
            if (currentOutput !== watchedOutput || sent != lastSentFrames) {
                watchedOutput = currentOutput
                lastSentFrames = sent
                sourceAtLastSend = incoming
                lastSendProgressAt = now
                savedOutputStall = false
            } else if (!savedOutputStall && now - lastSendProgressAt >= 10_000 && incoming - sourceAtLastSend >= 10) {
                val saved = writeDiagnostic("CarLife 仍收到新帧，仪表输出 ${now - lastSendProgressAt} ms 无新帧 · ${videoEnvironment()}" +
                    " · 新收帧 ${incoming - sourceAtLastSend} · 已发送新帧 $sent · ${currentOutput.videoProgress()}",
                    fault = "INSTRUMENT_NO_NEW_FRAMES")
                savedOutputStall = saved
            }
        }

        fun logVideoProgress(stage: String) {
            if (!shouldMonitorVideo()) {
                record("$stage · ${videoEnvironment()}")
                return
            }
            val currentOutput = output
            val sourceFrames = received
            val instrumentFrames = currentOutput?.freshFramesSent ?: 0L
            val sent = if (state.value.model.profile.transport() == StreamProfile.Transport.CFMOTO_TCP) {
                val previousFrames = if (currentOutput === sampledOutput) sampledInstrumentFrames else 0L
                " · 发往仪表的新帧 ${instrumentFrames - previousFrames}"
            } else ""
            record("$stage · ${videoEnvironment()} · CarLife 新收帧 ${sourceFrames - sampledSourceFrames}$sent" +
                " · 仪表输出会话 ${if (currentOutput != null) "运行中" else "未建立"}" +
                " · CPU 唤醒锁 ${nativeWakeLock?.isHeld == true} · 电池优化豁免 ${power.isIgnoringBatteryOptimizations(packageName)}" +
                " · 通知权限 ${notifications.areNotificationsEnabled()} · 深度休眠 ${power.isDeviceIdleMode}" +
                " · ${audioBridge.diagnosticSummary()}")
            sampledSourceFrames = sourceFrames
            sampledOutput = currentOutput
            sampledInstrumentFrames = instrumentFrames
        }

        private fun stopVideoRecovery() {
            main.removeCallbacks(videoRecoveryCheck)
            videoRecovery = null
            sampledOutput = null
            sampledSourceFrames = received
            sampledInstrumentFrames = 0L
            watchedOutput = null
        }

        @Synchronized
        private fun reopenLink(): CarLifeLink {
            hasPicture = false
            sps = null
            pps = null
            lastReport = 0L
            lastReceived = received
            lastRendered = surfaceDecoder.framesRendered
            surfaceDecoder.closeCodec()
            instrumentSurfaceDecoder.closeCodec()
            if (instrumentDecoder != null) {
                instrumentDecoder?.release()
                instrumentDecoder = H264Decoder(this)
                instrumentWaitingForKey = true
            }
            connection = NativeConnection()
            return link
        }

        private fun updateSource(message: String) {
            mutableState.update { it.copy(source = message) }
            record(message)
        }

        private fun initializeVideo(width: Int, height: Int, fps: Int) {
            if (width !in 16..3840 || height !in 16..2160) {
                dispatch { finishSource(this, "收到不支持的 CarLife 画布 " + width + "×" + height, "CARLIFE_VIDEO_FORMAT") }
                return
            }
            this.width = width
            this.height = height
            dispatch { mutableState.update { it.copy(width = width, height = height) } }
            dispatch { updateSource("CarLife 已协商 ${width}×${height} · $fps FPS，等待画面") }
            val outputPreset = instrumentProfile
            if (outputPreset != null) {
                dispatch { record("原生画布 ${width}×${height} · 仪表预设 ${outputPreset.width()}×${outputPreset.height()}") }
            }
        }

        private fun receiveVideo(data: ByteArray) {
            if (closed) return
            try {
                val bytes = Avc.annexB(data)
                lastPts = maxOf(lastPts + 1, SystemClock.elapsedRealtimeNanos() / 1000)
                received++
                val key = Avc.hasNal(bytes, 5)
                sps = Avc.parameterSet(bytes, 7) ?: sps
                pps = Avc.parameterSet(bytes, 8) ?: pps
                if (key && sps != null && pps != null && !hasPicture) {
                    hasPicture = true
                    dispatch {
                        record("CarLife 已接收首个完整关键帧")
                        if (autoOutput && output == null) startOutput(false)
                        refreshVideoRecovery()
                    }
                }
                feedInstrument(bytes, key)
                feedPreview(bytes, key)
                report()
            } catch (error: Exception) {
                dispatch { finishSource(this, "CarLife 视频格式异常 · " + error.message, "CARLIFE_VIDEO_FORMAT") }
            }
        }

        override fun onDecoderReady(width: Int, height: Int) = Unit
        override fun onDecoderError(message: String) = dispatch {
            recordFault("INSTRUMENT_DECODER", message)
            stopOutput("仪表转码失败 · " + message)
        }

        override fun onBitmap(bitmap: Bitmap) = preview.update(bitmap)
        override fun onFrameRendered(totalFrames: Long, luminance: Int) {
            if (totalFrames == 1L) dispatch { record("原生 CarLife 仪表解码已产生首帧") }
        }

        @Synchronized
        fun attach(surface: Surface?) {
            if (!closed) surfaceDecoder.attach(surface)
        }

        fun requestFrame() {
            if (!link.isClosed) link.requestKeyframe()
        }

        @Synchronized
        fun enableInstrument(enabled: Boolean) {
            instrumentSurfaceInput = null
            configureInstrument(null, enabled)
        }

        @Synchronized
        fun createInstrumentSurfaceInput(): MirrorSession.SurfaceInput {
            return object : MirrorSession.SurfaceInput {
                override fun attach(surface: Surface?) = synchronized(this@CarLifeSession) {
                    if (instrumentSurfaceInput === this && (surface != null || instrumentDecoder == null)) {
                        configureInstrument(surface, surface == null)
                    }
                }

                override fun needsBitmap(hasVideoFrame: Boolean): Boolean = synchronized(this@CarLifeSession) {
                    if (instrumentSurfaceInput !== this) return@synchronized false
                    if (instrumentSurface == null) return@synchronized true
                    val stalled = !hasVideoFrame && received - instrumentSurfaceStartFrame >= 60
                    if (stalled) dispatch { record("春风 Surface 解码未出首帧，回退 Bitmap 转码") }
                    stalled
                }

                override fun detach() = synchronized(this@CarLifeSession) {
                    if (instrumentSurfaceInput === this) configureInstrument(null, false, clearFrame = false)
                }
            }.also { instrumentSurfaceInput = it }
        }

        private fun configureInstrument(surface: Surface?, bitmap: Boolean, clearFrame: Boolean = true) {
            instrumentSurfaceDecoder.attach(surface)
            instrumentSurface = surface
            instrumentSurfaceStartFrame = received
            instrumentDecoder?.release()
            instrumentDecoder = if (bitmap) H264Decoder(this) else null
            instrumentWaitingForKey = bitmap
            if (clearFrame) preview.clear()
            if (surface != null || bitmap) receiver.execute { requestFrame() }
        }

        private fun feedInstrument(bytes: ByteArray, key: Boolean) {
            if (instrumentSurface != null) {
                try {
                    instrumentSurfaceDecoder.feed(bytes, key, sps, pps, lastPts, width, height)
                    return
                } catch (error: Exception) {
                    dispatch { recordFault("INSTRUMENT_DECODER_FALLBACK", "春风 Surface 解码不可用，回退 Bitmap 转码 · ${error.message}") }
                    configureInstrument(null, true)
                }
            }
            val decoder = instrumentDecoder ?: return
            var frame = bytes
            if (instrumentWaitingForKey) {
                if (!key) return
                val serial = sps ?: return
                val picture = pps ?: return
                frame = Avc.join(Avc.join(serial, picture), bytes)
                instrumentWaitingForKey = false
            }
            decoder.feed(frame, 0, frame.size, lastPts, width, height)
        }

        private fun feedPreview(bytes: ByteArray, key: Boolean) {
            try {
                surfaceDecoder.feed(bytes, key, sps, pps, lastPts, width, height)
            } catch (error: Exception) {
                surfaceDecoder.attach(null)
                dispatch { recordFault("PREVIEW_DECODER", "手机预览解码失败，可退出后重新打开 · ${error.message}") }
            }
        }

        private fun report() {
            val now = SystemClock.elapsedRealtime()
            if (lastReport == 0L) {
                lastReport = now
                return
            }
            val duration = now - lastReport
            if (duration < 1000) return
            val rendered = surfaceDecoder.framesRendered
            val actualWidth = surfaceDecoder.width.takeIf { it > 0 } ?: width
            val actualHeight = surfaceDecoder.height.takeIf { it > 0 } ?: height
            val description = String.format(
                java.util.Locale.ROOT,
                "CarLife %d×%d · 接收 %.1f / 预览 %.1f FPS",
                actualWidth, actualHeight,
                (received - lastReceived) * 1000.0 / duration,
                (rendered - lastRendered) * 1000.0 / duration,
            )
            lastReport = now
            lastReceived = received
            lastRendered = rendered
            android.util.Log.i("CarWithinPreview", description + " · 解码输入丢帧 " + surfaceDecoder.dropped)
            dispatch { mutableState.update { it.copy(source = description, width = actualWidth, height = actualHeight) } }
            if ((surfaceDecoder.needsKeyFrame || instrumentSurfaceDecoder.needsKeyFrame) && now - lastRequested >= 3000) {
                lastRequested = now
                receiver.execute { requestFrame() }
            }
        }

        private fun dispatch(block: () -> Unit) {
            main.post { if (source === this) block() }
        }

        @Synchronized
        fun close() {
            closed = true
            stopVideoRecovery()
            audioBridge.stopPlayback()
            link.stop()
            surfaceDecoder.attach(null)
            enableInstrument(false)
        }
    }

    companion object {
        private const val CHANNEL = "projection"
        private const val STOP = "com.example.carwithin.STOP_PROJECTION"
    }
}

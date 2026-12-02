package com.example.carwithin

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.remember
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.carwithin.ui.theme.CarWithinTheme
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as UiColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.lifecycleScope
import com.example.carwithin.ui.ActionLabel
import com.example.carwithin.ui.AppearanceScreen
import com.example.carwithin.ui.ConsoleSecondaryButton
import com.example.carwithin.ui.ConsoleSheetScrollPolicy
import com.example.carwithin.ui.ConsoleStatusCard
import com.example.carwithin.ui.DashboardColumns
import com.example.carwithin.ui.InstrumentSelectorPill
import com.example.carwithin.ui.MotionAction
import com.example.carwithin.ui.PrimaryActionKind
import com.example.carwithin.ui.consolePresentation
import com.example.carwithin.ui.modelSubtitle
import com.example.carwithin.ui.pressFeedback
import com.example.carwithin.ui.theme.Appearance
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var projection by mutableStateOf<ProjectionService?>(null)
    private var bound = false
    private var resumed by mutableStateOf(false)
    private var pendingMotoPlay by mutableStateOf<MotoPlayCode.Hotspot?>(null)
    private var pendingWifiPermission: MotoPlayCode.Hotspot? = null
    private var notificationPrompted = false
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            projection = (binder as ProjectionService.LocalBinder).service.also { it.setInterfaceForeground(resumed) }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            projection = null
        }
    }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasWifiPermission()) projection?.scan()
        else projection?.record("请授予附近 Wi-Fi 设备或精确位置权限，然后重新扫描")
    }
    private val motoPlayPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val hotspot = pendingWifiPermission.also { pendingWifiPermission = null }
        if (hotspot != null && Build.VERSION.SDK_INT >= 29 && hasWifiPermission()) {
            projection?.recordMotoPlay("Wi-Fi 权限", "已授权")
            projection?.connectMotoPlay(hotspot)
        } else {
            projection?.recordMotoPlay("Wi-Fi 权限", if (hasWifiPermission()) "扫码会话已失效" else "权限未授予",
                MotoPlayAttempt.Outcome.FAILED)
            notice("请允许附近设备权限，或在系统 WLAN 手动连接仪表热点")
        }
    }
    private val screenPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val consent = it.data
        if (it.resultCode == Activity.RESULT_OK && consent != null) projection?.startScreen(it.resultCode, consent)
        else projection?.record("手机镜像授权取消或未授予")
    }
    private val motoPlayScan = registerForActivityResult(ScanContract()) { result ->
        val text = result.contents
        if (text == null) {
            val denied = result.originalIntent?.getBooleanExtra(Intents.Scan.MISSING_CAMERA_PERMISSION, false) == true
            projection?.recordMotoPlay("扫码结果", if (denied) "相机权限未授予" else "离开扫码页，未取得二维码",
                if (denied) MotoPlayAttempt.Outcome.FAILED else MotoPlayAttempt.Outcome.CANCELLED)
        } else when (val code = MotoPlayCode.parse(text)) {
            is MotoPlayCode.Hotspot -> {
                projection?.recordMotoPlay("扫码结果", "识别到仪表热点配对码")
                pendingMotoPlay = code
            }
            MotoPlayCode.Direct -> {
                projection?.recordMotoPlay("扫码结果", "识别到 Wi-Fi Direct 配对码，等待手动扫描")
                notice("二维码使用 Wi-Fi Direct，请选择「扫描仪表」")
            }
            MotoPlayCode.PhoneHotspot -> {
                projection?.recordMotoPlay("扫码结果", "仪表要求手机热点", MotoPlayAttempt.Outcome.FAILED)
                notice("这个二维码要求开启手机热点。请查看仪表上的互联方式")
            }
            MotoPlayCode.Unrecognized -> {
                projection?.recordMotoPlay("扫码结果", "无法解析配对信息", MotoPlayAttempt.Outcome.FAILED)
                notice("未识别到配对信息，请扫 MotoPlay 显示的连接码")
            }
        }
    }
    private val motoPlaySave = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val codes = result.data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)
        if (result.resultCode != Activity.RESULT_OK) {
            projection?.recordMotoPlay("保存到系统 WLAN", "用户取消", MotoPlayAttempt.Outcome.CANCELLED)
        } else if (codes?.contains(Settings.ADD_WIFI_RESULT_ADD_OR_UPDATE_FAILED) == true) {
            projection?.recordMotoPlay("保存到系统 WLAN", "系统保存失败", MotoPlayAttempt.Outcome.FAILED)
            notice("系统未能保存该网络，请在 WLAN 中手动连接仪表热点")
        } else {
            projection?.recordMotoPlay("保存到系统 WLAN", "系统已接受保存请求，等待用户连接热点")
            notice("请在 WLAN 选择刚保存的仪表热点，连接后返回 ${getString(R.string.app_name)}")
            openWifiSettings()
        }
    }
    private val exportDiagnostics = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { destination ->
        if (destination == null) return@registerForActivityResult
        lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(contentResolver.openOutputStream(destination, "w")).use {
                        DiagnosticJournal.copyTo(noBackupFilesDir, it)
                    }
                }
            }
            notice(if (saved.isSuccess) "诊断日志已保存" else "诊断日志导出失败")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        bound = bindService(Intent(this, ProjectionService::class.java), connection, Context.BIND_AUTO_CREATE)
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var appearance by remember {
                mutableStateOf(Appearance.restore(preferences.getString("palette", null), preferences.getString("mode", null)))
            }
            val dark = appearance.isDark(isSystemInDarkTheme())
            SideEffect {
                with(WindowCompat.getInsetsController(window, window.decorView)) {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            CarWithinTheme(appearance, dark) {
                Interface(appearance, dark) {
                    appearance = it
                    preferences.edit {
                        putString("palette", it.palette.id)
                        putString("mode", it.mode.id)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        projection?.setInterfaceForeground(true)
    }

    override fun onPause() {
        resumed = false
        projection?.setInterfaceForeground(false)
        super.onPause()
    }

    private enum class Page { HOME, SETTINGS, APPEARANCE, ABOUT, LICENSES, HISTORY, DIAGNOSTICS, FULLSCREEN }

    private enum class ConsoleSheet { MODELS, CONNECTION, MANUAL_WIFI, P2P_PEERS, TOOLS }

    @Composable
    private fun Interface(appearance: Appearance, dark: Boolean, onAppearanceChange: (Appearance) -> Unit) {
        var page by rememberSaveable { mutableStateOf(Page.HOME) }
        var fullscreenPortrait by rememberSaveable { mutableStateOf(false) }
        val projectUrl = AndroidUpdates.projectUrl
        fun depth(destination: Page) = when (destination) {
            Page.HOME -> 0
            Page.SETTINGS, Page.FULLSCREEN -> 1
            Page.APPEARANCE, Page.ABOUT, Page.DIAGNOSTICS -> 2
            Page.LICENSES, Page.HISTORY -> 3
        }
        var automatic by remember {
            mutableStateOf(getSharedPreferences("android_updates", MODE_PRIVATE).getBoolean("enabled", false))
        }
        var checking by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf<UpdateResult?>(null) }
        val service = projection
        val state = service?.state?.collectAsState()?.value ?: ProjectionState()
        val idle = service != null && !state.carLifeRunning && !state.screenRunning && !state.outputRunning && !state.connecting
        fun check(manual: Boolean) {
            if (projectUrl == null || checking) return
            checking = true
            lifecycleScope.launch {
                try {
                    val update = AndroidUpdates.inspect()
                    AndroidUpdates.markChecked(this@MainActivity, true)
                    val current = projection?.state?.value
                    val stillIdle = current != null && !current.carLifeRunning && !current.outputRunning && !current.connecting
                    if (manual || (resumed && stillIdle && automatic && update != null &&
                            update.build > BuildConfig.VERSION_CODE && update.minSdk <= Build.VERSION.SDK_INT)) {
                        val title = when {
                            update == null -> "尚无 Android 发布"
                            update.build <= BuildConfig.VERSION_CODE -> "已是最新版本"
                            update.minSdk > Build.VERSION.SDK_INT -> "发现更新 · 系统版本不兼容"
                            else -> "发现 Android 更新"
                        }
                        result = UpdateResult(title, update?.notes.orEmpty().ifBlank {
                            if (update == null) "公开发布后，可在这里查看版本与下载入口。" else update.release.name
                        }, update)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    AndroidUpdates.markChecked(this@MainActivity, false)
                    if (manual) result = UpdateResult("检查更新失败", failure.message ?: "请稍后重试")
                } finally {
                    checking = false
                }
            }
        }
        LaunchedEffect(projectUrl, resumed, idle, automatic, checking, page) {
            if (projectUrl != null && resumed && idle && automatic && !checking &&
                page == Page.HOME && AndroidUpdates.isDue(this@MainActivity)
            ) {
                delay(2_000)
                check(false)
            }
        }
        fun back() {
            if (page == Page.FULLSCREEN) fullscreenPortrait = false
            page = when (page) {
                Page.LICENSES, Page.HISTORY -> Page.ABOUT
                Page.APPEARANCE, Page.ABOUT, Page.DIAGNOSTICS -> Page.SETTINGS
                else -> Page.HOME
            }
        }
        BackHandler(page != Page.HOME) { back() }
        LaunchedEffect(page, fullscreenPortrait) {
            val fullscreen = page == Page.FULLSCREEN
            requestedOrientation = FullscreenPreviewWindowPolicy.requestedOrientation(fullscreen, fullscreenPortrait)
            val insets = WindowCompat.getInsetsController(window, window.decorView)
            if (fullscreen) {
                insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insets.hide(WindowInsetsCompat.Type.systemBars())
                if (FullscreenPreviewWindowPolicy.shouldDisableWindowFocus(true)) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                insets.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        DisposableEffect(Unit) {
            onDispose {
                window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            }
        }
        LaunchedEffect(service, state.carLifeRunning, page) {
            if (service != null && !state.carLifeRunning && page == Page.FULLSCREEN) back()
        }
        var activeSheet by rememberSaveable { mutableStateOf<ConsoleSheet?>(null) }
        LaunchedEffect(state.connected, state.connecting) {
            if (state.connected || state.connecting) {
                if (activeSheet in setOf(ConsoleSheet.MODELS, ConsoleSheet.MANUAL_WIFI, ConsoleSheet.P2P_PEERS)) {
                    activeSheet = null
                }
            } else if (activeSheet == ConsoleSheet.CONNECTION) {
                activeSheet = null
            }
        }
        if (page == Page.FULLSCREEN && service != null) {
            BoxWithConstraints(
                Modifier.fillMaxSize().background(UiColor(0xFF030819)).windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                val aspect = state.width.toFloat() / state.height
                val close: @Composable () -> Unit = {
                    IconButton(onClick = { back() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "完成", tint = UiColor.White)
                    }
                }
                val rotateToggle: @Composable () -> Unit = {
                    TextButton(
                        onClick = { fullscreenPortrait = !fullscreenPortrait },
                        modifier = Modifier.semantics {
                            contentDescription = if (fullscreenPortrait) "切换横屏" else "切换竖屏"
                        },
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                ImageVector.vectorResource(R.drawable.ic_screen_rotation),
                                contentDescription = null,
                                tint = UiColor.White,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                if (fullscreenPortrait) "横屏" else "竖屏",
                                color = UiColor.White,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                val preview: @Composable () -> Unit = {
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val fitByHeight = maxHeight > 0.dp && (maxWidth / maxHeight) > aspect
                        AndroidView(
                            modifier = Modifier.aspectRatio(aspect, matchHeightConstraintsFirst = fitByHeight),
                            factory = { PreviewView(it, service) },
                        )
                    }
                }
                if (maxWidth - maxHeight * aspect >= 48.dp) {
                    Row(Modifier.fillMaxSize()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            close()
                            rotateToggle()
                        }
                        Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) { preview() }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.fillMaxWidth().padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            close()
                            Spacer(Modifier.weight(1f))
                            rotateToggle()
                        }
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { preview() }
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    Box(Modifier.fillMaxWidth().statusBarsPadding(), contentAlignment = Alignment.Center) {
                        Row(
                            Modifier.widthIn(max = 880.dp).fillMaxWidth().heightIn(min = 60.dp)
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (page == Page.HOME) {
                                AppMark(32.dp)
                                InstrumentSelectorPill(
                                    title = state.model.title,
                                    connected = state.connected || state.outputRunning,
                                    connecting = state.connecting,
                                    onClick = {
                                        activeSheet = if (state.connected || state.connecting) {
                                            ConsoleSheet.CONNECTION
                                        } else {
                                            ConsoleSheet.MODELS
                                        }
                                    },
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.weight(1f))
                                val interaction = remember { MutableInteractionSource() }
                                IconButton(
                                    onClick = { page = Page.SETTINGS },
                                    interactionSource = interaction,
                                    modifier = Modifier.pressFeedback(interaction),
                                ) {
                                    Icon(Icons.Outlined.Settings, contentDescription = "设置", tint = MaterialTheme.colorScheme.onSurface)
                                }
                            } else {
                                val interaction = remember { MutableInteractionSource() }
                                IconButton(
                                    onClick = { back() },
                                    interactionSource = interaction,
                                    modifier = Modifier.pressFeedback(interaction),
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = MaterialTheme.colorScheme.primary)
                                }
                                Text(
                                    when (page) {
                                        Page.SETTINGS -> "设置"
                                        Page.APPEARANCE -> "外观与主题"
                                        Page.ABOUT -> "关于"
                                        Page.LICENSES -> stringResource(R.string.open_source_licenses)
                                        Page.HISTORY -> "版本记录"
                                        Page.DIAGNOSTICS -> "诊断与实验"
                                        Page.FULLSCREEN -> "CarLife"
                                        Page.HOME -> stringResource(R.string.app_name)
                                    },
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                AnimatedContent(
                    targetState = page,
                    modifier = Modifier.fillMaxSize().padding(padding).clipToBounds(),
                    transitionSpec = {
                        val depthChange = depth(targetState) - depth(initialState)
                        if (depthChange == 0) {
                            fadeIn(tween(190)) togetherWith fadeOut(tween(150))
                        } else {
                            val direction = if (depthChange > 0) 1 else -1
                            (slideInHorizontally(tween(290, easing = FastOutSlowInEasing)) { direction * it / 3 } +
                                fadeIn(tween(200))) togetherWith
                                (slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { -direction * it / 8 } +
                                    fadeOut(tween(155)))
                        }
                    },
                    label = "CarWithin page transition",
                ) { visiblePage ->
                    Column(
                        Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally)
                            .widthIn(max = 880.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                            .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(17.dp),
                    ) {
                        when (visiblePage) {
                            Page.HOME -> {
                                if (service == null) Text("正在启动投屏服务…")
                                else Home(
                                    service = service,
                                    state = state,
                                    showLiveSurface = visiblePage == page,
                                    fullScreen = {
                                        fullscreenPortrait = false
                                        page = Page.FULLSCREEN
                                    },
                                    openSheet = { activeSheet = it },
                                )
                            }
                            Page.SETTINGS -> {
                                Group("外观") {
                                    Setting(Icons.Outlined.Settings, "外观与主题", appearance.palette.title) {
                                        page = Page.APPEARANCE
                                    }
                                }
                                Group("画面") {
                                    var expanded by remember { mutableStateOf(false) }
                                    Box {
                                        Setting(ImageVector.vectorResource(R.drawable.ic_frame_speed), "画面帧率", "${state.fps} FPS",
                                            enabled = idle) { expanded = true }
                                        DropdownMenu(expanded, { expanded = false }) {
                                            listOf(20, 25, 30).forEach { fps ->
                                                DropdownMenuItem(text = { Text("$fps FPS") }, onClick = {
                                                    service?.selectFps(fps)
                                                    expanded = false
                                                })
                                            }
                                        }
                                    }
                                    Text("用于本机 CarLife 与九号 5 寸。春风及其他仪表使用各自的投屏预设。",
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (projectUrl != null) {
                                    Group("更新") {
                                        Setting(Icons.Outlined.Refresh, "自动检查更新", trailing = {
                                            Switch(automatic, onCheckedChange = {
                                                automatic = it
                                                getSharedPreferences("android_updates", MODE_PRIVATE).edit()
                                                    .putBoolean("enabled", it).apply()
                                            })
                                        })
                                    }
                                }
                                Group("支持") {
                                    Setting(Icons.Outlined.Build, "诊断与实验") { page = Page.DIAGNOSTICS }
                                    Rule()
                                    Setting(Icons.Outlined.Info, "关于", BuildConfig.VERSION_NAME) { page = Page.ABOUT }
                                }
                            }
                            Page.APPEARANCE -> AppearanceScreen(appearance, dark, onAppearanceChange)
                            Page.ABOUT -> {
                                Group {
                                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        ) {
                                            AppMark(60.dp)
                                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge,
                                                    fontWeight = FontWeight.Bold)
                                                Text("Android ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    style = MaterialTheme.typography.bodyMedium)
                                            }
                                        }
                                        Text(stringResource(R.string.maintainer_label, stringResource(R.string.maintainer_name)),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodyMedium)
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f))
                                        Text("将 CarLife 画面投送到兼容仪表，支持手机横屏操作。\n" +
                                            "当前主要面向小米手机测试，其他安卓手机的兼容性尚未确认。",
                                            style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                Group("项目") {
                                    if (projectUrl != null) {
                                        Setting(Icons.Outlined.Share, "GitHub 项目", external = true) { open(projectUrl) }
                                        Rule()
                                    }
                                    Setting(Icons.Outlined.Info, stringResource(R.string.open_source_licenses)) {
                                        page = Page.LICENSES
                                    }
                                }
                                Group("更新") {
                                    if (projectUrl != null) {
                                        Setting(Icons.Outlined.Refresh, "检查更新", if (checking) "正在检查" else null,
                                            enabled = !checking) { check(true) }
                                        Rule()
                                    }
                                    Setting(Icons.Outlined.DateRange, "版本记录") { page = Page.HISTORY }
                                }
                            }
                            Page.LICENSES -> OpenSourceLicenses { title, file ->
                                val license = assets.open("licenses/$file").bufferedReader().use { it.readText() }
                                result = UpdateResult(title, license)
                            }
                            Page.HISTORY -> History(projectUrl) { release ->
                                result = UpdateResult(release.name, release.notes.ifBlank { release.tag }, url = release.url)
                            }
                            Page.DIAGNOSTICS -> {
                                Group("CarLife") {
                                    Setting(Icons.AutoMirrored.Outlined.ArrowForward, "仅连接 CarLife", enabled = !state.carLifeRunning && service != null) {
                                        service?.let { startNativeCarLife(it, withInstrument = false) }
                                    }
                                    Rule()
                                    Setting(
                                        Icons.Outlined.Settings,
                                        "后台保活与电池设置",
                                        if (isBatteryOptimizationIgnored()) "已允许后台无限制运行" else "建议设为无限制",
                                    ) {
                                        requestBatteryOptimizationExemption()
                                    }
                                }
                                Group("连接日志") {
                                    Setting(Icons.Outlined.Share, "导出诊断日志") {
                                        exportDiagnostics.launch("RevX-CarWithin-diagnostics-${java.time.LocalDate.now()}.txt")
                                    }
                                    Text("连接记录保存在手机，关闭 App 后仍可导出。",
                                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                                    if (state.logs.isEmpty()) Text("暂无日志", Modifier.padding(16.dp))
                                    else state.logs.forEach { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                        style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                            Page.FULLSCREEN -> Unit
                        }
                    }
                }
            }
            if (page == Page.HOME && service != null && activeSheet != null) {
                ConsoleSheetHost(
                    sheet = activeSheet!!,
                    service = service,
                    state = state,
                    onDismiss = { activeSheet = null },
                )
            }
        }
        pendingMotoPlay?.let { hotspot ->
            var revealPassword by remember(hotspot) { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = ::dismissMotoPlay,
                title = { Text("连接仪表热点") },
                text = {
                    Column {
                        Text(hotspot.ssid)
                        if (hotspot.password.isNotEmpty()) {
                            if (revealPassword) Text(hotspot.password)
                            else TextButton(onClick = { revealPassword = true }) { Text("查看凭据") }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        connectMotoPlay(hotspot)
                        pendingMotoPlay = null
                    }) { Text(if (Build.VERSION.SDK_INT >= 29) "连接仪表" else "打开 WLAN") }
                },
                dismissButton = {
                    if (Build.VERSION.SDK_INT >= 30) {
                        TextButton(onClick = {
                            saveMotoPlayNetwork(hotspot)
                            pendingMotoPlay = null
                        }) { Text("保存到 WLAN") }
                    } else TextButton(onClick = ::dismissMotoPlay) { Text("取消") }
                },
            )
        }
        result?.let { detail ->
            AlertDialog(
                onDismissRequest = { result = null },
                title = { Text(detail.title) },
                text = {
                    Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        detail.update?.let { Text("Android ${it.version}（${it.build}）", fontWeight = FontWeight.Bold) }
                        Text(detail.message)
                    }
                },
                confirmButton = {
                    val update = detail.update
                    when {
                        update != null && update.build > BuildConfig.VERSION_CODE && update.minSdk <= Build.VERSION.SDK_INT ->
                            TextButton(onClick = { result = null; open(update.download) }) { Text("下载 APK") }
                        update != null -> TextButton(onClick = { result = null; open(update.release.url) }) { Text("发布详情") }
                        detail.url != null -> TextButton(onClick = { result = null; open(detail.url) }) { Text("打开链接") }
                        else -> TextButton(onClick = { result = null }) { Text("完成") }
                    }
                },
                dismissButton = if (detail.update != null || detail.url != null) {
                    { TextButton(onClick = { result = null }) { Text("关闭") } }
                } else null,
            )
        }
    }

    private data class UpdateResult(
        val title: String,
        val message: String,
        val update: AndroidUpdates.Update? = null,
        val url: String? = null,
    )

    @Composable
    private fun OpenSourceLicenses(show: (String, String) -> Unit) {
        val documents = listOf(
            "项目来源与署名" to "PROJECT-ATTRIBUTION.txt",
            "GNU AGPL 3.0 许可证" to "AGPL-3.0.txt",
            "CarNine 版权声明" to "CarNine-NOTICE.txt",
            "Apache 2.0 许可证" to "CarNine-LICENSE.txt",
            "KCP MIT 许可证" to "KCP-LICENSE.txt",
            "ZXing 扫码组件声明" to "ZXing-NOTICE.txt",
        )
        Group {
            documents.forEachIndexed { index, (title, file) ->
                if (index > 0) Rule()
                Setting(Icons.Outlined.Info, title) { show(title, file) }
            }
        }
    }

    @Composable
    private fun History(projectUrl: String?, show: (AndroidUpdates.Release) -> Unit) {
        val currentNotes = remember {
            runCatching { assets.open("releases/${BuildConfig.VERSION_NAME}.txt").bufferedReader().use { it.readText().trim() } }
                .getOrNull()
        }
        Group("当前版本") {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Android ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                    style = MaterialTheme.typography.titleMedium)
                currentNotes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (projectUrl == null) return

        var items by remember { mutableStateOf<List<AndroidUpdates.Release>?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            try {
                items = AndroidUpdates.history()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        Group {
            when {
                failed -> Text("加载失败，请稍后重试", Modifier.padding(16.dp))
                items == null -> Text("正在读取 Android 发布…", Modifier.padding(16.dp))
                items.orEmpty().isEmpty() -> Text("暂无 Android 发布记录", Modifier.padding(16.dp))
                else -> items.orEmpty().forEachIndexed { index, release ->
                    if (index > 0) Rule()
                    Setting(Icons.Outlined.DateRange, release.name) { show(release) }
                }
            }
            Rule()
            Setting(Icons.Outlined.Share, "在 GitHub 查看", external = true) { open("$projectUrl/releases") }
        }
    }

    @Composable
    private fun AppMark(size: Dp) {
        Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.25f))
            .background(colorResource(R.color.revx_launcher_background))) {
            Image(painterResource(R.drawable.revx_launcher_mark), null, Modifier.fillMaxSize())
        }
    }

    @Composable
    private fun Home(
        service: ProjectionService,
        state: ProjectionState,
        showLiveSurface: Boolean,
        fullScreen: () -> Unit,
        openSheet: (ConsoleSheet) -> Unit,
    ) {
        val presentation = consolePresentation(state)
        val cfmoto = state.model.profile.transport() == StreamProfile.Transport.CFMOTO_TCP
        val missingXiaomiCarLife = remember(resumed) { isXiaomiCarLifeMissing() }
        val batteryRestricted = remember(resumed) { !isBatteryOptimizationIgnored() }
        val preview: (@Composable () -> Unit)? = if (!cfmoto && state.carLifeRunning && showLiveSurface) {
            {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().aspectRatio(state.width.toFloat() / state.height)
                        .clip(RoundedCornerShape(16.dp)).background(UiColor(0xFF030819)),
                    factory = { PreviewView(it, service) },
                )
            }
        } else null
        DashboardColumns(
            main = {
                ConsoleStatusCard(
                    presentation = presentation,
                    modelTitle = state.model.title,
                    warningTitle = if (missingXiaomiCarLife) "未检测到小米 CarLife 组件" else null,
                    warningDetail = if (missingXiaomiCarLife) "原生 CarLife 需在系统 CarWith 内启用「百度 CarLife+」。" else null,
                    warningAction = if (missingXiaomiCarLife) "去安装" else null,
                    onWarningClick = if (missingXiaomiCarLife) ::openXiaomiCarWithSettings else null,
                    onBluetoothClick = ::openBluetoothSettings,
                    keepAliveWarningTitle = if (batteryRestricted) "建议关闭后台省电限制" else null,
                    keepAliveWarningDetail = if (batteryRestricted) "切去微信或自动锁屏时保持 CarLife 与仪表持续连接，需允许后台无限制运行。" else null,
                    keepAliveWarningAction = if (batteryRestricted) "去设置" else null,
                    onKeepAliveClick = if (batteryRestricted) ::requestBatteryOptimizationExemption else null,
                    preview = preview,
                )
            },
            side = {
                ConsoleControls(
                    service = service,
                    state = state,
                    presentation = presentation,
                    fullScreen = fullScreen,
                    openSheet = openSheet,
                )
            },
        )
    }

    @Composable
    private fun ConsoleControls(
        service: ProjectionService,
        state: ProjectionState,
        presentation: com.example.carwithin.ui.ConsolePresentation,
        fullScreen: () -> Unit,
        openSheet: (ConsoleSheet) -> Unit,
    ) {
        val cfmoto = state.model.profile.transport() == StreamProfile.Transport.CFMOTO_TCP
        val stopIcon = ImageVector.vectorResource(R.drawable.ic_stop_screen)
        val previewIcon = ImageVector.vectorResource(R.drawable.ic_output_screen)
        val testGridIcon = ImageVector.vectorResource(R.drawable.ic_test_grid)
        val primaryIcon = when (presentation.primaryKind) {
            PrimaryActionKind.SCAN_MOTOPLAY, PrimaryActionKind.SCAN_P2P, PrimaryActionKind.CONNECTING -> Icons.Outlined.Search
            PrimaryActionKind.CONNECT_HOTSPOT -> Icons.Outlined.CheckCircle
            PrimaryActionKind.START_CARLIFE -> Icons.Outlined.PlayArrow
            PrimaryActionKind.OPEN_PREVIEW -> previewIcon
            PrimaryActionKind.STOP_MIRROR, PrimaryActionKind.STOP_TEST_PATTERN, PrimaryActionKind.STOP_OUTPUT -> stopIcon
        }
        val matchingPeers = state.peers.filter { state.model.matches(it.deviceName) }.sortedBy { it.deviceName.orEmpty() }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MotionAction(
                ActionLabel(
                    presentation.primaryText,
                    primaryIcon,
                    stop = presentation.primaryStop,
                    busy = presentation.primaryBusy,
                ),
                onClick = {
                    when (presentation.primaryKind) {
                        PrimaryActionKind.SCAN_MOTOPLAY -> launchMotoPlayScanner(service)
                        PrimaryActionKind.CONNECT_HOTSPOT -> service.connectInstrumentWifi(state.instrumentAddress)
                        PrimaryActionKind.SCAN_P2P -> {
                            scan()
                            openSheet(ConsoleSheet.P2P_PEERS)
                        }
                        PrimaryActionKind.CONNECTING -> Unit
                        PrimaryActionKind.START_CARLIFE -> startNativeCarLife(service, withInstrument = true)
                        PrimaryActionKind.OPEN_PREVIEW -> fullScreen()
                        PrimaryActionKind.STOP_MIRROR, PrimaryActionKind.STOP_TEST_PATTERN, PrimaryActionKind.STOP_OUTPUT -> service.pauseOutput()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !presentation.primaryBusy,
            )

            when {
                state.carLifeRunning -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConsoleSecondaryButton(
                            text = "停止 CarLife",
                            icon = stopIcon,
                            danger = true,
                            onClick = service::stopCarLife,
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleSecondaryButton(
                            text = "更多工具",
                            icon = Icons.Outlined.MoreVert,
                            onClick = { openSheet(ConsoleSheet.TOOLS) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                state.screenRunning -> {
                    ConsoleSecondaryButton(
                        text = "更多工具",
                        icon = Icons.Outlined.MoreVert,
                        onClick = { openSheet(ConsoleSheet.TOOLS) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                state.outputRunning && state.testPattern -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConsoleSecondaryButton(
                            text = if (cfmoto) "启动 CarLife 全屏" else "启动本机 CarLife",
                            icon = Icons.Outlined.PlayArrow,
                            onClick = { startNativeCarLife(service, withInstrument = true) },
                            modifier = Modifier.weight(1.2f),
                        )
                        ConsoleSecondaryButton(
                            text = "更多工具",
                            icon = Icons.Outlined.MoreVert,
                            onClick = { openSheet(ConsoleSheet.TOOLS) },
                            modifier = Modifier.weight(0.8f),
                        )
                    }
                }
                state.outputRunning -> {
                    ConsoleSecondaryButton(
                        text = "更多工具",
                        icon = Icons.Outlined.MoreVert,
                        onClick = { openSheet(ConsoleSheet.TOOLS) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                state.connecting -> {
                    ConsoleSecondaryButton(
                        text = "取消连接",
                        icon = Icons.Outlined.Close,
                        danger = true,
                        onClick = service::disconnect,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                state.connected -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConsoleSecondaryButton(
                            text = "动态测试图",
                            icon = testGridIcon,
                            onClick = { service.startOutput(true) },
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleSecondaryButton(
                            text = "手机镜像",
                            icon = previewIcon,
                            onClick = { requestPhoneMirror(service) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                cfmoto -> {
                    val interaction = remember { MutableInteractionSource() }
                    TextButton(
                        onClick = { openSheet(ConsoleSheet.MANUAL_WIFI) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).pressFeedback(interaction),
                        interactionSource = interaction,
                    ) {
                        Text("已连上仪表热点？点此直接接入 ›")
                    }
                }
                state.model == InstrumentModel.SHOUQU -> {
                    val interaction = remember { MutableInteractionSource() }
                    TextButton(
                        onClick = { openSheet(ConsoleSheet.MANUAL_WIFI) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp).pressFeedback(interaction),
                        interactionSource = interaction,
                    ) {
                        Text("打开系统 WLAN 或手填 IPv4 地址 ›")
                    }
                }
                else -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ConsoleSecondaryButton(
                            text = "启动本机 CarLife",
                            icon = Icons.Outlined.PlayArrow,
                            onClick = { startNativeCarLife(service, withInstrument = true) },
                            modifier = Modifier.weight(1f),
                        )
                        ConsoleSecondaryButton(
                            text = if (matchingPeers.isEmpty()) "设备列表" else "附近设备（${matchingPeers.size}）",
                            icon = previewIcon,
                            onClick = { openSheet(ConsoleSheet.P2P_PEERS) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (matchingPeers.isNotEmpty()) {
                        Group("发现附近仪表") {
                            matchingPeers.forEachIndexed { index, device ->
                                if (index > 0) Rule()
                                Setting(
                                    previewIcon,
                                    device.deviceName.orEmpty(),
                                    device.deviceAddress.orEmpty(),
                                ) { service.connect(device) }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ColumnScope.ConsoleSheetScrollBody(
        modifier: Modifier = Modifier,
        verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(12.dp),
        content: @Composable ColumnScope.() -> Unit,
    ) {
        val scrollState = rememberScrollState()
        val nestedGuard = remember(scrollState) {
            ConsoleSheetScrollPolicy.createNestedScrollConnection { scrollState.canScrollForward }
        }
        Column(
            modifier = modifier.fillMaxWidth().weight(1f, fill = false)
                .nestedScroll(nestedGuard)
                .verticalScroll(scrollState, overscrollEffect = null),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ConsoleSheetHost(
        sheet: ConsoleSheet,
        service: ProjectionService,
        state: ProjectionState,
        onDismiss: () -> Unit,
    ) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        var dismissing by remember(sheet) { mutableStateOf(false) }
        fun dismissWithAnimation(afterHide: () -> Unit = {}) {
            if (dismissing) return
            dismissing = true
            scope.launch {
                try {
                    sheetState.hide()
                } finally {
                    dismissing = false
                    onDismiss()
                }
                afterHide()
            }
        }
        val cfmoto = state.model.profile.transport() == StreamProfile.Transport.CFMOTO_TCP
        val matchingPeers = state.peers.filter { state.model.matches(it.deviceName) }.sortedBy { it.deviceName.orEmpty() }
        var instrumentAddress by remember(state.model, state.instrumentAddress) { mutableStateOf(state.instrumentAddress) }
        var showAdvancedIp by rememberSaveable { mutableStateOf(false) }

        CompositionLocalProvider(LocalOverscrollFactory provides null) {
            ModalBottomSheet(
                onDismissRequest = onDismiss,
                modifier = Modifier.statusBarsPadding(),
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                when (sheet) {
                    ConsoleSheet.MODELS -> {
                        Text(
                            "选择仪表型号",
                            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        ConsoleSheetScrollBody(
                            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 18.dp).selectableGroup(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            InstrumentModel.entries.forEach { model ->
                                val selected = state.model == model
                                val colors = MaterialTheme.colorScheme
                                val interaction = remember(model) { MutableInteractionSource() }
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                        .background(if (selected) colors.primaryContainer else colors.surfaceContainerLow)
                                        .selectable(
                                            selected,
                                            role = Role.RadioButton,
                                            interactionSource = interaction,
                                            indication = ripple(),
                                            onClick = {
                                                service.selectModel(model)
                                                dismissWithAnimation()
                                            },
                                        )
                                        .pressFeedback(interaction).heightIn(min = 56.dp)
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            model.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                                        )
                                        Text(
                                            modelSubtitle(model),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (selected) colors.onPrimaryContainer.copy(alpha = .82f) else colors.onSurfaceVariant,
                                        )
                                    }
                                    if (selected) {
                                        Icon(Icons.Outlined.Check, null, tint = colors.onPrimaryContainer, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }
                        }
                    }
                    ConsoleSheet.CONNECTION -> {
                        Text(
                            "当前仪表连接",
                            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Group {
                                Setting(
                                    ImageVector.vectorResource(R.drawable.ic_output_screen),
                                    state.model.title,
                                    modelSubtitle(state.model),
                                )
                                Rule()
                                Setting(Icons.Outlined.CheckCircle, state.connection, state.output)
                            }
                            ConsoleSecondaryButton(
                                text = if (state.connecting) "取消连接" else "断开仪表连接",
                                icon = Icons.Outlined.Close,
                                danger = true,
                                onClick = { dismissWithAnimation { service.disconnect() } },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    ConsoleSheet.MANUAL_WIFI -> {
                        Text(
                            "接入仪表热点",
                            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            if (state.model == InstrumentModel.SHOUQU) {
                                "打开仪表互联页面，在系统 WLAN 加入 DIRECT-WJMT_ 开头的热点后点击下方接入。"
                            } else {
                                "若手机已在系统 WLAN 连上仪表热点，无需再扫码，直接点击下方接入即可。"
                            },
                            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ConsoleSheetScrollBody(
                            modifier = Modifier.imePadding().padding(horizontal = 16.dp).padding(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MotionAction(
                                ActionLabel("使用已连接的仪表热点", Icons.Outlined.CheckCircle),
                                onClick = {
                                    val addr = instrumentAddress
                                    dismissWithAnimation { service.connectInstrumentWifi(addr) }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Group {
                                Setting(Icons.Outlined.Settings, "打开系统 WLAN") {
                                    dismissWithAnimation { openWifiSettings() }
                                }
                                if (cfmoto) {
                                    Rule()
                                    Setting(Icons.Outlined.Search, "改用传统扫描仪表（Wi-Fi Direct）") { scan() }
                                }
                            }
                            if (cfmoto && matchingPeers.isNotEmpty()) {
                                Group("附近设备") {
                                    matchingPeers.forEachIndexed { index, device ->
                                        if (index > 0) Rule()
                                        Setting(
                                            ImageVector.vectorResource(R.drawable.ic_output_screen),
                                            device.deviceName.orEmpty(),
                                            device.deviceAddress.orEmpty(),
                                        ) {
                                            dismissWithAnimation { service.connect(device) }
                                        }
                                    }
                                }
                            }
                            TextButton(
                                onClick = { showAdvancedIp = !showAdvancedIp },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (showAdvancedIp) "收起手动 IPv4 设置" else "高级：手动填写仪表 IPv4 地址")
                            }
                            if (showAdvancedIp) {
                                OutlinedTextField(
                                    value = instrumentAddress,
                                    onValueChange = { if (it.length <= 15 && it.all { c -> c in '0'..'9' || c == '.' }) instrumentAddress = it },
                                    label = { Text("仪表 IPv4 地址（通常留空自动发现）") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    ConsoleSheet.P2P_PEERS -> {
                        Text(
                            "附近仪表（${state.model.title}）",
                            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "让仪表进入投屏或互联模式，点击搜索到的设备即可连接。",
                            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ConsoleSheetScrollBody(
                            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MotionAction(
                                ActionLabel("重新扫描仪表", Icons.Outlined.Search),
                                onClick = ::scan,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (matchingPeers.isEmpty()) {
                                Group {
                                    Text(
                                        "暂未发现匹配设备，请确认仪表处于互联模式且手机已开启 WLAN。",
                                        Modifier.padding(16.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                Group {
                                    matchingPeers.forEachIndexed { index, device ->
                                        if (index > 0) Rule()
                                        Setting(
                                            ImageVector.vectorResource(R.drawable.ic_output_screen),
                                            device.deviceName.orEmpty(),
                                            device.deviceAddress.orEmpty(),
                                        ) {
                                            dismissWithAnimation { service.connect(device) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    ConsoleSheet.TOOLS -> {
                        Text(
                            "投屏与诊断工具",
                            Modifier.padding(start = 22.dp, end = 22.dp, bottom = 12.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        ConsoleSheetScrollBody(
                            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Group {
                                Setting(
                                    Icons.Outlined.PlayArrow,
                                    "投送 CarLife 到仪表",
                                    enabled = state.connected && state.carLifeRunning && !state.outputRunning,
                                ) {
                                    dismissWithAnimation { service.startOutput(false) }
                                }
                                Rule()
                                Setting(
                                    ImageVector.vectorResource(R.drawable.ic_test_grid),
                                    "动态测试图",
                                    enabled = state.connected && !state.testPattern,
                                ) {
                                    dismissWithAnimation { service.startOutput(true) }
                                }
                                Rule()
                                Setting(
                                    ImageVector.vectorResource(R.drawable.ic_output_screen),
                                    "手机镜像",
                                    enabled = state.connected && !state.carLifeRunning && !state.screenRunning,
                                ) {
                                    dismissWithAnimation { requestPhoneMirror(service) }
                                }
                                Rule()
                                Setting(Icons.Outlined.Settings, "后台保活与电池设置") {
                                    dismissWithAnimation { requestBatteryOptimizationExemption() }
                                }
                                Rule()
                                Setting(Icons.Outlined.Share, "导出诊断日志") {
                                    dismissWithAnimation {
                                        exportDiagnostics.launch("RevX-CarWithin-diagnostics-${java.time.LocalDate.now()}.txt")
                                    }
                                }
                                if (state.outputRunning) {
                                    Rule()
                                    Setting(
                                        ImageVector.vectorResource(R.drawable.ic_stop_screen),
                                        if (state.screenRunning) "停止手机镜像" else "停止仪表投屏",
                                        danger = true,
                                    ) {
                                        dismissWithAnimation { service.pauseOutput() }
                                    }
                                }
                                if (state.connected) {
                                    Rule()
                                    Setting(Icons.Outlined.Close, "断开仪表", danger = true) {
                                        dismissWithAnimation { service.disconnect() }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun launchMotoPlayScanner(service: ProjectionService) {
        requestNotificationPermissionIfNeeded()
        service.beginMotoPlayAttempt("扫码", "打开相机")
        motoPlayScan.launch(
            ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setCaptureActivity(MotoPlayCaptureActivity::class.java)
                .setPrompt("对准仪表 MotoPlay 二维码，可点画面对焦测光；夜间过曝可切换降曝或放大")
                .setBeepEnabled(false).setOrientationLocked(true).setBarcodeImageEnabled(false),
        )
    }

    private fun hasXiaomiCarLifeInstalled(): Boolean =
        runCatching { packageManager.getApplicationInfo("com.baidu.carlife.xiaomi", 0) }.isSuccess

    private fun isXiaomiCarLifeMissing(): Boolean = isXiaomiCarWith() && !hasXiaomiCarLifeInstalled()

    private fun openXiaomiCarWithSettings() {
        runCatching {
            startActivity(
                Intent().setComponent(
                    ComponentName("com.miui.carlink", "com.carwith.launcher.settings.phone.UCarScreenSettingsActivity"),
                ),
            )
        }.onFailure {
            notice("请打开系统设置中的 CarWith，安装并启用「百度 CarLife+」")
        }
    }

    private fun openBluetoothSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            .onFailure { notice("无法打开系统蓝牙设置") }
    }

    private fun isBatteryOptimizationIgnored(): Boolean =
        runCatching { getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName) }
            .getOrDefault(true)

    @SuppressLint("BatteryLife")
    private fun requestBatteryOptimizationExemption() {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
        if (runCatching { startActivity(direct) }.isSuccess) return
        runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            .onFailure { notice("请在系统设置中将本应用省电策略设为无限制") }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < 33 || notificationPrompted) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        notificationPrompted = true
        runCatching { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    private fun open(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            .onFailure { android.widget.Toast.makeText(this, "找不到可打开此链接的应用", android.widget.Toast.LENGTH_SHORT).show() }
    }

    private fun notice(message: String) = android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()

    private fun requestPhoneMirror(service: ProjectionService) {
        service.record("请求 Android 手机镜像授权")
        runCatching {
            val manager = getSystemService(MediaProjectionManager::class.java)
            screenPermission.launch(manager.createScreenCaptureIntent())
        }.onFailure {
            service.record("系统手机镜像授权页面无法打开")
            notice("无法打开系统共享画面窗口")
        }
    }

    private fun dismissMotoPlay() {
        pendingMotoPlay = null
        projection?.recordMotoPlay("连接确认", "用户取消", MotoPlayAttempt.Outcome.CANCELLED)
    }

    private fun connectMotoPlay(hotspot: MotoPlayCode.Hotspot) {
        if (Build.VERSION.SDK_INT < 29) {
            projection?.recordMotoPlay("连接方式", "打开系统 WLAN 手动连接")
            openWifiSettings()
        } else if (hasWifiPermission()) {
            projection?.recordMotoPlay("Wi-Fi 权限", "已授权")
            projection?.connectMotoPlay(hotspot)
        } else {
            projection?.recordMotoPlay("Wi-Fi 权限", "等待系统授权结果")
            pendingWifiPermission = hotspot
            motoPlayPermissions.launch(if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
                else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    private fun openWifiSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            .onFailure { projection?.record("系统 WLAN 页面无法打开") }
    }

    @androidx.annotation.RequiresApi(30)
    private fun saveMotoPlayNetwork(hotspot: MotoPlayCode.Hotspot) {
        runCatching {
            val network = WifiNetworkSuggestion.Builder().apply {
                setSsid(hotspot.ssid)
                setIsHiddenSsid(hotspot.hidden)
                when (hotspot.security) {
                    MotoPlayCode.Security.OPEN -> Unit
                    MotoPlayCode.Security.WPA2 -> setWpa2Passphrase(hotspot.password)
                    MotoPlayCode.Security.WPA3 -> setWpa3Passphrase(hotspot.password)
                }
            }.build()
            motoPlaySave.launch(Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(network)))
        }.onFailure {
            projection?.recordMotoPlay("保存到系统 WLAN", "系统不支持此网络配置", MotoPlayAttempt.Outcome.FAILED)
            notice("无法通过系统保存，请按仪表信息在 WLAN 手动连接")
        }
    }


    private fun hasWifiPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
        else Manifest.permission.ACCESS_FINE_LOCATION
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun scan() {
        if (hasWifiPermission()) projection?.scan()
        else permissions.launch(
            if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        )
    }

    override fun onDestroy() {
        if (bound) unbindService(connection)
        super.onDestroy()
    }

    private fun isXiaomiCarWith(): Boolean = runCatching { packageManager.getApplicationInfo("com.miui.carlink", 0) }.isSuccess

    private fun startNativeCarLife(service: ProjectionService, withInstrument: Boolean) {
        requestNotificationPermissionIfNeeded()
        if (isXiaomiCarWith()) {
            val component = ComponentName("com.miui.carlink", "com.miui.carlink.castfwk.usb.CarlifeAdbActivity")
            val installed = runCatching { packageManager.getApplicationInfo("com.baidu.carlife.xiaomi", 0) }.isSuccess
            val entry = runCatching { packageManager.getActivityInfo(component, 0) }.getOrNull()
            if (!installed || entry?.exported != true || !entry.enabled) {
                val message = if (!installed) "原生 CarLife 需要小米车联组件，正在打开 CarWith 设置"
                    else "小米 CarWith 当前没有可用的 CarLife 入口"
                service.recordFault("CARLIFE_COMPONENT", message)
                notice(message)
                if (!installed) runCatching {
                    startActivity(Intent().setComponent(ComponentName("com.miui.carlink",
                        "com.carwith.launcher.settings.phone.UCarScreenSettingsActivity")))
                }
                return
            }
            val carWithVersion = runCatching { packageManager.getPackageInfo("com.miui.carlink", 0).versionName }.getOrNull()
            val carLifeVersion = runCatching { packageManager.getPackageInfo("com.baidu.carlife.xiaomi", 0).versionName }.getOrNull()
            service.record("小米原生 CarLife · ${Build.MODEL} · 系统 ${Build.VERSION.INCREMENTAL} · CarWith ${carWithVersion ?: "未知"} · CarLife ${carLifeVersion ?: "未知"}")
            service.startCarLife(withInstrument, hasWifiPermission(), xiaomi = true)
            if (runCatching { startActivity(Intent().setComponent(component)) }.isFailure) {
                service.recordFault("CARLIFE_ENTRY", "小米 CarWith 无法打开 CarLife 入口")
                service.stopCarLife()
            }
            return
        }
        service.startCarLife(withInstrument, hasWifiPermission())
        val carPlus = "com.oplus.ocar"
        val direct = Intent().setComponent(ComponentName(carPlus, "$carPlus.CarlifeActivity"))
        if (runCatching { startActivity(direct) }.isSuccess) return
        val menu = packageManager.getLaunchIntentForPackage(carPlus)
        if (menu != null && runCatching { startActivity(menu) }.isSuccess) {
            service.record("已打开 Car+，请进入 CarLife 连接界面")
        } else {
            service.recordFault("CARLIFE_ENTRY", "无法直接打开 Car+，请从系统车联界面手动进入 CarLife")
        }
    }
}



@Composable
private fun Group(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) Text(title, Modifier.padding(horizontal = 3.dp),
            style = MaterialTheme.typography.titleSmall, color = colors.onSurface, fontWeight = FontWeight.SemiBold)
        Surface(shape = MaterialTheme.shapes.large, color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant)) {
            Column(Modifier.fillMaxWidth(), content = content)
        }
    }
}

@Composable
private fun Rule() = HorizontalDivider(Modifier.padding(start = 66.dp, end = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f))

@Composable
private fun Setting(
    icon: ImageVector, label: String, detail: String? = null,
    enabled: Boolean = true, external: Boolean = false, danger: Boolean = false,
    trailing: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val action = if (onClick == null) Modifier else {
        val interaction = remember { MutableInteractionSource() }
        Modifier.clickable(
            interactionSource = interaction, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick,
        ).pressFeedback(interaction, horizontal = .985f, vertical = .965f)
    }
    Row(
        Modifier.fillMaxWidth().then(action).heightIn(min = 62.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tileColor = when {
            !enabled -> colors.surfaceContainer
            danger -> colors.errorContainer
            else -> colors.primaryContainer
        }
        val iconColor = when {
            !enabled -> colors.onSurfaceVariant
            danger -> colors.onErrorContainer
            else -> colors.onPrimaryContainer
        }
        Box(Modifier.size(38.dp).background(tileColor, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(21.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                color = if (danger) colors.error else if (enabled) colors.onSurface else colors.onSurfaceVariant)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (trailing != null) trailing()
        else if (onClick != null && enabled) Icon(
            if (external) ImageVector.vectorResource(R.drawable.ic_external_link)
            else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = if (external) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

private class PreviewView(context: Context, private val service: ProjectionService) :
    SurfaceView(context), SurfaceHolder.Callback {
    private var surface: android.view.Surface? = null
    private var dragging = false
    private var lastX = 0f
    private var lastY = 0f

    init {
        holder.addCallback(this)
        contentDescription = "CarLife 画面与触控区域"
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surface = holder.surface
        service.attachPreview(holder.surface)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        cancelTouch()
        surface?.let(service::detachPreview)
        surface = null
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = send(event, MotionEvent.ACTION_DOWN)
                if (dragging) parent.requestDisallowInterceptTouchEvent(true)
                return dragging
            }
            MotionEvent.ACTION_MOVE -> if (dragging) send(event, MotionEvent.ACTION_MOVE)
            MotionEvent.ACTION_UP -> {
                if (!dragging) return false
                send(event, MotionEvent.ACTION_UP)
                dragging = false
                parent.requestDisallowInterceptTouchEvent(false)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelTouch()
                return true
            }
        }
        return dragging
    }

    override fun performClick(): Boolean = super.performClick()

    private fun send(event: MotionEvent, action: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        lastX = (event.x / width).coerceIn(0f, 1f)
        lastY = (event.y / height).coerceIn(0f, 1f)
        return service.touch(action, lastX, lastY)
    }

    private fun cancelTouch() {
        if (dragging) {
            service.touch(MotionEvent.ACTION_UP, lastX, lastY)
            parent?.requestDisallowInterceptTouchEvent(false)
            dragging = false
        }
    }
}

internal object FullscreenPreviewWindowPolicy {
    fun requestedOrientation(fullscreen: Boolean, portrait: Boolean): Int = when {
        !fullscreen -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun shouldDisableWindowFocus(fullscreen: Boolean): Boolean = fullscreen
}
